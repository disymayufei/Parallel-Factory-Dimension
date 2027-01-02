package cn.disy920.dimparallel_factory.freight;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import org.jetbrains.annotations.NotNull;

public final class EntanglementChain extends Item {
    public EntanglementChain() { super(new Properties().stacksTo(1)); }

    @Override
    public @NotNull InteractionResult useOn(UseOnContext context) {
        if (!(context.getLevel().getBlockEntity(context.getClickedPos()) instanceof TerminalEntity terminal)) {
            return InteractionResult.PASS;
        }
        if (context.getPlayer() instanceof ServerPlayer player) {
            var network = terminal.network();
            String result = network == null ? FreightNetwork.unavailableReason() : network.useChain(player, context.getItemInHand(), terminal);
            String key = "dimparallel_factory.freight." + result;
            player.displayClientMessage("same_dimension".equals(result)
                ? Component.translatableWithFallback(key, "发送终端和接收终端必须位于不同维度。")
                : Component.translatable(key), true);
        }
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
    }
}
