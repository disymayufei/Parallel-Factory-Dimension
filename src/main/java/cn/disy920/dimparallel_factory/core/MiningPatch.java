package cn.disy920.dimparallel_factory.core;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Keeps the optional ItemCollector and Architectury types out of the core mod's signatures. */
public final class MiningPatch implements Opcodes {
    private static final String SCOPE = "cn/disy920/dimparallel_factory/core/MiningScope";
    private static final String TYPE = "L" + SCOPE + ";";
    private static final String OBJECT = "Ljava/lang/Object;";

    private MiningPatch() {}

    public static void apply(ClassNode target) {
        int guards = 0;
        int fields = 0;
        int wrapped = 0;
        for (var method : target.methods) {
            boolean join = method.name.equals("entityJoinedWorld");
            if (!join && !method.name.equals("blockBroken")) {
                continue;
            }
            var code = method.instructions;
            for (var node : code.toArray()) {
                if (!(node instanceof FieldInsnNode f) || !target.name.equals(f.owner)) {
                    continue;
                }
                boolean items = f.name.equals("tempBlockDropsList")
                        && f.desc.equals("Ldev/ftb/mods/ftbultimine/api/util/ItemCollector;");
                boolean flag = f.name.equals("isBreakingBlock") && f.desc.equals("Z");
                if (!items && !flag && !(f.name.equals("tempBlockDroppedXp") && f.desc.equals("I"))) {
                    continue;
                }
                if (join && flag) {
                    code.insertBefore(f, new VarInsnNode(ALOAD, 2));
                    code.set(f, call("collects", "(" + OBJECT + OBJECT + ")Z"));
                    guards++;
                    continue;
                }
                boolean write = f.getOpcode() == PUTFIELD;
                if (write) {
                    code.insertBefore(f, new InsnNode(SWAP));
                }
                code.insertBefore(f, call("current", "(" + OBJECT + ")" + TYPE));
                if (write) {
                    code.insertBefore(f, new InsnNode(SWAP));
                } else if (items) {
                    code.insert(f, new TypeInsnNode(CHECKCAST, f.desc.substring(1, f.desc.length() - 1)));
                }
                code.set(f, new FieldInsnNode(f.getOpcode(), SCOPE, f.name, items ? OBJECT : f.desc));
                fields++;
            }
            method.maxStack++;
            if (!join) {
                wrap(method);
                wrapped++;
            }
        }
        if (fields != 11 || guards != 2 || wrapped != 1) {
            throw new IllegalStateException("Unexpected Ultimine capture layout " + fields + "/" + guards + "/" + wrapped);
        }
    }

    private static MethodInsnNode call(String name, String desc) {
        return new MethodInsnNode(INVOKESTATIC, SCOPE, name, desc, false);
    }

    // Save the previous frame even on a nested attempt which the original recursion guard rejects.
    private static void wrap(MethodNode method) {
        var code = method.instructions;
        int slot = method.maxLocals++;
        var start = new LabelNode();
        var end = new LabelNode();
        var begin = new InsnList();
        begin.add(new VarInsnNode(ALOAD, 1));
        begin.add(call("enter", "(" + OBJECT + ")" + TYPE));
        begin.add(new VarInsnNode(ASTORE, slot));
        begin.add(start);
        code.insert(begin);
        for (var node : code.toArray()) {
            if (node.getOpcode() == ARETURN) {
                code.insertBefore(node, new VarInsnNode(ALOAD, slot));
                code.insertBefore(node, call("leave", "(" + TYPE + ")V"));
            }
        }
        code.add(end);
        code.add(new VarInsnNode(ALOAD, slot));
        code.add(call("leave", "(" + TYPE + ")V"));
        code.add(new InsnNode(ATHROW));
        method.tryCatchBlocks.add(new TryCatchBlockNode(start, end, end, null));
    }
}
