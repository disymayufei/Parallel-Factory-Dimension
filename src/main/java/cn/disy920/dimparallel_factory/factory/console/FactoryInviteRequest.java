package cn.disy920.dimparallel_factory.factory.console;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.travel.SpacetimeGear;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

public record FactoryInviteRequest(Action action, UUID recipient, List<String> dimensions) implements CustomPacketPayload {
    public enum Action { SEND, ACCEPT, DECLINE }
    public static final int MAX_BATCH = 256;
    public static final Type<FactoryInviteRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "factory_invite_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FactoryInviteRequest> CODEC = StreamCodec.of((b, request) -> {
        b.writeEnum(request.action()); b.writeUUID(request.recipient());
        b.writeCollection(request.dimensions(), (buf, id) -> buf.writeUtf(id, 256));
    }, b -> new FactoryInviteRequest(b.readEnum(Action.class), b.readUUID(),
        b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, MAX_BATCH), buf -> buf.readUtf(256))));
    @Override
    public Type<FactoryInviteRequest> type() { return TYPE; }

    void handle(ServerPlayer actor) {
        handle(new FactoryViewer(actor, null));
    }

    void handle(FactoryViewer view) {
        var actor = view.player();
        UUID subject = view.subject();
        if (!DimensionTickCoordinator.serverFeaturesEnabled() || !actor.isAlive() || !SpacetimeGear.holdsUsableGear(actor, false)) {
            return;
        }
        var server = actor.serverLevel().getServer();
        var service = FactoryRuntime.require(server);
        String feedback;
        try {
            if (action == Action.SEND) {
                var online = server.getPlayerList().getPlayer(recipient);
                if (!FactoryPlayerSearch.known(server, recipient)) {
                    throw new IllegalArgumentException("服务器没有这位玩家的记录");
                }
                if (dimensions.isEmpty()) {
                    throw new IllegalArgumentException("请先勾选工厂维度");
                }
                int sent = service.inviteAll(dimensions, subject, recipient);
                if (sent > 0) {
                    FactoryInbox.sync(online);
                }
                feedback = sent == 0 ? "对方已加入或已有待处理邀请" : "已发送 " + sent + " 份工厂邀请";
            } else {
                if (dimensions.size() != 1 || !subject.equals(recipient)) {
                    throw new IllegalArgumentException("只能处理发给自己的邀请");
                }
                String id = dimensions.getFirst();
                if (action == Action.ACCEPT) {
                    service.accept(id, subject);
                } else {
                    service.decline(id, subject);
                }
                feedback = action == Action.ACCEPT ? "已加入工厂" : "已拒绝邀请";
            }
        } catch (IOException | IllegalStateException | IllegalArgumentException | SecurityException failure) {
            feedback = "邀请操作失败：" + failure.getMessage();
        }
        FactoryConsole.send(view, ConsoleSnapshot.Mode.UPDATE, "", feedback, 0);
        if (action != Action.SEND) {
            FactoryInbox.sync(view);
            if (view.delegated() != null) {
                FactoryInbox.sync(server.getPlayerList().getPlayer(subject));
            }
        }
    }
}
