package cn.disy920.dimparallel_factory.factory.console;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record ConsoleRequest(Action action, String dimension, String value) implements CustomPacketPayload {
    public enum Action { OPEN, REFRESH, DESTINATION, CLEAR, RENAME, UNLOAD, PLAYERS, GRANT, REVOKE, TRAVEL, CREATIVE_REFRESH, CREATIVE_UNLOAD, CREATIVE_FIND, HEAT_TRIAL }
    public static final Type<ConsoleRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory","console_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ConsoleRequest> CODEC = StreamCodec.of(
        (b,p) -> { b.writeEnum(p.action); b.writeUtf(p.dimension,256); b.writeUtf(p.value,128); },
        b -> new ConsoleRequest(b.readEnum(Action.class), b.readUtf(256), b.readUtf(128)));
    @Override
    public Type<ConsoleRequest> type() { return TYPE; }
}
