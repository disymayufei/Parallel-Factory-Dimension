package cn.disy920.dimparallel_factory.logistics;

import com.simibubi.create.api.packager.InventoryIdentifier;
import net.createmod.catnip.math.BlockFace;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/** Create supplies the local inventory identity, including shared containers and sided access. */
public record DimensionInventoryIdentifier(ResourceKey<Level> dimension, InventoryIdentifier local)
        implements InventoryIdentifier {
    @Override
    public boolean contains(BlockFace face) {
        return local.contains(face);
    }
}
