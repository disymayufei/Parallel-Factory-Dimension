package dev.ryanhcode.sable.physics.impl.rapier;

import java.nio.file.Files;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.lang.management.ManagementFactory;
import com.sun.management.OperatingSystemMXBean;

/** Offline one-scene probe for the BetterTPS 1.0.1.0 native bridge. No Minecraft server or save. */
public final class Rapier3D {
    private static synchronized native long initialize(double gx, double gy, double gz, double drag);
    private static synchronized native void step(long scene, double dt);
    private static synchronized native void addChunk(long scene, int x, int y, int z, int[] blocks, boolean global, int body);
    private static synchronized native void createSubLevel(long scene, int body, double[] pose);
    private static synchronized native void setCenterOfMass(long scene, int body, double x, double y, double z);
    private static synchronized native void setMassProperties(long scene, int body, double mass, double[] center, double[] inertia);
    private static synchronized native void setLocalBounds(long scene, int body, int x, int y, int z, int maxX, int maxY, int maxZ);
    private static synchronized native void dispose(long scene);


    private static synchronized native int createVoxelMaterial(double friction, double volume, double restitution,
                                                   boolean fluid, Object callback, double[] boxes);
    private static synchronized native void configFrequencyAndDamping(double frequency, double damping);
    private static synchronized native void configSolverIterations(int solver, int pgs, int stabilization);
    private static synchronized native void configMinIslandSize(int size);
    private static synchronized native void getPose(long scene, int body, double[] pose);
    private static synchronized native void addLinearAngularVelocities(long scene, int id, double vx, double vy, double vz,
                                                           double wx, double wy, double wz, boolean wake);
    private static synchronized native void getLinearVelocity(long scene, int id, double[] out);
    private static synchronized native void getAngularVelocity(long scene, int id, double[] out);
    private static synchronized native double[] clearCollisions(long scene);

    private static synchronized native void removeSubLevel(long scene, int id);
    private static synchronized native long addFixedConstraint(long scene, int a, int b,
        double x1, double y1, double z1, double x2, double y2, double z2, double qx, double qy, double qz, double qw);
    private static synchronized native boolean isConstraintValid(long scene, long joint);
    private static synchronized native void removeConstraint(long scene, long joint);
    private static final double DT = .025;
    private static final double G = 10;
    private static final double SPEED = .65;
    private static final OperatingSystemMXBean OS = (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
    private static final Thread OWNER = Thread.currentThread();

    // Only axis-aligned solid boxes and one uniform, hollow hull. Unit cubes at integer voxel coordinates.
    private record Shape(int x,int y,int z, boolean hollow, double density) {
        boolean filled(int a,int b,int c) {
            return a>=0 && b>=0 && c>=0 && a<x && b<y && c<z &&
                (!hollow || a==0 || b==0 || c==0 || a==x-1 || b==y-1 || c==z-1);
        }
        int[] voxels(int material) {
            int[] section = new int[4096];
            for (int a=0; a<x; a++) {
                for (int b=0; b<y; b++) {
                    for (int c=0; c<z; c++) {
                        if (!filled(a,b,c)) {
                            continue;
                        }
                        int sides = ((!filled(a-1,b,c) || !filled(a+1,b,c)) ? 1 : 0) +
                            ((!filled(a,b-1,c) || !filled(a,b+1,c)) ? 1 : 0) +
                            ((!filled(a,b,c-1) || !filled(a,b,c+1)) ? 1 : 0);
                        section[a+(c<<4)+(b<<8)] = (material+1)<<16 | (sides==0 ? 4 : sides);
                    }
                }
            }
            return section;
        }
        double outer() { return x*y*z*density; }
        double inner() { return hollow ? (x-2)*(y-2)*(z-2)*density : 0; }
        double mass() { return outer()-inner(); }
        double inertia(double a,double b) {
            return (outer()*(a*a+b*b)-inner()*((a-2)*(a-2)+(b-2)*(b-2)))/12;
        }
        double[] tensor() {
            return new double[]{inertia(y,z),0,0,0,inertia(x,z),0,0,0,inertia(x,y)};
        }
    }
    private static final Shape HULL=new Shape(12,4,6,true,1);
    private static final Shape PAD=new Shape(16,1,16,false,1);
    private static final Shape DECK=new Shape(16,2,16,false,1);
    private static final Shape CUBE=new Shape(1,1,1,false,.25);

    private record Body(int id,double x,double y,double z,double lift) {}
    private record Plan(String label,int ships,boolean grounded,int perDeck) {}
    private static final List<Plan> MATRIX = List.of(
        new Plan("air64",64,false,0), new Plan("ground16",16,true,0),
        new Plan("ground64",64,true,0), new Plan("deck8",8,false,16),
        new Plan("deck64",64,false,2), new Plan("deck4heavy",4,false,128),
        new Plan("ground1",1,true,0), new Plan("deck1heavy",1,false,128),
        new Plan("deck8heavy",8,false,128), new Plan("deck16heavy",16,false,128),
        new Plan("deck16",16,false,16), new Plan("deck32",32,false,16),
        new Plan("ground128",128,true,0), new Plan("deck2heavy",2,false,128),
        new Plan("ground8",8,true,0), new Plan("ground4",4,true,0),
        new Plan("ground32",32,true,0), new Plan("deck4",4,false,16),
        new Plan("deck1",1,false,16), new Plan("air1",1,false,0),
        new Plan("deckMeet",8,false,16), new Plan("deckMeetHeavy",8,false,128),
        new Plan("deckLinked",8,false,128), new Plan("deckUneven",11,false,128),
        new Plan("deckRemove",10,false,128), new Plan("wake",64,true,0),
        new Plan("deckDrop",12,false,16));

    private static final class Scene implements AutoCloseable {
        final long handle=initialize(0,-G,0,0);
        final ArrayList<Body> bodies=new ArrayList<>();
        final ArrayList<Body> lifted=new ArrayList<>();
        final Plan plan;
        final ArrayList<Long> joints = new ArrayList<>();
        final boolean meet;
        boolean woke;
        boolean collided;
        boolean removed;
        int material;
        Scene(Plan plan) {
            this.plan=plan;
            meet=plan.label.startsWith("deckMeet");
            if (handle==0 || Thread.currentThread()!=OWNER) { throw new AssertionError("scene"); }
            configSolverIterations(18,2,2);
            configFrequencyAndDamping(40,5);
            configMinIslandSize(128);
            // Grounded ships land on a solid pad. Duration stays under the 2 s rest threshold.
            material=createVoxelMaterial(1,1,plan.label.equals("deckDrop") ? .5 : 0,false,null,new double[]{0,0,0,1,1,1});
            if (material<0 || material>=65535) { throw new AssertionError("material"); }
            int[] pad=PAD.voxels(material);
            for(int i=0;i<plan.ships;i++) {
                int cx=2*(i%8), cz=2*(i/8);
                double x=cx*16+8, z=cz*16+8;
                if (meet && i%2==1) { x-=14; }
                addChunk(handle,cx,0,cz,pad,true,-1);
                if (!plan.label.startsWith("deck")) {
                    body(HULL,x,plan.grounded ? 3.04 : 40,z,plan.grounded ? 0 : G*DT);
                } else {
                    int load=plan.label.equals("deckUneven") ? 128-8*(i%4) : plan.perDeck;
                    body(DECK,x,40,z,G*DT*(1+load*CUBE.mass()/DECK.mass()));
                    int w=plan.perDeck==128 ? 8 : (plan.perDeck==16 ? 4 : 1);
                    int d=plan.perDeck==128 ? 8 : (plan.perDeck==16 ? 2 : 1);
                    for (int j=0;j<load;j++) {
                        double dx=1.75*((j%w)-(w-1)*.5);
                        double dz=1.75*(((j/w)%d)-(d-1)*.5);
                        double gap=plan.label.equals("deckDrop") ? 1+(j%3)*.3+j/(w*d) : 0;
                        body(CUBE,x+dx,41.5+j/(w*d)+gap,z+dz,0);
                    }
                }
            }
            if (plan.label.equals("deckLinked")) {
                for (int i=0; i<plan.ships; i+=2) {
                    int a=i*(plan.perDeck+1)+1, b=a+plan.perDeck+1;
                    long joint = addFixedConstraint(handle,a,b,(64+a)*16+24,1,8,(64+b)*16-8,1,8,0,0,0,1);
                    if (joint<0 || !isConstraintValid(handle,joint)) { throw new AssertionError("joint creation"); }
                    joints.add(joint);
                    addLinearAngularVelocities(handle,a,.02,0,0,0,0,0,true);
                }
            }
        }
        void changes(int tick) {
            if (tick==13) {
                for (long joint:joints) {
                    removeConstraint(handle,joint);
                    if (isConstraintValid(handle,joint)) { throw new AssertionError("joint removal"); }
                }
                if (plan.label.equals("deckRemove")) {
                    for (int i=bodies.size()-1;i>=0;i--) {
                        Body b=bodies.get(i);
                        if (b.lift==0 && b.id%3==0) {
                            removeSubLevel(handle,b.id);
                            bodies.remove(i);
                            removed=true;
                        }
                    }
                }
            }
            if (tick==70 && plan.label.equals("wake")) {
                for (Body b:bodies) {
                    addLinearAngularVelocities(handle,b.id,0,1,0,0,0,0,true);
                }
            }
        }
        void observe(int tick) {
            if (meet && tick>12 && !collided) {
                double[] va=new double[3], vb=new double[3];
                getLinearVelocity(handle,1,va);
                getLinearVelocity(handle,2+plan.perDeck,vb);
                collided=va[0]<1 && vb[0]>-1;
            }
            if (plan.label.equals("wake") && tick==70) {
                double[] v=new double[3];
                getLinearVelocity(handle,1,v);
                woke=v[1]>.1;
            }
        }
        private void body(Shape shape, double x,double y,double z,double lift) {
            int id=bodies.size()+1;
            Body body=new Body(id,x,y,z,lift);
            bodies.add(body);
            if (lift>0) { lifted.add(body); }
            int px=64+id;
            double[] center={px*16+.5*shape.x,.5*shape.y,.5*shape.z};
            createSubLevel(handle,id,new double[]{x,y,z,0,0,0,1});
            setCenterOfMass(handle,id,center[0],center[1],center[2]);
            setMassProperties(handle,id,shape.mass(),center,shape.tensor());
            setLocalBounds(handle,id,px*16,0,0,px*16+shape.x-1,shape.y-1,shape.z-1);
            addChunk(handle,px,0,0,shape.voxels(material),false,id);
            if (!plan.grounded) {
                double vx=meet ? (((id-1)/(plan.perDeck+1))%2==0 ? 2 : -2) : SPEED;
                addLinearAngularVelocities(handle,id,vx,0,0,0,0,0,true);
            }
        }
        void lift() {
            for (Body b: lifted) {
                addLinearAngularVelocities(handle,b.id,0,b.lift,0,0,0,0,true);
            }
        }
        public void close() { dispose(handle); }
    }
    private static final class Trace {
        final MessageDigest state = MessageDigest.getInstance("SHA-256");
        final MessageDigest events = MessageDigest.getInstance("SHA-256");
        final ByteBuffer row = ByteBuffer.allocate(8 * 1501);
        final double[] pose = new double[7];
        final double[] linear = new double[3];
        final double[] angular = new double[3];
        Trace() throws Exception {}
        void check(double[] data) {
            for (double x : data) {
                if (!Double.isFinite(x)) { throw new AssertionError("Non-finite state"); }
                row.putDouble(x);
            }
        }
        void record(Scene s, double[] collisions, int tick, boolean finalState) {
            row.clear();
            row.putInt(collisions.length);
            check(collisions);
            events.update(row.array(), 0, row.position());
            for (Body b:s.bodies) {
                Arrays.fill(pose, Double.NaN);
                Arrays.fill(linear, Double.NaN);
                Arrays.fill(angular, Double.NaN);
                getPose(s.handle,b.id,pose);
                getLinearVelocity(s.handle,b.id,linear);
                getAngularVelocity(s.handle,b.id,angular);
                row.clear();
                row.putInt(b.id);
                check(pose);
                check(linear);
                check(angular);
                state.update(row.array(), 0, row.position());
                double norm=pose[3]*pose[3]+pose[4]*pose[4]+pose[5]*pose[5]+pose[6]*pose[6];
                if (Math.abs(norm-1)>.001) { throw new AssertionError("rotation"); }
                if (finalState && tick <= 38 && !s.meet && !s.plan.label.matches("deck(Drop|Uneven|Linked|Remove)")) {
                    double dx=Math.abs(pose[0]-b.x-(s.plan.grounded ? 0 : SPEED*DT*2*tick));
                    double dy=Math.abs(pose[1]-(s.plan.grounded ? 3 : b.y));
                    double dz=Math.abs(pose[2]-b.z);
                    if (dy>(s.plan.grounded ? .01 : .30) || dx>.10 || dz>.10) {
                        throw new AssertionError(s.plan.label+" "+dx+" "+dy+" "+dz);
                    }
                }
            }
        }
        String digest() {
            return HexFormat.of().formatHex(state.digest())+" "+HexFormat.of().formatHex(events.digest());
        }
    }

    private static void measure(Plan plan, int round, int warm, int ticks, boolean trace) throws Exception {
        long[] pairs=new long[ticks];
        int events=0;
        long elapsed=0,cpu=0;
        Trace checker=new Trace();
        try (Scene s=new Scene(plan)) {
            for (int t=-warm;t<ticks;t++) {
                if (t==0) {
                    cpu=OS.getProcessCpuTime();
                    elapsed=System.nanoTime();
                }
                s.changes(t+warm);
                for (int k=0;k<2;k++) {
                    s.lift();
                    long before=System.nanoTime();
                    step(s.handle,DT);
                    if (t>=0) { pairs[t]+=System.nanoTime()-before; }
                    double[] contacts=clearCollisions(s.handle);
                    if (contacts==null || contacts.length%15!=0 || contacts.length>1500) {
                        throw new AssertionError("events");
                    }
                    if (t>=0) { events+=contacts.length/15; }
                    if (trace) { checker.record(s,contacts,t+warm+1,t==ticks-1 && k==1); }
                }
                s.observe(t+warm);
            }
            if (round>=0 && ((s.meet && !s.collided) || (plan.label.equals("wake") && !s.woke)
                    || (plan.label.equals("deckRemove") && !s.removed))) {
                throw new AssertionError(plan.label+" missing transition");
            }
            elapsed=System.nanoTime()-elapsed;
            cpu=OS.getProcessCpuTime()-cpu;
            if (!trace) { checker.record(s,new double[0],ticks+warm,true); }
            if (round>=0 && (plan.grounded || plan.perDeck>0)!=(events>0)) {
                throw new AssertionError(plan.label+" events="+events);
            }
            System.out.printf(Locale.ROOT,"CASE %s %d %d %d %d %d %d %s %s%n", plan.label,round,
                s.bodies.size(),ticks,events,elapsed,cpu,Arrays.toString(pairs).replace(" ",""),checker.digest());
        }
    }
    public static void main(String[] args) throws Exception {
        Path binary=Path.of(args[0]).toRealPath();
        String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(binary)));
        if (!digest.equals(args[1])) {
            throw new IllegalArgumentException("Unexpected library "+digest);
        }
        System.load(binary.toString());
        System.out.printf("ENGINE %s %s cpus=%d pool=%s java=%s%n",binary.getFileName(),digest,
            Runtime.getRuntime().availableProcessors(),System.getenv("RAYON_NUM_THREADS"),Runtime.version());
        int rotation=Integer.parseInt(args[2]);
        int ticks=Integer.parseInt(args[3]);
        boolean trace=args[4].equals("trace");
        List<String> cases = Arrays.asList(args[5].split(","));
        List<Plan> tests = cases.stream().map(label-> MATRIX.stream().filter(p->p.label.equals(label))
                .findFirst().orElseThrow()).toList();
        for(int round=trace ? 0 : -1;round<=0;round++) {
            for (int index=0;index<tests.size();index++) {
                Plan plan=tests.get((index+rotation+round+1)%tests.size());
                measure(plan,round,6,round<0?3:ticks,trace);
            }
        }
    }
}
