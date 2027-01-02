package probe;

import cn.disy920.dimparallel_factory.DimParallelMod;
import cn.disy920.dimparallel_factory.freight.FreightNetwork;
import cn.disy920.dimparallel_factory.freight.TerminalEntity;
import com.simibubi.create.content.kinetics.belt.BeltBlock;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.content.kinetics.belt.item.BeltConnectorItem;
import com.simibubi.create.content.kinetics.belt.transport.BeltInventory;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.logistics.funnel.BeltFunnelBlock;
import com.simibubi.create.content.logistics.funnel.FunnelBlockEntity;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Disposable real tick harness. Never call a controller or network tick manually. */
@Mod("tick_probe")
@EventBusSubscriber(modid="tick_probe")
public class Probe {
    static final int N = 7;
    static final int WARM = Integer.getInteger("probe.warm", 24);
    static final int WAVES = Integer.getInteger("probe.waves", 160);
    static final String mode = System.getProperty("probe.mode", "measure");
    static final boolean batch = Boolean.getBoolean("probe.batch");
    static final TerminalEntity[] src = new TerminalEntity[N], dst = new TerminalEntity[N];
    static final BeltBlockEntity[] controllers = new BeltBlockEntity[N];
    static final FunnelBlockEntity[] funnels = new FunnelBlockEntity[N];
    static final int[] sent = new int[N], received = new int[N], expected = new int[N];
    static final int[] events = new int[N], invocations = new int[N], held = new int[N];
    static final TransportedItemStack[] packages = new TransportedItemStack[N];
    static volatile MinecraftServer server;
    static ServerLevel source;
    static FreightNetwork net;
    static Path storage;
    static boolean done;
    static int stage, readyAt, wave;
    static volatile boolean tracking;
    static volatile long beUs;
    static volatile long passUs;
    static volatile int flaps, withdrawals, forced, finished;
    static volatile boolean armed;
    static boolean checkedCaller;
    static int calls, withheld;
    static final Map<BeltInventory,Integer> lines = new IdentityHashMap<>();
    static final Map<FunnelBlockEntity,Integer> ends = new IdentityHashMap<>();

    static Object call(Object obj, String name, Object... args) throws Exception {
        var method = Arrays.stream(obj.getClass().getDeclaredMethods())
            .filter(m -> m.getName().equals(name) && m.getParameterCount() == args.length).findFirst().orElseThrow();
        method.setAccessible(true);
        return method.invoke(obj, args);
    }
    static Object field(Object obj,String name)throws Exception {
        var f=obj.getClass().getDeclaredField(name); f.setAccessible(true);return f.get(obj);
    }
    static void check(boolean ok, String why) {
        if(!ok) throw new AssertionError(why);
    }

    static int length(int i) { return i == 3 ? 16 : 2; }
    static Direction direction(int i) { return i < 4 ? Direction.NORTH : Direction.EAST; }
    static Direction facing(int i) { return i < 4 ? Direction.SOUTH : Direction.EAST; }
    static int offset(int i) { return i < 4 ? length(i)-1 : 0; }
    static BlockPos start(int i) {
        return i < 4 ? new BlockPos(3+i*4,100,i==3?20:8) : new BlockPos(21,100,3+(i-4)*4);
    }
    static BlockPos funnel(int i) { return start(i).relative(direction(i),offset(i)).above(); }
    static BlockPos terminal(int i) { return funnel(i).relative(facing(i).getOpposite()); }
    static int qty(int i, int wave) {
        if (BufferProbe.active) { return BufferProbe.units(i, wave); }
        return (i+wave)%7==6 ? 5+((3*i+17*wave)%60) : 1+(i+wave)%4;
    }

    static BlockState create(String id) {
        Block b=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:"+id));
        check(b!=Blocks.AIR,id);
        return b.defaultBlockState();
    }

    static void loadAreas() {
        source=Objects.requireNonNull(server.getLevel(Level.NETHER));
        for (var world : List.of(source,server.overworld())) {
            for(int x=0;x<=1;x++) for(int z=0;z<=1;z++) {
                if (mode.equals("dormant") && world==source) {
                    var pos=new net.minecraft.world.level.ChunkPos(x,z);
                    world.getChunkSource().addRegionTicket(TicketType.PORTAL,
                            pos,2,pos.getWorldPosition(),true);
                } else world.setChunkForced(x,z,true);
                world.getChunk(x,z);
            }
        }
    }
    static TerminalEntity place(ServerLevel level, int i, UUID owner, boolean sending) throws Exception {
        BlockPos at = terminal(i);
        var block = sending ? DimParallelMod.SENDING_TERMINAL.get() : DimParallelMod.RECEIVING_TERMINAL.get();
        level.setBlock(at, block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,facing(i)),3);
        var terminal = (TerminalEntity)level.getBlockEntity(at);
        call(terminal, "place", owner);
        return terminal;
    }

    static void setup() throws Exception {
        loadAreas();
        var actor=FakePlayerFactory.getMinecraft(server.overworld());
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
        for(int i=0;i<N;i++) {
            var start=start(i);
            var drive=i<4 ? Direction.EAST : Direction.SOUTH;
            var end=start.relative(direction(i),length(i)-1);
            for(int n=-1;n<=length(i);n++) {
                var pos=start.relative(direction(i),n);
                for(int y=0;y<=2;y++) source.setBlock(pos.above(y),Blocks.AIR.defaultBlockState(),flags);
            }
            var shaft=create("shaft").setValue(BlockStateProperties.AXIS,drive.getAxis());
            source.setBlock(start,shaft,flags);
            source.setBlock(end,shaft,flags);
            BeltConnectorItem.createBelts(source,start,end);
            var motor=start.relative(drive.getOpposite());
            source.setBlock(motor,create("creative_motor").setValue(BlockStateProperties.FACING,drive),flags);
            ((CreativeMotorBlockEntity)source.getBlockEntity(motor)).generatedSpeed.setValue(i<4?-256:256);
            for(int n=0;n<length(i);n++) {
                var segment=(BeltBlockEntity)source.getBlockEntity(start.relative(direction(i),n));
                segment.setCasingType(BeltBlockEntity.CasingType.ANDESITE);
            }
            src[i]=place(source,i,actor.getUUID(),true);
            dst[i]=place(server.overworld(),i,actor.getUUID(),false);
            source.setBlock(funnel(i),create("brass_belt_funnel")
                    .setValue(BlockStateProperties.HORIZONTAL_FACING,facing(i))
                    .setValue(BeltFunnelBlock.SHAPE,BeltFunnelBlock.Shape.RETRACTED),flags);
            if(!mode.equals("late"))link(i);
        }
        storage=(Path)field(field(net,"journal"),"directory");
        check(storage.toAbsolutePath().normalize().startsWith(server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize()),"storage");
    }
    static void link(int i) throws Exception {
        var actor=FakePlayerFactory.getMinecraft(server.overworld());
        var chain=new ItemStack(DimParallelMod.DIMENSIONAL_ENTANGLEMENT_CHAIN.get());
        check("selected".equals(call(net,"useChain",actor,chain,src[i])),"select");
        check("linked".equals(call(net,"useChain",actor,chain,dst[i])),"link");
    }

    static boolean waitingForStartup() {
        if(server.getTickCount()>=readyAt+240)return false;
        // Generating the forced neighbouring chunks can outlast the first 40 ticks.
        for(int i=0;i<N;i++) {
            if(!(source.getBlockEntity(start(i)) instanceof BeltBlockEntity c) || !c.isController()
                    || c.beltLength!=length(i) || c.getSpeed()!=(i<4?-256:256)
                    || !source.shouldTickBlocksAt(start(i)) || !source.shouldTickBlocksAt(funnel(i)))return true;
        }
        return false;
    }
    static void inspect() {
        for(int i=0;i<N;i++) {
            var c=(BeltBlockEntity)source.getBlockEntity(start(i));
            var f=(FunnelBlockEntity)source.getBlockEntity(funnel(i));
            System.out.println("PROBE line "+i+" speed="+c.getSpeed()+" length="+c.beltLength+" pos="+c.getBlockPos()+" inventory="+c.isController()+" offset="+offset(i)+" direction="+c.getMovementFacing()+" "+c.getBlockState()+" "+f.getBlockState()+" amount="+f.getAmountToExtract()+" mode="+f.getModeToExtract());
            check(c.isController() && c.beltLength==length(i) && c.getSpeed()==(i<4?-256:256),"controller "+i);
            check(c.getMovementFacing()==facing(i).getOpposite() && c.getBlockState().getValue(BeltBlock.CASING),"belt state");
            check(f.getBlockState().getValue(BeltFunnelBlock.SHAPE)==BeltFunnelBlock.Shape.RETRACTED
              && !f.getBlockState().getValue(BeltFunnelBlock.POWERED),"funnel state");
            controllers[i]=c;
            funnels[i]=f;
            lines.put(c.getInventory(),i);
            ends.put(f,i);
        }
    }
    static void join() throws Exception {
        for (String name:new String[]{"writer","cleaner"}) {
            ((ExecutorService)field(net,name)).submit(()->{}).get(20,TimeUnit.SECONDS);
        }
        check(!(boolean)field(net,"failed"),"journal failed");
    }
    static void describe(String stage) throws Exception {
        Map<String,Long> sizes=new TreeMap<>(),files=new TreeMap<>();
        try(var all=Files.list(storage)) {
            for(var file:all.toList()) {
                var key=file.getFileName().toString().split("\\.",2)[1];
                files.merge(key,1L,Long::sum);
                sizes.merge(key,Files.size(file),Long::sum);
            }
        }
        System.out.println("PROBE "+stage+" files="+files+" bytes="+sizes);
    }

    static void checkpoint() throws Exception {
        long t=System.nanoTime();
        check(server.saveEverything(false,true,true),"full save");
        long mid=System.nanoTime();join();
        System.out.println("PROBE save_us="+(mid-t)/1000+" cleanup_us="+(System.nanoTime()-mid)/1000);
    }

    public static void terminal(ItemStack input,ItemStack returned) {
        if(!tracking || (!mode.equals("measure") && !mode.equals("flow")))return;
        if(!checkedCaller) {
            var path=Arrays.stream(Thread.currentThread().getStackTrace())
                .filter(s->s.getClassName().endsWith("BeltFunnelInteractionHandler"))
                .map(StackTraceElement::getMethodName).toList();
            System.out.println("PROBE caller="+path+" thread="+Thread.currentThread().getName());
            boolean lazy=Boolean.parseBoolean(System.getProperty("probe.lazy","true"));
            check(!path.isEmpty() && path.stream().anyMatch(s->s.contains("createlazytick"))==lazy,"unexpected Create funnel");
            checkedCaller=true;
        }
        calls++;
        if(batch) {
            check(returned==input && !returned.isEmpty(),"early success");
            withheld++;
        } else check(returned.isEmpty(),"synchronous failure");
    }
    public static void belt(BeltInventory inventory, long micros) {
        if(!tracking) return;
        Integer i=lines.get(inventory);
        if(i==null)return;
        if(BufferProbe.active && invocations[i]>0)return;
        invocations[i]++;
        beUs+=micros;
        if(packages[i]!=null && !packages[i].stack.isEmpty()) held[i]++;
        if(armed) Faults.afterBelt(i,inventory);
    }
    public static void flap(FunnelBlockEntity funnel) {
        if(tracking && ends.containsKey(funnel)) flaps++;
    }
    public static void transfer(FunnelBlockEntity funnel, ItemStack what) {
        if(!tracking)return;
        Integer i=ends.get(funnel);
        if(i!=null) events[i]+=what.getCount();
    }
    public static void pass(Level level, long micros) {
        if(tracking && level==source && (!BufferProbe.active || passUs==0)) passUs=micros;
    }
    static void offer(int j) throws Exception {
        beUs=passUs=0;
        calls=0;
        flaps=withdrawals=forced=finished=0;
        Arrays.fill(events,0);
        Arrays.fill(invocations,0);
        Arrays.fill(held,0);
        for(int i=0;i<N;i++) {
            int n=mode.equals("measure") ? qty(i,j < 0 ? j + WARM : j) : 12;
            var stack=new ItemStack(Items.STONE,n);
            if(!mode.equals("late"))check(src[i].insertItem(0,stack,true).isEmpty(),"source blocked "+i);
            var packet = new TransportedItemStack(stack);
            packet.beltPosition=packet.prevBeltPosition=offset(i)+0.5f;
            packet.insertedAt=i<4?0:length(i)-1;
            packages[i]=packet;
            controllers[i].getInventory().addItem(packet);
            if (!mode.equals("measure")) controllers[i].setChanged();
            sent[i]+=n;
            expected[i]=n;
        }
        tracking=true;
        System.out.println("PROBE open "+j+" "+Instant.now());
    }
    static void collect(int j) throws Exception {
        tracking=false;
        if(mode.equals("measure"))check(checkedCaller && calls==N,"terminal calls "+calls);
        check(flaps==7,"flap count "+flaps);
        int items=0;
        for(int i=0;i<N;i++) {
            int n=expected[i];
            var stack=dst[i].extractItem(0,64,true);
            if(stack.getCount()!=n || !packages[i].stack.isEmpty() || events[i]!=n || invocations[i]!=1 || held[i]!=(batch?1:0)) {
                System.out.println("PROBE bad "+i+" expected="+n+" got="+stack+" source="+packages[i].stack+
                    " pos="+packages[i].beltPosition+" events="+events[i]+" invocations="+invocations[i]+
                    " held="+held[i]+" state="+call(net,"status",src[i]));
                throw new AssertionError("bad wave "+j);
            }
            check(stack.is(Items.STONE) && dst[i].extractItem(0,64,false).getCount()==n,"real extract "+i);
            check(dst[i].extractItem(0,64,false).isEmpty(),"duplicate "+i);
            received[i]+=n;
            items+=n;
        }
        System.out.println("PROBE close "+j+" items="+items+" belts_us="+beUs+" pass_us="+passUs+" held="+Arrays.stream(held).sum()+" at="+Instant.now());
    }

    @SubscribeEvent public static void run(ServerTickEvent.Pre ev) {
        if(done || ev.getServer().getTickCount()<8 || !"disposable".equals(System.getProperty("probe.local")))return;
        server=ev.getServer();
        try {
            check(Files.isRegularFile(Path.of(".tick-test-only")) && server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString().startsWith("test_"),"not a test");
            if (BufferProbe.active) {
                BufferProbe.tick();
                return;
            }
            if (!mode.equals("measure")) {
                Faults.run();
                return;
            }
            if(stage==0) {
                net=Objects.requireNonNull(FreightNetwork.get(server));
                setup();
                stage=1;
                readyAt=server.getTickCount()+40;
                return;
            }
            if(server.getTickCount()<readyAt) return;
            if(stage==1) {
                if(waitingForStartup())return;
                inspect();
                stage=2;
                wave=-WARM;
            } else {
                collect(wave++);
            }
            if(wave==0) checkpoint();
            if(wave<WAVES) {
                offer(wave);
                return;
            }
            check(Arrays.equals(sent,received),"mismatch");
            describe("before");
            checkpoint();
            describe("after");
            check(((Map<?,?>)field(net,"pending")).isEmpty(),"pending");
            System.out.println("PROBE done waves="+wave+" total="+Arrays.stream(received).sum());
            done=true;
        } catch(Throwable error) {
            done=true;
            error.printStackTrace();
        } finally { if(done)server.halt(false); }
    }
}
