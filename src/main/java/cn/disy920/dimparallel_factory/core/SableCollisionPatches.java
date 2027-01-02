package cn.disy920.dimparallel_factory.core;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/** Sable 2 adds the other contact position after the hit position. Older callbacks need only the first. */
public final class SableCollisionPatches {
    private static final String NAME = "sable$onCollision";
    private static final String POS = "Lnet/minecraft/core/BlockPos;";
    private static final String REST = "Lorg/joml/Vector3d;D)Ldev/ryanhcode/sable/api/physics/callback/BlockSubLevelCollisionCallback$CollisionResult;";
    private static final String LEGACY = "(" + POS + REST;
    private static final String CURRENT = "(" + POS + POS + REST;

    private SableCollisionPatches() {}

    public static void apply(ClassNode target, boolean shell) {
        boolean legacy = false;
        boolean current = false;
        for (var method : target.methods) {
            if (!NAME.equals(method.name) || !(LEGACY.equals(method.desc) || CURRENT.equals(method.desc))) {
                continue;
            }
            if (shell) {
                // CBC's singleton does a read/modify/write of the fuze and draws from the level RNG.
                // Native helpers can run concurrently even when the outer step is serialized.
                method.access |= Opcodes.ACC_SYNCHRONIZED;
            }
            legacy |= LEGACY.equals(method.desc);
            current |= CURRENT.equals(method.desc);
        }
        if (!legacy || current) {
            return;
        }
        var bridge = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE, NAME, CURRENT, null, null);
        bridge.visitVarInsn(Opcodes.ALOAD, 0);
        bridge.visitVarInsn(Opcodes.ALOAD, 1);
        bridge.visitVarInsn(Opcodes.ALOAD, 3);
        bridge.visitVarInsn(Opcodes.DLOAD, 4);
        bridge.visitMethodInsn(Opcodes.INVOKEVIRTUAL, target.name, NAME, LEGACY, false);
        bridge.visitInsn(Opcodes.ARETURN);
        bridge.visitMaxs(5, 6);
        target.methods.add(bridge);
    }
}
