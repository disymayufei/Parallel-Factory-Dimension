package cn.disy920.dimparallel_factory.config;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class SingleplayerPolicyTest {
    @TempDir Path directory;

    @Test
    void integratedServerDefaultsOffWhileDedicatedRemainsEnabled() throws Exception {
        Files.writeString(directory.resolve("dimparallel_factory.properties"), "enabled=true\n");
        try {
            DimParallelConfig.load(directory);
            DimensionTickCoordinator.configureServer(false);
            assertFalse(DimensionTickCoordinator.serverFeaturesEnabled());
            assertFalse(DimensionTickCoordinator.isEnabled());
            DimensionTickCoordinator.configureServer(true);
            assertTrue(DimensionTickCoordinator.serverFeaturesEnabled());
            assertTrue(DimensionTickCoordinator.isEnabled());
            Files.writeString(directory.resolve("dimparallel_factory.properties"), "enabled=true\nmaxThreads=7\n");
            DimParallelConfig.saveSingleplayerSetting(directory, true);
            assertTrue(DimParallelConfig.enabledInSingleplayer);
            DimParallelConfig.enabledInSingleplayer = false;
            DimParallelConfig.load(directory);
            assertEquals(7, DimParallelConfig.maxThreads);
            DimensionTickCoordinator.configureServer(false);
            assertTrue(DimensionTickCoordinator.isEnabled());
            DimParallelConfig.saveSingleplayerSetting(directory, false);
            assertTrue(DimensionTickCoordinator.isEnabled());
            DimensionTickCoordinator.configureServer(false);
            assertFalse(DimensionTickCoordinator.serverFeaturesEnabled());
        } finally {
            DimensionTickCoordinator.shutdown();
            DimParallelConfig.enabledInSingleplayer = false;
        }
    }
}
