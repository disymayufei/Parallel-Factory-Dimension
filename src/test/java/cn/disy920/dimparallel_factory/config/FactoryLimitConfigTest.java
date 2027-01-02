package cn.disy920.dimparallel_factory.config;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FactoryLimitConfigTest {
    @TempDir Path directory;

    @Test
    void missingLimitsEnableBoundedBuffersAndPersistTheNewDefaults() throws Exception {
        DimParallelConfig.load(directory);
        assertEquals(64, DimParallelConfig.factoryTransferBufferItems);
        assertEquals(16, DimParallelConfig.factoryRedstoneMemoryOrders);
        String config = Files.readString(directory.resolve("dimparallel_factory.properties"));
        assertTrue(config.contains("factoryTransferBufferItems=64"));
        assertTrue(config.contains("factoryRedstoneMemoryOrders=16"));
    }

    @Test
    void unreadableFileCannotEnableItemLoss() throws Exception {
        Files.createDirectory(directory.resolve("dimparallel.properties"));
        try {
            DimParallelConfig.load(directory);
            assertEquals(0, DimParallelConfig.factoryTransferBufferItems);
        } finally {
            DimParallelConfig.load(directory.resolve("new-config"));
        }
    }

    @Test
    void oldConfigTakesPriorityAndExplicitZeroOrBadItemLimitsDisableBuffering() throws Exception {
        var legacy = directory.resolve("dimparallel.properties");
        Files.writeString(directory.resolve("dimparallel_factory.properties"), "factoryTransferBufferItems=44\n");
        Files.writeString(legacy, "enabled=true\n");
        DimParallelConfig.load(directory);
        assertEquals(64, DimParallelConfig.factoryTransferBufferItems);
        assertEquals(16, DimParallelConfig.factoryRedstoneMemoryOrders);
        try {
            for (String input : new String[] {"-2", "0", "9", "16", "150", "mistyped"}) {
                Files.writeString(legacy, "factoryTransferBufferItems=" + input + "\nfactoryRedstoneMemoryOrders=" + input + "\n");
                DimParallelConfig.load(directory);
                boolean invalid = input.equals("mistyped");
                assertEquals(invalid ? 0 : Math.clamp(Integer.parseInt(input), 0, 64), DimParallelConfig.factoryTransferBufferItems);
                assertEquals(invalid ? 16 : Math.clamp(Integer.parseInt(input), 0, 16), DimParallelConfig.factoryRedstoneMemoryOrders);
            }
        } finally {
            Files.writeString(legacy, "enabled=true\n");
            DimParallelConfig.load(directory);
        }
    }

    @Test
    void oldConfigsEnableOverlappingWritesAndCanOptOut() throws Exception {
        var config = directory.resolve("dimparallel_factory.properties");
        Files.writeString(config, "enabled=true\n");
        DimParallelConfig.load(directory);
        assertTrue(DimParallelConfig.overlapChunkWrites);
        try {
            Files.writeString(config, "enabled=true\noverlapChunkWrites=false\n");
            DimParallelConfig.load(directory);
            assertFalse(DimParallelConfig.overlapChunkWrites);
            assertTrue(DimParallelConfig.enabled);
        } finally {
            DimParallelConfig.overlapChunkWrites = true;
        }
    }

    @Test
    void tickerPositionCacheCanBeDisabledIndependentlyOfParallelism() throws Exception {
        var config = directory.resolve("dimparallel_factory.properties");
        DimParallelConfig.load(directory);
        assertTrue(DimParallelConfig.cacheBlockEntityTickerPositions);
        Files.writeString(config, "enabled=true\ncacheBlockEntityTickerPositions=false\n");
        DimParallelConfig.load(directory);
        assertTrue(DimParallelConfig.enabled);
        assertFalse(DimParallelConfig.cacheBlockEntityTickerPositions);
        Files.writeString(config, "enabled=true\n");
        DimParallelConfig.load(directory);
        assertTrue(DimParallelConfig.cacheBlockEntityTickerPositions);
    }

    @Test
    void defaultsToTwentyAndCanBeSetByAdministrator() throws Exception {
        DimParallelConfig.load(directory);
        assertEquals(20, DimParallelConfig.maxLoadedFactories);
        Files.writeString(directory.resolve("dimparallel_factory.properties"), "maxLoadedFactories=7\n");
        DimParallelConfig.load(directory);
        assertEquals(7, DimParallelConfig.maxLoadedFactories);
    }

    @Test
    void invalidLimitsFailBackToTwenty() throws Exception {
        for (String value : new String[] {"0", "-1", "not-a-number"}) {
            Files.writeString(directory.resolve("dimparallel_factory.properties"), "maxLoadedFactories=" + value + "\n");
            DimParallelConfig.load(directory);
            assertEquals(20, DimParallelConfig.maxLoadedFactories);
        }
    }
}
