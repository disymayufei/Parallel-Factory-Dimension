package cn.disy920.dimparallel_factory.mixin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SableRapierStepTest {
    private static final int NATIVE_STATIC = Opcodes.ACC_NATIVE | Opcodes.ACC_STATIC;
    private static final String MIXIN = "cn.disy920.dimparallel_factory.mixin.SableRapierStepMixin";
    private static final String TARGET = "dev.ryanhcode.sable.physics.impl.rapier.Rapier3D";
    private static final String POS = "Lnet/minecraft/core/BlockPos;";
    private static final String RESULT = "Lorg/joml/Vector3d;D)Ldev/ryanhcode/sable/api/physics/callback/BlockSubLevelCollisionCallback$CollisionResult;";

    @Test
    void publishesSableContextToHelpersAndKeepsTheConcreteMaterialDescriptor() {
        var plugin = new DimParallelMixinPlugin();
        int flags = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC;
        var system = new ClassNode();
        system.name = "dev/ryanhcode/sable/sublevel/system/SubLevelPhysicsSystem";
        system.fields.add(new FieldNode(flags, "IN_PHYSICS_STEP", "Z", null, null));
        system.fields.add(new FieldNode(flags, "currentlySteppingSystem", "L" + system.name + ";", null, null));
        var materials = new ClassNode();
        materials.name = "dev/ryanhcode/sable/physics/config/FloatingBlockMaterialDataHandler";
        materials.fields.add(new FieldNode(flags, "allMaterials", "Ljava/util/HashMap;", null, null));
        for (int n = 0; n < 2; n++) {
            plugin.postApply(system.name, system, "test.SableStepScopeMixin", null);
            plugin.postApply(materials.name, materials, "test.SableMaterialTableMixin", null);
        }
        system.fields.forEach(field -> assertEquals(flags | Opcodes.ACC_VOLATILE, field.access));
        var table = materials.fields.getFirst();
        assertEquals("Ljava/util/HashMap;", table.desc);
        assertEquals(flags | Opcodes.ACC_VOLATILE, table.access);
        table.access = flags | Opcodes.ACC_FINAL;
        assertThrows(IllegalStateException.class, () ->
            plugin.postApply(materials.name, materials, "test.SableMaterialTableMixin", null));
    }

    @Test
    void legacyWalkwayKeepsTheHitPositionAndSkipsTheOtherBlock() {
        var target = new ClassNode();
        target.name = "rbasamoyai/escalated/compat/sable/WalkwayBlockCallback";
        var old = new MethodNode(Opcodes.ACC_PUBLIC, "sable$onCollision", "(" + POS + RESULT, null, null);
        target.methods.add(old);
        var plugin = new DimParallelMixinPlugin();
        for (int i = 0; i < 2; i++) {
            plugin.postApply(target.name.replace('/', '.'), target, "test.SableBeltCollisionMixin", null);
        }
        assertEquals(2, target.methods.size());
        var bridge = target.methods.getLast();
        assertEquals("(" + POS + POS + RESULT, bridge.desc);
        assertEquals(1, ((VarInsnNode)bridge.instructions.get(1)).var);
        assertEquals(3, ((VarInsnNode)bridge.instructions.get(2)).var);
        assertEquals(4, ((VarInsnNode)bridge.instructions.get(3)).var);
        assertEquals(Opcodes.ACC_PUBLIC, old.access);
    }

    @Test
    void modernShellKeepsItsOwnImplementationAndSerializesFuzeUpdates() {
        var target = new ClassNode();
        target.name = "rbasamoyai/createbigcannons/compat/sable/ShellSubLevelImpactCallback";
        var hit = new MethodNode(Opcodes.ACC_PUBLIC, "sable$onCollision", "(" + POS + POS + RESULT, null, null);
        target.methods.add(hit);
        new DimParallelMixinPlugin().postApply(target.name.replace('/', '.'), target, "test.SableShellCollisionMixin", null);
        assertEquals(1, target.methods.size());
        assertEquals(Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNCHRONIZED, hit.access);
    }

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
