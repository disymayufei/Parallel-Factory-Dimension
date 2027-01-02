/*
 * Parallel Factory Dimension
 * 上游项目：minecraft-multicore-mod v1.7.0
 * https://github.com/miaotiao-lin/minecraft-multicore-mod/tree/v1.7.0
 * Copyright (c) 2026 MiaoTiao
 *
 * SPDX-License-Identifier: MIT
 * 本上游文件使用 MIT 许可证。
 * 原始授权及免责声明见 META-INF/MIT-LICENSE.txt。
 */

package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.FactoryPlayers;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 维度工作线程的数据包批量发送（1.20.2 至 1.21.5，使用 {@code PacketSendListener} 的版本）。
 * <p>{@code tickChildren} 在维度循环前后调用 {@code suspendFlushing()} 和 {@code resumeFlushing()}，让维度同一刻产生的数据包通过一次套接字刷新发出。
 * 原版根据 {@code !suspendFlushingOnServerThread || !server.isSameThread()} 判断是否立即刷新。工作线程上的 {@code isSameThread()} 返回 false，因此原版会为每个包单独刷新，即使是本地客户端连接也会产生额外的系统调用。
 * <p>服务器主线程会在等待所有维度工作线程完成后调用 {@code resumeFlushing()}，统一发送已缓冲的数据，因此工作线程可以跳过即时刷新。
 * <p>1.20.2 将 {@code send(Packet, PacketSendListener)} 声明在 {@code ServerCommonPacketListenerImpl}，自 1.20.3 起也一直保留在这里。早期代码指向仅继承该方法的 {@code ServerGamePacketListenerImpl}，但 Mixin 必须注入实际声明方法的类。
 * @author MiaoTiao（上游作者）、Parallel Factory Dimension 贡献者
 * @reason 将同一刻的数据包合并发送，避免逐包刷新
 */
@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class ServerConnectionListenerMixin {
	@Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V",
		at = @At("HEAD"), cancellable = true)
	private void dimparallel_factory$publishPacket(Packet<?> packet, PacketSendListener callback, CallbackInfo ci) {
		if (FactoryPlayers.deferSend((ServerCommonPacketListenerImpl)(Object)this, packet, callback)) {
			ci.cancel();
		}
	}

	@Inject(method = "disconnect(Lnet/minecraft/network/DisconnectionDetails;)V", at = @At("HEAD"), cancellable = true)
	private void dimparallel_factory$disconnectOnOwner(DisconnectionDetails reason, CallbackInfo ci) {
		var listener = (ServerCommonPacketListenerImpl)(Object)this;
		if (FactoryPlayers.deferDisconnect(listener, () -> listener.disconnect(reason))) {
			ci.cancel();
		}
	}

	@ModifyArg(
		method = "send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/network/Connection;send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;Z)V",
			ordinal = 0
		),
		index = 2
	)
	private boolean dimparallel_factory$batchWorkerSends(final boolean flush) {
		return flush && !DimensionTickCoordinator.isParallelThread();
	}
}
