package cn.disy920.dimparallel_factory.core;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Redirect single-slot static scratch fields in merged handlers. Never redirect class initialization. */
public final class CallStatePatches {
    private static final String HOLDER = "cn/disy920/dimparallel_factory/core/PatternLoad";

    private CallStatePatches() {}

    public static int patterns(ClassNode target) {
        return redirect(target, HOLDER, f -> f.owner.equals(target.name)
            && (f.name.equals("lastThreadStack") && f.desc.equals("Lnet/minecraft/world/item/ItemStack;")
                || f.name.equals("lastThreadStructureTemplate")
                && f.desc.equals("Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate;")));
    }

    public static int railways(ClassNode target) {
        return redirect(target, "cn/disy920/dimparallel_factory/core/RailwayFlags", f -> switch (f.owner) {
            case "com/railwayteam/railways/util/MixinVariables" -> switch (f.name) {
                case "signalPropagatorCallDepth", "navigationCallDepth" -> f.desc.equals("I");
                case "trackEdgeTemporarilyFlipped", "trackEdgeCarriageTravelling",
                     "temporarilySkipSwitches", "largeGhastFireballExplosion" -> f.desc.equals("Z");
                default -> false;
            };
            case "com/railwayteam/railways/content/roller_extensions/TrackReplacePaver" ->
                f.name.equals("tickInstantly") && f.desc.equals("Z");
            default -> false;
        });
    }

    private static int redirect(ClassNode target, String holder, java.util.function.Predicate<FieldInsnNode> match) {
        int changes = 0;
        for (var method : target.methods) {
            if (method.name.equals("<clinit>")) {
                continue;
            }
            var code = method.instructions;
            for (var node : code.toArray()) {
                if (!(node instanceof FieldInsnNode f) || !match.test(f)
                        || (f.getOpcode() != Opcodes.GETSTATIC && f.getOpcode() != Opcodes.PUTSTATIC)) {
                    continue;
                }
                code.insertBefore(f, new MethodInsnNode(Opcodes.INVOKESTATIC, holder, "current", "()L" + holder + ";", false));
                boolean read = f.getOpcode() == Opcodes.GETSTATIC;
                if (!read) {
                    code.insertBefore(f, new InsnNode(Opcodes.SWAP));
                    method.maxStack++;
                }
                code.set(f, new FieldInsnNode(read ? Opcodes.GETFIELD : Opcodes.PUTFIELD, holder, f.name, f.desc));
                changes++;
            }
        }
        return changes;
    }
}
