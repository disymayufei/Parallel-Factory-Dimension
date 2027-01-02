package probe;

import com.hlysine.create_connected.content.inventorybridge.InventoryBridgeBlockEntity;
import com.sun.jna.ptr.LongByReference;
import dev.rew1nd.sableschematicapi.api.blueprint.survival.CostLine;
import dev.rew1nd.sableschematicapi.survival.filmprinter.BlueprintMaterialQuote;
import dev.rew1nd.sableschematicapi.survival.filmprinter.FilmPrinterBlockEntity;
import dev.rew1nd.sableschematicapi.survival.filmprinter.FilmPrinterPayment;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

import static probe.TickBench.check;

/** Actual Photomancy and Create Connected instances. Use only in the marked disposable world. */
final class FilmPrinterCheck {
    private static final BlockPos POS = new BlockPos(1605, 66, 1605);
    private static final int LINES = 24, SLOTS = 1152;
    private static final int WARM = Integer.getInteger("probe.filmWarm", 100);
    private static final int SAMPLES = Integer.getInteger("probe.filmSamples", 320);

    private static class Counts extends ItemStackHandler {
        long reads;
        long sizes;
        boolean fail;

        Counts(int slots) {
            super(slots);
        }

        @Override
        public int getSlots() {
            sizes++;
            return super.getSlots();
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            if (fail && slot == 5) {
                throw new IllegalStateException("probe failed slot");
            }
            reads++;
            return super.getStackInSlot(slot);
        }
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Object place(ServerLevel level, BlockPos pos, String id) {
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
        check(!block.defaultBlockState().isAir(), "unknown block " + id);
        level.getChunkAt(pos);
        check(level.setBlock(pos, block.defaultBlockState(), 3), "cannot place " + id);
        return level.getBlockEntity(pos);
    }

    private static IItemHandler bridge(ServerLevel level, BlockPos pos, Counts contents) throws Exception {
        var bridge = (InventoryBridgeBlockEntity) place(level, pos, "create_connected:inventory_bridge");
        var type = InventoryBridgeBlockEntity.class;
        var handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, Direction.WEST);
        check(handler != null && handler.getClass().getName().endsWith("$InventoryBridgeHandler"), "missing bridge");
        field(type, "cachedNegativeHandler").set(bridge, contents);
        field(type, "cachedPositiveHandler").set(bridge, null);
        field(type, "negativeHandlerDirty").set(bridge, false);
        field(type, "positiveHandlerDirty").set(bridge, false);
        check(handler.getSlots() == contents.getSlots(), "bridge not active");
        return handler;
    }

    private static void recursion(IItemHandler first, IItemHandler second, boolean baseline) throws Exception {
        var guard = first.getClass().getDeclaredMethod("preventRecursion", Supplier.class, Object.class);
        guard.setAccessible(true);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var pool = Executors.newSingleThreadExecutor()) {
            // The worker invokes only the actual recursion guard. It never reads any live world.
            var done = pool.submit(() -> guard.invoke(first, (Supplier<Integer>) () -> {
                entered.countDown();
                try {
                    check(release.await(10, TimeUnit.SECONDS), "guard wait");
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
                return 1;
            }, 0));
            int slots;
            try {
                check(entered.await(10, TimeUnit.SECONDS), "worker did not enter guard");
                slots = second.getSlots();
            } finally {
                release.countDown();
            }
            check(done.get(10, TimeUnit.SECONDS).equals(1), "worker result");
            check(slots == (baseline ? 0 : SLOTS), "cross-thread false recursion " + slots);
            check(second.getSlots() == SLOTS, "leaked guard");
            check(guard.invoke(first, (Supplier<Integer>) second::getSlots, -1).equals(0), "recursive bridge");
            System.out.println("PROBE_BRIDGE baseline=" + baseline + " simultaneous=" + slots + " nested=0");
        }
    }

    private static ItemStack stack(int type, int count) {
        ItemStack stack = new ItemStack(type % 2 == 0 ? Items.IRON_INGOT : Items.GOLD_INGOT, count);
        if (type > 1) {
            stack.set(DataComponents.CUSTOM_NAME, Component.literal("line " + type));
        }
        return stack;
    }

    private static BlueprintMaterialQuote quote(int lines, int required) {
        List<CostLine> costs = new ArrayList<>();
        for (int i = 0; i < lines; i++) {
            costs.add(new CostLine(ResourceLocation.parse("tick_probe:line_" + i), stack(i, required),
                Component.literal("cost " + i)));
        }
        return BlueprintMaterialQuote.admitted(costs, 1);
    }

    private static void verify(FilmPrinterBlockEntity film) {
        var budget = film.nextBudget();
        check(budget.size() == LINES, "quote line count " + budget.size());
        for (int i = 0; i < LINES; i++) {
            var entry = budget.get(i);
            check(entry.available() == 3 * SLOTS / LINES && entry.required() == 4 && !entry.unlimited()
                && ItemStack.isSameItemSameComponents(stack(i, 1), entry.item()),
                "wrong line " + i + ": " + entry);
        }
    }

    private static void encoding(ServerLevel level, FilmPrinterBlockEntity film, Counts contents, String initial)
            throws Exception {
        var expected = film.materialSnapshot();
        var copy = film.materialSnapshot();
        copy.remove("next_budget");
        film.forceMaterialSnapshotRefresh(level);
        check(film.materialSnapshot().equals(expected), "snapshot escaped");
        Field cache = Boolean.getBoolean("probe.verifyEncoding")
            ? field(FilmPrinterBlockEntity.class, "dimparallel_factory$lastEncoding") : null;
        if (cache != null) {
            var hit = cache.get(film);
            check(hit != null, "no display encoding");
            film.forceMaterialSnapshotRefresh(level);
            check(hit == cache.get(film), "unchanged budget was not reused");
        }
        var item = film.nextBudget().getFirst().item();
        item.setCount(2); // upstream compares item/components, not the display count
        film.forceMaterialSnapshotRefresh(level);
        check(!film.materialSnapshotHash().equals(initial), "changed display count not encoded");
        item.setCount(1);
        film.forceMaterialSnapshotRefresh(level);
        check(film.materialSnapshotHash().equals(initial), "display count not restored");
        var subject = field(FilmPrinterBlockEntity.class, "quoteSubject");
        var before = subject.get(film);
        subject.set(film, "probe-subject");
        film.forceMaterialSnapshotRefresh(level);
        check(!film.materialSnapshotHash().equals(initial)
            && film.materialSnapshot().getString("subject").equals("probe-subject"), "stale subject");
        subject.set(film, before);
        contents.setStackInSlot(2, stack(0, 3));
        film.forceMaterialSnapshotRefresh(level);
        check(film.nextBudget().get(2).available() == 3 * SLOTS / LINES - 3
            && film.nextBudget().get(0).available() == 3 * SLOTS / LINES + 3
            && !film.materialSnapshotHash().equals(initial), "components not refreshed");
        contents.setStackInSlot(2, stack(2, 3));
        film.forceMaterialSnapshotRefresh(level);
        check(film.materialSnapshotHash().equals(initial) && expected.equals(film.materialSnapshot()),
            "restored components did not restore hash");
        var invalidate = FilmPrinterBlockEntity.class.getDeclaredMethod("invalidateQuote");
        invalidate.setAccessible(true);
        invalidate.invoke(film);
        if (cache != null) {
            check(cache.get(film) == null, "obsolete display retained");
        }
        System.out.println("PROBE_FILM_ENCODING checked=" + (cache != null)
            + " copy=true count=true subject=true component=true invalidate=true");
    }

    private static void edgeCases(ServerLevel level, FilmPrinterBlockEntity film, Counts contents, Field next)
            throws Exception {
        // More variants of one item than the bounded merge search. Each line sums
        // contributions from two different slots, including non-adjacent repeats.
        final int kinds = 68;
        for (int i = 0; i < SLOTS; i++) {
            contents.setStackInSlot(i, i < kinds * 2 ? stack(i % kinds, i < kinds ? 5 : 9) : ItemStack.EMPTY);
        }
        next.set(film, quote(kinds, 1));
        film.forceMaterialSnapshotRefresh(level);
        check(film.nextBudget().size() == kinds, "variant count");
        for (var line : film.nextBudget()) {
            check(line.available() == 14 && !line.unlimited(), "lost component variant");
        }
        contents.setStackInSlot(0, stack(0, Integer.MAX_VALUE));
        film.forceMaterialSnapshotRefresh(level);
        check(film.nextBudget().getFirst().available() == Integer.MAX_VALUE, "availability overflow");
        contents.setStackInSlot(0, stack(0, 5));
        next.set(film, quote(2, 1));
        contents.reads = 0;
        film.forceMaterialSnapshotRefresh(level);
        check(contents.reads == 2L * SLOTS, "two-line preview not on original path");
        next.set(film, quote(3, 1));
        contents.setSize(8193);
        contents.setStackInSlot(8192, stack(0, 2));
        contents.reads = 0;
        film.forceMaterialSnapshotRefresh(level);
        check(contents.reads == 3L * 8193 && film.nextBudget().getFirst().available() == 2,
            "large inventory fallback");
        contents.setSize(SLOTS);
        System.out.println("PROBE_FILM_EDGES variants=68 saturated=true short=true oversized=8193");
    }

    static void run(ServerLevel level, boolean baseline) throws Exception {
        var contents = new Counts(SLOTS);
        for (int i = 0; i < SLOTS; i++) {
            contents.setStackInSlot(i, stack(i % LINES, 3));
        }
        var film = (FilmPrinterBlockEntity) place(level, POS, "sable_schematic_api:film_printer");
        var other = bridge(level, POS.east(5), new Counts(11));
        var source = bridge(level, POS.east(), contents);
        recursion(other, source, baseline);
        var next = field(FilmPrinterBlockEntity.class, "nextQuote");
        next.set(film, quote(LINES, 4));
        film.forceMaterialSnapshotRefresh(level);
        verify(film);
        String hash = film.materialSnapshotHash();
        check(hash != null && !hash.isBlank(), "no snapshot");
        contents.fail = true;
        try {
            film.forceMaterialSnapshotRefresh(level);
            throw new AssertionError("expected failed inventory");
        } catch (IllegalStateException expected) {
            check("probe failed slot".equals(expected.getMessage()), "wrong exception");
        } finally {
            contents.fail = false;
        }
        check(source.getSlots() == SLOTS, "leaked recursion after throw");
        film.forceMaterialSnapshotRefresh(level);
        verify(film);
        check(hash.equals(film.materialSnapshotHash()), "unstable preview");
        long[] times = new long[SAMPLES];
        long[] cycles = new long[SAMPLES];
        long bytes = 0;
        check(WARM >= 0 && SAMPLES > 0, "invalid sample size");
        long[] costs = new long[SAMPLES];
        var ref = new LongByReference();
        for (int i = -WARM; i < SAMPLES; i++) {
            if (i == 0) {
                contents.reads = 0;
                contents.sizes = 0;
            }
            long before = TickBench.allocated();
            long start = TickBench.cycles(ref);
            long wall = System.nanoTime();
            film.forceMaterialSnapshotRefresh(level);
            long elapsed = System.nanoTime() - wall;
            long used = TickBench.cycles(ref) - start;
            long allocated = TickBench.allocated() - before;
            verify(film);
            if (i >= 0) {
                times[i] = elapsed;
                cycles[i] = used;
                bytes += allocated;
                costs[i] = allocated;
            }
        }
        check(contents.reads == (long) SAMPLES * SLOTS * (baseline ? LINES : 1), "slot reads " + contents.reads);
        for (int start = 0; start < SAMPLES; start += 320) {
            int end = Math.min(start + 320, SAMPLES);
            System.out.println("PROBE_COST after=" + start + " bytes=" + (long) Arrays.stream(costs, start, end)
                .average().orElseThrow() + " cycles=" + (long) Arrays.stream(cycles, start, end).average().orElseThrow());
        }
        Arrays.sort(times);
        Arrays.sort(cycles);
        System.out.println("PROBE_FILM baseline=" + baseline + " lines=" + LINES + " slots=" + SLOTS
            + " repeats=" + SAMPLES + " reads=" + contents.reads + " sizes=" + contents.sizes
            + " median=" + times[SAMPLES / 2] + " mean=" + Arrays.stream(times).average().orElseThrow()
            + " cycles=" + Arrays.stream(cycles).average().orElseThrow() + " bytes=" + bytes / SAMPLES
            + " hash=" + hash);
        if (Boolean.getBoolean("probe.testEncoding")) {
            encoding(level, film, contents, hash);
        }
        edgeCases(level, film, contents, next);
        for (int i = 0; i < SLOTS; i++) {
            contents.setStackInSlot(i, ItemStack.EMPTY);
        }
        var request = quote(1, 4);
        next.set(film, request);
        check(!FilmPrinterPayment.canAfford(level, POS, request), "preview used for payment");
        film.forceMaterialSnapshotRefresh(level);
        check(film.nextBudget().getFirst().available() == 0, "old inventory leaked");
        contents.setStackInSlot(1, stack(2, 18));
        contents.setStackInSlot(2, stack(0, 7));
        check(FilmPrinterPayment.canAfford(level, POS, request), "replenishment invisible");
        var paid = FilmPrinterPayment.consume(level, POS, request);
        check(paid.status() == FilmPrinterPayment.Status.SUCCESS, "failed payment " + paid.status());
        check(contents.getStackInSlot(1).getCount() == 18 && contents.getStackInSlot(2).getCount() == 3,
            "payment removed wrong material");
        check(!FilmPrinterPayment.canAfford(level, POS, request), "payment saw stale counts");
        film.forceMaterialSnapshotRefresh(level);
        check(film.nextBudget().getFirst().available() == 3, "wrong final count");
        System.out.println("PROBE_PASS film: failure restored, material cleared, 7 - 4 = 3, named=18 unchanged");
    }
}
