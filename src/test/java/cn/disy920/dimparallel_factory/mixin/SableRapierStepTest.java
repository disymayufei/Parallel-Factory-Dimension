package cn.disy920.dimparallel_factory.mixin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SableRapierStepTest {
    private static final int NATIVE_STATIC = Opcodes.ACC_NATIVE | Opcodes.ACC_STATIC;
    private static final String MIXIN = "cn.disy920.dimparallel_factory.mixin.SableRapierStepMixin";
    private static final String TARGET = "dev.ryanhcode.sable.physics.impl.rapier.Rapier3D";

    @Test
    void synchronizesSharedRapierNativeEntriesIncludingPreviouslyPatchedStep() {
        var target = new ClassNode();
        var step = new MethodNode(NATIVE_STATIC | Opcodes.ACC_SYNCHRONIZED, "step", "(JD)V", null, null);
        var create = new MethodNode(NATIVE_STATIC | Opcodes.ACC_PRIVATE, "newVoxelCollider", "(DDDZLjava/lang/Object;)I", null, null);
        var change = new MethodNode(NATIVE_STATIC, "changeBlock", "(JIIII)V", null, null);
        var chunk = new MethodNode(NATIVE_STATIC, "addChunk", "(JIII[IZI)V", null, null);
        var helper = new MethodNode(Opcodes.ACC_STATIC, "loadLibrary", "()V", null, null);
        target.methods.add(step);
        target.methods.add(create);
        target.methods.add(change);
        target.methods.add(chunk);
        target.methods.add(helper);

        var plugin = new DimParallelMixinPlugin();
        plugin.postApply(TARGET, target, MIXIN, null);
        assertEquals(NATIVE_STATIC | Opcodes.ACC_SYNCHRONIZED, step.access);
        plugin.postApply(TARGET, target, MIXIN, null);
        assertEquals(NATIVE_STATIC | Opcodes.ACC_SYNCHRONIZED, step.access);
        assertEquals(NATIVE_STATIC | Opcodes.ACC_SYNCHRONIZED | Opcodes.ACC_PRIVATE, create.access);
        assertEquals(NATIVE_STATIC | Opcodes.ACC_SYNCHRONIZED, change.access);
        assertEquals(NATIVE_STATIC | Opcodes.ACC_SYNCHRONIZED, chunk.access);
        assertEquals(Opcodes.ACC_STATIC, helper.access);
    }
}
