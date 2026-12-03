package cn.disy920.dimparallel_factory.factory.performance;

import java.util.Map;
import java.util.UUID;
import java.util.Optional;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record FactoryHeatSnapshot(Optional<UUID> delegated, Map<String,Entry> entries) implements CustomPacketPayload {
    public record Entry(FactoryHeat.Stage stage, String detail) {}
    public static final Type<FactoryHeatSnapshot> TYPE = new Type<>(ResourceLocation.parse("dimparallel_factory:heat_status"));
    public static final StreamCodec<RegistryFriendlyByteBuf,FactoryHeatSnapshot> CODEC = StreamCodec.of((b,s) -> {
        b.writeOptional(s.delegated,(buf,id)->buf.writeUUID(id));
        b.writeMap(s.entries,(buf,id)->buf.writeUtf(id),(buf,e)->{ buf.writeEnum(e.stage); buf.writeUtf(e.detail); });
    }, b -> new FactoryHeatSnapshot(b.readOptional(buf->buf.readUUID()),b.readMap(buf->buf.readUtf(),
        buf->new Entry(buf.readEnum(FactoryHeat.Stage.class),buf.readUtf()))));
    @Override
    public Type<FactoryHeatSnapshot> type() { return TYPE; }
}
