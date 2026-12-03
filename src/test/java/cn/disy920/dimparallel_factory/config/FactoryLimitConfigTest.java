package cn.disy920.dimparallel_factory.config;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.assertEquals;

class FactoryLimitConfigTest {
    @TempDir Path directory;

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
