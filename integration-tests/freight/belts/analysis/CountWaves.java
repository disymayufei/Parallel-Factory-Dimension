import jdk.jfr.consumer.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.regex.*;
import java.io.*;
class CountWaves {
    static class Wave {
        Instant start,stop;
        int n, belts, pass, items, held;
        int files, meta, dir, batch, direct, lazy, stamped, writer;
        long fileNs,dirNs;
    }
    static int field(String s, String k) {
        var m=Pattern.compile(k+"=(\\d+)").matcher(s);
        if(!m.find())throw new IllegalArgumentException(k);
        return Integer.parseInt(m.group(1));
    }
    public static void main(String[] args) throws Exception {
        for(var tag:args) {
            var waves=new TreeMap<Integer,Wave>();
            boolean bufferedTest=tag.contains("MB");
            boolean optimized=tag.startsWith("LB") || bufferedTest;
            for(String line:Files.readAllLines(Path.of(tag+".log"), java.nio.charset.StandardCharsets.ISO_8859_1)) {
                if(!line.contains("PROBE "))continue;
                var text=line.substring(line.indexOf("PROBE ")+6);
                var fields=text.split(" ");
                if(fields[0].equals("open")) {
                    Wave w=new Wave();
                    w.n=Integer.parseInt(fields[1]);
                    w.start=Instant.parse(fields[2].trim());
                    waves.put(w.n,w);
                } else if(fields[0].equals("stamped")) {
                    waves.get(Integer.parseInt(fields[1].trim())).stamped=1;
                } else if(fields[0].equals("close")) {
                    Wave w=waves.get(Integer.parseInt(fields[1]));
                    w.pass=field(text,"pass_us");
                    w.belts=field(text,"belts_us");
                    w.items=field(text,"items");
                    w.held=field(text,"held");
                    w.stop=Instant.parse(text.substring(text.indexOf("at=")+3).trim());
                }
            }
            int counted=0;
            try(var stream=new RecordingFile(Path.of(tag+".jfr"))) {
                while(stream.hasMoreEvents()) {
                    var event=stream.readEvent();
                    if(!event.getEventType().getName().equals("jdk.FileForce"))continue;
                    var path=Path.of(event.getString("path"));
                    var dir=path.getFileName().toString().endsWith("_freight");
                    if(!dir && !path.getParent().getFileName().toString().endsWith("_freight"))continue;
                    var stack=event.getStackTrace();
                    if(stack==null)throw new AssertionError("missing stack");
                    var methods=stack.getFrames().stream().map(f->f.getMethod().getType().getName()+"."+f.getMethod().getName()).toList();
                    boolean batch=methods.stream().anyMatch(s->s.endsWith("FreightAdmissions.admitWithdrawn"));
                    boolean direct=methods.stream().anyMatch(s->s.endsWith("FreightAdmissions.admit"));
                    if(!batch && !direct)continue;
                    counted+=dir?0:1;
                    var time=event.getStartTime();
                    Wave found=null;
                    long gap=Long.MAX_VALUE;
                    for(Wave w:waves.values()) {
                        if(w.stop==null)continue;
                        long dist=Math.max(0,Math.max(Duration.between(time,w.start).toNanos(),Duration.between(w.stop,time).toNanos()));
                        if(dist<gap) {gap=dist;found=w;}
                    }
                    if(found==null||gap>5_000_000)throw new AssertionError("event outside wave "+time+" "+gap);
                    var w=found;
                    if(bufferedTest) {
                        boolean async=tag.startsWith("LB") && !tag.contains("Off") && !tag.contains("Tiny") && w.stamped==0;
                        if(event.getThread().getJavaName().equals("factory-belt-save")!=async)
                            throw new AssertionError("unexpected flush thread "+event.getThread().getJavaName());
                        if(async && !dir)w.writer++;
                    }
                    if(dir) {w.dir++; w.dirNs+=event.getDuration().toNanos();continue;}
                    w.files++;
                    w.meta+=event.getBoolean("metaData")?1:0;
                    w.fileNs+=event.getDuration().toNanos();
                    w.batch+=batch?1:0;
                    w.direct+=direct?1:0;
                    if(methods.stream().anyMatch(s->s.contains("BeltFunnelInteractionHandler.")&&s.contains("createlazytick")))w.lazy++;
                }
            }
            System.out.println(tag+" count="+counted+" ticks="+waves.size());
            try(PrintWriter out=new PrintWriter(tag+".csv")) {
                out.println("wave,items,held,belts_us,pass_us,files,meta,dirs,file_nanos,dir_nanos,batch,direct,lazy,stamped,writer");
                for(var w:waves.values()) {
                    out.printf("%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d%n",w.n,w.items,w.held,w.belts,w.pass,w.files,w.meta,w.dir,w.fileNs,w.dirNs,w.batch,w.direct,w.lazy,w.stamped,w.writer);
                }
            }
            if(waves.isEmpty() || waves.values().stream().anyMatch(w->w.files!=(optimized?1:7)||w.batch!=(optimized?1:0)||w.direct!=(optimized?0:7)
                    ||w.held!=(optimized?7:0)||w.stop==null||w.pass==0||w.belts==0)) throw new AssertionError("invalid count for "+tag);
        }
    }
}
