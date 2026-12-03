package cn.disy920.dimparallel_factory.item;

import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.NotNull;

/** 每个已装入实体的胶囊对应一条只能领取一次的实体记录，同一存档的各维度共用。 */
final class CapsuleStorage extends SavedData {
    private final CompoundTag records;

    private CapsuleStorage(CompoundTag records) {
        this.records = records;
    }

    static CapsuleStorage get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(() -> new CapsuleStorage(new CompoundTag()),
                (tag, registries) -> new CapsuleStorage(tag.getCompound("records"))), "dimparallel_biomass_capsules");
    }

    UUID store(CompoundTag entity) {
        UUID token = UUID.randomUUID();
        records.put(token.toString(), entity);
        setDirty();
        return token;
    }

    CompoundTag get(UUID token) {
        return records.getCompound(token.toString()).copy();
    }

    void redeem(UUID token) {
        records.remove(token.toString());
        setDirty();
    }

    @Override
    public @NotNull CompoundTag save(CompoundTag tag, HolderLookup.@NotNull Provider registries) {
        tag.put("records", records.copy());
        return tag;
    }
}
