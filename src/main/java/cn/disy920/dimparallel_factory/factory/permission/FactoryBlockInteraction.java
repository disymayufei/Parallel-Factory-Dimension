/*
 * Parallel Factory Dimension
 * 方块和物品的交互分类移植自 Enclosure。
 * 上游项目：Enclosure 0.4.8.1, https://github.com/disymayufei/Enclosure/tree/1541dac
 * 上游版权声明：Copyright (c) 2022-2024, zly2006 & contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 * This port is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free
 * Software Foundation, version 3 only.
 *
 * This port is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for
 * more details.
 *
 * You should have received a copy of the GNU General Public License along
 * with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package cn.disy920.dimparallel_factory.factory.permission;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PotionItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.item.MinecartItem;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 将已知的方块和物品交互映射到独立的权限项。
 * 权限分类移植自 Enclosure 0.4.8.1；本移植版的许可与署名见 META-INF/LICENSING.md。
 */
public final class FactoryBlockInteraction {
    private FactoryBlockInteraction() {}

    public static Set<String> required(BlockState state, ItemStack stack, boolean opensMenu) {
        Set<String> required = new HashSet<>();
        Block block = state.getBlock();
        Item item = stack.getItem();
        if (block instanceof cn.disy920.dimparallel_factory.freight.FreightTerminal && item instanceof cn.disy920.dimparallel_factory.freight.EntanglementChain) {
            return Set.of("bind_terminal");
        }
        if (block instanceof DoorBlock || block instanceof FenceGateBlock || block instanceof TrapDoorBlock) {
            required.add("door");
        }
        if (block instanceof ButtonBlock || block == Blocks.LEVER || block == Blocks.DAYLIGHT_DETECTOR
                || block == Blocks.REPEATER || block == Blocks.COMPARATOR || block == Blocks.REDSTONE_WIRE
                || block == Blocks.TARGET) {
            required.add("redstone");
        }
        if (block instanceof AnvilBlock) {
            required.add("anvil");
        }
        if (block instanceof BedBlock) {
            required.add("bed");
        }
        if (block instanceof AbstractCauldronBlock) {
            required.add("cauldron");
        }
        if (block instanceof BeehiveBlock && (stack.is(Items.GLASS_BOTTLE) || stack.is(Items.SHEARS))) {
            required.add("honey");
        }
        if (block instanceof SignBlock && (item instanceof DyeItem || stack.is(Items.INK_SAC)
                || stack.is(Items.GLOW_INK_SAC) || stack.is(Items.HONEYCOMB))) {
            required.add("dye");
        }
        if (stack.is(Items.SHEARS) && (block == Blocks.PUMPKIN || block == Blocks.TWISTING_VINES
                || block == Blocks.TWISTING_VINES_PLANT || block == Blocks.WEEPING_VINES
                || block == Blocks.WEEPING_VINES_PLANT)) {
            required.add("shear");
        }
        if (stack.is(Items.HONEYCOMB) && net.neoforged.neoforge.common.DataMapHooks.getBlockWaxed(block) != null
                || item instanceof AxeItem && (block instanceof net.minecraft.world.level.block.WeatheringCopper
                    || net.neoforged.neoforge.common.DataMapHooks.getBlockUnwaxed(block) != null
                    || net.neoforged.neoforge.common.DataMapHooks.getPreviousOxidizedStage(block) != null)) {
            required.add("copper");
        }
        if (item instanceof BoatItem || item instanceof MinecartItem) {
            required.add("vehicle");
        }
        if (block == Blocks.BEACON) {
            required.add("beacon");
        }
        if (block == Blocks.RESPAWN_ANCHOR) {
            required.add("respawn_anchor");
        }
        if (block == Blocks.CAKE) {
            required.add("cake");
        }
        if (block == Blocks.DRAGON_EGG) {
            required.add("dragon_egg");
        }
        if (block == Blocks.NOTE_BLOCK) {
            required.add("note");
        }
        if (block == Blocks.JUKEBOX) {
            required.add("use_jukebox");
        }
        if (item instanceof BucketItem bucket) {
            required.add(bucket.content == Fluids.EMPTY ? "break_block" : "place_block");
        }
        if (block == Blocks.TNT && (stack.is(Items.FLINT_AND_STEEL) || stack.is(Items.FIRE_CHARGE))) {
            required.add("prime_tnt");
        }
        if (block == Blocks.CAMPFIRE || block == Blocks.SOUL_CAMPFIRE) {
            required.add("use_campfire");
        }
        if (block == Blocks.SWEET_BERRY_BUSH || block == Blocks.CAVE_VINES || block == Blocks.CAVE_VINES_PLANT) {
            required.add("pick_berries");
        }
        if (stack.is(Items.BONE_MEAL)) {
            required.add("use_bone_meal");
        }
        if ((block == Blocks.GRASS_BLOCK && (item instanceof ShovelItem || item instanceof HoeItem || stack.is(Items.BONE_MEAL)))
                || (block == Blocks.DIRT && (item instanceof PotionItem || item instanceof HoeItem))) {
            required.add("use_dirt");
        }
        if (state.is(BlockTags.LOGS) && item instanceof AxeItem) {
            required.add("strip_log");
        }
        if (opensMenu && !(block instanceof AnvilBlock) && block != Blocks.BEACON) {
            required.add("container");
        }
        if (required.isEmpty()) {
            required.add("use_block");
        }
        return Set.copyOf(required);
    }
}
