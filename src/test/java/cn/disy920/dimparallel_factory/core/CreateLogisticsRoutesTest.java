package cn.disy920.dimparallel_factory.core;

import java.util.Set;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class CreateLogisticsRoutesTest {
    @Test
    void tracksRemoteStockAcrossRebindingAndUnloading() {
        var routes = new CreateLogisticsRoutes<String>();
        var frequency = UUID.randomUUID();
        var other = UUID.randomUUID();
        var supplier = new Object();
        var reader = new Object();
        var secondSupplier = new Object();
        routes.update(supplier, "A", frequency, true);
        routes.update(reader, "B", other, false);
        assertEquals(Map.of(), routes.remoteSources());
        routes.update(reader, "B", frequency, false);
        var previousTick = routes.remoteSources();
        assertEquals(Map.of("B", Set.of("A")), previousTick);
        routes.update(secondSupplier, "B", frequency, true);
        var suppliers = routes.supplierLevels(frequency);
        assertEquals(Set.of("A", "B"), suppliers);
        routes.update(new Object(), "A", frequency, false);
        assertEquals(Map.of("A", Set.of("B"), "B", Set.of("A")), routes.remoteSources());
        routes.remove(secondSupplier);
        assertEquals(Set.of("A"), routes.supplierLevels(frequency));
        assertEquals(Map.of("B", Set.of("A")), routes.remoteSources());
        routes.update(reader, "B", null, false);
        assertEquals(Map.of(), routes.remoteSources());
        routes.update(reader, "B", frequency, false);
        routes.unload("A");
        assertEquals(Set.of(), routes.supplierLevels(frequency));
        assertEquals(Set.of("A", "B"), suppliers);
        assertEquals(Map.of(), routes.remoteSources());
        assertEquals(Map.of("B", Set.of("A")), previousTick);
    }
}
