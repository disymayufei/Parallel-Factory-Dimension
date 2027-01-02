package cn.disy920.dimparallel_factory.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

// The version-checked post-apply hook installs method locals for each of these targets.
@Pseudo
@Mixin(targets = {
    "dev.ryanhcode.offroad.content.blocks.borehead_bearing.BoreheadBearingBlockEntity",
    "dev.ryanhcode.offroad.content.blocks.borehead_bearing.BoreheadBearingBlock"
}, remap = false)
abstract class OffroadCursorMixin {}

@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.index.SimBlockMovementChecks", remap = false)
abstract class SimulatedAssemblyScratchMixin {}

@Pseudo
@Mixin(targets = {
    "dev.eriksonn.aeronautics.content.blocks.hot_air.balloon.ServerBalloon",
    "dev.eriksonn.aeronautics.content.blocks.propeller.behaviour.PropellerActorBehaviour"
}, remap = false)
abstract class AeronauticsScratchMixin {}
