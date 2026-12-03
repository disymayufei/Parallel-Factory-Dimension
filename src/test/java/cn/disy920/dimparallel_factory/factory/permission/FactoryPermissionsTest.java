/*
 * Parallel Factory Dimension
 * 本测试使用的参考权限名取自 Enclosure 的 Permission.kt。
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

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FactoryPermissionsTest {
    @Test
    void catalogRetainsEveryRegisteredEnclosure0481Permission() {
        // 以 Enclosure 提交 1541dac 的 Permission.kt 为基准，包含使用具名参数声明的 GLOWING。
        var expected = java.util.Set.of(
            "admin", "all", "allay", "anvil", "armor_stand", "attack_animal",
            "attack_entity", "attack_monster", "attack_villager", "beacon", "bed", "break_block",
            "break_turtle_egg", "cake", "cauldron", "cmd_tp", "consumptively_extinguish", "container",
            "copper", "dispenser", "door", "dragon_destroy", "dragon_egg", "drop_item",
            "dye", "edit_sign", "explosion", "falling_block", "farmland_destroy", "feed_animal",
            "fire_spreading", "fish", "fluid", "glowing", "honey", "horse", "item_frame",
            "leash", "move", "nametag", "note", "pick_berries", "pickup_item",
            "piston", "place_block", "prime_tnt", "pvp", "raid", "redstone",
            "respawn_anchor", "sculk_spread", "shear", "shoot", "strip_log", "take_book",
            "teleport", "trusted", "use_bone_meal", "use_campfire", "use_dirt", "use_jukebox",
            "vehicle", "wither_destroy", "wither_enter", "wither_spawn");
        var missing = expected.stream().filter(name -> !FactoryPermissions.isKnown(name)).sorted().toList();
        assertTrue(missing.isEmpty(), () -> "Missing registered Enclosure permissions: " + missing);
    }

    @Test
    void currentEnclosureFlagsIncludeNewPlayerAndEnvironmentalPermissions() {
        assertTrue(FactoryPermissions.playerPermissions().contains("edit_sign"));
        assertTrue(FactoryPermissions.playerPermissions().contains("item_frame"));
        assertTrue(FactoryPermissions.playerPermissions().contains("prime_tnt"));
        assertTrue(FactoryPermissions.environmentPermissions().contains("dispenser"));
        assertTrue(FactoryPermissions.environmentPermissions().contains("raid"));
        assertFalse(FactoryPermissions.playerPermissions().contains("dispenser"));
        assertTrue(FactoryPermissions.playerPermissions().contains("admin"));
    }

    @Test
    void unknownPermissionNamesAreNotSilentlyAccepted() {
        assertFalse(FactoryPermissions.isKnown("unimplemented_random_flag"));
        assertTrue(FactoryPermissions.isKnown("place_block"));
    }

    @Test
    void publicDefaultsAreClosedExceptExplicitlyAllowedFlags() {
        var enabled = FactoryPermissions.environmentPermissions().stream()
            .filter(FactoryPermissions::defaultPublic).collect(java.util.stream.Collectors.toSet());
        assertEquals(java.util.Set.of("move", "cmd_tp", "wither_enter", "natural_monster_spawn",
            "natural_creature_spawn"), enabled);
    }

    @Test
    void unimplementedFlagsAreExplicitlyIdentified() {
        assertTrue(FactoryPermissions.isKnown("dispenser"));
        assertFalse(FactoryPermissions.isUnimplemented("dispenser"));
        assertFalse(FactoryPermissions.isUnimplemented("admin"));
        assertFalse(FactoryPermissions.isUnimplemented("all"));
        assertFalse(FactoryPermissions.isUnimplemented("trusted"));
        assertFalse(FactoryPermissions.isUnimplemented("break_turtle_egg"));
        assertFalse(FactoryPermissions.isUnimplemented("fluid"));
        assertFalse(FactoryPermissions.isUnimplemented("piston"));
        assertFalse(FactoryPermissions.isUnimplemented("falling_block"));
        assertFalse(FactoryPermissions.isUnimplemented("teleport"));
        assertFalse(FactoryPermissions.isUnimplemented("move"));
        assertFalse(FactoryPermissions.isUnimplemented("cmd_tp"));
        assertFalse(FactoryPermissions.isUnimplemented("glowing"));
        assertFalse(FactoryPermissions.isUnimplemented("wither_enter"));
    }
}
