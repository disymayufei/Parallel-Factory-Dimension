package cn.disy920.dimparallel_factory.freight;

import java.io.*;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;

/** 每条线路和每个包裹各自使用一条原子写入的记录，不依赖两端区块的存盘顺序。 */
final class FreightJournal {
    final Path directory;
    volatile UUID session = UUID.randomUUID();
    FreightJournal(Path directory) throws IOException {
        this.directory = Files.createDirectories(directory);
        // 先补完上次中断的部分提取，再让运输网络读取包裹。
        try (var files = Files.newDirectoryStream(directory, "*.split")) {
            for (Path path : files) {
                String name = path.getFileName().toString();
                finishSplit(UUID.fromString(name.substring(0, name.length() - ".split".length())), NbtIo.read(path));
            }
        }
    }

    Path file(UUID id, String kind) { return directory.resolve(id + "." + kind); }

    void split(UUID batch, CompoundTag remainder, UUID receiptId, CompoundTag receipt) throws IOException {
        CompoundTag staged = remainder.copy();
        staged.putUUID("split_receipt_id", receiptId);
        staged.put("split_receipt", receipt);
        write(batch, "split", staged);
        finishSplit(batch, staged);
    }

    private void finishSplit(UUID batch, CompoundTag staged) throws IOException {
        if (staged == null || !staged.hasUUID("split_receipt_id") || !staged.contains("split_receipt", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            throw new IOException("Invalid staged freight split: " + batch);
        }
        // 同一次提取始终使用相同的回执 ID，即使回执已经写入，重放操作也不会重复记账。
        write(staged.getUUID("split_receipt_id"), "parcel", staged.getCompound("split_receipt"));
        Files.move(file(batch, "split"), file(batch, "parcel"), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        syncDirectory();
    }

    void write(UUID id, String kind, CompoundTag data) throws IOException {
        Path temp = Files.createTempFile(directory, "freight-", ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE);
                 var out = new DataOutputStream(new BufferedOutputStream(Channels.newOutputStream(channel)))) {
                NbtIo.write(data, out);
                out.flush();
                channel.force(true);
            }
            Files.move(temp, file(id, kind), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            syncDirectory();
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    void remove(UUID id, String kind) throws IOException {
        Files.delete(file(id, kind));
        syncDirectory();
    }

    private void syncDirectory() throws IOException { syncDirectory(directory); }
    static void syncDirectory(Path directory) throws IOException {
        // Windows 不支持为目录打开 FileChannel。
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) { channel.force(true); }
        }
    }

    boolean clean(UUID epoch) { return Files.isRegularFile(file(epoch, "clean")); }
}
