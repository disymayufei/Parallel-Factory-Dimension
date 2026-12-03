package cn.disy920.dimparallel_factory.factory.console;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record FactoryChunkCount(String dimension, int forced) implements CustomPacketPayload {
    public static final Type<FactoryChunkCount> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "factory_chunk_count"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FactoryChunkCount> CODEC = StreamCodec.of(
        (buf, detail) -> { buf.writeUtf(detail.dimension); buf.writeVarInt(detail.forced); },
        buf -> new FactoryChunkCount(buf.readUtf(), buf.readVarInt()));
    @Override
    public Type<FactoryChunkCount> type() { return TYPE; }
}
