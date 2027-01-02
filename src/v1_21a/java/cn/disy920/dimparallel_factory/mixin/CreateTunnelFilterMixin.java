package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;
import com.simibubi.create.content.logistics.tunnel.BrassTunnelBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.SidedFilteringBehaviour;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = SidedFilteringBehaviour.class, remap = false)
abstract class CreateTunnelFilterMixin {
    @Shadow private Map<Direction, FilteringBehaviour> sidedFilters;
    @Shadow private BiFunction<Direction, FilteringBehaviour, FilteringBehaviour> filterFactory;
    @Shadow private Predicate<Direction> validDirections;

    // BeltTunnelBlockEntity 已经读入本次 Sides，但 Create 只在首次读档时创建过滤槽。
    // 仅补齐有效且缺失的槽，交给原来的 read 还原组件和数量。不能在读档时销毁旧槽或掉落物品。
    @Inject(method = "read", at = @At("HEAD"))
    private void dimparallel_factory$prepareTunnelFilters(CompoundTag data, HolderLookup.Provider registries,
                                                          boolean clientPacket, CallbackInfo ci) {
        var behaviour = (SidedFilteringBehaviour)(Object)this;
        if (!(behaviour.blockEntity instanceof BrassTunnelBlockEntity tunnel)) {
            return;
        }
        var level = tunnel.getLevel();
        if (level instanceof ServerLevel server && !(server.getChunkSource().getGenerator() instanceof FactoryChunkGenerator)) {
            return;
        }
        if (level != null && level.isClientSide && !level.dimension().location().getPath().startsWith("factory/")) {
            return;
        }
        var filters = data.getList("Filters", Tag.TAG_COMPOUND);
        for (int i = 0; i < filters.size(); i++) {
            var entry = filters.getCompound(i);
            if (!entry.contains("Side", Tag.TAG_INT)) {
                continue;
            }
            int id = entry.getInt("Side");
            if (id < 2 || id > 5) {
                continue;
            }
            Direction side = Direction.from3DDataValue(id);
            if (!sidedFilters.containsKey(side) && validDirections.test(side)) {
                var slot = new FilteringBehaviour(tunnel, behaviour.getSlotPositioning());
                sidedFilters.put(side, filterFactory.apply(side, slot));
            }
        }
    }
}
