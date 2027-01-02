package cn.disy920.dimparallel_factory.factory.console;

import cn.disy920.dimparallel_factory.core.FactoryPlayers;
import cn.disy920.dimparallel_factory.factory.FactoryLevelData;
import cn.disy920.dimparallel_factory.factory.PublicFactory;
import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;
import cn.disy920.dimparallel_factory.factory.FactoryRegistry;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.FactoryService;
import cn.disy920.dimparallel_factory.factory.performance.FactoryTickMonitor;
import cn.disy920.dimparallel_factory.factory.permission.FactoryAdmission;
import cn.disy920.dimparallel_factory.factory.permission.FactoryPermissions;
import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;
import cn.disy920.dimparallel_factory.factory.travel.FactoryTravel;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import java.io.IOException;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/** 玩家和管理员使用的工厂命令。 */
public final class FactoryCommands {
    private FactoryCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("factory")
            .requires(source -> cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled())
            .then(cn.disy920.dimparallel_factory.factory.FactoryPhysicsPolicy.command())
            .then(Commands.literal("create-public")
                .requires(source -> source.hasPermission(2))
                .executes(context -> {
                    var source = context.getSource();
                    try {
                        var service = FactoryRuntime.require(source.getServer());
                        var key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(PublicFactory.ID));
                        if (service.ownerOf(PublicFactory.ID).isEmpty() && source.getServer().getLevel(key) != null) {
                            source.sendFailure(Component.literal("公共工厂维度 ID 已被其他世界占用。"));
                            return 0;
                        }
                        boolean created = service.createPublic();
                        source.sendSuccess(() -> Component.literal((created ? "已创建" : "已存在") + PublicFactory.NAME
                            + "，所有玩家可从时空齿轮中选择进入。"), false);
                        return 1;
                    } catch (IOException | IllegalArgumentException | IllegalStateException e) {
                        source.sendFailure(Component.literal("创建公共工厂失败 " + e.getMessage()));
                        return 0;
                    }
                }))
            .then(Commands.literal("border")
                .requires(source -> source.hasPermission(2))
                .executes(context -> {
                    var source = context.getSource();
                    var border = source.getLevel().getWorldBorder();
                    source.sendSuccess(() -> Component.literal("维度边界：中心 " + border.getCenterX() + ", "
                        + border.getCenterZ() + "；宽度 " + border.getSize()), false);
                    return 1;
                }))
            .then(Commands.literal("register")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("dimension", ResourceLocationArgument.id())
                    .then(Commands.argument("owner", UuidArgument.uuid())
                        .executes(FactoryCommands::registerFactory))))
            .then(Commands.literal("owner")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("dimension", ResourceLocationArgument.id())
                    .executes(FactoryCommands::showOwner)))
            .then(Commands.literal("mine").executes(FactoryCommands::showMine))
            .then(FactoryGroupCommands.tree())
            .then(Commands.literal("gui")
                .executes(context -> showGui(context, false, false))
                .then(Commands.argument("dimension", ResourceLocationArgument.id())
                    .executes(context -> showGui(context, true, false))
                    .then(Commands.argument("target", StringArgumentType.word())
                        .executes(context -> showGui(context, true, true)))))
            .then(Commands.literal("stats")
                .executes(FactoryCommands::showOwnStats)
                .then(Commands.argument("dimension", ResourceLocationArgument.id()).executes(FactoryCommands::showStats)))
            .then(Commands.literal("joined").executes(FactoryCommands::showJoined))
            .then(Commands.literal("members").executes(FactoryCommands::showMembers))
            .then(Commands.literal("revoke")
                .then(Commands.argument("player", StringArgumentType.word()).executes(FactoryCommands::revoke)))
            .then(Commands.literal("abandon")
                .then(Commands.argument("dimension", ResourceLocationArgument.id()).executes(FactoryCommands::abandon)))
            .then(Commands.literal("invite")
                .then(Commands.argument("player", EntityArgument.player()).executes(FactoryCommands::invite)))
            .then(Commands.literal("accept")
                .then(Commands.argument("dimension", ResourceLocationArgument.id()).executes(FactoryCommands::accept)))
            .then(Commands.literal("manage")
                .then(Commands.argument("dimension", ResourceLocationArgument.id())
                    .then(Commands.literal("members").executes(FactoryCommands::showMembers))
                    .then(FactoryGroupCommands.tree())
                    .then(Commands.literal("check")
                        .then(Commands.argument("player", StringArgumentType.word())
                            .then(Commands.argument("permission", StringArgumentType.word()).executes(FactoryCommands::checkPermission))))
                    .then(Commands.literal("check-public")
                        .then(Commands.argument("permission", StringArgumentType.word()).executes(FactoryCommands::checkPublicPermission)))
                    .then(Commands.literal("revoke")
                        .then(Commands.argument("player", StringArgumentType.word()).executes(FactoryCommands::revoke)))
                    .then(Commands.literal("invite")
                        .then(Commands.argument("player", EntityArgument.player()).executes(FactoryCommands::invite)))
                    .then(Commands.literal("public")
                        .then(Commands.argument("permission", StringArgumentType.word())
                            .suggests((context, builder) -> {
                                FactoryPermissions.environmentPermissions().stream().sorted().forEach(builder::suggest);
                                return builder.buildFuture();
                            })
                            .then(Commands.literal("inherit").executes(context -> setPublicPermission(context, true))
                                .then(Commands.literal("gui").executes(context -> mutateGui(context, 3))))
                            .then(Commands.argument("allowed", BoolArgumentType.bool()).executes(FactoryCommands::setPublicPermission)
                                .then(Commands.literal("gui").executes(context -> mutateGui(context, 0))))))
                    .then(Commands.literal("permission")
                        .then(Commands.argument("player", StringArgumentType.word())
                            .then(Commands.argument("permission", StringArgumentType.word())
                                .suggests((context, builder) -> {
                                    FactoryPermissions.playerPermissions().stream().sorted().forEach(builder::suggest);
                                    return builder.buildFuture();
                                })
                                .then(Commands.literal("inherit").executes(FactoryCommands::clearPermission)
                                    .then(Commands.literal("gui").executes(context -> mutateGui(context, 2))))
                                .then(Commands.argument("allowed", BoolArgumentType.bool()).executes(FactoryCommands::setPermission)
                                    .then(Commands.literal("gui").executes(context -> mutateGui(context, 1)))))))))
            .then(Commands.literal("public")
                .then(Commands.argument("permission", StringArgumentType.word())
                    .suggests((context, builder) -> {
                        FactoryPermissions.environmentPermissions().stream().sorted().forEach(builder::suggest);
                        return builder.buildFuture();
                    })
                    .then(Commands.literal("inherit").executes(context -> setPublicPermission(context, true)))
                    .then(Commands.argument("allowed", BoolArgumentType.bool()).executes(FactoryCommands::setPublicPermission))))
            .then(Commands.literal("check")
                .then(Commands.argument("player", StringArgumentType.word())
                    .then(Commands.argument("permission", StringArgumentType.word()).executes(FactoryCommands::checkPermission))))
            .then(Commands.literal("check-public")
                .then(Commands.argument("permission", StringArgumentType.word()).executes(FactoryCommands::checkPublicPermission)))
            .then(Commands.literal("permission")
                .then(Commands.argument("player", StringArgumentType.word())
                    .then(Commands.argument("permission", StringArgumentType.word())
                        .suggests((context, builder) -> {
                            FactoryPermissions.playerPermissions().stream().sorted().forEach(builder::suggest);
                            return builder.buildFuture();
                        })
                        .then(Commands.literal("inherit").executes(FactoryCommands::clearPermission))
                        .then(Commands.argument("allowed", BoolArgumentType.bool()).executes(FactoryCommands::setPermission))))));
    }

    // 此命令分发器仅处理权限界面操作。UUID 参数来自已校验的创造齿轮数据包，聊天命令不能提供该参数。
    private static class DelegatedPermissions {
        static final CommandDispatcher<CommandSourceStack> DISPATCHER = build();
        private static CommandDispatcher<CommandSourceStack> build() {
            var personal = new CommandDispatcher<CommandSourceStack>();
            register(personal);
            var factory = personal.getRoot().getChild("factory");
            var manage = factory.getChild("manage");
            var dimension = manage.getChild("dimension");
            var guiDimension = dimension.createBuilder();
            for (String child : java.util.List.of("public", "permission", "group"))
                guiDimension.then(dimension.getChild(child));
            var dispatcher = new CommandDispatcher<CommandSourceStack>();
            dispatcher.getRoot().addChild(Commands.argument("factorySubject", UuidArgument.uuid())
                .then(Commands.literal("factory").then(factory.getChild("gui"))
                    .then(Commands.literal("manage").then(guiDimension))).build());
            return dispatcher;
        }
    }

    static void delegatedPermissions(ServerPlayer viewer, UUID subject, String command) throws CommandSyntaxException {
        DelegatedPermissions.DISPATCHER.execute(subject + " " + command, viewer.createCommandSourceStack());
    }

    static FactoryViewer viewer(CommandContext<CommandSourceStack> context, ServerPlayer player) {
        UUID subject = !context.getNodes().isEmpty() && context.getNodes().getFirst().getNode().getName().equals("factorySubject")
            ? UuidArgument.getUuid(context, "factorySubject") : null;
        return new FactoryViewer(player, subject);
    }

    private static int mutateGui(CommandContext<CommandSourceStack> context, int kind) throws CommandSyntaxException {
        int result = switch (kind) {
            case 0 -> setPublicPermission(context);
            case 1 -> setPermission(context);
            case 3 -> setPublicPermission(context, true);
            default -> clearPermission(context);
        };
        if (result == 1) {
            var player = context.getSource().getPlayerOrException();
            var view = viewer(context, player);
            if (net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(player.connection, FactoryGuiSnapshot.TYPE.id())) {
                var service = FactoryRuntime.require(context.getSource().getServer());
                String dimension = ResourceLocationArgument.getId(context, "dimension").toString();
                UUID target = kind == 0 || kind == 3 ? null : resolvePlayer(context);
                if (service.canManage(dimension, view.manager(dimension))) {
                    view.send(
                        FactoryGuiSnapshot.create(service, dimension, view.manager(dimension), target));
                }
            }
        }
        return result;
    }

    private static int showGui(CommandContext<CommandSourceStack> context, boolean specifiedDimension, boolean specifiedTarget) throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        var view = viewer(context, player);
        var service = FactoryRuntime.require(source.getServer());
        String dimension;
        if (specifiedDimension) {
            dimension = ResourceLocationArgument.getId(context, "dimension").toString();
        } else {
            var owned = service.ownedBy(view.subject());
            if (owned.isEmpty()) { source.sendFailure(Component.literal("你尚未拥有工厂，请先使用时空齿轮。")); return 0; }
            dimension = owned.get();
        }
        if (!service.canManage(dimension, view.manager(dimension))) {
            source.sendFailure(Component.literal("你没有管理此工厂的权限。")); return 0;
        }
        UUID target = null;
        if (specifiedTarget) {
            String text = StringArgumentType.getString(context, "target");
            if (!text.equalsIgnoreCase("public")) {
                try { target = UUID.fromString(text); }
                catch (IllegalArgumentException ignored) {
                    var online = source.getServer().getPlayerList().getPlayerByName(text);
                    if (online == null) { source.sendFailure(Component.literal("请提供在线玩家名或玩家 UUID。")); return 0; }
                    target = online.getUUID();
                }
            }
        }
        if (!net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(player.connection, FactoryGuiSnapshot.TYPE.id())) {
            source.sendFailure(Component.literal("客户端未安装支持工厂权限界面的模组，请使用 /factory permission 或 /factory public。")); return 0;
        }
        view.send(
            FactoryGuiSnapshot.create(service, dimension, view.manager(dimension), target));
        return 1;
    }

    private static int registerFactory(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        ResourceLocation id = ResourceLocationArgument.getId(context, "dimension");
        UUID owner = UuidArgument.getUuid(context, "owner");
        ServerLevel level = source.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, id));
        if (level == null || !(level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator)) {
            source.sendFailure(Component.literal("该维度未加载或不是工厂地形维度，无法登记。"));
            return 0;
        }
        try {
            FactoryRuntime.require(source.getServer()).register(id.toString(), owner);
        } catch (IOException | IllegalArgumentException | IllegalStateException e) {
            source.sendFailure(Component.literal("工厂登记失败：" + e.getMessage()));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("已登记工厂 " + id + "，主人 " + owner + "。"), true);
        return 1;
    }

    private static int showOwner(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        ResourceLocation id = ResourceLocationArgument.getId(context, "dimension");
        var owner = FactoryRuntime.require(source.getServer()).ownerOf(id.toString());
        if (owner.isEmpty()) {
            source.sendFailure(Component.literal("该维度未登记为工厂。"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal(PublicFactory.OWNER.equals(owner.get())
            ? "公共工厂归服务器所有。" : "工厂 " + id + " 的主人：" + owner.get()), false);
        return 1;
    }

    private static int showMine(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        var own = FactoryRuntime.require(source.getServer()).ownedFactories(player.getUUID());
        if (own.isEmpty()) { source.sendFailure(Component.literal("你尚未拥有工厂维度。")); return 0; }
        source.sendSuccess(() -> Component.literal("你的工厂：" + String.join("、", own)), false);
        return 1;
    }

    private static int showOwnStats(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        var id = FactoryRuntime.require(source.getServer()).ownedBy(player.getUUID());
        if (id.isEmpty()) {
            return 0;
        }
        return sendStats(source, ResourceLocation.parse(id.get()));
    }

    private static int showStats(CommandContext<CommandSourceStack> context) {
        return sendStats(context.getSource(), ResourceLocationArgument.getId(context, "dimension"));
    }

    private static int sendStats(CommandSourceStack source, ResourceLocation id) {
        var service = FactoryRuntime.require(source.getServer());
        if (service.ownerOf(id.toString()).isEmpty()) {
            source.sendFailure(Component.literal("该维度未登记为工厂。")); return 0;
        }
        if (!source.hasPermission(2) && (!(source.getEntity() instanceof ServerPlayer player)
                || (!service.isMember(id.toString(), player.getUUID()) && !service.canManage(id.toString(), player.getUUID())))) {
            source.sendFailure(Component.literal("只有工厂成员或管理员可以查看统计。")); return 0;
        }
        var level = source.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, id));
        if (level == null) { source.sendFailure(Component.literal("该工厂未加载，暂无实时统计。")); return 0; }
        var snapshot = FactoryTickMonitor.snapshot(level);
        if (snapshot.isEmpty()) { source.sendFailure(Component.literal("该工厂尚无完整 tick 样本。")); return 0; }
        var stats = snapshot.get();
        String text = String.format(java.util.Locale.ROOT,
            "工厂 %s 最近 %d 次 tick：平均 %.2f ms，95%% 不超过 %.2f ms，最大 %.2f ms。耗时包含等待，不等于 CPU 时间或 TPS。",
            id, stats.count(), stats.averageNanos() / 1_000_000.0, stats.p95Nanos() / 1_000_000.0,
            stats.maxNanos() / 1_000_000.0);
        source.sendSuccess(() -> Component.literal(text), false);
        if (level.getLevelData() instanceof FactoryLevelData data) {
            data.cadence().snapshot(System.nanoTime()).ifPresent(sample -> {
                String mode = switch (sample.mode()) {
                    case INDEPENDENT_PLAYERS -> "独立运行（有玩家）";
                    case INDEPENDENT_EMPTY -> "独立运行（无人）";
                    case JOINED_WORKER -> "工作线程（主线程逐刻等待）";
                    case MAIN -> "主线程";
                };
                String speed = sample.ticksPerSecond().isPresent()
                    ? String.format(java.util.Locale.ROOT, "%.1f TPS", sample.ticksPerSecond().getAsDouble()) : "采样中";
                int pending = FactoryPlayers.pendingInputs(level);
                source.sendSuccess(() -> Component.literal("上次调度 " + mode + " ｜ 近期实际模拟速度 " + speed
                    + " ｜ 排队中的玩家操作 " + pending), false);
            });
        }
        FactoryTickMonitor.queueSnapshot(level).ifPresentOrElse(queue -> {
            String queueText = String.format(java.util.Locale.ROOT,
                "线程池排队最近 %d 次：平均 %.2f ms，95%% 不超过 %.2f ms，最大 %.2f ms；不包含在上述 tick 耗时中。",
                queue.count(), queue.averageNanos() / 1_000_000.0, queue.p95Nanos() / 1_000_000.0,
                queue.maxNanos() / 1_000_000.0);
            source.sendSuccess(() -> Component.literal(queueText), false);
        }, () -> source.sendSuccess(() -> Component.literal("暂无并行线程池排队样本（串行模式不使用线程池）。"), false));
        return 1;
    }

    private static int showJoined(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var source = context.getSource();
        UUID player = source.getPlayerOrException().getUUID();
        var service = FactoryRuntime.require(source.getServer());
        var joined = service.memberOf(player).stream().sorted().toList();
        var pending = service.invitationsFor(player).stream().sorted().toList();
        var managed = service.delegatedTo(player).stream().sorted().toList();
        source.sendSuccess(() -> Component.literal("共同经营的工厂：" + (joined.isEmpty() ? "无" : String.join("、", joined))
            + "；受托管理的工厂：" + (managed.isEmpty() ? "无" : String.join("、", managed))
            + "；待接受邀请：" + (pending.isEmpty() ? "无" : String.join("、", pending))), false);
        return 1;
    }

    private static int showMembers(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var source = context.getSource();
        var owner = source.getPlayerOrException();
        var service = FactoryRuntime.require(source.getServer());
        var id = managedDimension(context, service, owner);
        if (id.isEmpty()) {
            return 0;
        }
        var members = service.members(id.get(), owner.getUUID()).stream().map(UUID::toString).sorted().toList();
        var invitations = service.invitations(id.get(), owner.getUUID()).stream().map(UUID::toString).sorted().toList();
        source.sendSuccess(() -> Component.literal("成员 UUID：" + (members.isEmpty() ? "无" : String.join("、", members))
            + "；待接受邀请 UUID：" + (invitations.isEmpty() ? "无" : String.join("、", invitations))), false);
        return 1;
    }

    private static int revoke(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var source = context.getSource();
        var owner = source.getPlayerOrException();
        UUID target = resolvePlayer(context);
        var service = FactoryRuntime.require(source.getServer());
        var id = managedDimension(context, service, owner);
        if (id.isEmpty()) { source.sendFailure(Component.literal("你尚未拥有工厂维度。")); return 0; }
        try {
            boolean remainsAllowed = service.allowsAfterRevoke(id.get(), owner.getUUID(), target, "teleport")
                && service.allowsAfterRevoke(id.get(), owner.getUUID(), target, "move");
            ServerPlayer online = source.getServer().getPlayerList().getPlayer(target);
            if (online != null && !online.hasPermissions(2) && !remainsAllowed
                    && online.serverLevel().dimension().location().toString().equals(id.get())
                    && FactoryTravel.leave(online) != 1) {
                source.sendFailure(Component.literal("该玩家仍在工厂，且无法安全返回；成员身份未撤销。"));
                return 0;
            }
            service.revoke(id.get(), owner.getUUID(), target);
            FactoryInbox.sync(online);
            FactoryProtection.closeMenusAfterChange(source.getServer(), id.get(), target);
            com.mojang.logging.LogUtils.getLogger().info("Factory {}: {} revoked membership of {}", id.get(), owner.getUUID(), target);
        } catch (IOException | IllegalStateException | IllegalArgumentException | SecurityException e) {
            source.sendFailure(Component.literal("无法撤销：" + e.getMessage())); return 0;
        }
        source.sendSuccess(() -> Component.literal("已撤销 " + target + " 的成员身份、邀请和单独允许；显式拒绝及公共权限仍然生效。"), false);
        return 1;
    }

    private static int abandon(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        String id = ResourceLocationArgument.getId(context, "dimension").toString();
        try {
            var service = FactoryRuntime.require(source.getServer());
            boolean remainsAllowed = service.allowsAfterLeave(id, player.getUUID(), "teleport")
                && service.allowsAfterLeave(id, player.getUUID(), "move");
            if (!player.hasPermissions(2) && !remainsAllowed
                    && player.serverLevel().dimension().location().toString().equals(id)
                    && FactoryTravel.leave(player) != 1) {
                source.sendFailure(Component.literal("无法安全返回；共同经营身份未退出。"));
                return 0;
            }
            service.leave(id, player.getUUID());
            FactoryProtection.closeMenusAfterChange(source.getServer(), id, player.getUUID());
        } catch (IOException | IllegalStateException | IllegalArgumentException e) {
            source.sendFailure(Component.literal("无法退出共同经营：" + e.getMessage())); return 0;
        }
        source.sendSuccess(() -> Component.literal("已退出共同经营 " + id + "。"), false);
        return 1;
    }

    private static int invite(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var source = context.getSource();
        var owner = source.getPlayerOrException();
        var invited = EntityArgument.getPlayer(context, "player");
        var service = FactoryRuntime.require(source.getServer());
        var dimension = managedDimension(context, service, owner);
        if (dimension.isEmpty()) {
            return 0;
        }
        try {
            service.invite(dimension.get(), owner.getUUID(), invited.getUUID());
            FactoryInbox.sync(invited);
            com.mojang.logging.LogUtils.getLogger().info("Factory {}: {} invited {}", dimension.get(), owner.getUUID(), invited.getUUID());
        } catch (IOException | IllegalStateException | IllegalArgumentException | SecurityException e) {
            source.sendFailure(Component.literal("邀请未保存：" + e.getMessage())); return 0;
        }
        invited.sendSystemMessage(Component.literal(owner.getName().getString() + " 邀请你共同经营 " + dimension.get() + "；输入 /factory accept " + dimension.get() + " 接受。"));
        source.sendSuccess(() -> Component.literal("邀请已保存；对方接受后才成为成员。"), false);
        return 1;
    }

    private static int accept(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        String dimension = ResourceLocationArgument.getId(context, "dimension").toString();
        try {
            FactoryRuntime.require(source.getServer()).accept(dimension, player.getUUID());
            FactoryInbox.sync(player);
        } catch (IOException | IllegalStateException e) {
            source.sendFailure(Component.literal("无法接受邀请：" + e.getMessage())); return 0;
        }
        source.sendSuccess(() -> Component.literal("已加入工厂 " + dimension + "。"), false);
        return 1;
    }

    private static int setPermission(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var source = context.getSource();
        var owner = source.getPlayerOrException();
        var view = viewer(context, owner);
        UUID target = resolvePlayer(context);
        String permission = StringArgumentType.getString(context, "permission");
        if (!FactoryPermissions.playerPermissions().contains(permission)) {
            source.sendFailure(Component.literal("无效或不可用于玩家的权限：" + permission)); return 0;
        }
        var service = FactoryRuntime.require(source.getServer());
        var dimension = managedDimension(context, service, owner);
        if (dimension.isEmpty()) {
            return 0;
        }
        try {
            boolean allowed = BoolArgumentType.getBool(context, "allowed");
            ServerPlayer online = source.getServer().getPlayerList().getPlayer(target);
            if (FactoryAdmission.isAdmissionPermission(permission) && !allowed
                    && online != null && !online.hasPermissions(2)
                    && online.serverLevel().dimension().location().toString().equals(dimension.get())
                    && !service.allowsStayAfterSet(dimension.get(), view.manager(dimension.get()), target, permission, false)
                    && FactoryTravel.leave(online) != 1) {
                source.sendFailure(Component.literal("该玩家仍在工厂，且无法安全返回；权限未更改。"));
                return 0;
            }
            service.setPermission(dimension.get(), view.manager(dimension.get()), target, permission, allowed);
            if (!allowed) {
                FactoryProtection.closeMenusAfterChange(source.getServer(), dimension.get(), target);
            }
            com.mojang.logging.LogUtils.getLogger().info("Factory {}: {} set {} for {} to {}", dimension.get(), view.subject(), permission, target, allowed);
        } catch (IOException | IllegalStateException | IllegalArgumentException | SecurityException e) {
            source.sendFailure(Component.literal("权限未保存：" + e.getMessage())); return 0;
        }
        source.sendSuccess(() -> Component.literal(FactoryPermissions.isUnimplemented(permission)
            ? "权限设置已保存，但此权限的行为拦截尚未实现，当前不会生效。"
            : "权限设置已保存；部分行为可能尚未受到此权限控制。"), false);
        return 1;
    }

    private static int clearPermission(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var source = context.getSource();
        var owner = source.getPlayerOrException();
        var view = viewer(context, owner);
        UUID target = resolvePlayer(context);
        String permission = StringArgumentType.getString(context, "permission");
        if (!FactoryPermissions.playerPermissions().contains(permission)) {
            source.sendFailure(Component.literal("无效或不可用于玩家的权限：" + permission)); return 0;
        }
        var service = FactoryRuntime.require(source.getServer());
        var dimension = managedDimension(context, service, owner);
        if (dimension.isEmpty()) {
            return 0;
        }
        try {
            if (FactoryAdmission.isAdmissionPermission(permission)) {
                boolean remainsAllowed = service.allowsStayAfterClear(dimension.get(), view.manager(dimension.get()), target, permission);
                ServerPlayer online = source.getServer().getPlayerList().getPlayer(target);
                if (online != null && !online.hasPermissions(2) && !remainsAllowed
                        && online.serverLevel().dimension().location().toString().equals(dimension.get())
                        && FactoryTravel.leave(online) != 1) {
                    source.sendFailure(Component.literal("该玩家仍在工厂，且无法安全返回；权限未更改。"));
                    return 0;
                }
            }
            service.clearPermission(dimension.get(), view.manager(dimension.get()), target, permission);
            FactoryProtection.closeMenusAfterChange(source.getServer(), dimension.get(), target);
            com.mojang.logging.LogUtils.getLogger().info("Factory {}: {} cleared {} for {}", dimension.get(), view.subject(), permission, target);
        } catch (IOException | IllegalStateException | IllegalArgumentException | SecurityException e) {
            source.sendFailure(Component.literal("权限未保存：" + e.getMessage())); return 0;
        }
        source.sendSuccess(() -> Component.literal("已清除该玩家的单独设置，改为继承成员或公共权限。"), false);
        return 1;
    }

    static UUID resolvePlayer(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        return resolvePlayer(context.getSource(), StringArgumentType.getString(context, "player"));
    }

    static UUID resolvePlayer(CommandSourceStack source, String name) throws CommandSyntaxException {
        try { return UUID.fromString(name); } catch (IllegalArgumentException ignored) { }
        var online = source.getServer().getPlayerList().getPlayerByName(name);
        if (online != null) {
            return online.getUUID();
        }
        throw new SimpleCommandExceptionType(Component.literal("请提供在线玩家名或离线玩家 UUID。 ")).create();
    }

    private static int checkPermission(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var source = context.getSource();
        var actor = source.getPlayerOrException();
        UUID target = resolvePlayer(context);
        String permission = StringArgumentType.getString(context, "permission");
        var service = FactoryRuntime.require(source.getServer());
        var dimension = managedDimension(context, service, actor);
        if (dimension.isEmpty()) {
            return 0;
        }
        try {
            var decision = service.explain(dimension.get(), viewer(context, actor).manager(dimension.get()), target, permission);
            var online = source.getServer().getPlayerList().getPlayer(target);
            boolean bypass = online != null && online.hasPermissions(2)
                && (PublicFactory.ID.equals(dimension.get()) ? !PublicFactory.fixed(permission) : !permission.equals("admin"));
            source.sendSuccess(() -> Component.literal("工厂 " + dimension.get() + " 中 " + target + " 的 " + permission
                + "：" + (decision.allowed() || bypass ? "允许" : "拒绝") + "；来源："
                + (bypass ? "在线服务器管理员绕过" : permissionSource(decision.source()))), false);
            return 1;
        } catch (IllegalArgumentException | IllegalStateException | SecurityException error) {
            source.sendFailure(Component.literal("无法查询权限：" + error.getMessage()));
            return 0;
        }
    }

    private static int checkPublicPermission(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var source = context.getSource();
        var actor = source.getPlayerOrException();
        String permission = StringArgumentType.getString(context, "permission");
        var service = FactoryRuntime.require(source.getServer());
        var dimension = managedDimension(context, service, actor);
        if (dimension.isEmpty()) {
            return 0;
        }
        try {
            var decision = service.explainPublic(dimension.get(), viewer(context, actor).manager(dimension.get()), permission);
            source.sendSuccess(() -> Component.literal("工厂 " + dimension.get() + " 的公共 " + permission + "："
                + (decision.allowed() ? "允许" : "拒绝") + "；来源：" + permissionSource(decision.source())), false);
            return 1;
        } catch (IllegalArgumentException | IllegalStateException | SecurityException error) {
            source.sendFailure(Component.literal("无法查询公共权限：" + error.getMessage()));
            return 0;
        }
    }

    private static String permissionSource(FactoryRegistry.PermissionSource source) {
        return switch (source) {
            case OWNER -> "工厂所有者";
            case EXPLICIT -> "玩家单独设置";
            case GROUP -> "权限组";
            case MEMBER -> "共同经营成员";
            case PUBLIC -> "公共设置";
            case DEFAULT -> "默认值";
        };
    }

    static java.util.Optional<String> managedDimension(CommandContext<CommandSourceStack> context,
                                                                FactoryService service, ServerPlayer actor) {
        String dimension;
        try {
            dimension = ResourceLocationArgument.getId(context, "dimension").toString();
        } catch (IllegalArgumentException absent) {
            var owned = service.ownedBy(viewer(context, actor).subject());
            if (owned.isEmpty()) {
                context.getSource().sendFailure(Component.literal("你尚未拥有工厂维度。"));
            }
            return owned;
        }
        if (!service.canManage(dimension, viewer(context, actor).manager(dimension))) {
            context.getSource().sendFailure(Component.literal("你没有管理此工厂的权限。"));
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(dimension);
    }

    private static int setPublicPermission(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        return setPublicPermission(context, false);
    }

    private static int setPublicPermission(CommandContext<CommandSourceStack> context, boolean reset) throws CommandSyntaxException {
        var source = context.getSource();
        var owner = source.getPlayerOrException();
        var view = viewer(context, owner);
        String permission = StringArgumentType.getString(context, "permission");
        if (!FactoryPermissions.environmentPermissions().contains(permission)) {
            source.sendFailure(Component.literal("无效或不可用于公共环境的权限：" + permission)); return 0;
        }
        var service = FactoryRuntime.require(source.getServer());
        var dimension = managedDimension(context, service, owner);
        if (dimension.isEmpty()) {
            return 0;
        }
        try {
            boolean allowed = reset ? PublicFactory.defaultRule(service.ownerOf(dimension.get()).orElseThrow(), permission)
                : BoolArgumentType.getBool(context, "allowed");
            if (FactoryAdmission.isAdmissionPermission(permission) && !allowed) {
                for (ServerPlayer online : java.util.List.copyOf(source.getServer().getPlayerList().getPlayers())) {
                    if (online.hasPermissions(2) || !online.serverLevel().dimension().location().toString().equals(dimension.get())) {
                        continue;
                    }
                    boolean remainsAllowed = service.allowsAfterPublicSet(dimension.get(), view.manager(dimension.get()), online.getUUID(), permission, false);
                    if (!remainsAllowed && FactoryTravel.leave(online) != 1) {
                        source.sendFailure(Component.literal("有玩家无法安全返回；公共权限未更改，已返回的玩家可重新进入。"));
                        return 0;
                    }
                }
            }
            if (reset) {
                service.clearPublicPermission(dimension.get(), view.manager(dimension.get()), permission);
            } else {
                service.setPublicPermission(dimension.get(), view.manager(dimension.get()), permission, allowed);
            }
            if (!allowed && FactoryPermissions.individualPlayerPermissions().contains(permission)) {
                FactoryProtection.closeMenusAfterChange(source.getServer(), dimension.get(), null);
            }
            com.mojang.logging.LogUtils.getLogger().info("Factory {}: {} set public {} to {}", dimension.get(), view.subject(), permission, allowed);
        } catch (IOException | IllegalStateException | IllegalArgumentException | SecurityException e) {
            source.sendFailure(Component.literal("公共权限未保存：" + e.getMessage())); return 0;
        }
        source.sendSuccess(() -> Component.literal(FactoryPermissions.isUnimplemented(permission)
            ? "公共权限已保存，但此权限的行为拦截尚未实现，当前不会生效。"
            : "公共权限已保存；它可能影响无玩家身份的自动化，部分行为可能尚未受到控制。"), false);
        return 1;
    }
}
