package cn.disy920.dimparallel_factory.core;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Wrap only the value being assigned. Final field writes must remain in their own constructor. */
public final class SingletonQueues {
    private SingletonQueues() {}

    public static void guard(ClassNode owner, String name, String type) {
        boolean fast = type.equals("Object2LongMap");
        String prefix = fast ? "it/unimi/dsi/fastutil/objects/" : "java/util/";
        String desc = "L" + prefix + type + ";";
        int found = 0;
        for (var method : owner.methods) {
            if (!method.name.equals("<init>")) {
                continue;
            }
            for (var insn : method.instructions.toArray()) {
                if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.PUTFIELD
                        && owner.name.equals(field.owner) && name.equals(field.name) && desc.equals(field.desc)) {
                    method.instructions.insertBefore(field, new MethodInsnNode(Opcodes.INVOKESTATIC,
                            prefix + (fast ? "Object2LongMaps" : "Collections"),
                            fast ? "synchronize" : "synchronized" + type, "(" + desc + ")" + desc, false));
                    found++;
                }
            }
        }
        if (found != 1) {
            throw new IllegalStateException("Unexpected initializer count for " + owner.name + "." + name + ": " + found);
        }
    }
}
