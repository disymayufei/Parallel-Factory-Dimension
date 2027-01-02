package probe.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.kinetics.belt.transport.BeltInventory;
import com.simibubi.create.content.logistics.funnel.FunnelBlockEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import probe.Probe;

@Mixin(value=BeltInventory.class, remap=false)
abstract class BeltProbe {
    @WrapMethod(method="tick")
    private void probe$inventory(Operation<Void> original) {
        long start=System.nanoTime();
        original.call();
        Probe.belt((BeltInventory)(Object)this,(System.nanoTime()-start)/1000);
    }
}

@Mixin(targets="cn.disy920.dimparallel_factory.freight.TerminalEntity", remap=false)
abstract class TerminalProbe {
    @Inject(method="insertItem",at=@At("RETURN"))
    private void probe$insert(int slot, ItemStack input, boolean simulate, CallbackInfoReturnable<ItemStack> result) {
        if(!simulate)Probe.terminal(input,result.getReturnValue());
    }
}

@Mixin(value=FunnelBlockEntity.class, remap=false)
abstract class FunnelProbe {
    @Inject(method="flap",at=@At("HEAD"))
    private void probe$flap(boolean inward, CallbackInfo ci) {
        if(inward) Probe.flap((FunnelBlockEntity)(Object)this);
    }

    @Inject(method="onTransfer",at=@At("HEAD"))
    private void probe$onTransfer(ItemStack what, CallbackInfo ci) {
        Probe.transfer((FunnelBlockEntity)(Object)this, what);
    }
}

@Mixin(targets="cn.disy920.dimparallel_factory.freight.FreightAdmissions",remap=false)
abstract class JournalProbe {
    @Inject(method="admitWithdrawn",at=@At("HEAD"),require=0)
    private void probe$withdraw(java.util.List<?> list,CallbackInfo ci) {
        probe.BufferProbe.verifyWriter(list);
        probe.Faults.withdraw(list.size());
    }

    @Inject(method="admitWithdrawn",at=@At("RETURN"),require=0)
    private void probe$landed(java.util.List<?> list,CallbackInfo ci) {
        probe.Faults.landed();
    }

    @WrapOperation(method={"startSegment","appendGroup"},at=@At(value="INVOKE",target="Ljava/nio/channels/FileChannel;force(Z)V"))
    private void probe$force(java.nio.channels.FileChannel channel,boolean meta,Operation<Void> original)
            throws java.io.IOException {
        original.call(channel,meta);
        probe.Faults.synced();
    }

    @WrapOperation(method="write",at=@At(value="INVOKE",
        target="Lcn/disy920/dimparallel_factory/freight/FreightFrames;write(Ljava/nio/channels/FileChannel;Ljava/nio/ByteBuffer;)V"))
    private static void probe$write(java.nio.channels.FileChannel channel,java.nio.ByteBuffer data,
                                    Operation<Void> original)throws java.io.IOException {
        probe.Faults.beforeWrite(channel,data);
        original.call(channel,data);
    }

    @WrapOperation(method="appendGroup",at=@At(value="INVOKE",
        target="Lcn/disy920/dimparallel_factory/freight/FreightFrames;write(Ljava/nio/channels/FileChannel;Ljava/nio/ByteBuffer;)V"))
    private void probe$rollback(java.nio.channels.FileChannel channel,java.nio.ByteBuffer data,
                                 Operation<Void> original)throws java.io.IOException {
        probe.Faults.beforeRollback();
        original.call(channel,data);
    }
}

@Mixin(ServerLevel.class)
abstract class LevelProbe {
    @WrapOperation(method="tick", at=@At(value="INVOKE", target="Lnet/minecraft/server/level/ServerLevel;tickBlockEntities()V"))
    private void probe$pass(ServerLevel level, Operation<Void> original) {
        long start=System.nanoTime();
        original.call(level);
        Probe.pass(level,(System.nanoTime()-start)/1000);
    }
}
