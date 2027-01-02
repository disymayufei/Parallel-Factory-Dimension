package cn.disy920.dimparallel_factory.core;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import static org.junit.jupiter.api.Assertions.*;

class TickerRemovalPatchTest {
    private static final String ENTITY = "net/minecraft/world/level/block/entity/BlockEntity";

    private static ClassNode bound() {
        var node = new ClassNode();
        node.name = "net/minecraft/world/level/chunk/LevelChunk$BoundTickingBlockEntity";
        node.fields.add(new FieldNode(Opcodes.ACC_FINAL, "blockEntity", "L" + ENTITY + ";", null, null));
        var check = new MethodNode(Opcodes.ACC_PUBLIC, "isRemoved", "()Z", null, null);
        var code = check.instructions;
        code.add(new LabelNode());
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new FieldInsnNode(Opcodes.GETFIELD, node.name, "blockEntity", "L" + ENTITY + ";"));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, ENTITY, "isRemoved", "()Z", false));
        code.add(new InsnNode(Opcodes.IRETURN));
        code.add(new LabelNode());
        node.methods.add(check);
        node.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
            "dimparallel_factory$directMachine", "()L" + ENTITY + ";", null, null));
        return node;
    }

    @Test
    void onlyExposePlainDelegateOnce() {
        var node = bound();
        assertTrue(TickerRemovalPatch.expose(node));
        assertEquals(1, node.interfaces.size());
        assertFalse(TickerRemovalPatch.expose(node));
        assertEquals(1, node.interfaces.size());
    }

    @Test
    void leaveOtherRemovalLogicAlone() {
        var custom = bound();
        custom.methods.getFirst().instructions.insert(new MethodInsnNode(Opcodes.INVOKESTATIC, "other/Mod", "check", "()V", false));
        assertFalse(TickerRemovalPatch.expose(custom));
        assertTrue(custom.interfaces.isEmpty());
        var locking = bound();
        locking.methods.getFirst().access |= Opcodes.ACC_SYNCHRONIZED;
        assertFalse(TickerRemovalPatch.expose(locking));
        var mutable = bound();
        mutable.fields.getFirst().access &= ~Opcodes.ACC_FINAL;
        assertFalse(TickerRemovalPatch.expose(mutable));
        var missing = bound();
        missing.methods.removeLast();
        assertFalse(TickerRemovalPatch.expose(missing));
    }
}
