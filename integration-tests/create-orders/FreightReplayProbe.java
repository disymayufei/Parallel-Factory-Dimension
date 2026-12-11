package probe;

import cn.disy920.dimparallel_factory.DimParallelMod;
import cn.disy920.dimparallel_factory.ModIdentity;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.freight.TerminalEntity;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

final class FreightReplayProbe {
    private static final UUID OWNER = new UUID(0, 1);
    private static final UUID ROUTE = new UUID(17, 1);
    private static final BlockPos FROM = new BlockPos(6, 86, -2);
    private static final BlockPos TO = new BlockPos(7000, 86, 7000);
    private final String mode = System.getProperty("probe.mode");
    private int total;
    private int fresh;
    private TerminalEntity sender;
    private TerminalEntity receiver;

    void tick(ServerTickEvent.Post e) {
        var server = e.getServer();
        try {
            int tick = server.getTickCount();
            var target = server.overworld();
            if (tick == 40) {
                String id = FactoryRuntime.require(server).ensureOwned(OWNER);
                var source = server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id)));
                if (mode.equals("freight-legacy")) {
                    seed(server, source, target);
                    pass(server);
                    return;
                }
                sender = (TerminalEntity)source.getBlockEntity(FROM);
                OrderProbe.check(!target.hasChunkAt(TO), "receiver should initially be unloaded");
                OrderProbe.check(!sender.insertItem(0, new ItemStack(Items.COPPER_INGOT), false).isEmpty(),
                    "offline receiver must reject fresh input");
            }
            if (tick == 65) {
                target.setChunkForced(TO.getX() >> 4, TO.getZ() >> 4, true);
                receiver = (TerminalEntity)target.getBlockEntity(TO);
            }
            if (tick >= 70 && receiver != null) {
                var sample = receiver.getStackInSlot(0);
                if (!sample.isEmpty()) {
                    int amount = mode.equals("freight-interrupt") ? Math.min(75 - total, 64) : 64;
                    var item = receiver.extractItem(0, amount, false);
                    if (item.is(Items.COAL)) {
                        total += item.getCount();
                    } else if (item.is(Items.COPPER_INGOT)) {
                        fresh += item.getCount();
                    } else {
                        throw new AssertionError("unexpected cargo " + item);
                    }
                }
                if (mode.equals("freight-interrupt") && total == 75) {
                    target.setChunkForced(TO.getX() >> 4, TO.getZ() >> 4, false);
                    // Persist the terminal, but deliberately don't certify the freight epoch.
                    target.save(null, true, false);
                    System.out.println("ORDER_CUT partial-replay");
                    Thread.sleep(120000);
                }
                if (mode.equals("freight-drain") && tick == 150) {
                    OrderProbe.check(total == 181, "expected 181 remaining coal, found " + total);
                    OrderProbe.check(sender.insertItem(0, new ItemStack(Items.COPPER_INGOT, 3), false).isEmpty(),
                        "line should accept new cargo after backlog");
                }
                if (tick == 195) {
                    boolean empty = mode.equals("freight-empty");
                    OrderProbe.check(total == (empty ? 0 : 181) && fresh == (empty ? 0 : 3),
                        "unexpected quantities coal=" + total + " copper=" + fresh);
                    target.setChunkForced(TO.getX() >> 4, TO.getZ() >> 4, false);
                    server.saveEverything(false, true, true);
                    pass(server);
                }
            }
        } catch (Throwable err) {
            err.printStackTrace();
            server.halt(false);
        }
    }

    private void pass(MinecraftServer server) {
        System.out.println("ORDER_PASS " + mode + " coal=" + total + " copper=" + fresh);
        server.halt(false);
    }

    private static CompoundTag endpoint(ServerLevel level, BlockPos pos, boolean sender) {
        var block = sender ? DimParallelMod.SENDING_TERMINAL.get() : DimParallelMod.RECEIVING_TERMINAL.get();
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        var be = (TerminalEntity)level.getBlockEntity(pos);
        var data = be.saveWithoutMetadata(level.registryAccess());
        data.putUUID("placer", OWNER);
        be.loadWithComponents(data, level.registryAccess());
        be.setChanged();
        var end = new CompoundTag();
        end.putString("dimension", level.dimension().location().toString());
        end.putLong("pos", pos.asLong());
        end.putUUID("id", data.getUUID("terminal"));
        end.putUUID("placer", OWNER);
        end.putBoolean("sender", sender);
        return end;
    }

    private static void seed(MinecraftServer server, ServerLevel source, ServerLevel target) throws Exception {
        Path dir = ModIdentity.storage(server.getWorldPath(LevelResource.ROOT).resolve("data"), "_freight");
        var route = new CompoundTag();
        route.putUUID("owner", OWNER);
        route.put("source", endpoint(source, FROM, true));
        route.put("target", endpoint(target, TO, false));
        NbtIo.write(route, dir.resolve(ROUTE + ".route"));
        UUID dirty = UUID.randomUUID(), clean = UUID.randomUUID();
        NbtIo.write(new CompoundTag(), dir.resolve(clean + ".clean"));
        for (int i = 0; i < 5; i++) {
            var p = new CompoundTag();
            p.putUUID("route", ROUTE);
            p.putUUID("owner", OWNER);
            p.putUUID("session", i == 4 ? clean : dirty);
            p.put("stack", new ItemStack(Items.COAL, 64).save(server.registryAccess()));
            p.putBoolean("outgoing", true);
            NbtIo.write(p, dir.resolve(new UUID(21, i) + ".parcel"));
        }
    }
}
