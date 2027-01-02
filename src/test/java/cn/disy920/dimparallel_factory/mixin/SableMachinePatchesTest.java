package cn.disy920.dimparallel_factory.mixin;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SableMachinePatchesTest {
    private static final String TARGET = "dev/simulated_team/simulated/index/SimBlockMovementChecks";
    private static final String METHOD = "registerDefaultAdditionalBlocks";
    private static final String FIELD = "TEMP_DEFAULT_POSITIONS";
    private static final String LIST = "Ljava/util/List;";

    private static ClassNode movementCheck() {
        var target = new ClassNode();
        target.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, TARGET, null, "java/lang/Object", null);
        var method = new MethodNode(Opcodes.ACC_STATIC | Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNCHRONIZED,
            METHOD, "(Ljava/lang/Object;)Ljava/util/List;", null, null);
        method.visitFieldInsn(Opcodes.GETSTATIC, TARGET, FIELD, LIST);
        method.visitVarInsn(Opcodes.ALOAD, 0);
        method.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "add", "(Ljava/lang/Object;)Z", true);
        method.visitInsn(Opcodes.POP);
        method.visitFieldInsn(Opcodes.GETSTATIC, TARGET, FIELD, LIST);
        method.visitInsn(Opcodes.ARETURN);
        method.visitMaxs(2, 1);
        target.methods.add(method);
        return target;
    }

    private static void apply(ClassNode target) {
        new DimParallelMixinPlugin().postApply(TARGET.replace('/', '.'), target, "test.SimulatedAssemblyScratchMixin", null);
    }

    @Test
    void returnedPositionsBelongToOneInvocationEvenAfterTheMonitorIsReleased() throws Exception {
        var target = movementCheck();
        apply(target);
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        target.accept(writer);
        var bytes = writer.toByteArray();
        var type = new ClassLoader() {
            Class<?> loadCheck() {
                return defineClass(null, bytes, 0, bytes.length);
            }
        }.loadCheck();
        var check = type.getMethod(METHOD, Object.class);
        var first = check.invoke(null, "ship-a");
        var second = check.invoke(null, "ship-b");
        assertNotSame(first, second);
        assertEquals(List.of("ship-a"), first);
        assertEquals(List.of("ship-b"), second);
    }

    @Test
    void unexpectedAddonLayoutCannotSilentlyReuseAStaticList() {
        var target = movementCheck();
        target.methods.getFirst().name = "otherMethod";
        assertThrows(IllegalStateException.class, () -> apply(target));
        var differentType = movementCheck();
        ((FieldInsnNode)differentType.methods.getFirst().instructions.getFirst()).desc = "Ljava/util/Deque;";
        assertThrows(IllegalStateException.class, () -> apply(differentType));
    }

    @Test
    void magnetVectorSlotsAreLocalAndDistinctEvenWhenReadTwice() {
        var target = new ClassNode();
        target.name = "dev/simulated_team/simulated/content/blocks/redstone_magnet/RedstoneMagnetBlockEntity$MagnetParticleEmitter";
        for (String name : List.of("rk4", "getField")) {
            var method = new MethodNode(0, name, "(Lorg/joml/Vector3d;Lorg/joml/Vector3d;)V", null, null);
            var names = name.equals("rk4") ? List.of("k1", "k2", "k3", "k4", "posTemp")
                : List.of("relativePos", "moment", "currentField");
            for (String field : names) {
                for (int i = 0; i < 2; i++) {
                    method.visitFieldInsn(Opcodes.GETSTATIC, target.name, field, "Lorg/joml/Vector3d;");
                    method.visitInsn(Opcodes.POP);
                }
            }
            method.visitInsn(Opcodes.RETURN);
            method.visitMaxs(1, 3);
            target.methods.add(method);
        }
        new DimParallelMixinPlugin().postApply(target.name.replace('/', '.'), target, "test.SimulatedMagnetScratchMixin", null);
        for (var method : target.methods) {
            var loads = new java.util.HashMap<Integer, Integer>();
            for (var op : method.instructions) {
                assertTrue(op.getOpcode() != Opcodes.GETSTATIC);
                if (op instanceof org.objectweb.asm.tree.VarInsnNode load && op.getOpcode() == Opcodes.ALOAD) {
                    assertTrue(load.var >= 3);
                    loads.merge(load.var, 1, Integer::sum);
                }
            }
            assertEquals(method.name.equals("rk4") ? 5 : 3, loads.size());
            assertTrue(loads.values().stream().allMatch(n -> n == 2));
        }
    }
}
