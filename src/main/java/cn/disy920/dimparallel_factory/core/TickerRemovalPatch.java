package cn.disy920.dimparallel_factory.core;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Leave non-vanilla removal logic on the original virtual dispatch path. */
public final class TickerRemovalPatch {
    private static final String TYPE = "net/minecraft/world/level/block/entity/BlockEntity";
    private static final String TARGET = "net/minecraft/world/level/chunk/LevelChunk$BoundTickingBlockEntity";
    private static final String VIEW = "cn/disy920/dimparallel_factory/core/BoundMachine";

    private TickerRemovalPatch() {}

    private static AbstractInsnNode code(AbstractInsnNode next) {
        while (next != null && next.getOpcode() < 0) {
            next = next.getNext();
        }
        return next;
    }

    public static boolean expose(ClassNode target) {
        if (!TARGET.equals(target.name) || target.interfaces.contains(VIEW)
                || target.fields.stream().noneMatch(f -> f.name.equals("blockEntity") && f.desc.equals("L" + TYPE + ";")
                    && (f.access & (Opcodes.ACC_FINAL | Opcodes.ACC_STATIC)) == Opcodes.ACC_FINAL)
                || target.methods.stream().noneMatch(m -> m.name.equals("dimparallel_factory$directMachine")
                    && m.desc.equals("()L" + TYPE + ";") && (m.access & Opcodes.ACC_PUBLIC) != 0)) {
            return false;
        }
        for (var method : target.methods) {
            if (!method.name.equals("isRemoved") || !method.desc.equals("()Z")
                    || (method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_SYNCHRONIZED)) != 0
                    || !method.tryCatchBlocks.isEmpty()) {
                continue;
            }
            if (code(method.instructions.getFirst()) instanceof VarInsnNode self
                    && self.getOpcode() == Opcodes.ALOAD && self.var == 0
                    && code(self.getNext()) instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETFIELD
                    && field.owner.equals(TARGET) && field.name.equals("blockEntity") && field.desc.equals("L" + TYPE + ";")
                    && code(field.getNext()) instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKEVIRTUAL
                    && call.owner.equals(TYPE) && call.name.equals("isRemoved") && call.desc.equals("()Z")) {
                var end = code(call.getNext());
                if (end != null && end.getOpcode() == Opcodes.IRETURN && code(end.getNext()) == null) {
                    target.interfaces.add(VIEW);
                    return true;
                }
            }
        }
        return false;
    }
}
