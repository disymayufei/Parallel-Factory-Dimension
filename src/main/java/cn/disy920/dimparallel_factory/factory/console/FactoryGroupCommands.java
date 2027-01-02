package cn.disy920.dimparallel_factory.factory.console;

import cn.disy920.dimparallel_factory.factory.FactoryRegistry;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.permission.FactoryAdmission;
import cn.disy920.dimparallel_factory.factory.permission.FactoryPermissions;
import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;
import cn.disy920.dimparallel_factory.factory.travel.FactoryTravel;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

final class FactoryGroupCommands {
    private enum Action { CREATE, DELETE, ADD, REMOVE, SET }

    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        var root = Commands.literal("group").executes(c -> view(c, "", false));
        root.then(Commands.literal("list").executes(c -> view(c, "", false)));
        root.then(Commands.literal("show").then(name().executes(c -> view(c, name(c), false))));
        root.then(Commands.literal("gui").executes(c -> view(c, "", true)).then(name().executes(c -> view(c, name(c), true))));
        root.then(Commands.literal("create").then(edit(name(), Action.CREATE)));
        root.then(Commands.literal("delete").then(edit(name(), Action.DELETE)));
        root.then(Commands.literal("add").then(name().then(edit(Commands.argument("player", StringArgumentType.string()), Action.ADD))));
        root.then(Commands.literal("remove").then(name().then(edit(Commands.argument("player", StringArgumentType.word()), Action.REMOVE))));
        var permission = Commands.argument("permission", StringArgumentType.word()).suggests((c, b) ->
            net.minecraft.commands.SharedSuggestionProvider.suggest(FactoryPermissions.individualPlayerPermissions(), b));
        var value = Commands.argument("value", StringArgumentType.word()).suggests((c, b) ->
            net.minecraft.commands.SharedSuggestionProvider.suggest(List.of("true", "false", "inherit"), b));
        root.then(Commands.literal("set").then(name().then(permission.then(edit(value, Action.SET)))));
        return root;
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> name() {
        return Commands.argument("group", StringArgumentType.string());
    }

    private static String name(CommandContext<CommandSourceStack> c) { return StringArgumentType.getString(c, "group"); }

    private static ArgumentBuilder<CommandSourceStack, ?> edit(ArgumentBuilder<CommandSourceStack, ?> node, Action action) {
        return node.executes(c -> change(c, action, false)).then(Commands.literal("gui").executes(c -> change(c, action, true)));
    }

    private static int view(CommandContext<CommandSourceStack> c, String name, boolean gui) throws CommandSyntaxException {
        var source = c.getSource();
        var player = source.getPlayerOrException();
        var service = FactoryRuntime.require(source.getServer());
        var dimension = FactoryCommands.managedDimension(c, service, player);
        if (dimension.isEmpty()) {
            return 0;
        }
        try {
            var data = FactoryGroupSnapshot.create(service, dimension.get(), FactoryCommands.viewer(c, player), name);
            if (gui && NetworkRegistry.hasChannel(player.connection, FactoryGroupSnapshot.TYPE.id())) {
                FactoryCommands.viewer(c, player).send(data);
            } else {
                String result = name.isEmpty() ? "权限组：" + String.join("、", data.names())
                    : name + "　成员：" + data.members().stream().map(FactoryGroupSnapshot.Member::label).toList() + "　权限：" + data.rules();
                source.sendSuccess(() -> Component.literal(result), false);
            }
            return 1;
        } catch (IllegalArgumentException | IllegalStateException | SecurityException e) {
            source.sendFailure(Component.literal(e.getMessage())); return 0;
        }
    }

    private static int change(CommandContext<CommandSourceStack> c, Action action, boolean gui) throws CommandSyntaxException {
        var source = c.getSource();
        var actor = source.getPlayerOrException();
        var service = FactoryRuntime.require(source.getServer());
        var dimension = FactoryCommands.managedDimension(c, service, actor);
        if (dimension.isEmpty()) {
            return 0;
        }
        String id = dimension.get(), name = name(c);
        UUID manager = FactoryCommands.viewer(c, actor).manager(dimension.get());
        try {
            Consumer<FactoryRegistry> change = switch (action) {
                case CREATE -> r -> r.createGroup(id, manager, name);
                case DELETE -> r -> r.deleteGroup(id, manager, name);
                case ADD -> {
                    var targets = new java.util.LinkedHashSet<UUID>();
                    String input = StringArgumentType.getString(c, "player").strip();
                    for (String token : input.split("[,，\\s]+", -1)) targets.add(FactoryCommands.resolvePlayer(source, token));
                    yield r -> targets.forEach(target -> r.groupMember(id, manager, name, target, true));
                }
                case REMOVE -> {
                    UUID target = FactoryCommands.resolvePlayer(c);
                    yield r -> r.groupMember(id, manager, name, target, false);
                }
                case SET -> {
                    String rule = StringArgumentType.getString(c, "permission");
                    Boolean allowed = switch (StringArgumentType.getString(c, "value")) {
                        case "true" -> Boolean.TRUE;
                        case "false" -> Boolean.FALSE;
                        case "inherit" -> null;
                        default -> throw new IllegalArgumentException("权限值应为 true、false 或 inherit");
                    };
                    yield r -> r.setGroupRule(id, manager, name, rule, allowed);
                }
            };
            var closeMenus = new HashSet<UUID>();
            service.changeGroup(change, candidate -> {
                for (ServerPlayer online : List.copyOf(source.getServer().getPlayerList().getPlayers())) {
                    if (online.hasPermissions(2) || !online.serverLevel().dimension().location().toString().equals(id)) {
                        continue;
                    }
                    UUID target = online.getUUID();
                    for (String rule : FactoryPermissions.individualPlayerPermissions()) {
                        if (!service.allows(id, target, rule) || candidate.allows(id, target, rule)) {
                            continue;
                        }
                        closeMenus.add(target);
                        if (FactoryAdmission.isAdmissionPermission(rule)) {
                            if (FactoryTravel.leave(online) != 1) {
                                throw new IllegalStateException("有玩家无法安全返回，权限组变更未保存");
                            }
                            break;
                        }
                    }
                }
            });
            closeMenus.forEach(target -> FactoryProtection.closeMenusAfterChange(source.getServer(), id, target));
            if (gui) {
                return view(c, action == Action.DELETE ? "" : name, true);
            }
            source.sendSuccess(() -> Component.literal("已更新权限组「" + name + "」。"), false);
            return 1;
        } catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException e) {
            source.sendFailure(Component.literal("权限组变更失败：" + e.getMessage())); return 0;
        }
    }
}
