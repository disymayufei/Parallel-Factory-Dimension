package cn.disy920.dimparallel_factory.factory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

/** 读取注册表时，已有数据损坏就拒绝加载，避免用空表覆盖存档。 */
public final class FactoryStore {
    private FactoryStore() {}

    public static FactoryRegistry load(Path file) throws IOException {
        if (Files.notExists(file)) {
            return new FactoryRegistry();
        }
        try {
            return FactoryRegistry.read(NbtIo.readCompressed(file, NbtAccounter.create(16L * 1024 * 1024)));
        } catch (RuntimeException e) {
            throw new IOException("Invalid factory registry: " + file, e);
        }
    }

    public static void save(Path file, FactoryRegistry registry) throws IOException {
        Path target = file.toAbsolutePath();
        Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(target.getParent(), ".factories-", ".tmp");
        try {
            NbtIo.writeCompressed(registry.write(), temp);
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
