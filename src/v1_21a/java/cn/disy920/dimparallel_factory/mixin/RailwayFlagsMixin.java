package cn.disy920.dimparallel_factory.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Targets of the verified Railways handlers, including every reader of these flags. */
@Pseudo
@Mixin(targets = {
    "com.simibubi.create.content.trains.entity.Carriage",
    "com.simibubi.create.content.trains.entity.CarriageContraptionEntity",
    "com.simibubi.create.content.trains.entity.Navigation",
    "com.simibubi.create.content.trains.entity.TravellingPoint",
    "com.simibubi.create.content.trains.signal.SignalPropagator",
    "com.simibubi.create.content.trains.graph.TrackEdge",
    "com.simibubi.create.content.trains.track.TrackBlock",
    "com.railwayteam.railways.content.roller_extensions.TrackReplacePaver",
    "net.minecraft.world.level.ExplosionDamageCalculator",
    "net.minecraft.world.level.EntityBasedExplosionDamageCalculator",
    "net.minecraft.world.entity.projectile.LargeFireball"
}, priority = 1900, remap = false)
abstract class RailwayFlagsMixin {}
