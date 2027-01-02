package cn.disy920.dimparallel_factory.core;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Match only the two consecutive lookups of the same key emitted by LazyTick.
 * Never lock the actual crafting operation or the subsequent ItemStack.copy(). */
public final class CrafterLookupPatch {
    private CrafterLookupPatch() {}

    private static boolean cache(AbstractInsnNode node) {
        return node instanceof FieldInsnNode f && f.getOpcode() == Opcodes.GETSTATIC
            && f.owner.equals("net/pinkcats/createlazytick/helper/RecipeCacheTool")
            && f.name.equals("CrafterRecipeCache") && f.desc.equals("Ljava/util/Map;");
    }

    public static int apply(ClassNode target) {
        for (var method : target.methods) {
            if (!method.name.contains("lazytick$checkCache")) {
                continue;
            }
            var code = method.instructions;
            var ops = java.util.Arrays.stream(code.toArray()).filter(n -> n.getOpcode() >= 0).toList();
            for (int i = 0; i + 6 < ops.size(); i++) {
                if (!cache(ops.get(i)) || !(ops.get(i + 1) instanceof VarInsnNode key) || key.getOpcode() != Opcodes.ALOAD
                        || !(ops.get(i + 2) instanceof MethodInsnNode has) || !has.owner.equals("java/util/Map")
                        || !has.name.equals("containsKey") || !has.desc.equals("(Ljava/lang/Object;)Z")
                        || !(ops.get(i + 3) instanceof JumpInsnNode miss) || miss.getOpcode() != Opcodes.IFEQ
                        || !cache(ops.get(i + 4)) || !(ops.get(i + 5) instanceof VarInsnNode same)
                        || same.getOpcode() != Opcodes.ALOAD || key.var != same.var
                        || !(ops.get(i + 6) instanceof MethodInsnNode get) || !get.owner.equals("java/util/Map")
                        || !get.name.equals("get") || !get.desc.equals("(Ljava/lang/Object;)Ljava/lang/Object;")) {
                    continue;
                }
                int slot = method.maxLocals++;
                code.set(has, new MethodInsnNode(Opcodes.INVOKESTATIC,
                    "cn/disy920/dimparallel_factory/core/ConcurrentTables", "recipeEntry",
                    "(Ljava/util/Map;Ljava/lang/Object;)[Ljava/lang/Object;", false));
                code.insertBefore(miss, new InsnNode(Opcodes.DUP));
                code.insertBefore(miss, new VarInsnNode(Opcodes.ASTORE, slot));
                miss.setOpcode(Opcodes.IFNULL);
                code.set(ops.get(i + 4), new VarInsnNode(Opcodes.ALOAD, slot));
                code.set(same, new InsnNode(Opcodes.ICONST_0));
                code.set(get, new InsnNode(Opcodes.AALOAD));
                return 1;
            }
        }
        return 0;
    }
}
