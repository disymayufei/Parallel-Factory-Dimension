package clock;

import java.lang.management.ManagementFactory;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

/** Test-only verifier. Invoke inside the guarded, disposable NeoForge solver scene. */
final class NativeAccessAudit {
    private NativeAccessAudit() {}

    static void verify(int tick) {
        try {
            var bridge = Class.forName("dev.ryanhcode.sable.physics.impl.rapier.Rapier3D");
            var names = new TreeSet<String>();
            int count = 0;
            for (var method : bridge.getDeclaredMethods()) {
                int flags = method.getModifiers();
                if (!Modifier.isNative(flags)) {
                    continue;
                }
                if (!Modifier.isStatic(flags) || !Modifier.isSynchronized(flags)) {
                    throw new AssertionError("Unprotected entry " + method);
                }
                names.add(method.getName());
                count++;
            }
            var required = List.of("step", "newVoxelCollider", "changeBlock", "tryReadBodyMotion",
                    "removeOwnedChunk", "readBodyStatesBatch", "createVoxelMaterial");
            if (!names.containsAll(required)) {
                throw new AssertionError("Missing methods, found " + names);
            }
            var mx = ManagementFactory.getThreadMXBean();
            long[] deadlocks = mx.findDeadlockedThreads();
            if (deadlocks != null) {
                throw new AssertionError(Arrays.toString(mx.getThreadInfo(deadlocks, true, true)));
            }
            ClockProbe.log("NATIVE_AUDIT tick=" + tick + " static_synchronized=" + count
                    + " java_deadlocks=0 methods=" + names);
        } catch (ClassNotFoundException ex) {
            throw new AssertionError(ex);
        }
    }
}
