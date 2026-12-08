package cn.disy920.dimparallel_factory.mixin;

import com.simibubi.create.content.logistics.stockTicker.StockTickerBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = StockTickerBlockEntity.class, remap = false)
public interface CreateTickerAddressAccessor {
    @Accessor("previouslyUsedAddress")
    void dimparallel_factory$setAddress(String address);
}
