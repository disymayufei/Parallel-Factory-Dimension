package cn.disy920.dimparallel_factory.factory.console;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

public record AdminRequest(UUID subject, Operation operation) implements CustomPacketPayload {
    public sealed interface Operation {}
    public record Console(ConsoleRequest request) implements Operation {}
    public record Invite(FactoryInviteRequest request) implements Operation {}
    public record Permissions(String command) implements Operation {}
    public static final Type<AdminRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "admin_player_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, AdminRequest> CODEC = StreamCodec.of((b, packet) -> {
        b.writeUUID(packet.subject);
        switch (packet.operation) {
            case Console c -> { b.writeByte(0); ConsoleRequest.CODEC.encode(b, c.request); }
            case Invite i -> { b.writeByte(1); FactoryInviteRequest.CODEC.encode(b, i.request); }
            case Permissions p -> { b.writeByte(2); b.writeUtf(p.command, 256); }
        }
    }, b -> new AdminRequest(b.readUUID(), switch (b.readByte()) {
        case 0 -> new Console(ConsoleRequest.CODEC.decode(b));
        case 1 -> new Invite(FactoryInviteRequest.CODEC.decode(b));
        case 2 -> new Permissions(b.readUtf(256));
        default -> throw new IllegalArgumentException("Unknown factory action");
    }));
    @Override
    public Type<AdminRequest> type() { return TYPE; }

    void handle(ServerPlayer player) {
        if (!CreativeConsoleSnapshot.canUse(player)) {
            return;
        }
        var server = player.serverLevel().getServer();
        if (!FactoryPlayerSearch.known(server, subject)) {
            player.sendSystemMessage(Component.literal("服务器没有这位玩家的记录"));
            return;
        }
        var view = new FactoryViewer(player, subject);
        switch (operation) {
            case Console c -> {
                switch (c.request.action()) {
                    case OPEN, REFRESH, PLAYERS, DESTINATION, CLEAR, RENAME, GRANT, REVOKE, UNLOAD, HEAT_TRIAL -> FactoryConsole.handle(view, c.request);
                    default -> { }
                }
            }
            case Invite i -> i.request.handle(view);
            case Permissions p -> {
                try { FactoryCommands.delegatedPermissions(player, subject, p.command); }
                catch (CommandSyntaxException | IllegalArgumentException e) { player.sendSystemMessage(Component.literal(e.getMessage())); }
            }
        }
    }
}
