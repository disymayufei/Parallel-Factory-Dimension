package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.logistics.CreateOrders;
import com.simibubi.create.content.logistics.packager.IdentifiedInventory;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour.RequestType;
import com.simibubi.create.content.logistics.stockTicker.*;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = PackageOrderRequestPacket.class, remap = false)
abstract class CreateOrderPacketMixin {
    @Redirect(method = "applySettings(Lnet/minecraft/server/level/ServerPlayer;Lcom/simibubi/create/content/logistics/stockTicker/StockTickerBlockEntity;)V",
        at = @At(value = "INVOKE", target = "Lcom/simibubi/create/content/logistics/stockTicker/StockTickerBlockEntity;broadcastPackageRequest(Lcom/simibubi/create/content/logistics/packagerLink/LogisticallyLinkedBehaviour$RequestType;Lcom/simibubi/create/content/logistics/stockTicker/PackageOrderWithCrafts;Lcom/simibubi/create/content/logistics/packager/IdentifiedInventory;Ljava/lang/String;)Z"))
    private boolean dimparallel_factory$accept(StockTickerBlockEntity ticker, RequestType type, PackageOrderWithCrafts order,
            IdentifiedInventory excluded, String address, ServerPlayer player, StockTickerBlockEntity source) {
        if (!CreateOrders.active()) { return ticker.broadcastPackageRequest(type, order, excluded, address); }
        boolean accepted = CreateOrders.submit(ticker, order, address, player);
        if (accepted) {
            ((CreateTickerAddressAccessor)ticker).dimparallel_factory$setAddress(address);
            ticker.notifyUpdate();
        }
        return accepted;
    }
}
