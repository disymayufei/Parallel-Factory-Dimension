/*
 * Parallel Factory Dimension
 * 实体交互分类移植自 Enclosure。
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

import cn.disy920.dimparallel_factory.item.BiomassCapsule;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ShearsItem;

/** 实体交互分类移植自 Enclosure 0.4.8.1。 */
final class FactoryEntityInteraction {
    private FactoryEntityInteraction() {}

    static Set<String> required(Entity target, ItemStack item) {
        if (BiomassCapsule.captures(item, target)) {
            return Set.of("use_entity");
        }
        Set<String> result = new HashSet<>();
        if (target instanceof AbstractHorse) {
            result.add("horse");
        }
        if (target instanceof Boat || target instanceof AbstractMinecart) {
            result.add("vehicle");
        }
        if (target instanceof Allay) {
            result.add("allay");
        }
        if (target instanceof ArmorStand) {
            result.add("armor_stand");
        }
        if (target instanceof net.minecraft.world.entity.monster.Creeper
                && (item.is(Items.FLINT_AND_STEEL) || item.is(Items.FIRE_CHARGE))) {
            result.add("prime_tnt");
        }
        if (target instanceof ItemFrame frame) {
            result.add("item_frame");
            if (frame.getItem().isEmpty() && !item.isEmpty()) {
                result.add("place_block");
            }
        }
        if (target instanceof Container) {
            result.add("container");
        }
        if (target instanceof Animal animal && animal.isFood(item)) {
            result.add("feed_animal");
        }
        if (item.is(Items.NAME_TAG)) {
            result.add("nametag");
        }
        if (item.is(Items.LEAD)) {
            result.add("leash");
        }
        if (item.getItem() instanceof ShearsItem) {
            result.add("shear");
        }
        if (item.getItem() instanceof DyeItem && target instanceof net.minecraft.world.entity.animal.Sheep) {
            result.add("dye");
        }
        if (result.isEmpty()) {
            result.add("use_entity");
        }
        return Set.copyOf(result);
    }
}
