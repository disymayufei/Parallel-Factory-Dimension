package cn.disy920.dimparallel_factory.factory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FactoryStoreTest {
    @TempDir Path directory;
    @Test
    void saveAndLoadKeepFactoryOwnership() throws Exception {
        var owner = UUID.randomUUID();
        var registry = new FactoryRegistry();
        registry.register("factory:one", owner);
        FactoryStore.save(directory.resolve("factories.dat"), registry);
        assertEquals("factory:one", FactoryStore.load(directory.resolve("factories.dat")).ownedBy(owner).orElseThrow());
    }

    @Test
    void corruptExistingFileDoesNotBecomeEmptyRegistry() throws Exception {
        Path file = directory.resolve("factories.dat");
        Files.writeString(file, "corrupt");
        assertThrows(Exception.class, () -> FactoryStore.load(file));
    }
}
