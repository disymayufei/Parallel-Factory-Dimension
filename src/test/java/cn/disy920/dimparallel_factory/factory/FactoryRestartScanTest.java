package cn.disy920.dimparallel_factory.factory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FactoryRestartScanTest {
    @TempDir Path dimension;

    private void write(String file, CompoundTag data) throws IOException {
        Path folder = dimension.resolve("data");
        Files.createDirectories(folder);
        CompoundTag root = new CompoundTag();
        root.put("data", data);
        NbtIo.writeCompressed(root, folder.resolve(file));
    }

    @Test
    void emptyWorldDoesNotNeedAutomaticLoad() throws Exception {
        assertFalse(FactoryRestartScan.requiresLoad(dimension));
        var chunks = new CompoundTag();
        chunks.putLongArray("Forced", new long[0]);
        write("chunks.dat", chunks);
        var sable = new CompoundTag();
        sable.put("tickets", new ListTag());
        write("sable_sub_level_force_load_tickets.dat", sable);
        assertFalse(FactoryRestartScan.requiresLoad(dimension));
    }

    @Test
    void vanillaNeoForgeAndSableTicketsEachRequireLoad() throws Exception {
        var chunks = new CompoundTag();
        chunks.putLongArray("Forced", new long[] {123});
        write("chunks.dat", chunks);
        assertTrue(FactoryRestartScan.requiresLoad(dimension));

        chunks.putLongArray("Forced", new long[0]);
        ListTag modForced = new ListTag();
        modForced.add(new CompoundTag());
        chunks.put("ModForced", modForced);
        write("chunks.dat", chunks);
        assertTrue(FactoryRestartScan.requiresLoad(dimension));

        chunks.remove("ModForced");
        write("chunks.dat", chunks);
        var sable = new CompoundTag();
        ListTag tickets = new ListTag();
        tickets.add(new CompoundTag());
        sable.put("tickets", tickets);
        write("sable_sub_level_force_load_tickets.dat", sable);
        assertTrue(FactoryRestartScan.requiresLoad(dimension));
    }

    @Test
    void corruptOrUnexpectedTicketFilesFailClosed() throws Exception {
        Path folder = Files.createDirectories(dimension.resolve("data"));
        Files.writeString(folder.resolve("chunks.dat"), "invalid data");
        assertThrows(IOException.class, () -> FactoryRestartScan.requiresLoad(dimension));
        var wrong = new CompoundTag();
        wrong.putString("Forced", "not an array");
        write("chunks.dat", wrong);
        assertThrows(IOException.class, () -> FactoryRestartScan.requiresLoad(dimension));
    }
}
