package clock;

import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Run only in a disposable loopback test world using a fresh factory. */
@Mod("clock_probe")
@EventBusSubscriber(modid = "clock_probe")
public class WrenchProbe {
    private static boolean ran;
    private static boolean forceRollback;
    private static boolean automation;
    private static final UUID OWNER = new UUID(5, 17);
    private static final UUID GUEST = new UUID(5, 18);
    private static final BlockPos POS = new BlockPos(5, 83, 5);
    private static final boolean BASELINE = "baseline".equals(System.getProperty("clock.mode"));

    @SubscribeEvent
    public static void rollback(BlockEvent.EntityPlaceEvent event) {
        if (forceRollback && POS.equals(event.getPos()) && event.getEntity() instanceof ServerPlayer player
                && GUEST.equals(player.getUUID())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) throws Exception {
        var server = event.getServer();
        if (ran || server.getTickCount() < 12 || !"disposable".equals(System.getProperty("clock.probe"))) return;
        ran = true;
        try {
            var service = FactoryRuntime.require(server);
            String id = service.ensureOwned(OWNER);
            var level = FactoryRuntime.loader(server).load(ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.parse(id))).orElseThrow();
            level.getChunkAt(POS);
            for (String rule : new String[]{"use_block", "container", "place_block"}) {
                service.setPermission(id, OWNER, GUEST, rule, true);
            }
            service.setPermission(id, OWNER, GUEST, "break_block", false);
            for (String block : new String[]{"fluid_tank", "industrial_iron_block"}) {
                check(level, block, true, false, false, false);
                check(level, block, true, true, false, false);
                check(level, block, true, false, true, false);
            }
            check(level, "fluid_tank", false, false, false, false);
            check(server.overworld(), "fluid_tank", true, false, false, true);
            service.setPermission(id, OWNER, GUEST, "break_block", true);
            check(level, "fluid_tank", true, false, false, true);
            check(level, "industrial_iron_block", true, true, false, true);
            forceRollback = true;
            try {
                check(level, "fluid_tank", true, false, false, false);
                check(level, "industrial_iron_block", true, true, false, false);
            } finally {
                forceRollback = false;
            }
            service.setPermission(id, OWNER, GUEST, "place_block", false);
            check(level, "fluid_tank", true, false, false, true);
            check(level, "industrial_iron_block", true, true, false, true);
            check(level, "fluid_tank", true, false, true, true);
            var builder = new FakePlayer(level, new GameProfile(GUEST, "WrenchGuest"));
            builder.getAbilities().mayBuild = true;
            builder.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Blocks.STONE));
            var placement = new BlockHitResult(Vec3.atCenterOf(POS), Direction.UP, POS, false);
            level.setBlock(POS, Blocks.AIR.defaultBlockState(), 3);
            var placed = builder.gameMode.useItemOn(builder, level, builder.getMainHandItem(), InteractionHand.MAIN_HAND, placement);
            if (placed != InteractionResult.FAIL || !level.getBlockState(POS).isAir()
                    || builder.getMainHandItem().getCount() != 1) throw new AssertionError("placement bypass");
            System.out.println("WRENCH_PLACE denied=true");
            service.setPermission(id, OWNER, GUEST, "break_block", false);
            check(level, "fluid_tank", true, true, false, false);
            automation = true;
            check(level, "fluid_tank", true, false, true, false);
            check(level, "industrial_iron_block", true, true, true, false);
            service.setPermission(id, OWNER, GUEST, "break_block", true);
            check(level, "fluid_tank", true, false, true, true);
            System.out.println("WRENCH_PASS baseline=" + BASELINE);
        } finally {
            server.halt(false);
        }
    }

    private static void check(ServerLevel level, String name, boolean shift, boolean offhand, boolean direct,
                              boolean remove) {
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:" + name));
        if (block == Blocks.AIR) throw new AssertionError(name);
        level.setBlock(POS, Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(POS, block.defaultBlockState(), 3);
        var original = level.getBlockEntity(POS);
        var profile = new GameProfile(GUEST, "WrenchGuest");
        ServerPlayer guest = automation ? new FakePlayer(level, profile)
            : new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
        io.netty.channel.embedded.EmbeddedChannel channel = null;
        if (!automation) {
            var connection = new Connection(PacketFlow.SERVERBOUND);
            channel = new io.netty.channel.embedded.EmbeddedChannel(connection);
            new ServerGamePacketListenerImpl(level.getServer(), connection, guest,
                CommonListenerCookie.createInitial(profile, false)) {
                @Override public void send(Packet<?> packet, PacketSendListener listener) {}
            };
        }
        guest.setPos(5, 83, 4);
        guest.getAbilities().mayBuild = true;
        guest.setShiftKeyDown(shift);
        var hand = offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("create:wrench")));
        guest.setItemInHand(hand, tool);
        var hit = new BlockHitResult(Vec3.atCenterOf(POS), Direction.UP, POS, false);
        var area = new AABB(POS).inflate(2);
        int drops = level.getEntitiesOfClass(ItemEntity.class, area).size();
        int attempts = shift && !remove ? 5 : 1;
        InteractionResult result = InteractionResult.PASS;
        for (int i = 0; i < attempts; i++) {
            result = direct ? tool.getItem().useOn(new UseOnContext(guest, hand, hit))
                : guest.gameMode.useItemOn(guest, level, tool, hand, hit);
        }
        int count = guest.getInventory().countItem(block.asItem());
        boolean gone = level.getBlockState(POS).isAir();
        int spawned = level.getEntitiesOfClass(ItemEntity.class, area).size() - drops;
        if (channel != null) channel.finishAndReleaseAll();
        System.out.println("WRENCH " + name + " shift=" + shift + " off=" + offhand + " direct=" + direct
            + " rollback=" + forceRollback + " remove=" + remove + " result=" + result + " gone=" + gone + " count=" + count + " drops=" + spawned);
        if (!BASELINE && (gone != remove || count != (remove ? 1 : 0) || spawned != 0
            || (!remove && (!level.getBlockState(POS).is(block) || (forceRollback
                ? (level.getBlockEntity(POS) == null) != (original == null) : level.getBlockEntity(POS) != original)))
            || (shift && !remove ? result != InteractionResult.FAIL : !result.consumesAction()))) {
            throw new AssertionError("unexpected wrench result " + name);
        }
    }
}
