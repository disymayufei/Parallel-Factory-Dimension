import jdk.jfr.consumer.RecordingFile;
import java.nio.file.Path;
import java.util.TreeMap;

/** Print one TSV row per recording, grouped by the exact Create order directory. */
class CountOrderForces {
    public static void main(String[] args) throws Exception {
        System.out.println("name\tfiles\tdirs\tarchive\tio_us\tthreads");
        for (var arg : args) {
            var totals = new TreeMap<String, Integer>();
            int data = 0, dirs = 0, archive = 0;
            long duration = 0;
            try (var recording = new RecordingFile(Path.of(arg + ".jfr"))) {
                while (recording.hasMoreEvents()) {
                    var event = recording.readEvent();
                    if (!event.getEventType().getName().equals("jdk.FileForce")) { continue; }
                    var path = event.getString("path").replace('\\', '/');
                    String key = "/dimparallel_factory_create_orders";
                    int index = path.lastIndexOf(key);
                    if (index < 0) { continue; }
                    String what = path.substring(index + key.length());
                    if (what.isEmpty()) { dirs++; }
                    else if (what.startsWith("/archive")) { archive++; }
                    else if (what.endsWith(".tmp")) { data++; }
                    else { throw new AssertionError(what); }
                    duration += event.getDuration().toNanos();
                    totals.merge(event.getThread().getJavaName(), 1, Integer::sum);
                }
            }
            System.out.printf("%s\t%d\t%d\t%d\t%d\t%s%n", arg, data, dirs, archive, duration / 1000, totals);
        }
    }
}
