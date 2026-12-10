package cn.disy920.dimparallel_factory.logistics;

import com.simibubi.create.content.logistics.packager.InventorySummary;
import com.yision.fluidlogistics.api.packager.PackageResources;
import net.minecraft.world.item.ItemStack;

/** Fluid Logistics reports package resources in network units (mB for fluids). */
final class ResourcePackageContents {
    private ResourcePackageContents() {}

    static void count(ItemStack box, int multiplier, InventorySummary counts) {
        var contents = PackageResources.inspectPackage(box);
        for (var resource : contents.resources()) {
            counts.add(resource.key(), Math.multiplyExact(resource.amount(), multiplier));
        }
        for (var item : contents.ordinaryItems()) {
            counts.add(item, Math.multiplyExact(item.getCount(), multiplier));
        }
    }
}
