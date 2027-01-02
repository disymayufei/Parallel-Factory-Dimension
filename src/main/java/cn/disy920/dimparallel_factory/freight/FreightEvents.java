package cn.disy920.dimparallel_factory.freight;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

public final class FreightEvents {
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    public void beforeTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Pre event) {
        var network = FreightNetwork.get(event.getServer());
        if (network != null) { network.beforeTick(); }
    }

    @SubscribeEvent
    public void loading(net.neoforged.neoforge.event.level.ChunkDataEvent.Load event) {
        if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel level) {
            var network = FreightNetwork.get(level.getServer());
            if (network != null) {
                network.loadedBeltChunk(level, event.getChunk(), event.getData());
            }
        }
    }

    @SubscribeEvent
    public void unload(net.neoforged.neoforge.event.level.LevelEvent.Unload event) {
        if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel level) {
            var n = FreightNetwork.get(level.getServer());
            if (n != null) {
                n.unload(level);
            }
        }
    }

    @SubscribeEvent
    public void stopping(ServerStoppingEvent event) {
        var n = FreightNetwork.get(event.getServer());
        if (n != null) {
            n.stopping();
        }
    }

    @SubscribeEvent
    public void preventBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel().getBlockEntity(event.getPos()) instanceof TerminalEntity terminal) {
            var n = terminal.network();
            if (n != null && n.busy(terminal)) {
                event.setCanceled(true);
                event.getPlayer().displayClientMessage(Component.translatable("dimparallel_factory.freight.busy"), true);
            }
        }
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = Commands.literal("dimfreight").requires(s -> FreightNetwork.get(s.getServer()) != null);
        root.then(Commands.literal("checkpoint").requires(s -> s.hasPermission(2)).executes(ctx -> {
            FreightNetwork.get(ctx.getSource().getServer()).requestCheckpoint();
            ctx.getSource().sendSuccess(() -> Component.translatable("dimparallel_factory.freight.checkpoint"), true);
            return 1;
        }));
        root.then(Commands.literal("list").requires(s -> s.getPlayer() != null).executes(ctx -> list(ctx.getSource(), 1))
            .then(Commands.argument("page", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                .executes(ctx -> list(ctx.getSource(), com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "page")))));
        for (String cmd : new String[]{"recover", "acknowledge"}) {
            root.then(Commands.literal(cmd).then(Commands.argument("parcel", UuidArgument.uuid()).executes(ctx -> {
                var source = ctx.getSource();
                var result = FreightNetwork.get(source.getServer()).recover(source.getPlayerOrException(),
                    UuidArgument.getUuid(ctx, "parcel"), cmd.equals("acknowledge"));
                source.sendSuccess(() -> Component.translatable("dimparallel_factory.freight." + result), false);
                return result.equals("recovered") || result.equals("acknowledged") ? 1 : 0;
            })));
        }
        dispatcher.register(root);
    }

    private static int list(CommandSourceStack source, int page) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var rows = FreightNetwork.get(source.getServer()).parcels(source.getPlayerOrException(), page);
        if (rows.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("dimparallel_factory.freight.none"), false);
        }
        for (Component row : rows) source.sendSuccess(() -> row, false);
        return rows.size();
    }
}
