package probe.fault;

import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.UUID;

@Mixin(targets="cn.disy920.dimparallel_factory.freight.FreightJournal",remap=false)
abstract class JournalCut {
    @Inject(method="write",at=@At("RETURN"))
    private void persisted(UUID id,String kind,CompoundTag tag,CallbackInfo ci) {
        if (kind.equals("order")) { probe.QueueRecoveryProbe.record(tag); }
        if (kind.equals("order") && "checkpoint".equals(tag.getString("state"))) {
            probe.FxntGaugeProbe.witnesses.addAndGet(tag.getCompound("contents").getList("witnesses", 10).size());
        }
        if(kind.equals("order")) { probe.Pause.at(tag.getString("state")); }
    }
    @Inject(method="write",at=@At("HEAD"))
    private void before(UUID id,String kind,CompoundTag tag,CallbackInfo ci) {
        if (kind.equals("order")) { probe.OrderProbe.slowLog(tag.getString("state")); }
        if (kind.equals("order")) { probe.GaugeIsolationProbe.pauseJournal(tag); }
        if(kind.equals("order") && tag.getString("state").equals("packed")) { probe.Pause.at("verified"); }
    }
}
@Mixin(targets="cn.disy920.dimparallel_factory.logistics.GaugeOrders",remap=false)
abstract class GaugeOverlap {
    @Inject(method="run",at=@At("HEAD"))
    private static void evaluate(com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour panel,
            Runnable requests, CallbackInfo ci) throws InterruptedException {
        probe.GaugeIsolationProbe.evaluate(panel);
    }
}

@Mixin(value=com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour.class, remap=false)
abstract class GaugeEffect {
    @Inject(method="sendEffect",at=@At("HEAD"))
    private void effect(com.simibubi.create.content.logistics.factoryBoard.FactoryPanelPosition source, boolean success, CallbackInfo ci) {
        if (success && System.getProperty("probe.mode", "").startsWith("fxnt-")) {
            probe.FxntGaugeProbe.effects.incrementAndGet();
        }
    }
}
@Mixin(targets="com.simibubi.create.content.logistics.packager.PackagerBlockEntity",remap=false)
abstract class PackingCut {
    @Inject(method="attemptToSend",at=@At("HEAD"))
    private void verifyOwner(java.util.List<?> requests, CallbackInfo ci) {
        if (requests != null && System.getProperty("probe.mode", "").contains("-owner")) {
            var p = (com.simibubi.create.content.logistics.packager.PackagerBlockEntity)(Object)this;
            if (p.getLevel() != cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.getCurrentDimension()
                    || !cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.isParallelThread()) {
                throw new AssertionError("Packaging outside supplier world thread " + p.getBlockPos());
            }
            if (System.getProperty("probe.mode").startsWith("duplex-owner") && !StackWalker.getInstance().walk(
                    frames -> frames.anyMatch(f -> f.getClassName().endsWith(".PackingInbox") && f.getMethodName().equals("drain")))) {
                throw new AssertionError("Remote single-supplier order missed its level-tick FIFO");
            }
        }
    }
    @Inject(method="attemptToSend",at=@At(value="INVOKE",target="Lnet/neoforged/neoforge/items/IItemHandler;extractItem(IIZ)Lnet/minecraft/world/item/ItemStack;",ordinal=1,shift=At.Shift.AFTER))
    private void extracted(CallbackInfo ci) { probe.Pause.at("extracted"); }
    @Inject(method="attemptToSend",at=@At("RETURN"))
    private void boxed(CallbackInfo ci) {
        if ("fxnt-detach".equals(System.getProperty("probe.mode"))
                && "disposable".equals(System.getProperty("probe.local")) && java.nio.file.Files.isRegularFile(java.nio.file.Path.of(".tick-test-only"))) {
            var p = (com.simibubi.create.content.logistics.packager.PackagerBlockEntity)(Object)this;
            if (!p.heldBox.isEmpty() && p.getBlockPos().equals(new net.minecraft.core.BlockPos(-12, 65, 9))) {
                p.getLevel().removeBlock(p.getBlockPos().below(), false);
            }
        }
        probe.Pause.at("boxed");
    }
}

@org.spongepowered.asm.mixin.Pseudo
@Mixin(targets="cn.disy920.dimparallel_factory.logistics.PackingInbox",remap=false)
abstract class InboxProbe {
    @Inject(method="offer",at=@At("RETURN"))
    private static void offered(java.util.UUID network,
            com.google.common.collect.Multimap<com.simibubi.create.content.logistics.packager.PackagerBlockEntity,
                com.simibubi.create.content.logistics.packager.PackagingRequest> plan,
            com.simibubi.create.content.logistics.packager.IdentifiedInventory excluded,
            com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour.RequestType type,
            java.util.function.Consumer<?> reply, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> ci) {
        if (ci.getReturnValue() && System.getProperty("probe.mode").equals("duplex-owner-stale")) {
            for (var packager : plan.keySet()) {
                if (packager.getBlockPos().getX() == 8) { probe.OrderProbe.copperWasQueued = true; }
            }
        }
    }
}

@Mixin(value=net.minecraft.server.players.PlayerList.class,remap=false)
abstract class OnlineProbe {
    @Inject(method="getPlayer(Ljava/util/UUID;)Lnet/minecraft/server/level/ServerPlayer;",at=@At("RETURN"),cancellable=true)
    private void probeOnline(UUID id,org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.server.level.ServerPlayer> ci) {
        var player=probe.OrderProbe.online;
        if (player!=null && player.getUUID().equals(id)) { ci.setReturnValue(player); }
    }
}

@Mixin(value=com.simibubi.create.content.logistics.packager.InventorySummary.class,remap=false)
abstract class StockDisplayProbe {
    @Redirect(method="divideAndSendTo",at=@At(value="INVOKE",target="Lnet/createmod/catnip/platform/services/NetworkHelper;sendToClient(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V"))
    private void probeStock(net.createmod.catnip.platform.services.NetworkHelper network,net.minecraft.server.level.ServerPlayer player,
            net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        var view=probe.OrderProbe.stockView;
        if (player==probe.OrderProbe.online && view!=null && payload instanceof com.simibubi.create.content.logistics.stockTicker.LogisticalStockResponsePacket response) {
            var buf=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),player.registryAccess());
            try {
                var codec=com.simibubi.create.content.logistics.stockTicker.LogisticalStockResponsePacket.STREAM_CODEC;
                codec.encode(buf,response);
                var received=codec.decode(buf);
                if (!received.pos().equals(view.getBlockPos())) { throw new AssertionError("wrong stock ticker"); }
                view.receiveStockPacket(received.items(),received.lastPacket());
            } finally { buf.release(); }
        } else {
            network.sendToClient(player,payload);
        }
    }
}

@Mixin(targets="cn.disy920.dimparallel_factory.logistics.OrderCheckpoint",remap=false)
abstract class SlowFlush {
    @org.spongepowered.asm.mixin.Unique private static int probe$lastSaveTick = -1;
    @Inject(method="save",at=@At("HEAD"))
    private static void budget(net.minecraft.server.level.ServerLevel level, net.minecraft.world.level.chunk.LevelChunk chunk, CallbackInfo ci) {
        int tick = level.getServer().getTickCount();
        if (tick == probe$lastSaveTick) { throw new AssertionError("saved two order chunks in one server tick"); }
        probe$lastSaveTick = tick;
        probe.FxntGaugeProbe.saves.incrementAndGet();
    }
    @Inject(method="includeOtherDirtyChunks",at=@At("HEAD"))
    private void fallback(net.minecraft.server.level.ServerLevel level, CallbackInfo ci) { probe.OrderProbe.fallbackSeen=true; }
    @Redirect(method="advance",at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerChunkCache;getChunkNow(II)Lnet/minecraft/world/level/chunk/LevelChunk;",ordinal=1))
    private net.minecraft.world.level.chunk.LevelChunk unloadDuringScan(net.minecraft.server.level.ServerChunkCache cache, int x, int z) {
        String mode = System.getProperty("probe.mode", "");
        if (mode.contains("drawer-unload") && (mode.startsWith("fxnt-") ? x == -16 && z == -15 : x != 0 || z != 0)) {
            System.out.println("ICE_UNRELATED_CHUNK_UNAVAILABLE " + x + "," + z);
            return null;
        }
        return cache.getChunkNow(x, z);
    }
    @Redirect(method="advance",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/chunk/storage/IOWorker;synchronize(Z)Ljava/util/concurrent/CompletableFuture;"))
    private java.util.concurrent.CompletableFuture<Void> slow(net.minecraft.world.level.chunk.storage.IOWorker worker, boolean sync) {
        if (!sync) { throw new AssertionError("lost checkpoint durability"); }
        probe.FxntGaugeProbe.flushes.incrementAndGet();
        return probe.OrderProbe.slowFlush(worker.synchronize(sync));
    }
}
