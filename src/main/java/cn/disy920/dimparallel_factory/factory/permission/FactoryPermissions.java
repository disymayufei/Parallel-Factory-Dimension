/*
 * Parallel Factory Dimension
 * 权限名称和目标分类沿用 Enclosure 的权限目录。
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

/**
 * 权限名及目标分类取自 Enclosure 0.4.8.1（提交 1541dac）。
 * 在此声明权限名仅供识别，实际生效还需要相应的检查逻辑。
 */
public final class FactoryPermissions {
    public static final String NATURAL_MONSTER_SPAWN = "natural_monster_spawn";
    public static final String NATURAL_CREATURE_SPAWN = "natural_creature_spawn";
    private static final Set<String> BOTH = Set.of(
        "respawn_anchor", "anvil", "horse", "beacon", "bed", "cake", "teleport", "cmd_tp", "container",
        "copper", "dye", "pick_berries", "door", "dragon_egg", "honey", "leash", "nametag", "note",
        "place_block", "break_block", "redstone", "shear", "shoot", "use_bone_meal", "use_campfire",
        "use_dirt", "use_jukebox", "take_book", "strip_log", "vehicle", "attack_entity", "attack_animal",
        "feed_animal", "attack_monster", "attack_villager", "move", "drop_item", "pickup_item", "fish",
        "farmland_destroy", "armor_stand", "allay", "cauldron", "break_turtle_egg", "item_frame", "prime_tnt", "edit_sign",
        "use_block", "use_entity", "sable_punch", "sable_gizmo", "bind_terminal"
    );
    private static final Set<String> ENVIRONMENT_ONLY = Set.of(
        "pvp", "wither_spawn", "explosion", "fluid", "falling_block", "piston", "glowing", "fire_spreading",
        "dragon_destroy", "wither_destroy", "wither_enter", "sculk_spread", "consumptively_extinguish", "dispenser", "raid",
        NATURAL_MONSTER_SPAWN, NATURAL_CREATURE_SPAWN
    );
    private static final Set<String> ENVIRONMENT = union(BOTH, ENVIRONMENT_ONLY);
    private static final Set<String> KNOWN = union(ENVIRONMENT, Set.of("admin", "all", "trusted"));
    private static final Set<String> PLAYER = union(BOTH, Set.of("trusted", "admin", "all"));
    // 在存档中保留可读的权限名，其中尚未实现的权限只作记录。
    private static final Set<String> UNIMPLEMENTED = Set.of();
    private FactoryPermissions() {}

    public static Set<String> playerPermissions() { return PLAYER; }

    public static Set<String> individualPlayerPermissions() { return BOTH; }

    public static Set<String> environmentPermissions() { return ENVIRONMENT; }

    public static boolean isKnown(String name) { return KNOWN.contains(name); }

    public static boolean isUnimplemented(String name) { return UNIMPLEMENTED.contains(name); }

    public static boolean defaultPublic(String name) {
        return "move".equals(name) || "cmd_tp".equals(name) || "wither_enter".equals(name)
            || NATURAL_MONSTER_SPAWN.equals(name) || NATURAL_CREATURE_SPAWN.equals(name);
    }

    private static Set<String> union(Set<String> a, Set<String> b) {
        HashSet<String> result = new HashSet<>(a);
        result.addAll(b);
        return Set.copyOf(result);
    }
}
