import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.*;
import static org.objectweb.asm.Opcodes.*;

/** Static inspection only. The inspected mod classes are never loaded by this tool. */
public class Scan {
    static final Pattern STATE = Pattern.compile("Map|Set;|List;|Queue|Deque|Stack;|Collection|Random|Cache|Table;|Multimap|Buffer;|Mutable|Builder;|Iterator;|Tracker|Manager;|Network;|Registry|Handler;|Storage;|Container;|Channel;|ThreadLocal|Atomic|Future;|Lock;|^\\[");
    static final Pattern WRITE = Pattern.compile("put.*|add.*|remove.*|compute.*|replace.*|retainAll|clear|set|push|pop|offer.*|poll.*|merge.*|sort|trim|shuffle|reset|next.*|generateSeed|setSeed|enqueue.*|dequeue.*|invalidate.*|register.*|delete.*|update.*|fill|increment.*|decrement.*|grow|addTo|move|append|fetch.*|getAndSet|write.*|setValue|getOrCreate.*");
    static final Pattern ROOT = Pattern.compile("(?i)(.*tick.*|.*neighbor.*|onPlace|onRemove|.*entityinside.*|.*onload|.*unload.*|.*setremoved.*|.*blockchange.*|.*explod.*|.*onadded.*|.*onremoved.*|.*saveadditional.*|.*loadadditional.*|.*onupdate.*|.*getcapability.*|.*updateShape.*|.*distribute.*|.*changed.*|.*oncollision.*|.*onimpact.*|.*onuse|.*onhit.*|.*\\$handler.*|.*animate.*|.*onland.*|.*spawn.*|.*onstep.*|.*onliving.*|.*post.*event.*|.*loot.*)");
    static PrintWriter fields, usage, classes, stats, edges, errors, roots;
    static int jar, count, methods, failures, dataflowFailures;
    static String cls, method;
    static PrintWriter open(Path out, String name) throws Exception {
        return new PrintWriter(Files.newBufferedWriter(out.resolve(name + ".tsv")));
    }
    static byte[] read(String path) throws Exception {
        int sep = path.lastIndexOf('!');
        if (sep < 0) {
            return Files.readAllBytes(Path.of(path));
        }
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(read(path.substring(0, sep))))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null;) {
                if (e.getName().equals(path.substring(sep + 1))) {
                    return in.readAllBytes();
                }
            }
        }
        throw new FileNotFoundException(path);
    }
    static class Sources extends SourceInterpreter {
        Sources() { super(ASM9); }
        @Override public SourceValue copyOperation(AbstractInsnNode op, SourceValue v) { return v; }
        @Override public SourceValue unaryOperation(AbstractInsnNode op, SourceValue v) {
            return op.getOpcode() == CHECKCAST ? v : super.unaryOperation(op, v);
        }
        @Override public SourceValue naryOperation(AbstractInsnNode op, List<? extends SourceValue> v) {
            if (op instanceof MethodInsnNode m && !v.isEmpty() && Set.of("entrySet","keySet","values","iterator","asMap","subList","descendingMap","int2ObjectEntrySet","long2ObjectEntrySet","object2ObjectEntrySet","getOrDefault","computeIfAbsent","orElseThrow").contains(m.name)) {
                return v.get(0);
            }
            return super.naryOperation(op,v);
        }
    }
    static boolean annotated(List<AnnotationNode> a) {
        return a != null && a.stream().anyMatch(x -> x.desc.endsWith("/SubscribeEvent;") || x.desc.contains("/injection/") || x.desc.contains("/injector/"));
    }
    static String field(FieldInsnNode f) { return f.owner + "." + f.name; }
    static String origin(SourceValue v) {
        if (v == null || v.insns.size() != 1) { return ""; }
        AbstractInsnNode n = v.insns.iterator().next();
        if (n instanceof TypeInsnNode t) { return t.desc; }
        if (n instanceof MethodInsnNode m) { return m.owner+"."+m.name; }
        if (n instanceof FieldInsnNode f) { return field(f); }
        return "";
    }
    static void emit(String kind, String key, int line, String op, String lock) {
        usage.println(jar+"\t"+cls+"\t"+method+"\t"+line+"\t"+kind+"\t"+key+"\t"+op+"\t"+lock);
    }
    static void visit(MethodNode m) {
        method = m.name;
        boolean init = method.equals("<clinit>") || method.equals("<init>");
        boolean client = cls.toLowerCase(Locale.ROOT).contains("/client/") || m.desc.contains("net/minecraft/client/");
        boolean guarded = (m.access & ACC_SYNCHRONIZED) != 0;
        int line = -1, monitors = 0;
        boolean state = false, writes = false;
        String from = cls+"."+method;
        Set<String> calls = new LinkedHashSet<>();
        if (ROOT.matcher(method).matches() || annotated(m.visibleAnnotations) || annotated(m.invisibleAnnotations)
                || m.desc.contains("ServerLevel;") || m.desc.contains("LevelTickEvent")) {
            roots.println(jar+"\t"+from+"\t"+(client ? "client" : "possible"));
        }
        if ((m.access & ACC_NATIVE) != 0) { emit("native", from, -1, "native",guarded ? "sync" : "-"); }
        for (AbstractInsnNode a : m.instructions) {
            int op = a.getOpcode();
            if (a instanceof LineNumberNode l) { line=l.line; }
            if (op == MONITORENTER) { monitors++; }
            if (op == MONITOREXIT) { monitors=Math.max(0,monitors-1); }
            if (a instanceof FieldInsnNode f) {
                boolean watched = STATE.matcher(f.desc).find();
                if (op == GETSTATIC && watched) { state=true; }
                if (op == GETFIELD && watched) { state=true; }
                if (op == PUTSTATIC || op == PUTFIELD && watched) {
                    if (init) { state=true; writes=true; }
                    if (!init && op == PUTSTATIC) {
                        emit("store", field(f), line, "set",guarded ? "sync" : monitors>0?"monitor":"-");
                    }
                }
            }
            if (a instanceof MethodInsnNode call) {
                if (WRITE.matcher(call.name).matches()) { writes=true; }
                if (!call.owner.startsWith("java") && !call.owner.startsWith("net/minecraft/") && !call.owner.startsWith("it/unimi/") && !call.owner.startsWith("com/google/") && !call.owner.startsWith("kotlin/")) {
                    calls.add(call.owner+"."+call.name);
                }
                if ((call.name.equals("join") || call.name.equals("get") || call.name.equals("await") || call.name.equals("managedBlock") || call.name.equals("executeBlocking")) && (call.owner.contains("Future") || call.owner.contains("Latch") || call.owner.contains("Server") || call.owner.contains("EventLoop") || call.owner.contains("Barrier"))) {
                    emit("wait",call.owner,line,call.name,guarded?"sync":monitors>0?"monitor":"-");
                }
            }
            if (a instanceof InvokeDynamicInsnNode indy) {
                for (Object arg : indy.bsmArgs) {
                    if (arg instanceof Handle h) { calls.add(h.getOwner()+"."+h.getName()); }
                }
            }
            if (op >= IASTORE && op <= SASTORE) { writes=true; }
        }
        if (!calls.isEmpty()) { edges.println(jar+"\t"+from+"\t"+String.join("\t",calls)); }
        if (!state || !writes) { return; }
        Frame<SourceValue>[] frames;
        try {
            frames = new Analyzer<>(new Sources()).analyze(cls,m);
        } catch (Exception e) {
            dataflowFailures++;
            errors.println(jar+"\t"+from+"\tflow\t"+e);
            return;
        }
        int i=-1; monitors=0; line=-1;
        for (AbstractInsnNode a : m.instructions) {
            Frame<SourceValue> frame=frames[++i];
            if (frame == null) { continue; }
            int op=a.getOpcode();
            if (a instanceof LineNumberNode l) { line=l.line; }
            if (op==MONITORENTER) { monitors++; }
            if (op==MONITOREXIT) { monitors=Math.max(0,monitors-1); }
            int size=frame.getStackSize();
            if (init && a instanceof FieldInsnNode f && (op==PUTFIELD || op==PUTSTATIC)) {
                if (STATE.matcher(f.desc).find()) { fields.println(jar+"\t"+field(f)+"\tinit\t"+origin(frame.getStack(size-1))); }
            }
            int idx; String what;
            if (a instanceof MethodInsnNode call && WRITE.matcher(call.name).matches()) {
                idx=size-Type.getArgumentCount(call.desc)-(op==INVOKESTATIC?0:1);
                what=call.name;
            } else if (op>=IASTORE && op<=SASTORE) {
                idx=size-3; what="arrayStore";
            } else { continue; }
            if (idx<0 || idx>=size) { continue; }
            for (AbstractInsnNode n : frame.getStack(idx).insns) {
                if (n instanceof FieldInsnNode f && (n.getOpcode()==GETFIELD || n.getOpcode()==GETSTATIC) && STATE.matcher(f.desc).find()) {
                    emit(n.getOpcode()==GETSTATIC?"global":"instance",field(f),line,what,guarded?"sync":monitors>0?"monitor":"-");
                }
            }
        }
    }
    static void scan(byte[] code) {
        ClassNode c=new ClassNode();
        new ClassReader(code).accept(c,ClassReader.SKIP_FRAMES);
        cls=c.name;
        classes.println(jar+"\t"+cls+"\t"+c.superName+"\t"+String.join(",",c.interfaces)+"\t"+c.methods.size());
        count++; methods+=c.methods.size();
        for (FieldNode f : c.fields) {
            if ((f.access&ACC_STATIC)!=0 || STATE.matcher(f.desc).find()) {
                fields.println(jar+"\t"+cls+"."+f.name+"\t"+f.access+"\t"+f.desc);
            }
        }
        for (MethodNode m:c.methods) { visit(m); }
    }
    public static void main(String[] args) throws Exception {
        Path out=Path.of(args[0]);
        fields=open(out,"fields"); usage=open(out,"writes"); classes=open(out,"classes"); stats=open(out,"stats");
        edges=open(out,"calls"); errors=open(out,"errors"); roots=open(out,"roots");
        for (String input:Files.readAllLines(out.resolve("sources.tsv"))) {
            String[] parts=input.split("\t",2);
            jar=Integer.parseInt(parts[0]); count=methods=failures=dataflowFailures=0;
            try (ZipInputStream z=new ZipInputStream(new ByteArrayInputStream(read(parts[1])))) {
                for (ZipEntry e; (e=z.getNextEntry())!=null;) {
                    if (!e.getName().endsWith(".class")) { continue; }
                    try { scan(z.readAllBytes()); }
                    catch (Exception ex) { failures++; errors.println(jar+"\t"+e.getName()+"\tclass\t"+ex); }
                }
            } catch (Exception ex) { failures++; errors.println(jar+"\tarchive\tread\t"+ex); }
            stats.println(jar+"\t"+count+"\t"+methods+"\t"+failures+"\t"+dataflowFailures);
            stats.flush();
        }
        for (PrintWriter w:List.of(fields,usage,classes,stats,edges,errors,roots)) {
            w.close();
            if (w.checkError()) { throw new IOException("Failed to write audit output"); }
        }
    }
}
