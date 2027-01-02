package cn.disy920.dimparallel_factory.freight;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.UUID;
import java.util.zip.CRC32C;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;

/** Versioned, independently checksummed frames. A short last append is never a committed parcel. */
final class FreightFrames {
    private static final int MAGIC = 0x50464401;
    // An older reader must fail closed instead of offering a stale belt copy twice.
    private static final int BATCH = 0x50464403;
    private static final int STAMPED = 0x50464404;
    static final int BATCH_LIMIT = 64;
    private static final int HEADER = 16;
    private static final int MAX_BYTES = 8 * 1024 * 1024;
    // v2: immutable extent header, v1 records with a non-padding fence, then unused bytes.
    // The suffix also identifies a damaged/truncated header, even for a zero-length file.
    static final String RESERVED = "v2.admissions";
    static final int CAPACITY = 256 * 1024;
    static final int START = 20;
    private static final int EXTENT = 0x50464402;
    private static final byte PAD = (byte) 0xa5;
    // The terminator differs from the untouched fill in every bit of every byte.
    private static final int FENCE = 0x5a5a5a5a;

    private FreightFrames() {}

    record Entry(UUID id, CompoundTag tag) {}

    static ByteBuffer encode(Entry entry) throws IOException {
        var bytes = new ByteArrayOutputStream(256);
        try (var data = new DataOutputStream(bytes)) {
            data.writeLong(entry.id.getMostSignificantBits());
            data.writeLong(entry.id.getLeastSignificantBits());
            NbtIo.write(entry.tag, data);
        }
        // Keep the legacy atomic-file path available for unusually large modded stacks.
        if (bytes.size() > MAX_BYTES) {
            return null;
        }
        byte[] payload = bytes.toByteArray();
        return ByteBuffer.allocate(HEADER + payload.length)
            .putInt(entry.tag.contains(BeltDebits.SOURCE) ? STAMPED : MAGIC)
            .putInt(payload.length).putInt(~payload.length)
            .putInt(checksum(payload)).put(payload).flip();
    }

    // One torn write must never leave a deliverable prefix of a belt transaction.
    // Inner frames keep their own IDs, checksums and fences for later compaction.
    static ByteBuffer batch(Collection<ByteBuffer> frames) throws IOException {
        if (frames.isEmpty() || frames.size() > BATCH_LIMIT) {
            throw new IOException("Invalid freight batch count");
        }
        int length = 0;
        for (var frame : frames) {
            if (frame == null || space(frame) > CAPACITY - START - HEADER - Integer.BYTES - length) {
                throw new IOException("Freight batch exceeds one extent");
            }
            length += space(frame);
        }
        var batch = ByteBuffer.allocate(HEADER + length).position(HEADER);
        for (var frame : frames) {
            put(batch, frame);
        }
        var crc = new CRC32C();
        crc.update(batch.array(), HEADER, length);
        batch.rewind().putInt(BATCH).putInt(length).putInt(~length).putInt((int) crc.getValue());
        return batch.rewind();
    }

    static boolean fitsBatch(ByteBuffer frame) {
        // Allow 64 maximum-size candidates without splitting a transfer after taking it.
        return frame != null && space(frame) <= (CAPACITY - START - HEADER - Integer.BYTES) / BATCH_LIMIT;
    }

    private static int checksum(byte[] payload) {
        var crc = new CRC32C();
        crc.update(payload, 0, payload.length);
        return (int) crc.getValue();
    }

    static void write(FileChannel channel, ByteBuffer frame) throws IOException {
        while (frame.hasRemaining()) {
            if (channel.write(frame) <= 0) {
                throw new IOException("Short freight log write");
            }
        }
    }

    static boolean reserved(Path file) {
        return file.getFileName().toString().endsWith("." + RESERVED);
    }

    private static void header(ByteBuffer target, int size, int published) {
        target.putInt(EXTENT).putInt(size).putInt(~size).putInt(published).putInt(~published);
    }

    static void reserve(FileChannel output, int firstBatch) throws IOException {
        var extent = padding(CAPACITY);
        header(extent, CAPACITY, firstBatch);
        write(output, extent.rewind());
    }

    // A compacted segment is sealed. Its full length is part of the immutable prefix.
    static void compact(FileChannel output, Path path, Collection<Entry> entries) throws IOException {
        var buffer = reserved(path) ? ByteBuffer.allocate(CAPACITY).position(START) : null;
        for (var entry : entries) {
            var frame = encode(entry);
            if (frame == null || (buffer != null && space(frame) > buffer.remaining())) {
                throw new IOException("Cannot compact freight frame in " + path);
            }
            if (buffer != null) {
                put(buffer, frame);
            } else {
                write(output, frame);
            }
        }
        if (buffer != null) {
            int length = buffer.position();
            header(buffer.flip(), length, length - START);
            write(output, buffer.rewind());
        }
    }

    static int space(ByteBuffer frame) {
        return frame.remaining() + Integer.BYTES;
    }

    static void put(ByteBuffer bytes, ByteBuffer frame) {
        bytes.put(frame.duplicate()).putInt(FENCE);
    }

    static ByteBuffer padding(int size) {
        var bytes = ByteBuffer.allocate(size);
        Arrays.fill(bytes.array(), PAD);
        return bytes;
    }

    interface Loader {
        void accept(Entry entry) throws IOException;
    }

    // A complete frame with a bad checksum is corruption, not permission to drop the rest.
    static boolean read(Path file, Loader loader) throws IOException {
        long left = Files.size(file);
        try (var input = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            if (!reserved(file)) {
                return readFrames(file, input, left, 0, 0, false, loader);
            }
            if (left <= START || left > CAPACITY || input.readInt() != EXTENT
                    || input.readInt() != left || input.readInt() != ~(int) left) {
                throw new IOException("Invalid reserved freight segment " + file);
            }
            int published = input.readInt();
            if (published <= 0 || published > left - START || input.readInt() != ~published) {
                throw new IOException("Invalid published freight length in " + file);
            }
            byte[] bytes = new byte[(int) left - START];
            input.readFully(bytes);
            int used = bytes.length;
            // Only an uninterrupted suffix of the original fill is free space. Never
            // stop at a zero word, a hole or the first damaged header in a segment.
            while (used > 0 && bytes[used - 1] == PAD) {
                used--;
            }
            if (used < published) {
                throw new IOException("Damaged published freight prefix in " + file);
            }
            return readFrames(file, new DataInputStream(new ByteArrayInputStream(bytes, 0, used)),
                    used, bytes.length, published, false, loader);
        }
    }

    private static boolean readFrames(Path file, DataInputStream input, long left, int capacity,
                                      int published, boolean nested, Loader loader) throws IOException {
        boolean reserved = capacity != 0;
        while (left >= HEADER) {
            int magic = input.readInt();
            int length = input.readInt();
            int inverse = input.readInt();
            int crc = input.readInt();
            if ((magic != MAGIC && magic != STAMPED && magic != BATCH) ||
                    (magic == BATCH && (nested || length > CAPACITY - START - HEADER - Integer.BYTES)) ||
                    length < 19 || length > MAX_BYTES || inverse != ~length) {
                throw new IOException("Invalid freight log header in " + file);
            }
            left -= HEADER;
            int span = HEADER + length + Integer.BYTES;
            if (reserved && (span > capacity || (published > 0 && span > published))) {
                throw new IOException("Freight frame exceeds reservation in " + file);
            }
            if (left < length) {
                return false;
            }
            byte[] data = new byte[length];
            input.readFully(data);
            left -= length;
            if (checksum(data) != crc) {
                throw new IOException("Freight log checksum mismatch in " + file);
            }
            if (reserved) {
                // Even a valid payload is an unfinished v2 append until its full
                // fence is present. Never deliver a partially written record.
                if (left < Integer.BYTES) {
                    checkPrefix(file, input, FENCE, left);
                    return false;
                }
                if (input.readInt() != FENCE) {
                    throw new IOException("Invalid freight frame fence in " + file);
                }
                left -= Integer.BYTES;
                capacity -= span;
                if (published > 0) {
                    published -= span;
                }
            }
            var record = new DataInputStream(new ByteArrayInputStream(data));
            if (magic == BATCH) {
                var entries = new ArrayList<Entry>();
                if (!readFrames(file, record, length, length, length, true, entry -> {
                    if (entries.size() >= BATCH_LIMIT) {
                        throw new IOException("Too many freight entries in " + file);
                    }
                    entries.add(entry);
                }) || entries.isEmpty()) {
                    throw new IOException("Invalid freight batch in " + file);
                }
                for (var entry : entries) {
                    loader.accept(entry);
                }
            } else {
                UUID id = new UUID(record.readLong(), record.readLong());
                var tag = NbtIo.read(record);
                if (tag == null || record.available() != 0 || tag.contains(BeltDebits.SOURCE) != (magic == STAMPED)) {
                    throw new IOException("Invalid freight payload in " + file);
                }
                loader.accept(new Entry(id, tag));
            }
        }
        if (reserved && left > 0) {
            if (published > 0 || capacity < HEADER + 19 + Integer.BYTES) {
                throw new IOException("Unexpected trailing freight bytes in " + file);
            }
            if (left >= Integer.BYTES) {
                int magic = input.readInt();
                if (magic != MAGIC && magic != BATCH && magic != STAMPED) {
                    throw new IOException("Invalid partial freight header in " + file);
                }
            } else {
                checkPrefix(file, input, MAGIC, left);
            }
            if (left >= 8) {
                int length = input.readInt();
                if (length < 19 || length > capacity - HEADER - Integer.BYTES) {
                    throw new IOException("Invalid partial freight length in " + file);
                }
                checkPrefix(file, input, ~length, left - 8);
            }
        }
        return left == 0;
    }

    private static void checkPrefix(Path file, DataInputStream input, int word, long bytes) throws IOException {
        for (int i = 0; i < Math.min(bytes, Integer.BYTES); i++) {
            if (input.readUnsignedByte() != ((word >>> (24 - i * 8)) & 255)) {
                throw new IOException("Damaged freight reservation in " + file);
            }
        }
    }
}
