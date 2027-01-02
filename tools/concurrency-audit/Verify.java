import cn.disy920.dimparallel_factory.core.SharedTablePatches;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.*;
import java.io.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/** Prove each marker changes actual bytecode and passes the ASM basic stack verifier, without loading mods. */
public class Verify {
    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args[0]);
        var markers = Files.readString(Path.of(args[1]));
        var targets = new TreeSet<String>();
        var matcher = Pattern.compile("targets = \"([^\"]+)\"").matcher(markers);
        while (matcher.find()) {
            targets.add(matcher.group(1).replace('.', '/'));
        }
        if (targets.isEmpty()) {
            throw new IllegalArgumentException("Empty marker list");
        }
        var jars = new HashSet<String>();
        for (String line : Files.readAllLines(dir.resolve("classes.tsv"))) {
            var data = line.split("\t");
            if (targets.contains(data[1])) {
                jars.add(data[0]);
            }
        }
        var matched = new TreeSet<String>();
        try (var report = Files.newBufferedWriter(dir.resolve("verified.tsv"))) {
            for (String line : Files.readAllLines(dir.resolve("sources.tsv"))) {
                var data = line.split("\t", 2);
                if (!jars.contains(data[0])) {
                    continue;
                }
                try (var z = new ZipInputStream(new ByteArrayInputStream(Scan.read(data[1])))) {
                    for (ZipEntry e; (e = z.getNextEntry()) != null;) {
                        if (!e.getName().endsWith(".class") || !targets.contains(e.getName().replace(".class", ""))) {
                            continue;
                        }
                        var cls = new ClassNode();
                        new ClassReader(z.readAllBytes()).accept(cls, ClassReader.SKIP_FRAMES);
                        int changes = SharedTablePatches.apply(cls);
                        if (changes == 0) {
                            throw new IllegalArgumentException("No rule applied to " + cls.name);
                        }
                        for (var method : cls.methods) {
                            new Analyzer<>(new BasicVerifier()).analyze(cls.name, method);
                        }
                        matched.add(cls.name);
                        report.write(data[0] + "\t" + cls.name + "\t" + changes + "\n");
                    }
                }
            }
        }
        targets.removeAll(matched);
        if (!targets.isEmpty()) {
            throw new IllegalArgumentException("Missing targets " + targets);
        }
        System.out.println("Verified " + matched.size() + " distinct classes");
    }
}
