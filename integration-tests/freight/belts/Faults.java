package probe;

import cn.disy920.dimparallel_factory.freight.FreightNetwork;
import cn.disy920.dimparallel_factory.freight.TerminalEntity;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.content.kinetics.belt.transport.BeltInventory;
import com.simibubi.create.content.kinetics.belt.transport.ItemHandlerBeltSegment;
import com.simibubi.create.content.logistics.funnel.BeltFunnelBlock;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import static probe.Probe.*;

/** Faults are injected only from the disposable test mod. No test switches in the distribution. */
public final class Faults {
    static final ItemStack[] split = new ItemStack[N];
    static final BlockPos STORE = new BlockPos(12,104,12);
    private static void stopAt(String point) {
        if(!mode.equals(point)) return;
        check(Files.isRegularFile(Path.of(".tick-test-only")) && "disposable".equals(System.getProperty("probe.local")),
                "unsafe world");
        System.out.println("PROBE halt "+point+" pending="+(net==null ? "startup":pending())+" holds="+Arrays.stream(held).sum());
        System.out.flush();
        Runtime.getRuntime().halt(63);
    }

    static int pending() {
        try {
            return ((Map<?,?>)field(net,"pending")).size();
        } catch(Exception e) {throw new AssertionError(e);}
    }

    public static void afterBelt(int i,BeltInventory inventory) {
        try {
            check(pending()==0 && held[i]==1 && packages[i].stack.getCount()==expected[i],"early visibility "+i);
            check(events[i]==0 && dst[i].getStackInSlot(0).isEmpty(),"early receive");
            var duplicate=new ItemStack(Items.DIRT,1);
            check(src[i].insertItem(0,duplicate,true)==duplicate && src[i].insertItem(0,duplicate,false)==duplicate,"duplicate");
            if (mode.equals("shrink") && stage==3) {
                split[i]=new ItemHandlerBeltSegment(inventory,offset(i)).extractItem(0,3,false);
                check(split[i].getCount()==3,"partial "+i);
            }
            if (mode.equals("race")) {
                switch(i) {
                    case 0 -> check(new ItemHandlerBeltSegment(inventory,offset(i)).extractItem(0,12,false)
                            .getCount()==12,"external take");
                    case 1 -> check(new ItemHandlerBeltSegment(inventory,offset(i)).extractItem(0,3,false)
                            .getCount()==3,"external split");
                    case 2 -> packages[i].stack=packages[i].stack.copy();
                    case 3 -> source.setBlock(funnel(i),funnels[i].getBlockState().setValue(BeltFunnelBlock.POWERED,true),
                            Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
                    case 4 -> call(net,"offline",dst[i]);
                    case 5 -> source.removeBlock(funnel(i),false);
                }
            }
            if (mode.equals("change")) {
                switch(i) {
                    case 0 -> source.removeBlock(terminal(i),false);
                    case 1 -> src[i].onChunkUnloaded();
                    case 2 -> dst[i].onChunkUnloaded();
                    case 3 -> {
                        check(!new net.minecraft.world.level.ChunkPos(funnel(i)).equals(new net.minecraft.world.level.ChunkPos(start(i))),"one chunk");
                        controllers[i].setRemoved();
                    }
                    case 4 -> {
                        FilteringBehaviour filter=funnels[i].getBehaviour(FilteringBehaviour.TYPE);
                        check(filter.setFilter(new ItemStack(Items.DIRT)),"change filter");
                    }
                    case 5 -> packages[i].stack=new ItemStack(Items.DIRT,12);
                }
            }
            if (mode.equals("pause") && Arrays.stream(invocations).sum()==N)net.stopping();
            if(Arrays.stream(invocations).sum()==N) stopAt("before");
        } catch(Exception e) {throw new AssertionError(e);}
    }

    public static void withdraw(int n) {
        if(BufferProbe.active) { BufferProbe.withdraw(n); return; }
        if(mode.equals("flow")) {
            check(n==N && pending()==0 && flaps==N*withdrawals,"flow admission "+n);
            withdrawals++;
            return;
        }
        if(mode.equals("travel") || mode.equals("fallback")) {
            check(mode.equals("travel") && n==N,"unexpected batch size "+n);
            check(pending()==0 && flaps==0,"early arrival");
            for(int i=0;i<N;i++)check(onBelt(i)==0,"source before journal "+i);
            withdrawals++;
            return;
        }
        if(!armed)return;
        boolean subset=mode.equals("race") || mode.equals("change");
        check(pending()==0 && n==(subset?1:N),"withdraw count "+n);
        for(int i=subset?6:0;i<N;i++)
            check(packages[i].stack.isEmpty() && dst[i].getStackInSlot(0).isEmpty(),"withdrawal "+i);
        withdrawals++;
        stopAt("taken");
    }

    public static void beforeWrite(FileChannel channel,ByteBuffer bytes)throws IOException {
        if(BufferProbe.active) { BufferProbe.beforeWrite(); return; }
        if(!armed || withdrawals!=1)return;
        if(mode.equals("torn") || mode.equals("short") || mode.equals("appendcut")) {
            var prefix=bytes.duplicate();
            prefix.limit(prefix.position()+prefix.remaining()/2);
            while(prefix.hasRemaining())channel.write(prefix);
            channel.force(false);
            stopAt("torn");
            stopAt("appendcut");
            throw new IOException("Intentional interrupted belt batch");
        }
    }

    public static void synced() throws IOException {
        if(BufferProbe.active) { BufferProbe.synced(); return; }
        if(mode.equals("flow")) {
            if(batch)check(pending()==0 && flaps==N*forced,"early publication");
            forced++;
            return;
        }
        if(mode.equals("travel") || mode.equals("fallback")) {
            if(mode.equals("travel") && batch)check(pending()==0 && flaps==0,"early visible");
            forced++;
            return;
        }
        if(!armed || withdrawals!=1)return;
        forced++;
        check(pending()==0 && flaps==0,"published before sync");
        for(var receiver:dst)check(receiver.getStackInSlot(0).isEmpty(),"before return");
        if(mode.equals("fail") || mode.equals("dualfail"))throw new IOException("Intentional force failure");
        stopAt("synced");
        stopAt("appendsync");
    }

    static int rollbacks;
    public static void beforeRollback() throws IOException {
        if(mode.equals("dualfail")) {
            rollbacks++;
            throw new IOException("Intentional repair failure");
        }
    }

    public static void landed() {
        if(BufferProbe.active) { BufferProbe.landed(); return; }
        stopAt("migrate");
        stopAt("late");
        if(!armed)return;
        check(pending()==0 && withdrawals==1 && forced==1,"publication before complete batch");
        finished++;
        stopAt("durable");
        stopAt("dormant");
        stopAt("shrink");
    }

    static void linkExisting() throws Exception {
        storage=(Path)field(field(net,"journal"),"directory");
        loadAreas();
        for(int i=0;i<N;i++) {
            src[i]=(TerminalEntity)source.getBlockEntity(terminal(i));
            dst[i]=(TerminalEntity)server.overworld().getBlockEntity(terminal(i));
            check(src[i]!=null && dst[i]!=null,"missing endpoints "+i);
            controllers[i]=(BeltBlockEntity)source.getBlockEntity(start(i));
        }
        System.out.println("PROBE restored network pending="+pending());
    }

    static int onBelt(int i) {
        return controllers[i].getInventory().getTransportedItems().stream().mapToInt(x->x.stack.getCount()).sum();
    }

    private static void finished(String detail) {
        System.out.println("PROBE done mode="+mode+" "+detail);
        done=true;
    }

    private static void recover() throws Exception {
        if(stage==0) {
            linkExisting();
            stage=1;
            readyAt=server.getTickCount()+10;
            return;
        }
        if(server.getTickCount()<readyAt)return;
        int wanted=mode.equals("rest") ? 10 : mode.equals("empty")?0:mode.equals("nine")?9:12;
        if(stage==1) {
            if(mode.equals("nine")) {
                var barrel=(Container)server.overworld().getBlockEntity(STORE);
                for(int i=0;i<N;i++) {
                    var stack=barrel.removeItem(i,64);
                    check(stack.is(Items.STONE) && stack.getCount()==3,"partial recovery "+i);
                }
                check(barrel.isEmpty(),"external extra");
                barrel.setChanged();
                System.out.println("PROBE restored independent barrel=21");
            } else if(mode.equals("empty") && server.overworld().getBlockEntity(STORE) instanceof Container barrel) {
                check(barrel.isEmpty(),"external duplicate");
            }
            if(mode.equals("migrate") || mode.equals("untaken") || mode.equals("replay")) {
                boolean moving=false;
                for(int i=0;i<N;i++) {
                    int amount=onBelt(i);
                    int delivered=dst[i].getStackInSlot(0).getCount();
                    check(amount+delivered<=12,"duplicate old source "+i);
                    if(amount>0) {
                        if(server.getTickCount()==readyAt || server.getTickCount()==readyAt+100)
                            System.out.println("PROBE recovering "+i+" speed="+controllers[i].getSpeed()+
                                " amount="+amount+" delivered="+delivered+" state="+call(net,"status",src[i])+
                                " ticking="+source.shouldTickBlocksAt(start(i)));
                        moving=true;
                    }
                }
                if(moving && server.getTickCount()<readyAt+120)return;
            }
            for(int i=0;i<N;i++) {
                check(onBelt(i)==0,"stale source "+i+" n="+onBelt(i));
                var stock=dst[i].getStackInSlot(0);
                check(stock.getCount()==wanted,"replay "+i+" wanted="+wanted+" got="+stock);
                if(wanted!=0)check(dst[i].extractItem(0,64,false).getCount()==wanted,"take "+i);
            }
            stage=2;
            readyAt=server.getTickCount()+6;
            return;
        }
        for(int i=0;i<N;i++) {
            check(onBelt(i)==0 && dst[i].getStackInSlot(0).isEmpty(),"duplicate "+i);
        }
        check(pending()==0,"unexpected replay backlog "+pending());
        checkpoint();
        describe("recovered");
        finished("received="+(N*wanted)+" duplicates=0");
    }

    private static void feed(int i) {
        feed(i,i+1);
    }

    static void feed(int i,int quantity) {
        var belt=new ItemHandlerBeltSegment(controllers[i].getInventory(),length(i)-1-offset(i));
        var input=new ItemStack(Items.IRON_INGOT,quantity);
        check(belt.insertItem(0,input,true).isEmpty(),"cannot simulate "+i);
        check(belt.insertItem(0,input,false).isEmpty(),"cannot feed "+i);
        sent[i]+=quantity;
    }

    private static void flow() throws Exception {
        if(stage==1) {
            readyAt=server.getTickCount();
            stage=2;
            tracking=true;
        }
        int t=server.getTickCount()-readyAt;
        int last=29+4*(WAVES-1);
        boolean arrival=t>=29 && (t-29)%4==0;
        int amount=0;
        check(pending()==(arrival?N:0),"flow timing at "+t+" pending="+pending());
        for(int i=0;i<N;i++) {
            int stock=dst[i].getStackInSlot(0).getCount();
            check(onBelt(i)+stock+received[i]==sent[i],"flow balance t="+t+" lane="+i+" belt="+onBelt(i)
                  +" stock="+stock+" delivered="+received[i]+" sent="+sent[i]);
            if(arrival) {
                int n=qty(i,(t-29)/4);
                var item=dst[i].extractItem(0,64,false);
                check(item.is(Items.IRON_INGOT) && item.getCount()==n,"flow item "+i);
                received[i]+=n;
                amount+=n;
                check(events[i]==received[i],"event amount");
            }
        }
        if(arrival) {
            System.out.println("PROBE close "+((t-29)/4-WARM)+" items="+amount+" belts_us="+beUs+
                " pass_us="+passUs+" held="+withheld+" at="+java.time.Instant.now());
        }
        if(t==last) {
            tracking=false;
            check(Arrays.equals(sent,received) && pending()==0,"unbalanced");
            check(forced==(batch?1:N)*WAVES && withdrawals==(batch?WAVES:0),"flow force="+forced);
            check(flaps==N*WAVES && calls==N*WAVES,"flow calls="+calls+" flaps="+flaps);
            checkpoint();
            finished("waves="+WAVES+" ticks="+last+" upstream="+Arrays.stream(sent).sum()+
                    " received="+Arrays.stream(received).sum()+" forces="+forced+" events="+flaps);
            return;
        }
        if(t==24 || (t>=68 && t%64==4))checkpoint();
        if(t%4==0 && t/4<WAVES)feed(3,qty(3,t/4));
        if(t>=27 && (t-27)%4==0)
            for(int i=0;i<N;i++)if(i!=3)feed(i,qty(i,(t-27)/4));
        if(t>=28 && (t-28)%4==0) {
            beUs=passUs=0;
            withheld=0;
            System.out.println("PROBE open "+((t-28)/4-WARM)+" "+java.time.Instant.now());
        }
    }

    private static void travel() throws Exception {
        if(stage==1) {
            tracking=true;
            feed(3);
            readyAt=server.getTickCount()+27;
            stage=2;
            return;
        }
        if(stage==2) {
            check(pending()==0 && flaps==0 && forced==0 && onBelt(3)==4,"early long belt");
            for(int i=0;i<N;i++)if(i!=3)feed(i);
            readyAt=server.getTickCount()+2;
            stage=3;
            return;
        }
        tracking=false;
        System.out.println("PROBE travelled force="+forced+" groups="+withdrawals+" flaps="+flaps+" ticks="+Arrays.toString(invocations));
        check(forced==(batch?1:7) && withdrawals==(batch?1:0) && flaps==N && pending()==N,"travel count");
        for(int i=0;i<N;i++) {
            var item=dst[i].extractItem(0,64,false);
            check(onBelt(i)==0 && item.is(Items.IRON_INGOT) && item.getCount()==i+1 && events[i]==i+1,"travel "+i);
        }
        check(pending()==0,"travel pending");
        checkpoint();
        finished("realUpstream=28 received=28 crossings=7");
    }

    private static void direct() throws Exception {
        if(stage==1) {
            var large=new ItemStack(Items.STONE,72);
            for(int i=0;i<N;i++)for(int j=0;j<100;j++) {
                check(src[i].insertItem(0,large,true).getCount()==8 && large.getCount()==72,"simulation");
            }
            check(forced==0 && pending()==0,"simulated admission");
            for(int i=0;i<N;i++) {
                check(src[i].insertItem(0,large,false).getCount()==8 && large.getCount()==72,"direct");
                check(pending()==i+1 && forced==i+1,"direct confirmation "+i);
                check(src[i].insertItem(0,large,false)==large,"full");
            }
            stage=2;
            return;
        }
        for(int i=0;i<N;i++) {
            check(dst[i].extractItem(0,5,true).getCount()==5 && dst[i].getStackInSlot(0).getCount()==64,"sim take");
            check(dst[i].extractItem(0,5,false).getCount()==5,"partial");
            var extra=new ItemStack(Items.STONE,1);
            check(src[i].insertItem(0,extra,true)==extra && src[i].insertItem(0,extra,false)==extra,"backpressure");
            check(dst[i].extractItem(0,64,false).getCount()==59,"remaining");
        }
        check(pending()==0 && forced==7 && withdrawals==0,"direct count");
        checkpoint();
        finished("ordinary=7 sync=7 simulated=700 accepted=448 received=448 excess=56");
    }

    private static void filtered() throws Exception {
        if(stage==1) {
            for(int i=0;i<N;i++) {
                FilteringBehaviour filter=funnels[i].getBehaviour(FilteringBehaviour.TYPE);
                check(filter.setFilter(new ItemStack(Items.STONE)),"set filter");
            }
            offer(0);
            stage=2;
            return;
        }
        tracking=false;
        check(withdrawals==0 && flaps==N && pending()==N,"filtered event");
        for(int i=0;i<N;i++) {
            check(onBelt(i)==0 && held[i]==0 && events[i]==12,"not synchronous "+i);
            check(dst[i].extractItem(0,64,false).getCount()==12,"filtered take");
        }
        checkpoint();
        finished("filtered=7 synchronous=7 received=84");
    }

    public static void run() throws Exception {
        if(stage==0)net=Objects.requireNonNull(FreightNetwork.get(server));
        if(mode.equals("edge")) {
            if(stage==0) {
                source=server.getLevel(Level.NETHER);
                var at=new net.minecraft.world.level.ChunkPos(funnel(3));
                check(!source.hasChunkAt(start(3)) && !source.hasChunkAt(funnel(3)),"unexpected source ticket");
                source.getChunk(at.x,at.z);
                check(source.hasChunkAt(funnel(3)) && !source.hasChunkAt(start(3)),"not split");
                var receiver=(TerminalEntity)server.overworld().getBlockEntity(terminal(3));
                check(receiver!=null && receiver.getStackInSlot(0).isEmpty(),"early long belt");
                System.out.println("PROBE split funnelLoaded=true controllerLoaded=false exposed=0");
                readyAt=server.getTickCount()+1;
                stage=10;
                return;
            }
            if(stage==10) {
                if(server.getTickCount()<readyAt)return;
                var receiver=(TerminalEntity)server.overworld().getBlockEntity(terminal(3));
                check(!source.hasChunkAt(start(3)) && receiver.getStackInSlot(0).isEmpty(),"unguarded controller");
                int available=0;
                for(int i=0;i<3;i++)
                    available+=((TerminalEntity)server.overworld().getBlockEntity(terminal(i))).getStackInSlot(0).getCount();
                System.out.println("PROBE split after tick sameChunk="+available+" crossChunk=0");
                check(available==36,"missing same chunk");
                stage=0;
            }
            recover();
            return;
        }
        if(mode.equals("park")) {
            if(stage==0) {
                storage=(Path)field(field(net,"journal"),"directory");
                source=server.getLevel(Level.NETHER);
                for(int i=0;i<N;i++) dst[i]=(TerminalEntity)server.overworld().getBlockEntity(terminal(i));
                stage=1;
                readyAt=server.getTickCount()+10;
                return;
            }
            if(server.getTickCount()<readyAt)return;
            check(pending()==N,"unresolved count");
            for(int i=0;i<N;i++) {
                check(dst[i]!=null && dst[i].getStackInSlot(0).isEmpty(),"early replay "+i);
                check(!source.hasChunkAt(start(i)),"unexpected force load "+i);
            }
            checkpoint();
            describe("parked");
            finished("source=unloaded delivered=0 held=7");
            return;
        }
        if(Set.of("replay","rest","empty","nine","untaken","migrate").contains(mode)) {recover();return;}
        if(stage==0) {
            setup();
            stage=1;
            readyAt=server.getTickCount()+40;
            return;
        }
        if(server.getTickCount()<readyAt)return;
        if(stage==1) {
            if(waitingForStartup())return;
            inspect();
            if(mode.equals("flow")) {flow();return;}
            if(mode.equals("travel")) {travel();return;}
            if(mode.equals("fallback")) {direct();return;}
            if(mode.equals("filtered")) {filtered();return;}
            stage=2;
            if(Set.of("fail","dualfail","short","appendcut","appendsync").contains(mode)) {
                offer(0);
                return;
            }
        }
        if(mode.equals("flow")) {flow();return;}
        if(mode.equals("travel")) {travel();return;}
        if(mode.equals("fallback")) {direct();return;}
        if(mode.equals("filtered")) {filtered();return;}
        if(stage==2) {
            if(Set.of("fail","dualfail","short","appendcut","appendsync").contains(mode))collect(0);
            offer(1);
            if(!Set.of("fail","dualfail","short","race","change","pause").contains(mode)) {
                if(mode.startsWith("append")) {
                    check(server.saveAllChunks(false,true,true),"save chunks");
                    describe("before append fault");
                } else checkpoint();
                int stamped=0;
                for(int i=0;i<N;i++) {
                    var c=controllers[i];
                    var raw=source.getChunkSource().chunkMap.read(new net.minecraft.world.level.ChunkPos(c.getBlockPos())).join().orElseThrow();
                    for(var node:raw.getList("block_entities",10)) {
                        var t=(net.minecraft.nbt.CompoundTag)node;
                        if(t.getInt("x")!=c.getBlockPos().getX()||t.getInt("y")!=c.getBlockPos().getY()||t.getInt("z")!=c.getBlockPos().getZ())continue;
                        var stacks=t.getCompound("Inventory").getList("Items",10);
                        int saved=0;
                        for(int slot=0;slot<stacks.size();slot++) {
                            var row=stacks.getCompound(slot);
                            if(row.getCompound("Item").isEmpty())continue;
                            saved+=row.getCompound("Item").getInt("count");
                            if(row.hasUUID("dimparallel_transport"))stamped++;
                        }
                        check(saved==12,"not saved "+i+" "+stacks);
                        check(t.getString("id").equals("create:belt"),"belt id "+t.getString("id"));
                    }
                }
                System.out.println("PROBE saved tokens="+stamped);
                check(stamped==(batch?7:0),"tokens "+stamped);
                stopAt("legacy");
                if(mode.equals("late")) {
                    for(int i=0;i<N;i++) {
                        var test=new ItemStack(Items.STONE,12);
                        check(src[i].insertItem(0,test,true)==test,"connected prematurely");
                        link(i);
                    }
                    tracking=false;
                    stage=3;
                    readyAt=server.getTickCount()+120;
                    return;
                }
            }
            armed=batch;
            stage=3;
            return;
        }
        if(mode.equals("shrink") && stage==3) {
            check(withdrawals==0 && pending()==0 && flaps==0,"used stale quantity");
            for(int i=0;i<N;i++)check(onBelt(i)==9 && events[i]==0,"wrong remainder");
            server.overworld().setBlock(STORE,Blocks.BARREL.defaultBlockState(),3);
            var barrel=(Container)server.overworld().getBlockEntity(STORE);
            for(int i=0;i<N;i++)barrel.setItem(i,split[i]);
            barrel.setChanged();
            server.overworld().save(null,true,false);
            System.out.println("PROBE partial external=21 held=63 sent=0");
            Arrays.fill(invocations,0);
            Arrays.fill(expected,9);
            Arrays.fill(held,0);
            stage=4;
            return;
        }
        armed=false;
        tracking=false;
        if(mode.equals("departed")) {
            for(int i=0;i<N;i++)check(onBelt(i)==0 && dst[i].getStackInSlot(0).getCount()==12,"departure");
            source.save(null,true,false);
            stopAt("departed");
        }
        if(mode.equals("change") || mode.equals("pause")) {
            boolean change=mode.equals("change");
            if(stage==4) {
                check(change && pending()==1,"extra retry "+pending());
                var retry=dst[5].extractItem(0,64,false);
                check(retry.is(Items.DIRT) && retry.getCount()==12,"wrong retry "+retry);
                check(pending()==0,"stale change record");
                checkpoint();
                finished("retained=72 sent=12 retry=dirt12 duplicates=0");
                return;
            }
            int valid=change?1:0;
            check(flaps==valid && forced==valid && pending()==valid && withdrawals==valid,"unexpected release "+flaps);
            for(int i=0;i<N-valid;i++) {
                check(packages[i].stack.getCount()==12 && events[i]==0 && dst[i].getStackInSlot(0).isEmpty(),"lost source "+i);
            }
            if(change) {
                check(packages[5].stack.is(Items.DIRT),"replaced type");
                check(dst[6].extractItem(0,64,false).getCount()==12,"last transfer");
                stage=4;
                System.out.println("PROBE change valid=12 invalid=72 next=12_dirt");
                return;
            }
            for(int i=0;i<N;i++)check(new ItemHandlerBeltSegment(controllers[i].getInventory(),offset(i))
                    .extractItem(0,64,false).getCount()==12,"still own "+i);
            finished("retained="+((N-valid)*12)+" sent="+(valid*12));
            return;
        }
        if(mode.equals("race")) {
            if(stage==4) {
                for(int i=0;i<N;i++) {
                    int retry=i==1?9:i==2?12:0;
                    var second=dst[i].extractItem(0,64,false);
                    check(second.getCount()==retry,"unintended retry "+i+" got "+second);
                }
                check(pending()==0,"retry backlog");
                checkpoint();
                finished("external=15 retained=57 delivered=12 retry=9+12 removedForCleanup=36");
                return;
            }
            check(flaps==1 && forced==1 && finished==1,"successful subset "+flaps);
            check(packages[0].stack.isEmpty() && packages[1].stack.getCount()==9,"external extraction");
            for(int i=2;i<6;i++) check(packages[i].stack.getCount()==12,"invalid debit "+i);
            for(int i=0;i<6;i++) check(events[i]==0 && dst[i].getStackInSlot(0).isEmpty(),"invalid delivery "+i);
            check(dst[6].extractItem(0,64,false).getCount()==12 && pending()==0,"valid delivery");
            for(int i=3;i<=5;i++) {
                var take=new ItemHandlerBeltSegment(controllers[i].getInventory(),offset(i)).extractItem(0,64,false);
                check(take.getCount()==12,"blocked source still owned "+i);
            }
            stage=4;
            System.out.println("PROBE race first external=15 retained=57 delivered=12");
        } else if(Set.of("short","fail","dualfail").contains(mode)) {
            if(mode.equals("dualfail"))check(rollbacks==1,"missing injected repair failure");
            check((boolean)field(net,"failed") && pending()==0 && flaps==0 && finished==0,"failed batch published");
            for(int i=0;i<N;i++) {
                check(packages[i].stack.getCount()==12 && onBelt(i)==12,"failed debit "+i);
                check(dst[i].getStackInSlot(0).isEmpty(),"failed transfer");
            }
            finished("retained=84 published=0");
        } else if(Set.of("partial","export","receiver").contains(mode)) {
            for(int i=0;i<N;i++) {
                check(onBelt(i)==0 && dst[i].getStackInSlot(0).getCount()==12,"incomplete "+i);
                check(dst[i].extractItem(0,2,false).getCount()==2,"partial "+i);
            }
            if(mode.equals("partial")) {
                checkpoint();
                stopAt("partial");
            }
            if(mode.equals("receiver")) {
                server.overworld().save(null,true,false);
                stopAt("receiver");
            }
            finished("retained=70 extracted=14");
        } else throw new AssertionError("missing cut "+mode);
    }
}
