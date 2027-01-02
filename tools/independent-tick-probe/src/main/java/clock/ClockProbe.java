package clock;

import cn.disy920.dimparallel_factory.DimParallelMod;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.freight.TerminalEntity;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.*;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.factory.FactoryChunkPins;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.portal.DimensionTransition;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.concurrent.locks.LockSupport;

@Mod("clock_probe")
@EventBusSubscriber(modid="clock_probe")
public class ClockProbe {
    static final UUID actor = new UUID(0x1234567L, 0xabc123L);
    static final BlockPos pos = new BlockPos(4, 85, 4);
    static final BlockPos chest = new BlockPos(8, 87, 8);
    static final boolean reload = false;
    static TerminalEntity terminal(ServerLevel level, boolean sender, BlockPos at) {
        var block = sender ? DimParallelMod.SENDING_TERMINAL.get() : DimParallelMod.RECEIVING_TERMINAL.get();
        level.setChunkForced(0, 0, true);
        level.getChunkAt(at);
        if (!reload) {
            level.setBlockAndUpdate(at, block.defaultBlockState());
            block.setPlacedBy(level, at, block.defaultBlockState(), player(level), new ItemStack(block));
        }
        return (TerminalEntity) level.getBlockEntity(at);
    }

    static FakePlayer player(ServerLevel level) {
        return new FakePlayer(level, new GameProfile(actor, "RouteTester"));
    }

    static void click(TerminalEntity terminal, ItemStack chain) {
        var player = player((ServerLevel)terminal.getLevel());
        player.setItemInHand(InteractionHand.MAIN_HAND, chain);
        var p = terminal.getBlockPos();
        chain.getItem().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND,
            new BlockHitResult(Vec3.atCenterOf(p), Direction.UP, p, false)));
    }


    static final long MS = 1_000_000L;
    static final String mode=System.getProperty("clock.mode","both");
    static final boolean managed=mode.startsWith("managed");
    static final boolean pulse = mode.startsWith("managed-pulse");
    static final boolean handoff = mode.equals("managed-player") || mode.equals("managed-players");
    static final boolean residents = mode.startsWith("managed-residents");
    static final boolean login = mode.startsWith("managed-login") || mode.startsWith("managed-respawn");
    static final boolean controls = mode.endsWith("-controls");
    static final boolean mixed = mode.equals("managed-mixed");
    static final boolean physics = mode.equals("managed-physics") || mode.equals("managed-physics-soak")
        || mode.equals("managed-physics-recover");
    static final boolean access = mode.equals("managed-access");
    static final AtomicReference<Throwable> error=new AtomicReference<>();
    static final AtomicBoolean busy=new AtomicBoolean();
    static final AtomicInteger mainCount=new AtomicInteger(), fastCount=new AtomicInteger(), slowCount=new AtomicInteger();
    static final AtomicInteger skipped=new AtomicInteger(), early=new AtomicInteger(), replay=new AtomicInteger();
    static volatile ServerLevel slow, fast;
    static volatile boolean independent, load;
    static volatile int phase;
    static volatile int saveBusy;
    static final List<Thread> clocks=new ArrayList<>();
    static volatile int ticks;
    static int submitted, overlap, samples, pending;
    static int idleReads, idleDuring;
    static long began, last;
    static ArmorStand simulatedMachine;
    static final BlockPos button = chest.east(3);
    static volatile int buttonTicks;
    static final AtomicInteger simulatedCalls = new AtomicInteger();
    static final List<Long> intervals=new ArrayList<>();
    static volatile long overworldEnd;
    static final List<Long> netherGaps=new ArrayList<>();
    static final List<Long> slowGaps=new ArrayList<>();
    static volatile long lastSlowEnd;
    static final AtomicInteger rawEarly = new AtomicInteger(), rawDone = new AtomicInteger();
    static final AtomicInteger calls = new AtomicInteger();
    static final AtomicInteger secondCalls=new AtomicInteger();
    static TerminalEntity input, output;
    static UUID passenger;

    public ClockProbe() {
        if (!"disposable".equals(System.getProperty("clock.probe"))) {
            throw new IllegalStateException("Disposable test only");
        }
    }

    public static List<ServerLevel> split(List<ServerLevel> levels) {
        if (!independent) {
            return levels;
        }
        return levels.stream().filter(l -> l != slow && l != fast).toList();
    }

    public static void saving(ServerLevel level) {
        WorldHandoffProbe.saving(level);
        if (level == slow && (independent || managed)) {
            if (busy.get()) {
                saveBusy++;
            }
            log("SAVE_ENTER busy=" + busy.get());
        }
    }

    static void log(String msg) {
        System.out.println("CLOCK_PROBE " + msg);
    }

    public static void polling(Level level) {
        if (managed && level == slow && busy.get() && Thread.currentThread() == slow.getServer().getRunningThread()) {
            ManagedProbe.pollsDuring++;
        }
    }

    @SubscribeEvent
    public static void sent(net.neoforged.neoforge.event.level.ChunkWatchEvent.Sent event) {
        if (residents) {
            OccupiedProbe.sent(event);
        }
        if (handoff) {
            PlayerHandoff.onChunk(event);
        }
    }

    @SubscribeEvent
    public static void joined(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (managed && event.getLevel() == slow && event.getEntity().getUUID().equals(passenger) && busy.get()) {
            ManagedProbe.joinedDuring++;
        }
    }

    static ServerLevel load(MinecraftServer server,String id) {
        var level=FactoryRuntime.loader(server).load(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(id))).orElseThrow();
        level.setChunkForced(0,0,true);
        FactoryChunkPins.TICKETS.forceChunk(level,BlockPos.ZERO,0,0,true,true);
        level.getChunkAt(chest);
        level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(chest.above(), Blocks.HOPPER.defaultBlockState());
        return level;
    }

    static void startClocks() {
        independent=true;
        for (var level : List.of(fast,slow)) {
            var thread = new Thread(() -> {
                try {
                    while (independent) {
                        long start=System.nanoTime();
                        // One outstanding tick at most. The usual pool, thread locals, handlers and cleanup stay intact.
                        DimensionTickCoordinator.tickLevelsTimed(List.of(level), () -> System.nanoTime()-start<50*MS);
                        long left;
                        while (independent && (left=50*MS-(System.nanoTime()-start))>0) {
                            LockSupport.parkNanos(left);
                        }
                    }
                } catch (Throwable t) {
                    error.compareAndSet(null,t);
                    log("CLOCK_ERROR "+t);
                    t.printStackTrace();
                }
            }, level==slow ? "probe-slow-clock" : "probe-fast-clock");
            thread.setDaemon(true);
            clocks.add(thread);
            thread.start();
        }
    }

    static void stopClocks() {
        independent=false;
        for (var thread : clocks) {
            LockSupport.unpark(thread);
            try {
                thread.join(5000);
            } catch (InterruptedException ex) {
                throw new RuntimeException(ex);
            }
            if (thread.isAlive()) {
                throw new AssertionError("clock did not stop: "+thread.getName());
            }
        }
        clocks.clear();
    }

    static int items(ServerLevel level,BlockPos at) {
        var c=(Container)level.getBlockEntity(at);
        int count=0;
        for(int i=0;i<c.getContainerSize();i++) {
            count+=c.getItem(i).getCount();
        }
        return count;
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent e) {
        stopClocks();
        if (controls) {
            ClockControls.stop();
        }
    }

    @SubscribeEvent
    public static void preLevel(LevelTickEvent.Pre e) {
        if (mode.endsWith("-ownership")) OwnershipProbe.observe(e.getLevel());
        if (mode.equals("managed-physics-resume")) {
            PhysicsResumeProbe.before(e.getLevel());
            return;
        }
        if (residents) {
            OccupiedProbe.before(e.getLevel());
            return;
        }
        if (login) {
            LoginProbe.before(e.getLevel());
            return;
        }
        if (access) {
            WorldAccess.before(e.getLevel());
            return;
        }
        if (physics) {
            FactoryPhysics.before(e.getLevel());
            return;
        }
        if (mixed) {
            MixedLoad.before(e.getLevel());
            return;
        }
        if (controls) {
            ClockControls.before(e.getLevel());
        }
        if (handoff) {
            PlayerHandoff.before(e.getLevel());
        }
        if (pulse) {
            CreatePulse.before(e.getLevel());
        }
        if (load && e.getLevel().dimension()==Level.NETHER && overworldEnd!=0) {
            netherGaps.add(System.nanoTime()-overworldEnd);
        }
        if (load && e.getLevel()==fast && (mode.equals("saturated") || mode.equals("managed-saturated"))) {
            secondCalls.incrementAndGet();
            waitForWork();
        }
        if (!load || e.getLevel()!=slow) {
            return;
        }
        if (!busy.compareAndSet(false,true)) {
            throw new AssertionError("overlapping slow ticks");
        }
        if (lastSlowEnd != 0) {
            slowGaps.add(System.nanoTime() - lastSlowEnd);
        }
        var completed=new AtomicBoolean();
        marker.set(completed);
        if (managed) {
            var server = slow.getServer();
            server.execute(() -> {
                if (!completed.get()) {
                    rawEarly.incrementAndGet();
                }
                rawDone.incrementAndGet();
            });
            if (phase == 3 && slowCount.get() % 5 == 0) {
                server.executeBlocking(() -> {
                    if (!server.isSameThread() || !slow.getBlockState(chest).is(Blocks.CHEST)) {
                        throw new AssertionError("executeBlocking");
                    }
                    calls.incrementAndGet();
                });
                if (!server.submit(() -> server.isSameThread()).join()) {
                    throw new AssertionError("server future");
                }
            }
        }
        DimensionTickCoordinator.deferToServerThread(()->{
            if (!completed.get()) {
                early.incrementAndGet();
            }
            replay.incrementAndGet();
        });
        if (!mode.equals("entity") && !mode.equals("cpu") && !mode.equals("managed-cpu")) {
            delay();
        }
    }

    @SubscribeEvent
    public static void slowEntity(net.neoforged.neoforge.event.tick.EntityTickEvent.Pre e) {
        if (load && e.getEntity()==simulatedMachine && (mode.equals("entity") || mode.equals("cpu") || mode.equals("managed-cpu"))) {
            delay();
        }
    }

    private static void delay() {
        simulatedCalls.incrementAndGet();
        waitForWork();
    }

    private static void waitForWork() {
        long end=System.nanoTime()+100*MS;
        if (mode.equals("cpu") || mode.equals("managed-cpu")) {
            while (System.nanoTime()<end) {
                Thread.onSpinWait();
            }
            return;
        }
        long left;
        while ((left=end-System.nanoTime())>0) {
            LockSupport.parkNanos(left);
        }
    }

    private static final ThreadLocal<AtomicBoolean> marker=new ThreadLocal<>();
    static final AtomicLong lastGame=new AtomicLong(-1);
    static final AtomicInteger pulled=new AtomicInteger();

    @SubscribeEvent
    public static void postLevel(LevelTickEvent.Post e) {
        if (residents) {
            OccupiedProbe.after(e.getLevel());
            return;
        }
        if (access) {
            WorldAccess.after(e.getLevel());
            return;
        }
        if (login) {
            LoginProbe.after(e.getLevel());
            return;
        }
        if (mixed) {
            MixedLoad.after(e.getLevel());
            return;
        }
        if (controls) {
            ClockControls.after(e.getLevel());
        }
        if (handoff) {
            PlayerHandoff.after(e.getLevel());
        }
        if (pulse) {
            CreatePulse.after(e.getLevel());
        }
        if (!load) {
            return;
        }
        if (e.getLevel()==slow) {
            long now=slow.getGameTime();
            long before=lastGame.getAndSet(now);
            if (before>=0 && now-before>1) {
                skipped.incrementAndGet();
            }
            if (phase==3) {
                var result=output.extractItem(0,64,false);
                if (!result.isEmpty() && !result.is(Items.DIAMOND)) {
                    throw new AssertionError("wrong item");
                }
                pulled.addAndGet(result.getCount());
            }
            slowCount.incrementAndGet();
            var state=slow.getBlockState(button);
            if (buttonTicks==0 && state.is(Blocks.STONE_BUTTON)
                    && !state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED)) {
                buttonTicks=slowCount.get();
            }
            marker.get().set(true);
            marker.remove();
            lastSlowEnd = System.nanoTime();
            busy.set(false);
        } else if (e.getLevel()==fast) {
            fastCount.incrementAndGet();
        } else if (e.getLevel().dimension()==Level.OVERWORLD) {
            overworldEnd=System.nanoTime();
            mainCount.incrementAndGet();
        }
    }

    static void begin(int p) {
        phase=p;
        mainCount.set(0);
        fastCount.set(0);
        slowCount.set(0);
        early.set(0);
        replay.set(0);
        skipped.set(0);
        lastGame.set(-1);
        overlap=0;
        samples=0;
        intervals.clear();
        simulatedCalls.set(0);
        secondCalls.set(0);
        overworldEnd=0;
        netherGaps.clear();
        slowGaps.clear();
        lastSlowEnd = 0;
        rawEarly.set(0);
        rawDone.set(0);
        calls.set(0);
        buttonTicks=0;
        armButton();
        for (var level:List.of(slow,fast)) {
            ((Container)level.getBlockEntity(chest)).clearContent();
            var hopper=(Container)level.getBlockEntity(chest.above());
            hopper.clearContent();
            hopper.setItem(0,new ItemStack(Items.COBBLESTONE,64));
        }
        began=last=System.nanoTime();
        load=true;
        if(p>=2 && !managed) {
            startClocks();
        }
        log("BEGIN phase="+p);
    }

    static void armButton() {
        slow.setBlockAndUpdate(button.below(),Blocks.STONE.defaultBlockState());
        slow.setBlockAndUpdate(button,Blocks.STONE_BUTTON.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.ATTACH_FACE,
                        net.minecraft.world.level.block.state.properties.AttachFace.FLOOR)
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED,true));
        slow.scheduleTick(button,Blocks.STONE_BUTTON,20);
    }

    static void finish() {
        stopClocks();
        load=false;
        DimensionTickCoordinator.drainPortals();
        double seconds=(System.nanoTime()-began)/1e9;
        Collections.sort(intervals);
        Collections.sort(netherGaps);
        if (!slowGaps.isEmpty()) {
            var waits = slowGaps.stream().map(n -> Long.toString(n / MS)).toList();
            Collections.sort(slowGaps);
            log("WAIT phase=" + phase + " medianMS=" + slowGaps.get(slowGaps.size()/2)/1e6
                + " p95MS=" + slowGaps.get(slowGaps.size()*95/100)/1e6
                + " serverExecuteEarly=" + rawEarly + "/" + rawDone + " blockingCalls=" + calls + " gapsMS=" + waits);
        }
        if (!netherGaps.isEmpty()) {
            log("GAP phase="+phase+" samples="+netherGaps.size()+" netherMedianMS="+netherGaps.get(netherGaps.size()/2)/1e6
                    +" netherP95MS="+netherGaps.get(netherGaps.size()*95/100)/1e6+" secondDelays="+secondCalls);
        }
        log("REDSTONE phase="+phase+" buttonTicks="+buttonTicks+" artificialDelays="+simulatedCalls);
        log(String.format(Locale.ROOT,
            "RESULT phase=%d seconds=%.3f main=%d fast=%d slow=%d mainTPS=%.2f fastTPS=%.2f slowTPS=%.2f medianMS=%.2f p95MS=%.2f mainBusy=%d/%d early=%d/%d clockJumps=%d slowChest=%d fastChest=%d slowTotal=%d fastTotal=%d",
            phase,seconds,mainCount.get(),fastCount.get(),slowCount.get(),mainCount.get()/seconds,fastCount.get()/seconds,slowCount.get()/seconds,
            intervals.get(intervals.size()/2)/1e6,intervals.get(intervals.size()*95/100)/1e6,
            overlap,samples,early.get(),replay.get(),skipped.get(),items(slow,chest),items(fast,chest),
            items(slow,chest)+items(slow,chest.above()),items(fast,chest)+items(fast,chest.above())));
        phase=0;
    }

    static int step;
    static boolean saved;
    static void cross(MinecraftServer server) {
        step++;
        if(step<=50 && step%4==1) {
            int left=input.insertItem(0,new ItemStack(Items.DIAMOND,1),false).getCount();
            submitted+=1-left;
        }
        if(step%10==1) {
            boolean during=DimensionTickCoordinator.submitIdleLevel(slow,()->{
                slow.getBlockState(chest);
                return busy.get();
            }).join();
            idleReads++;
            if(during) {
                idleDuring++;
            }
        }
        if(step>=10 && passenger==null && busy.get()) {
            var stand=new ArmorStand(server.overworld(),4.5,88,4.5);
            stand.setNoGravity(true);
            if(!server.overworld().addFreshEntity(stand)) {
                throw new AssertionError("cannot spawn");
            }
            passenger=stand.getUUID();
            boolean during=busy.get();
            var moved=stand.changeDimension(new DimensionTransition(slow,new Vec3(4.5,88,4.5),Vec3.ZERO,0,0,DimensionTransition.DO_NOTHING));
            log("TRANSFER result="+(moved!=null)+" during="+during);
        }
        if(step>=35 && !saved && busy.get()) {
            saved=true;
            long start=System.nanoTime();
            boolean ok=server.saveEverything(false,true,true);
            log("FLUSH ok="+ok+" ms="+(System.nanoTime()-start)/1e6+" saveBusy="+saveBusy);
        }
        if(step>=100) {
            finish();
            boolean located=passenger!=null && slow.getEntity(passenger)!=null && server.overworld().getEntity(passenger)==null;
            log("INTEROP submitted="+submitted+" extracted="+pulled+" idleWhileBusy="+idleDuring+"/"+idleReads+" transferLocated="+located+" saveBusy="+saveBusy);
            log("DONE");
            server.halt(false);
        }
    }

    @SubscribeEvent
    public static void pre(ServerTickEvent.Pre e) {
        var server=e.getServer();
        try {
            if (error.get()!=null) {
                throw new RuntimeException(error.get());
            }
            ticks++;
            if (mode.endsWith("-ownership")) {
                OwnershipProbe.tick(server);
                return;
            }
            if (mode.endsWith("-physics-switch") || mode.endsWith("-physics-restore")) {
                PhysicsSwitchProbe.tick(server);
                return;
            }
            if (mode.equals("managed-physics-journal")) {
                if (ticks == 10) {
                    JournalProbe.verify();
                    log("DONE");
                    server.halt(false);
                }
                return;
            }
            if (mode.equals("managed-physics-handoff") || mode.equals("joined-physics-handoff")) {
                WorldHandoffProbe.tick(server);
                return;
            }
            if (mode.equals("managed-physics-reload") || mode.equals("managed-physics-reload-async")) {
                PhysicsReloadProbe.tick(server);
                return;
            }
            if (mode.equals("managed-physics-access")) {
                PhysicsAccessProbe.tick(server);
                return;
            }
            if (mode.equals("managed-physics-lock")) {
                PhysicsLockProbe.tick(server);
                return;
            }
            if (mode.equals("managed-physics-resume")) {
                PhysicsResumeProbe.tick(server);
                return;
            }
            if (residents) {
                OccupiedProbe.tick(server);
                return;
            }
            if (login) {
                LoginProbe.tick(server);
                return;
            }
            if (mode.startsWith("managed-restart-")) {
                RestartProbe.tick(server);
                return;
            }
            if (access) {
                WorldAccess.tick(server);
                return;
            }
            if (physics) {
                FactoryPhysics.tick(server);
                return;
            }
            if (mixed) {
                MixedLoad.tick(server);
                return;
            }
            if (controls) {
                ClockControls.tick(server);
                return;
            }
            if (handoff) {
                PlayerHandoff.tick(server);
                return;
            }
            if (pulse) {
                CreatePulse.tick(server);
                return;
            }
            if (mode.equals("lifecycle") || mode.equals("managed-lifecycle")) {
                ClockLifecycle.tick(server);
                return;
            }
            if (ticks==8) {
                var service=FactoryRuntime.require(server);
                slow=load(server,service.ensureOwned(actor));
                fast=load(server,service.addForPlayer(actor,1,id->false));
                simulatedMachine=new ArmorStand(slow,6.5,76,6.5);
                simulatedMachine.setNoGravity(true);
                if (!slow.addFreshEntity(simulatedMachine)) {
                    throw new AssertionError("Failed to spawn probe");
                }
                input=terminal(server.overworld(),true,pos);
                output=terminal(slow,false,pos);
                log("LOADED "+slow.dimension().location()+" "+fast.dimension().location());
            }
            if(ticks==38) {
                var chain=DimParallelMod.DIMENSIONAL_ENTANGLEMENT_CHAIN.toStack();
                click(input,chain);
                click(output,chain);
            }
            if (ticks==60) {
                if (managed) {
                    ManagedProbe.start(server);
                    return;
                }
                begin(mode.equals("free")?2:1);
                return;
            }
            if(ticks<60) {
                return;
            }
            if(phase==0) {
                if(++pending>=60) {
                    begin(2);
                }
                return;
            }
            long now=System.nanoTime();
            intervals.add(now-last);
            last=now;
            samples++;
            if(busy.get()) {
                overlap++;
            }
            if (managed) {
                ManagedProbe.next(server);
                return;
            }
            if(phase==3) {
                cross(server);
            } else if(now-began>=5_000*MS) {
                int p=phase;
                finish();
                if(p==2) {
                    if (mode.equals("saturated")) {
                        log("DONE");
                        server.halt(false);
                    } else {
                        begin(3);
                    }
                }
            }
        } catch(Throwable t) {
            log("FAIL "+t);
            t.printStackTrace();
            stopClocks();
            server.halt(false);
        }
    }
}
