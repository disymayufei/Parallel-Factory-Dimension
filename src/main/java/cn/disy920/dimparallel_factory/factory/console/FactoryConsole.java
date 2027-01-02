package cn.disy920.dimparallel_factory.factory.console;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.FactoryService;
import cn.disy920.dimparallel_factory.factory.performance.FactoryHeat;
import cn.disy920.dimparallel_factory.factory.performance.FactoryHeatControl;
import cn.disy920.dimparallel_factory.factory.performance.FactoryHeatSnapshot;
import cn.disy920.dimparallel_factory.factory.performance.FactoryTickMonitor;
import cn.disy920.dimparallel_factory.factory.permission.FactoryAdmission;
import cn.disy920.dimparallel_factory.factory.travel.SpacetimeGear;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.io.IOException;
import java.util.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ForcedChunksSavedData;

public final class FactoryConsole {
    private static final int PEOPLE_PAGE = 32;
    private FactoryConsole() {}

    public static boolean mayTravel(FactoryService service, String id, UUID subject, boolean creativeGearBypass) {
        return service.ownerOf(id).isPresent() && FactoryAdmission.mayStay(service,id,subject,creativeGearBypass)
            && FactoryAdmission.mayUseGear(service,id,subject,creativeGearBypass);
    }

    public static String destination(ServerPlayer p) { return FactoryRuntime.require(p.serverLevel().getServer()).destination(p.serverLevel().getServer(), p.getUUID()); }

    static int forced(ServerLevel level) {
        var data = level.getDataStorage().get(ForcedChunksSavedData.factory(), "chunks");
        if (data == null) {
            return 0;
        }
        var chunks = new LongOpenHashSet(data.getChunks());
        data.getBlockForcedChunks().getChunks().values().forEach(chunks::addAll);
        data.getBlockForcedChunks().getTickingChunks().values().forEach(chunks::addAll);
        data.getEntityForcedChunks().getChunks().values().forEach(chunks::addAll);
        data.getEntityForcedChunks().getTickingChunks().values().forEach(chunks::addAll);
        return chunks.size();
    }

    public static void sendPicker(ServerPlayer p, String token, boolean creativeGearBypass) {
        send(new FactoryViewer(p, null), ConsoleSnapshot.Mode.PICK, token, "", 0, creativeGearBypass);
    }

    static void send(FactoryViewer view, ConsoleSnapshot.Mode mode, String token, String message, int page) {
        send(view, mode, token, message, page, false);
    }

    private static void send(FactoryViewer view, ConsoleSnapshot.Mode mode, String token, String message, int page,
            boolean creativeGearBypass) {
        var p = view.player();
        UUID subject = view.subject();
        var server = p.serverLevel().getServer();
        var service = FactoryRuntime.require(server);
        var rows = new ArrayList<ConsoleSnapshot.Row>();
        var heat = new HashMap<String,FactoryHeatSnapshot.Entry>();
        for (String id : service.dimensions().stream().sorted().toList()) {
            UUID owner = service.ownerOf(id).orElseThrow();
            boolean manage = service.canManage(id,view.manager(id)), travel = mayTravel(service,id,subject,creativeGearBypass);
            if (mode == ConsoleSnapshot.Mode.PICK ? !travel : !travel && !manage) {
                continue;
            }
            var key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id));
            var level = server.getLevel(key);
            var stage=FactoryHeatControl.stage(level,service,id);
            if (stage!=FactoryHeat.Stage.NORMAL) {
                heat.put(id,new FactoryHeatSnapshot.Entry(stage,FactoryHeatControl.description(level,stage)));
            }
            double ms = level == null ? -1 : FactoryTickMonitor.snapshot(level).map(s -> s.averageNanos()/1e6).orElse(-1d);
            rows.add(new ConsoleSnapshot.Row(id,owner,FactoryDisplayName.playerName(server,owner),service.suffix(id),
                service.slot(id),manage,travel,level != null,FactoryRuntime.loader(server).isClosing(key),
                level == null ? 0 : forced(level),ms,level == null ? 0 : level.players().size()));
        }
        rows.sort(Comparator.<ConsoleSnapshot.Row,Boolean>comparing(r -> !r.owner().equals(subject))
            .thenComparing(ConsoleSnapshot.Row::ownerName).thenComparing(ConsoleSnapshot.Row::owner)
            .thenComparingInt(ConsoleSnapshot.Row::number));
        var people = new ArrayList<ConsoleSnapshot.Person>();
        int pages = 0;
        if (mode == ConsoleSnapshot.Mode.PLAYERS) {
            var own = token.isEmpty() ? service.ownedBy(subject).orElse("") : token;
            if (!own.isEmpty() && !service.ownerOf(own).filter(view.manager(own)::equals).isPresent()) {
                throw new SecurityException("请选择自己的工厂");
            }
            var known = FactoryPlayerSearch.knownNames(server);
            known.remove(subject);
            var sorted = known.entrySet().stream().map(e -> new ConsoleSnapshot.Person(e.getKey(),e.getValue(),
                server.getPlayerList().getPlayer(e.getKey()) != null, !own.isEmpty() && service.canManage(own,e.getKey())))
                .sorted(Comparator.comparing(ConsoleSnapshot.Person::online).reversed().thenComparing(ConsoleSnapshot.Person::name,String.CASE_INSENSITIVE_ORDER)).toList();
            pages = Math.max(1,(sorted.size()+PEOPLE_PAGE-1)/PEOPLE_PAGE);
            page = Math.clamp(page,0,pages-1);
            people.addAll(sorted.subList(page*PEOPLE_PAGE,Math.min(sorted.size(),(page+1)*PEOPLE_PAGE)));
        }
        String saved = service.destination(server, subject);
        String destination = rows.stream().anyMatch(r -> r.travel() && r.id().equals(saved)) ? saved : "";
        view.send(new ConsoleSnapshot(mode,token,destination,rows,people,page,pages,message));
        if (net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(p.connection,FactoryHeatSnapshot.TYPE.id())) {
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p,new FactoryHeatSnapshot(Optional.ofNullable(view.delegated()),heat));
        }
        if (mode == ConsoleSnapshot.Mode.OPEN || mode == ConsoleSnapshot.Mode.PICK) {
            FactoryInbox.sync(view);
        }
    }

    public static void handle(ServerPlayer p, ConsoleRequest req) {
        handle(new FactoryViewer(p, null), req);
    }

    static void handle(FactoryViewer view, ConsoleRequest req) {
        var p = view.player();
        UUID subject = view.subject();
        boolean mainHandOnly = req.action() == ConsoleRequest.Action.OPEN || req.action() == ConsoleRequest.Action.CREATIVE_REFRESH;
        if (!DimensionTickCoordinator.serverFeaturesEnabled() || !p.isAlive() || !SpacetimeGear.holdsUsableGear(p, mainHandOnly)) {
            return;
        }
        var server = p.serverLevel().getServer();
        var service = FactoryRuntime.require(server);
        String id = req.dimension(), value = req.value();
        String message = "";
        var mode = ConsoleSnapshot.Mode.UPDATE;
        try {
            switch (req.action()) {
                case OPEN -> {
                    if (view.delegated() == null && CreativeConsoleSnapshot.send(p, true, "")) {
                        return;
                    }
                    if (view.delegated() == null) {
                        service.ensureOwned(subject);
                    }
                    mode = ConsoleSnapshot.Mode.OPEN;
                }
                case CREATIVE_FIND -> { FactoryPlayerSearch.search(p, value); return; }
                case CREATIVE_REFRESH -> { CreativeConsoleSnapshot.send(p, false, id); return; }
                case CREATIVE_UNLOAD -> {
                    FactoryRuntime.loader(server).requestCreativeUnload(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(id)),subject);
                    p.sendSystemMessage(Component.literal("已请求卸载，正在等待安全存盘"));
                    CreativeConsoleSnapshot.send(p, false, "");
                    return;
                }
                case REFRESH -> {
                    if (view.delegated() != null) {
                        FactoryInbox.sync(view);
                    }
                }
                case PLAYERS -> { send(view,ConsoleSnapshot.Mode.PLAYERS,id,"",Integer.parseInt(value)); return; }
                case TRAVEL -> { SpacetimeGear.choose(p,id,value); return; }
                case DESTINATION, CLEAR -> {
                    if (req.action() != ConsoleRequest.Action.CLEAR && !mayTravel(service,id,subject,false)) {
                        throw new SecurityException("没有进入该工厂的权限");
                    }
                    service.setDestination(subject, req.action() == ConsoleRequest.Action.CLEAR ? "" : id);
                    message = req.action() == ConsoleRequest.Action.CLEAR ? "已取消默认传送地" : "已设为传送地";
                }
                case RENAME -> {
                    var owner = service.ownerOf(id).orElseThrow();
                    String suffix = FactoryDisplayName.stripOwnerPrefix(FactoryDisplayName.playerName(server,owner), value);
                    service.rename(id,subject,suffix);
                    message = "维度名称已保存";
                }
                case GRANT, REVOKE -> {
                    if (!service.ownerOf(id).filter(view.manager(id)::equals).isPresent()) {
                        throw new SecurityException("只有工厂主可以设置管理员");
                    }
                    UUID target = UUID.fromString(value);
                    if (target.equals(subject)) {
                        throw new IllegalArgumentException("工厂主已经拥有管理权限");
                    }
                    // 公共权限和个人权限界面共用这条注册表授权记录。
                    service.setPermission(id,view.manager(id),target,"admin",req.action() == ConsoleRequest.Action.GRANT);
                    message = "已保存管理员设置";
                }
                case HEAT_TRIAL -> { FactoryHeatControl.trial(server, view.manager(id), id); message="已开始低速试运行"; }
                case UNLOAD -> {
                    var key = ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(id));
                    if (view.delegated() == null) {
                        FactoryRuntime.loader(server).requestUnload(key, subject);
                    } else {
                        FactoryRuntime.loader(server).requestCreativeUnload(key, p.getUUID(), subject);
                    }
                    message = "已请求卸载，正在等待安全存盘";
                }
            }
            send(view,mode,"",message,0);
        } catch (IOException | IllegalStateException | IllegalArgumentException | SecurityException | NoSuchElementException e) {
            String reason = e.getMessage() == null ? "工厂不可用" : e.getMessage();
            p.sendSystemMessage(Component.literal("工厂操作失败：" + reason));
            if (req.action() == ConsoleRequest.Action.CREATIVE_UNLOAD) {
                CreativeConsoleSnapshot.send(p, false, id);
            } else if (req.action() != ConsoleRequest.Action.TRAVEL) {
                send(view,ConsoleSnapshot.Mode.UPDATE,"",reason,0);
            }
        }
    }
}
