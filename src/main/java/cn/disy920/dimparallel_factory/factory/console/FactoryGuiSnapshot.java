package cn.disy920.dimparallel_factory.factory.console;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import cn.disy920.dimparallel_factory.factory.FactoryService;
import cn.disy920.dimparallel_factory.factory.permission.FactoryPermissions;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNull;

/** 仅管理员可打开此界面。所有修改仍通过服务端校验权限的命令提交。 */
public record FactoryGuiSnapshot(@NotNull String dimension, @Nullable UUID target, @NotNull List<Entry> entries) implements CustomPacketPayload {
    public record Entry(String permission, boolean allowed, String source) {}
    public static final Type<FactoryGuiSnapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "factory_gui"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FactoryGuiSnapshot> CODEC = StreamCodec.ofMember(FactoryGuiSnapshot::write, FactoryGuiSnapshot::read);

    public FactoryGuiSnapshot { entries = List.copyOf(entries); }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static @NotNull FactoryGuiSnapshot create(@NotNull FactoryService service, @NotNull String dimension, @NotNull UUID actor, @Nullable UUID target) {
        if (!service.canManage(dimension, actor)) {
            throw new SecurityException("没有管理该工厂的权限");
        }
        var permissions = new java.util.TreeSet<>(target == null ? FactoryPermissions.environmentPermissions() : FactoryPermissions.individualPlayerPermissions());
        if (PublicFactory.ID.equals(dimension)) {
            permissions.removeIf(PublicFactory::fixed);
        }
        if (target != null && (!PublicFactory.ID.equals(dimension) || PublicFactory.OWNER.equals(actor))) {
            permissions.add("admin");
        }
        List<Entry> rows = new ArrayList<>();
        for (String permission : permissions) {
            var decision = target == null ? service.explainPublic(dimension, actor, permission) : service.explain(dimension, actor, target, permission);
            rows.add(new Entry(permission, decision.allowed(), decision.source().name()));
        }
        return new FactoryGuiSnapshot(dimension, target, rows);
    }

    private void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeUtf(dimension, 256);
        buffer.writeBoolean(target != null);
        if (target != null) {
            buffer.writeUUID(target);
        }
        buffer.writeVarInt(entries.size());
        for (var entry : entries) { buffer.writeUtf(entry.permission(), 64); buffer.writeBoolean(entry.allowed()); buffer.writeUtf(entry.source(), 16); }
    }

    private static FactoryGuiSnapshot read(RegistryFriendlyByteBuf buffer) {
        String dimension = buffer.readUtf(256);
        UUID target = buffer.readBoolean() ? buffer.readUUID() : null;
        int count = buffer.readVarInt();
        if (count < 0 || count > 128) {
            throw new IllegalArgumentException("Invalid permission count");
        }
        List<Entry> entries = new ArrayList<>(count);
        for (int i=0;i<count;i++) entries.add(new Entry(buffer.readUtf(64), buffer.readBoolean(), buffer.readUtf(16)));
        return new FactoryGuiSnapshot(dimension, target, entries);
    }
}
