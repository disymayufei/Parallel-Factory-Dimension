package cn.disy920.dimparallel_factory.core;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BioTechTableTest {
    private static List<String> wrappers(String target, String... fields) {
        var cls = new ClassNode();
        cls.name = "com/nobodiiiii/createbiotech/content/" + target;
        var init = new MethodNode(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
        cls.methods.add(init);
        for (var field : fields) {
            init.instructions.add(new FieldInsnNode(Opcodes.PUTSTATIC, cls.name, field, "Ljava/util/Map;"));
        }
        var calls = new ArrayList<String>();
        int applied = SharedTablePatches.apply(cls);
        for (var node : init.instructions) {
            if (node instanceof MethodInsnNode call) {
                calls.add(call.name);
                assertEquals("(Ljava/util/Map;)Ljava/util/Map;", call.desc);
            }
        }
        assertEquals(applied, calls.size());
        return calls;
    }

    @Test
    void onlyLiveTraversalsSwitchToConcurrentMaps() {
        assertEquals(List.of("concurrentMap"), wrappers("slimemimic/SlimeMimicDeathHandler", "PENDING"));
        assertEquals(List.of("synchronizedMap"), wrappers("slimemimic/SlimeMimicCarriedDrops", "PENDING"));
        assertEquals(List.of("synchronizedMap", "synchronizedMap", "concurrentMap", "synchronizedMap"),
            wrappers("surgery/SurgicalTableSupportManager", "REMOVALS", "SUBJECT_HOLDERS",
                "PENDING_RELEASES", "SPAWN_QUEUES", "UNRELATED"));
        assertEquals(List.of(), wrappers("other/Handler", "PENDING", "PENDING_RELEASES"));
    }
}
