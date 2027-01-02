package cn.disy920.dimparallel_factory.factory.performance;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Locale;

/** 状态机在服务器主线程运行，时间以服务器实际运行的纳秒数计量。 */
public final class FactoryHeat {
    static final long MS = 1_000_000L, SECOND = 1000 * MS;
    public enum Stage {
        NORMAL(1,"正常"), WATCH(1,"负载预警"), WARN(1,"高负载警告"), HALF(2,"半速运行"), LOW(4,"低速运行"),
        LOCKED(0,"过热锁定"), TEST_LOW(4,"低速试运行"), TEST_HALF(2,"半速试运行"), TEST_FULL(1,"全速试运行");
        public final int divisor;
        public final String label;
        Stage(int divisor, String label) { this.divisor = divisor; this.label = label; }

        boolean trial() { return this == TEST_LOW || this == TEST_HALF || this == TEST_FULL; }

        boolean recordsCost(boolean running, boolean allowed) {
            // 冻结后保留最后的采样窗口，试运行期间仅统计实际模拟的 tick。
            return this != LOCKED && (!trial() || (running && allowed));
        }
    }
    private record Reading(long time, long cost) {}
    private final ArrayDeque<Reading> window = new ArrayDeque<>();
    private final ArrayDeque<Long> bursts = new ArrayDeque<>();
    private final long[] testBatch = new long[20];
    private long total, hot30=-1, hot40=-1, hot50=-1, hot60=-1, cool=-1;
    private boolean counted;
    private int samples;
    private String lockDetail = Stage.LOCKED.label;
    private Stage stage;
    FactoryHeat(boolean locked) { stage = locked ? Stage.LOCKED : Stage.NORMAL; }

    Stage stage() { return stage; }

    String lockDetail() { return lockDetail; }

    String description(long now) {
        if (stage.trial() && hot60 >= 0) {
            return stage.label + " · 超过 60 ms " + (now-hot60)/SECOND + " / 5 秒";
        }
        if (stage == Stage.TEST_FULL) {
            return stage.label + " · 连续低于 35 ms：" +
                (cool < 0 ? 0 : Math.min(5,(now-cool)/SECOND)) + " / 5 秒";
        }
        if (stage == Stage.WARN && hot40 >= 0) {
            return stage.label + " · 持续超限 " + (now-hot40)/SECOND + " 秒";
        }
        if (stage == Stage.TEST_LOW || stage == Stage.TEST_HALF) {
            return stage.label + " · 维度采样 " + samples + " / 20";
        }
        return stage.label;
    }

    void interrupt() {
        hot30=hot40=hot50=hot60=cool=-1;
        counted=false;
        samples=0;
        window.clear(); bursts.clear(); total=0;
    }

    void startTrial() {
        if (stage != Stage.LOCKED) {
            throw new IllegalStateException("工厂未锁定或已在试运行");
        }
        interrupt();
        lockDetail = Stage.LOCKED.label;
        stage=Stage.TEST_LOW;
    }

    private void lock(String reason, long cost) {
        lockDetail = reason + String.format(Locale.ROOT, "，本次 %.2f ms", cost / (double)MS);
        stage = Stage.LOCKED;
        interrupt();
    }

    private static long since(boolean condition, long start, long now) {
        return !condition ? -1 : start < 0 ? now : start;
    }

    private static boolean elapsed(long now, long start, int seconds) {
        return start >= 0 && now-start >= seconds*SECOND;
    }

    void sample(long now, long cost) {
        if (stage == Stage.LOCKED) {
            return;
        }
        if (stage.trial()) {
            // 仅实际执行模拟的 tick 会到达这里，降频跳过的 tick 不参与均值和连续超时判定。
            hot60 = since(cost > 60*MS, hot60, now);
            if (elapsed(now, hot60, 5)) {
                lock(String.format(Locale.ROOT, "试运行连续超过 60 ms 达 %.2f 秒", (now-hot60)/(double)SECOND), cost);
                return;
            }
            if (stage == Stage.TEST_FULL) {
                cool=since(cost < 35*MS,cool,now);
                if (elapsed(now,cool,5)) {
                    stage=Stage.NORMAL;
                    interrupt();
                }
            } else {
                testBatch[samples++]=cost;
                if (samples == testBatch.length) {
                    samples=0;
                    Arrays.sort(testBatch);
                    if (Arrays.stream(testBatch).average().orElseThrow() < 20*MS && testBatch[18] < 30*MS) {
                        stage=stage==Stage.TEST_LOW ? Stage.TEST_HALF : Stage.TEST_FULL;
                        cool=-1;
                    }
                }
            }
            return;
        }
        hot30=since(cost>=30*MS,hot30,now);
        hot40=since(cost>=40*MS,hot40,now);
        hot50=since(cost>=50*MS,hot50,now);
        hot60=since(cost>60*MS,hot60,now);
        cool=since(cost<30*MS,cool,now);
        if (hot60<0) {
            counted=false;
        }
        if (!counted && hot60>=0 && now-hot60>2*SECOND) {
            bursts.addLast(hot60);
            counted=true;
        }
        while (!bursts.isEmpty() && bursts.getFirst()<now-60*SECOND) bursts.removeFirst();
        while (!window.isEmpty() && window.getFirst().time()<now-60*SECOND) total-=window.removeFirst().cost();
        window.addLast(new Reading(now,cost)); total+=cost;
        if (elapsed(now,hot50,60)) {
            lock(String.format(Locale.ROOT, "连续达到 50 ms 已持续 %.2f 秒", (now-hot50)/(double)SECOND), cost);
            return;
        }
        if (bursts.size()>=4 && total>35*MS*window.size()) {
            lock(String.format(Locale.ROOT, "60 秒内 %d 次超过 60 ms 持续逾 2 秒，平均 %.2f ms",
                bursts.size(),total/(double)window.size()/MS), cost);
            return;
        }
        if (elapsed(now,hot50,15)) {
            stage=Stage.LOW;
        } else if (elapsed(now,hot40,15) && stage!=Stage.LOW) {
            stage=Stage.HALF;
        }
        if (elapsed(now,hot40,5) && (stage==Stage.NORMAL || stage==Stage.WATCH)) {
            stage=Stage.WARN;
        } else if (elapsed(now,hot30,10) && stage==Stage.NORMAL) {
            stage=Stage.WATCH;
        }
        if (stage!=Stage.NORMAL && elapsed(now,cool,5)) {
            stage=switch(stage) { case LOW -> Stage.HALF; case HALF -> Stage.WARN; default -> Stage.NORMAL; };
            cool=-1;
        }
    }
}
