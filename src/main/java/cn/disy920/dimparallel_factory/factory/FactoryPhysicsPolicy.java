package cn.disy920.dimparallel_factory.factory;

import cn.disy920.dimparallel_factory.core.IndependentFactories;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.fml.ModList;

/** Per-save switch. Only the owner publishes a new mode, between simulation rounds. */
public final class FactoryPhysicsPolicy extends SavedData {
    private static volatile FactoryPhysicsPolicy active;
    private final AtomicReference<Boolean> pending = new AtomicReference<>();
    private final MinecraftServer server;
    private volatile boolean disabled;

    private FactoryPhysicsPolicy(MinecraftServer server, boolean disabled) {
        this.server = server;
        this.disabled = disabled;
    }

    private static boolean supported() {
        return ModList.get().getModContainerById("sable")
            .map(m -> m.getModInfo().getVersion().toString().equals("2.0.6")).orElse(false);
    }

    public static void start(MinecraftServer server) {
        if (supported()) {
            active = server.overworld().getDataStorage().computeIfAbsent(new Factory<>(
                () -> new FactoryPhysicsPolicy(server, false),
                (tag, registries) -> new FactoryPhysicsPolicy(server, tag.getBoolean("Disabled"))),
                "dimparallel_factory_physics");
        }
    }

    public static void stop(MinecraftServer server) {
        if (active != null && active.server == server) {
            active = null;
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean("Disabled", disabled);
        return tag;
    }

    public static boolean disabled(Level level) {
        var policy = active;
        return policy != null && policy.disabled && level instanceof ServerLevel world
            && world.getServer() == policy.server && world.getLevelData() instanceof FactoryLevelData;
    }

    public static void applyPending(MinecraftServer server) {
        var policy = active;
        if (policy == null || policy.server != server || policy.pending.get() == null) {
            return;
        }
        Boolean requested = policy.pending.getAndSet(null);
        if (requested != null && policy.disabled != requested) {
            IndependentFactories.quiesce(server);
            policy.disabled = requested;
            policy.setDirty();
        }
    }

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("physics").requires(s -> s.hasPermission(2) && supported())
            .executes(c -> change(c.getSource(), null))
            .then(Commands.literal("status").executes(c -> change(c.getSource(), null)))
            .then(Commands.literal("off").executes(c -> change(c.getSource(), true)))
            .then(Commands.literal("on").executes(c -> change(c.getSource(), false)));
    }

    private static int change(CommandSourceStack source, Boolean requested) {
        var policy = active;
        if (policy == null || policy.server != source.getServer()) {
            return 0;
        }
        if (requested != null) {
            policy.pending.set(requested);
            source.sendSuccess(() -> Component.literal(requested
                ? "下一刻起冻结所有工厂的 Sable 物理模拟，禁止新建物理结构。"
                : "下一刻起恢复所有工厂的 Sable 物理模拟。"), true);
        } else {
            int total = 0;
            int skipped = 0;
            for (var world : policy.server.getAllLevels()) {
                if (world.getLevelData() instanceof FactoryLevelData factory) {
                    total++;
                    if (factory.skippingPhysics()) {
                        skipped++;
                    }
                }
            }
            String message = "工厂物理化" + (policy.disabled ? "已禁用（全部冻结）" : "已启用")
                + "，上次更新跳过物理锁的工厂 " + skipped + "/" + total
                + (policy.pending.get() == null ? "" : "，有切换等待生效");
            source.sendSuccess(() -> Component.literal(message), false);
        }
        return 1;
    }
}
