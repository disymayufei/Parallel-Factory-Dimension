package cn.disy920.dimparallel_factory.core;

import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;

/** Unrotated, visual-only moment. Simulated rotates the returned vector in place. */
public record MagnetMoment(long tick, BlockState state, int signal, double x, double y, double z) {
    public boolean matches(long now, BlockState current, int strength) {
        return tick == now && state == current && signal == strength;
    }

    public Vector3d copyTo(Vector3d target) {
        return target.set(x, y, z);
    }
}
