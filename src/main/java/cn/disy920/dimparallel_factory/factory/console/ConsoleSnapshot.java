package cn.disy920.dimparallel_factory.factory.console;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record ConsoleSnapshot(Mode mode, String token, String destination, List<Row> rows, List<Person> people,
                              int peoplePage, int peoplePages, String message) implements CustomPacketPayload {
    public enum Mode { OPEN, UPDATE, PICK, PLAYERS }
    public record Row(String id, UUID owner, String ownerName, String suffix, int number, boolean manage, boolean travel,
                      boolean loaded, boolean closing, int forced, double ms, int players) {
        public String name() { return PublicFactory.ID.equals(id) ? PublicFactory.NAME : ownerName + "的" + FactoryDisplayName.suffixOrDefault(suffix); }

        public String label() { return PublicFactory.ID.equals(id) ? PublicFactory.NAME : "维度" + number + " · " + name(); }
    }
    public record Person(UUID id, String name, boolean online, boolean manager) {}
    public static final Type<ConsoleSnapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory","factory_console"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ConsoleSnapshot> CODEC = StreamCodec.ofMember(ConsoleSnapshot::write, ConsoleSnapshot::read);
    @Override
    public Type<ConsoleSnapshot> type() { return TYPE; }

    private void write(RegistryFriendlyByteBuf b) {
        b.writeEnum(mode); b.writeUtf(token); b.writeUtf(destination);
        b.writeCollection(rows,(buf,r)->{
            buf.writeUtf(r.id); buf.writeUUID(r.owner); buf.writeUtf(r.ownerName); buf.writeUtf(r.suffix);
            buf.writeVarInt(r.number); buf.writeBoolean(r.manage); buf.writeBoolean(r.travel);
            buf.writeBoolean(r.loaded); buf.writeBoolean(r.closing); buf.writeVarInt(r.forced);
            buf.writeDouble(r.ms); buf.writeVarInt(r.players);
        });
        b.writeCollection(people,(buf,p)->{ buf.writeUUID(p.id); buf.writeUtf(p.name); buf.writeBoolean(p.online); buf.writeBoolean(p.manager); });
        b.writeVarInt(peoplePage); b.writeVarInt(peoplePages); b.writeUtf(message);
    }

    private static ConsoleSnapshot read(RegistryFriendlyByteBuf b) {
        return new ConsoleSnapshot(b.readEnum(Mode.class), b.readUtf(), b.readUtf(),
            b.readList(buf -> new Row(buf.readUtf(),buf.readUUID(),buf.readUtf(),buf.readUtf(),buf.readVarInt(),
                buf.readBoolean(),buf.readBoolean(),buf.readBoolean(),buf.readBoolean(),buf.readVarInt(),buf.readDouble(),buf.readVarInt())),
            b.readList(buf -> new Person(buf.readUUID(),buf.readUtf(),buf.readBoolean(),buf.readBoolean())),
            b.readVarInt(),b.readVarInt(),b.readUtf());
    }
}
