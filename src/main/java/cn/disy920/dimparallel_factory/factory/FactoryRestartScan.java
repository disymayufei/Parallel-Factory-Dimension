package cn.disy920.dimparallel_factory.factory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNull;

/** 直接读取存盘的区块和子层加载票，无需创建维度实例。 */
final class FactoryRestartScan {
    private FactoryRestartScan() {}

    record Activity(boolean forcedChunks, boolean sableTickets) {
        boolean requiresLoad() { return forcedChunks || sableTickets; }
    }

    static boolean requiresLoad(@NotNull Path dimension) throws IOException {
        return scan(dimension).requiresLoad();
    }

    static @NotNull Activity scan(@NotNull Path dimension) throws IOException {
        Path dataDir = dimension.resolve("data");
        CompoundTag chunks = read(dataDir.resolve("chunks.dat"));
        CompoundTag sable = read(dataDir.resolve("sable_sub_level_force_load_tickets.dat"));
        boolean vanilla = false;
        boolean modded = false;
        boolean sublevels = false;
        if (chunks != null) {
            if (chunks.contains("Forced") && !chunks.contains("Forced", Tag.TAG_LONG_ARRAY)) {
                throw new IOException("Invalid forced chunk data");
            }
            vanilla = chunks.getLongArray("Forced").length != 0;
            modded = nonEmptyCompoundList(chunks, "ModForced");
        }
        if (sable != null) {
            sublevels = nonEmptyCompoundList(sable, "tickets");
        }
        return new Activity(vanilla || modded, sublevels);
    }

    private static boolean nonEmptyCompoundList(CompoundTag parent, String name) throws IOException {
        if (!parent.contains(name)) {
            return false;
        }
        Tag value = parent.get(name);
        if (!(value instanceof ListTag list) || (!list.isEmpty() && list.getElementType() != Tag.TAG_COMPOUND)) {
            throw new IOException("Invalid ticket list: " + name);
        }
        return !list.isEmpty();
    }

    private static @Nullable CompoundTag read(@NotNull Path path) throws IOException {
        if (Files.notExists(path)) {
            return null;
        }
        try {
            CompoundTag root = NbtIo.readCompressed(path, NbtAccounter.create(16L * 1024 * 1024));
            if (!root.contains("data", Tag.TAG_COMPOUND)) {
                throw new IOException("Missing data in " + path);
            }
            return root.getCompound("data");
        } catch (RuntimeException exception) {
            throw new IOException("Cannot read ticket data in " + path, exception);
        }
    }
}
