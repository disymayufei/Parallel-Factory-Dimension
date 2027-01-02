package cn.disy920.dimparallel_factory.core;

import java.util.HashMap;
import java.util.Set;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Give each call its own scratch objects, including reentrant assembly and nested block updates. */
public final class SableMachinePatches {
    private SableMachinePatches() {}

    public static void apply(ClassNode target) {
        switch (target.name) {
            case "dev/ryanhcode/offroad/content/blocks/borehead_bearing/BoreheadBearingBlockEntity" ->
                localize(target, Set.of("updateMiningBlocks"),
                    Set.of("TEMP_CURSOR", "TEMP_BOUNDING_BOX_INT", "TEMP_BOUNDING_BOX_DOUBLE", "TEMP_POSITION"));
            case "dev/ryanhcode/offroad/content/blocks/borehead_bearing/BoreheadBearingBlock" ->
                localize(target, Set.of("lambda$static$0"), Set.of("TEMP_POSITIONS"));
            case "dev/simulated_team/simulated/index/SimBlockMovementChecks" ->
                localize(target, Set.of("registerDefaultAdditionalBlocks"), Set.of("TEMP_DEFAULT_POSITIONS"));
            case "dev/simulated_team/simulated/content/blocks/redstone_magnet/RedstoneMagnetBlockEntity$MagnetParticleEmitter" -> {
                localize(target, Set.of("rk4"), Set.of("k1", "k2", "k3", "k4", "posTemp"));
                localize(target, Set.of("getField"), Set.of("relativePos", "moment", "currentField"));
            }
            case "dev/eriksonn/aeronautics/content/blocks/hot_air/balloon/ServerBalloon" ->
                localize(target, Set.of("onRebuilt", "onHotAirAdded", "onHotAirRemoved"), Set.of("POSITION_TEMP"));
            case "dev/eriksonn/aeronautics/content/blocks/propeller/behaviour/PropellerActorBehaviour" ->
                localize(target, Set.of("pushEntities"),
                    Set.of("STORED_MUT_POS", "STORED_TRANSFORMED_THRUST", "TEMP_CLIP_START", "TEMP_CLIP_END"));
            default -> throw new IllegalArgumentException(target.name);
        }
    }

    // Replace reads only in the server paths above. Keep the public ABI and the original class
    // initializer intact. The assembly methods return an Iterable consumed after their lock exits.
    private static void localize(ClassNode target, Set<String> methods, Set<String> fields) {
        var remaining = new java.util.HashSet<>(methods);
        for (var method : target.methods) {
            if (!methods.contains(method.name)) {
                continue;
            }
            var slots = new HashMap<String, Integer>();
            var init = new InsnList();
            for (var insn : method.instructions.toArray()) {
                if (!(insn instanceof FieldInsnNode field) || insn.getOpcode() != Opcodes.GETSTATIC
                        || !target.name.equals(field.owner) || !fields.contains(field.name)) {
                    continue;
                }
                var index = slots.get(field.name);
                if (index == null) {
                    String type = switch (field.desc) {
                        case "Ljava/util/List;" -> "java/util/ArrayList";
                        case "Lit/unimi/dsi/fastutil/objects/ObjectList;" -> "it/unimi/dsi/fastutil/objects/ObjectArrayList";
                        case "Lorg/joml/Vector3d;", "Lnet/minecraft/core/BlockPos$MutableBlockPos;",
                             "Ldev/ryanhcode/sable/companion/math/BoundingBox3d;",
                             "Ldev/ryanhcode/sable/companion/math/BoundingBox3i;" -> field.desc.substring(1, field.desc.length() - 1);
                        default -> throw new IllegalStateException("Unexpected scratch type " + field.desc);
                    };
                    index = method.maxLocals++;
                    slots.put(field.name, index);
                    init.add(new TypeInsnNode(Opcodes.NEW, type));
                    init.add(new InsnNode(Opcodes.DUP));
                    init.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, type, "<init>", "()V", false));
                    init.add(new VarInsnNode(Opcodes.ASTORE, index));
                }
                method.instructions.set(field, new VarInsnNode(Opcodes.ALOAD, index));
            }
            if (!slots.keySet().equals(fields)) {
                throw new IllegalStateException("Unexpected scratch fields in " + target.name + "." + method.name + method.desc);
            }
            method.instructions.insert(init);
            method.maxStack = Math.max(method.maxStack, 2);
            remaining.remove(method.name);
        }
        if (!remaining.isEmpty()) {
            throw new IllegalStateException("Missing methods in " + target.name + " " + remaining);
        }
    }
}
