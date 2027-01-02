package probe;

import cn.disy920.dimparallel_factory.freight.FreightNetwork;
import java.io.IOException;
import java.util.Arrays;
import java.util.Objects;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import static probe.Probe.*;

/** Exercise the real seven Create lines while the journal is delayed, interrupted or unavailable. */
public final class BufferProbe {
    static final String action = System.getProperty("probe.bufferCase", "");
    static final boolean active = !action.isEmpty();
    static final boolean async = Boolean.getBoolean("probe.async");
    static final CompletableFuture<Void> resume = new CompletableFuture<>();
    private static final int[] SMALL = {1, 2, 1, 3, 1, 2, 4};
    static volatile int entered;
    static int opening, late;
    private static final boolean stream = action.equals("stream");
    private static final int[] delivered = new int[N];
    private static final AtomicInteger writes = new AtomicInteger(), background = new AtomicInteger();
    private static final AtomicInteger groups = new AtomicInteger(), syncs = new AtomicInteger();
    private static final Set<UUID> confirmed = ConcurrentHashMap.newKeySet();
    private static final ThreadLocal<Set<UUID>> committing = new ThreadLocal<>();
    private BufferProbe() {}

    static int units(int i, int wave) { return SMALL[Math.floorMod(i + wave, N)]; }

    public static void verifyWriter(java.util.List<?> rows) {
        if (!active) { return; }
        boolean writer = Thread.currentThread().getName().equals("factory-belt-save");
        boolean stamped = false;
        Set<UUID> ids = stream ? new java.util.HashSet<>() : null;
        try {
            for (Object row : rows) {
                var entry = field(row, "entry");
                var tag = (CompoundTag)field(entry, "tag");
                if (stream) { check(ids.add((UUID)field(entry, "id")), "duplicate row"); }
                stamped |= tag.contains("dimparallel_belt_debit");
            }
        } catch (Exception error) { throw new AssertionError(error); }
        if (stamped) {
            check(action.equals("bench") || stream, "interruption test requires fresh stock");
            if (!stream) { System.out.println("PROBE stamped " + wave); }
        }
        check(writer == (async && !stamped), "wrong disk thread " + Thread.currentThread() + " stamped=" + stamped);
        if (stream) {
            check(committing.get() == null, "nested batch");
            committing.set(ids);
            writes.incrementAndGet();
            if (writer) { background.incrementAndGet(); }
        }
    }

    static void withdraw(int n) {
        if (stream) { check(n > 0 && n <= N, "invalid batch size"); return; }
        check(n == N && Faults.pending() == 0 && flaps == 0, "published before journal");
        withdrawals++;
    }

    static void beforeWrite() {
        entered++;
        if (action.equals("wait") || action.equals("stop") || action.equals("cut") || action.equals("savecut")) {
            resume.orTimeout(40, TimeUnit.SECONDS).join();
        }
    }

    static void synced() throws IOException {
        if (stream) { syncs.incrementAndGet(); return; }
        check(flaps == 0 && Faults.pending() == 0, "visible during force");
        forced++;
        if (action.equals("fail")) { throw new IOException("Intentional buffered admission failure"); }
    }

    static void landed() {
        if (stream) {
            for (var id : committing.get()) { check(confirmed.add(id), "published twice"); }
            committing.remove();
            groups.incrementAndGet();
            return;
        }
        check(Faults.pending() == 0 && flaps == 0 && forced == 1 && withdrawals == 1, "published before force returned");
        finished++;
        if (action.equals("durable")) { halt(); }
    }

    private static void halt() {
        check("disposable".equals(System.getProperty("probe.local")) && active, "unsafe halt");
        System.out.println("PROBE halt " + action + " forced=" + forced + " pending=" + Faults.pending());
        System.out.flush();
        Runtime.getRuntime().halt(63);
    }

    private static void invisible() {
        check(Faults.pending() == 0 && flaps == 0, "early receipt");
        for (int i = 0; i < N; i++) {
            check(packages[i].stack.isEmpty() && dst[i].extractItem(0, 64, true).isEmpty()
                && dst[i].extractItem(0, 64, false).isEmpty(), "unconfirmed cargo visible or still on belt");
            check(!src[i].insertItem(0, new ItemStack(Items.STONE), true).isEmpty(), "route accepted a second order");
        }
    }

    /** Feed real belt entry handlers. Count cargo once, including a pending writer or a full receiver. */
    private static void stream(int t) throws Exception {
        check(t < 4 * WAVES + 500, "flow stalled");
        Map<?, ?> routes = (Map<?, ?>)field(net, "routes");
        for (int i = 0; i < N; i++) {
            Object route = routes.get(call(src[i], "end"));
            Object cargo = field(route, "cargo");
            int flying = cargo == null ? 0 : ((CompoundTag)field(cargo, "stack")).getInt("count");
            if (cargo != null && flying == 0) { flying = 1; }
            check(sent[i] == Faults.onBelt(i) + flying + received[i], "balance t=" + t + " lane=" + i
                + " sent=" + sent[i] + " belt=" + Faults.onBelt(i) + " cargo=" + flying + " got=" + received[i]);
            var seen = dst[i].extractItem(0, 64, true);
            if (!seen.isEmpty()) {
                check(cargo != null && confirmed.remove((UUID)field(cargo, "id")), "early or duplicate arrival");
                int n = units(i, delivered[i]++);
                var actual = dst[i].extractItem(0, 64, false);
                check(ItemStack.matches(seen, actual) && actual.is(Items.IRON_INGOT) && actual.getCount() == n
                    && flying == n && dst[i].extractItem(0, 64, false).isEmpty(), "stock or order " + i);
                received[i] += n;
                check(events[i] == received[i], "event count " + i);
            }
        }
        if (t == 24 || t >= 68 && t % 64 == 4) { checkpoint(); }
        if (t % 4 == 0 && t / 4 < WAVES) { Faults.feed(3, units(3, t / 4)); }
        if (t >= 27 && (t-27) % 4 == 0 && (t-27) / 4 < WAVES) {
            for (int i = 0; i < N; i++) { if (i != 3) { Faults.feed(i, units(i, (t-27) / 4)); } }
        }
        if (Arrays.stream(delivered).allMatch(n -> n == WAVES)) {
            tracking = false;
            check(Arrays.equals(sent, received) && Faults.pending() == 0 && confirmed.isEmpty(), "stream residue");
            check(flaps == N * WAVES && checkedCaller && writes.get() == groups.get() && writes.get() == syncs.get(),
                "events, groups or force counts");
            if (async) { check(background.get() > 0 && background.get() < writes.get(), "expected both paths"); }
            checkpoint();
            System.out.println("PROBE done stream waves=" + WAVES + " ticks=" + t + " sent=" + Arrays.stream(sent).sum()
                + " received=" + Arrays.stream(received).sum() + " forces=" + syncs + " background=" + background + " flaps=" + flaps);
            done = true;
        }
    }

    static void tick() throws Exception {
        boolean reopen = action.equals("reopen") || action.equals("empty");
        int tick = server.getTickCount();
        if (stage == 0) {
            net = Objects.requireNonNull(FreightNetwork.get(server));
            if (reopen) { Faults.linkExisting(); }
            else { setup(); }
            stage = 1;
            readyAt = tick + 45;
            return;
        }
        if (tick < readyAt) { return; }
        if (reopen) {
            int actual = 0;
            for (int i = 0; i < N; i++) {
                var stack = dst[i].extractItem(0, 64, false);
                check(stack.getCount() == (action.equals("empty") ? 0 : units(i, 0)), "recovery result " + i);
                check(Faults.onBelt(i) == 0 && dst[i].extractItem(0, 64, false).isEmpty(), "recovery replay");
                actual += stack.getCount();
            }
            checkpoint();
            System.out.println("PROBE done " + action + " received=" + actual);
            done = true;
            return;
        }
        if (stage == 1) {
            if (waitingForStartup()) { return; }
            inspect();
            checkpoint();
            stage = 2;
            if (stream) { tracking = true; opening = tick; stream(0); return; }
            wave = action.equals("bench") ? -WARM : 0;
        } else {
            if (stream) { stream(tick - opening); return; }
            check(tick - opening < 150, "disk confirmation timeout");
            if (action.equals("fail") && (boolean)field(net,"failed")) {
                invisible();
                System.out.println("PROBE done fail received=0");
                done = true;
                return;
            }
            if (flaps == 0) {
                invisible();
                late++;
                if (entered > 0 && tick - opening >= 20 && !resume.isDone()) {
                    if (action.equals("cut")) { halt(); }
                    if (action.equals("savecut")) {
                        CompletableFuture.delayedExecutor(300, TimeUnit.MILLISECONDS).execute(() -> resume.complete(null));
                        checkpoint();
                        check(finished == 1 && forced == 1 && resume.isDone(), "save crossed unfinished journal");
                        invisible();
                        halt();
                    }
                    if (action.equals("stop")) {
                        CompletableFuture.delayedExecutor(300,TimeUnit.MILLISECONDS).execute(() -> resume.complete(null));
                        System.out.println("PROBE done stop waiting=7");
                        done = true;
                        return;
                    }
                    resume.complete(null);
                }
                return;
            }
            check(forced == 1 && finished == 1 && withdrawals == 1 && flaps == N, "one durable group");
            collect(wave++);
        }
        if (wave < (action.equals("bench") ? WAVES : 1)) {
            if (wave == 0 && action.equals("bench")) { checkpoint(); }
            opening = tick;
            offer(wave);
            return;
        }
        check(Arrays.equals(sent,received), "quantity mismatch");
        checkpoint();
        check(Faults.pending() == 0, "stale pending");
        System.out.println("PROBE done " + action + " async=" + async + " waves=" + wave +
            " extraTicks=" + late + " received=" + Arrays.stream(received).sum());
        done = true;
    }
}
