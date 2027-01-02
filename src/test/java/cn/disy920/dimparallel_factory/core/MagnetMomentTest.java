package cn.disy920.dimparallel_factory.core;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class MagnetMomentTest {
    @Test
    void rotatingOneCopyCannotChangeAnotherEmittersField() {
        var cached = new MagnetMoment(4L, null, 15, 2, 1, -3);
        var first = new Vector3d();
        assertSame(first, cached.copyTo(first));
        first.rotateY(1.0);
        assertEquals(new Vector3d(2, 1, -3), cached.copyTo(new Vector3d()));
    }

    @Test
    void signalAndTickArePartOfTheKey() {
        var cached = new MagnetMoment(4L, null, 15, 2, 1, -3);
        assertTrue(cached.matches(4L, null, 15));
        assertFalse(cached.matches(5L, null, 15));
        assertFalse(cached.matches(4L, null, 7));
    }
}
