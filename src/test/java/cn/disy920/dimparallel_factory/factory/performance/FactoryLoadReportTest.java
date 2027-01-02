package cn.disy920.dimparallel_factory.factory.performance;

import cn.disy920.dimparallel_factory.factory.performance.DimensionTimings.Kind;
import io.netty.buffer.Unpooled;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FactoryLoadReportTest {
    @Test
    void nestedUpdatesDoNotChargeTheSameTimeTwice() {
        var timer = new DimensionTimings();
        timer.enter(Kind.CHUNK,10);
        timer.enter(Kind.CHUNK,12);
        timer.enter(Kind.LOCK,14);
        assertEquals(5,timer.exit(19));
        assertEquals(3,timer.exit(20));
        assertEquals(4,timer.exit(22));
        timer.enter(Kind.MOB,100);
        timer.enter(Kind.MACHINE,101);
        assertEquals(7,timer.exit(108));
        timer.exit(111);
        timer.enter(Kind.PHYSICS,150);
        timer.exit(170);
        assertArrayEquals(new long[]{4,7,7,20,5,57},timer.summary(100));
    }

    @Test
    void negativeCoordinatesBoundsAndRankLimits() {
        var builder = new FactoryLoadReport.Builder();
        builder.add(BlockPos.asLong(-129,64,0),"outside",100,1);
        builder.add(BlockPos.asLong(0,64,128),"outside",100,1);
        builder.add(BlockPos.asLong(-128,64,-128),"first",2,1);
        builder.add(BlockPos.asLong(127,64,127),"last",3,1);
        for (int i=1;i<=8;i++) {
            builder.add(BlockPos.asLong(-1,i,-1),"hopper",i,2);
        }
        var map = builder.build();
        assertEquals(3,map.cells().size());
        assertEquals(2,map.cells().get(0).nanos());
        assertEquals(3,map.cells().get(255).nanos());
        assertEquals(36,map.cells().get(119).nanos());
        assertEquals(41,map.total().nanos());
        assertEquals(10,map.total().count());
        assertEquals(4,map.total().top().size());
        assertEquals(8,map.total().top().getFirst().nanos());
        assertEquals(5,map.cells().get(119).top().getLast().nanos());
    }

    @Test
    void allThreeMapsAndSixCategoriesFitInOneClientPayload() {
        var builder = new FactoryLoadReport.Builder();
        for (int x=-8;x<8;x++) {
            for (int z=-8;z<8;z++) {
                for (int i=0;i<4;i++) {
                    builder.add(BlockPos.asLong(x*16,i,z*16),"测".repeat(100),100+i,20);
                }
            }
        }
        var map = builder.build();
        var report = new FactoryLoadReport(42,"",20,2100000,true,
            new long[]{100000,200000,300000,400000,500000,600000},
            Map.of(Kind.MOB,map,Kind.MACHINE,map,Kind.CHUNK,map));
        var bytes = new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            FactoryLoadReport.CODEC.encode(bytes,report);
            assertTrue(bytes.readableBytes() < 1048576);
            var decoded = FactoryLoadReport.CODEC.decode(bytes);
            assertEquals(42,decoded.ticket());
            assertTrue(decoded.truncated());
            assertArrayEquals(report.costs(),decoded.costs());
            assertEquals(report.maps(),decoded.maps());
            assertEquals(0,bytes.readableBytes());
        } finally {
            bytes.release();
        }
    }
}
