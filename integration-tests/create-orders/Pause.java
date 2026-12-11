package probe;
public final class Pause {
    public static void at(String stage) {
        if (stage.equals(System.getProperty("probe.cut"))) {
            System.out.println("ORDER_CUT " + stage);
            System.out.flush();
            for (;;) { java.util.concurrent.locks.LockSupport.park(); }
        }
    }
}
