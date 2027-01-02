    private static synchronized native boolean tryReadBodyMotion(long scene, int id, double[] state);
    private static synchronized native int readBodyStatesBatch(long scene, int[] ids, int n, double[] states);
    private static synchronized native void changeBlock(long scene, int x, int y, int z, int value);
    private static synchronized native void removeOwnedChunk(long scene, int x, int y, int z, int id);

    public static final class AuditCallback {
        final Thread owner=Thread.currentThread();
        final long handle;
        int calls;
        int edits;
        volatile String failure;
        AuditCallback(long handle) {
            this.handle=handle;
        }
        public double[] onCollision(int x, int y, int z, int ox, int oy, int oz,
                                    double px, double py, double pz, double speed, boolean other) {
            if (Thread.currentThread()!=owner || !Thread.holdsLock(Rapier3D.class)) {
                failure="Unexpected thread or missing class monitor";
                return new double[4];
            }
            calls++;
            if (calls==1 || calls%173==0) {
                double[] pose=new double[7], motion=new double[6], states=new double[26];
                getPose(handle,1,pose);
                if (!tryReadBodyMotion(handle,1,motion)
                        || readBodyStatesBatch(handle,new int[]{1,1000000},2,states)!=1
                        || !Double.isNaN(states[13])
                        || !Arrays.equals(pose,0,7,states,0,7)
                        || !Arrays.equals(motion,0,6,states,7,13)
                        || !Double.isFinite(pose[1])) {
                    failure="Inconsistent published state";
                }
            }
            if (other && x>=0 && x<1024 && y==0 && edits==0 && Boolean.getBoolean("audit.edit")) {
                edits++;
                changeBlock(handle,x,y,z,0);
                // A spare empty section exercises the other re-entrant entry without changing contacts.
                addChunk(handle,41,0,0,new int[4096],true,-1);
                removeOwnedChunk(handle,41,0,0,-1);
            }
            return new double[4];
        }
        void verify(String label) {
            if (failure!=null || calls==0 || edits!=(Boolean.getBoolean("audit.edit") ? 1:0)) {
                throw new AssertionError(label+" calls="+calls+" edits="+edits+" problem="+failure);
            }
            System.out.println("CONTACT "+label+" calls="+calls+" edits="+edits);
        }
    }
