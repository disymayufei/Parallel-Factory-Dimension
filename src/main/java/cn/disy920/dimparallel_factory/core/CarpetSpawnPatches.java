package cn.disy920.dimparallel_factory.core;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;

/** Carpet's injection methods are merged into vanilla classes before postApply.
 * Only replace accesses to the two per-cycle slots and the shared counters. */
public final class CarpetSpawnPatches {
    private static final String REPORTER = "carpet/utils/SpawnReporter";
    private static final String COUNTERS = "it/unimi/dsi/fastutil/objects/Object2LongOpenHashMap";
    private static final String TABLES = "cn/disy920/dimparallel_factory/core/ConcurrentTables";

    private CarpetSpawnPatches() {}

    public static int apply(ClassNode target) {
        int changes = 0;
        for (var method : target.methods) {
            if (target.name.equals(REPORTER) && switch (method.name) {
                case "dimparallel_factory$getCounts", "dimparallel_factory$setCounts",
                     "dimparallel_factory$getFirst", "dimparallel_factory$setFirst" -> true;
                default -> false;
            }) {
                // Mixin requires injected static methods to be private during merge.
                method.access = (method.access & ~Opcodes.ACC_PRIVATE) | Opcodes.ACC_PUBLIC;
            }
            if (method.name.startsWith("dimparallel_factory$") || method.name.equals("<clinit>")) {
                continue;
            }
            boolean chunks = false;
            boolean add = false;
            for (var insn : method.instructions.toArray()) {
                if (insn instanceof FieldInsnNode field && field.owner.equals(REPORTER)) {
                    String slot = switch (field.name) {
                        case "local_spawns" -> "Counts";
                        case "first_chunk_marker" -> "First";
                        default -> null;
                    };
                    if (slot != null) {
                        boolean read = field.getOpcode() == Opcodes.GETSTATIC;
                        method.instructions.set(field, new MethodInsnNode(Opcodes.INVOKESTATIC, REPORTER,
                            "dimparallel_factory$" + (read ? "get" : "set") + slot,
                            read ? "()" + field.desc : "(" + field.desc + ")V", false));
                        changes++;
                    } else if (field.name.equals("chunkCounts")) {
                        chunks = true;
                    } else if (field.desc.equals("L" + COUNTERS + ";") && !target.name.equals(REPORTER)) {
                        add = true;
                    }
                } else if (insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKEVIRTUAL) {
                    if (chunks && call.owner.equals("java/util/HashMap")
                            && (call.name.equals("get") || call.name.equals("put") || call.name.equals("getOrDefault"))) {
                        method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, TABLES, call.name,
                            "(Ljava/util/Map;" + call.desc.substring(1), false));
                        chunks = false;
                        changes++;
                    } else if (add && call.owner.equals(COUNTERS) && call.name.equals("addTo")
                            && call.desc.equals("(Ljava/lang/Object;J)J")) {
                        method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, TABLES, "addTo",
                            "(L" + COUNTERS + ";Ljava/lang/Object;J)J", false));
                        add = false;
                        changes++;
                    }
                }
            }
        }
        return changes;
    }
}
