package cn.disy920.dimparallel_factory.factory.travel;

import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

/** 记录传送位置及玩家当时的朝向。 */
public record FactoryReturnLocation(@NotNull String dimension, double x, double y, double z, float yaw, float pitch) {
    private static final String VISITS = "dimparallel_factory_last_visits";

    void rememberVisit(CompoundTag playerData) {
        if (!playerData.contains(VISITS, Tag.TAG_COMPOUND)) {
            playerData.put(VISITS, new CompoundTag());
        }
        playerData.getCompound(VISITS).put(dimension, write());
    }

    static @NotNull Optional<FactoryReturnLocation> lastVisit(CompoundTag playerData, String dimension) {
        return read(playerData.getCompound(VISITS).getCompound(dimension)).filter(pos -> pos.dimension.equals(dimension));
    }

    public @NotNull CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        tag.putString("dimension", dimension);
        tag.putDouble("x", x);
        tag.putDouble("y", y);
        tag.putDouble("z", z);
        tag.putFloat("yaw", yaw);
        tag.putFloat("pitch", pitch);
        return tag;
    }

    public static @NotNull Optional<FactoryReturnLocation> read(@NotNull CompoundTag tag) {
        if (!tag.contains("dimension", Tag.TAG_STRING) || !tag.contains("x", Tag.TAG_DOUBLE)
                || !tag.contains("y", Tag.TAG_DOUBLE) || !tag.contains("z", Tag.TAG_DOUBLE)
                || !tag.contains("yaw", Tag.TAG_FLOAT) || !tag.contains("pitch", Tag.TAG_FLOAT)) {
            return Optional.empty();
        }
        String dimension = tag.getString("dimension");
        double x = tag.getDouble("x"), y = tag.getDouble("y"), z = tag.getDouble("z");
        float yaw = tag.getFloat("yaw"), pitch = tag.getFloat("pitch");
        if (!dimension.contains(":") || ResourceLocation.tryParse(dimension) == null
                || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || !Float.isFinite(yaw) || !Float.isFinite(pitch)) {
            return Optional.empty();
        }
        return Optional.of(new FactoryReturnLocation(dimension, x, y, z, yaw, pitch));
    }
}
