import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import net.jpountz.lz4.LZ4FrameInputStream;
import net.jpountz.lz4.LZ4FrameOutputStream;

/** Builds a separate native resource from a known, unmodified BetterTPS 1.0.1.0 archive. */
public final class NativeBundle {
    private static final String BUNDLE = "natives/sable_rapier/sable_rapier_binaries.zip.l4z";
    private static final String UPSTREAM = "0b988717023c689098e127ce7c39f451a5e9d4d2cc73fff4e6d3bcbae57aae5a";
    private static final String WIN = "sable_rapier_x86_64_windows.dll";
    private static final String LINUX = "sable_rapier_x86_64_linux.so";

    private static Map<String,byte[]> read(byte[] data) throws IOException {
        var entries = new LinkedHashMap<String,byte[]>();
        try (var in = new ZipInputStream(new LZ4FrameInputStream(new ByteArrayInputStream(data)))) {
            for (var entry=in.getNextEntry();entry!=null;entry=in.getNextEntry()) {
                if (entry.isDirectory() || !entry.getName().matches("sable_rapier_[A-Za-z_0-9]+[.](so|dll|dylib)")
                        || entries.put(entry.getName(),in.readAllBytes())!=null) {
                    throw new IOException("Unexpected native entry");
                }
            }
        }
        if (entries.size()!=6 || !entries.containsKey(WIN) || !entries.containsKey(LINUX)) {
            throw new IOException("Incomplete archive");
        }
        return entries;
    }

    private static String digest(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private static Map<String,byte[]> original(String path) throws Exception {
        byte[] archive;
        try (var jar=new ZipFile(path)) {
            var entry=jar.getEntry(BUNDLE);
            if (entry==null) {
                throw new IOException("Missing Rapier native bundle");
            }
            archive=jar.getInputStream(entry).readAllBytes();
        }
        if (!UPSTREAM.equals(digest(archive))) {
            throw new IOException("Unexpected upstream Rapier bundle");
        }
        return read(archive);
    }

    public static void main(String[] args) throws Exception {
        if (args.length==3 && "--extract-release".equals(args[0])) {
            var entries=original(args[1]);
            var win=Path.of(args[2]+".dll");
            var linux=Path.of(args[2]+".so");
            if (Files.exists(win) || Files.exists(linux)) {
                throw new IOException("Choose a new destination prefix");
            }
            Files.write(win,entries.get(WIN),StandardOpenOption.CREATE_NEW);
            Files.write(linux,entries.get(LINUX),StandardOpenOption.CREATE_NEW);
            System.out.println(win+" "+digest(entries.get(WIN)));
            System.out.println(linux+" "+digest(entries.get(LINUX)));
            return;
        }
        if (args.length!=4) {
            throw new IllegalArgumentException("Expected original.jar new.dll new.so output.l4z or --extract-release original.jar prefix");
        }
        var entries=original(args[0]);
        entries.put(WIN,Files.readAllBytes(Path.of(args[1])));
        entries.put(LINUX,Files.readAllBytes(Path.of(args[2])));
        var dst=new ByteArrayOutputStream();
        try (var out=new ZipOutputStream(new LZ4FrameOutputStream(dst))) {
            for (var e:entries.entrySet()) {
                var entry=new ZipEntry(e.getKey());
                entry.setTimeLocal(java.time.LocalDateTime.of(2026,12,19,0,0));
                out.putNextEntry(entry);
                out.write(e.getValue());
                out.closeEntry();
            }
        }
        byte[] result=dst.toByteArray();
        var check=read(result);
        for (var e:entries.entrySet()) {
            if (!Arrays.equals(check.get(e.getKey()),e.getValue())) {
                throw new IOException("Failed round trip " + e.getKey());
            }
        }
        Files.write(Path.of(args[3]),result);
        System.out.println(WIN+" "+digest(entries.get(WIN)));
        System.out.println(LINUX+" "+digest(entries.get(LINUX)));
    }
}
