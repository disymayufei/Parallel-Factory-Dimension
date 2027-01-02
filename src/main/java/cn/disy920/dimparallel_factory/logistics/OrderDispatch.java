package cn.disy920.dimparallel_factory.logistics;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

/**
 * Only admission is shared with level workers. The server thread owns all ready, delayed and
 * in-flight orders. A blocked source keeps its FIFO but gets just one scheduled retry.
 */
final class OrderDispatch {
    private enum Kind { VERIFY, PLAYER, PULSE }
    private static final Kind[] KINDS = Kind.values();
    private static final UUID NONE = new UUID(0, 0);

    private record Source(Kind kind, UUID network, String level, long pos, UUID owner) {
        static Source of(CompoundTag data) {
            UUID network = data.hasUUID("network") ? data.getUUID("network") : NONE;
            if ("checkpoint".equals(data.getString("state"))) {
                // Verification must never wait behind another request from the same machine.
                return new Source(Kind.VERIFY, network, "", 0, data.getUUID("id"));
            }
            boolean pulse = data.getBoolean("redstone");
            UUID owner = !pulse && data.hasUUID("owner") ? data.getUUID("owner") : NONE;
            return new Source(pulse ? Kind.PULSE : Kind.PLAYER, network, data.getString("level"), data.getLong("pos"), owner);
        }
    }

    /** Count old overflow against its own source and network, never against unrelated lanes. */
    private static final class Budget {
        private static final int LIMIT = 256;
        private final int perSource, perNetwork;
        private final Map<Source, Integer> sources = new HashMap<>();
        private final Map<UUID, Integer> networks = new HashMap<>();
        private int used;

        Budget(int perSource, int perNetwork) {
            this.perSource = perSource;
            this.perNetwork = perNetwork;
        }

        synchronized boolean acquire(Source source, boolean restoring) {
            int count = sources.getOrDefault(source, 0);
            int network = networks.getOrDefault(source.network, 0);
            if (!restoring && (count >= perSource || network >= perNetwork || used >= LIMIT)) {
                return false;
            }
            sources.put(source, count + 1);
            if (count < perSource) {
                networks.put(source.network, network + 1);
                if (network < perNetwork) { used++; }
            }
            return true;
        }

        synchronized void release(Source source) {
            int count = sources.get(source);
            if (count == 1) { sources.remove(source); }
            else { sources.put(source, count - 1); }
            if (count <= perSource) {
                int network = networks.get(source.network);
                if (network == 1) { networks.remove(source.network); }
                else { networks.put(source.network, network - 1); }
                if (network <= perNetwork) { used--; }
            }
        }

        synchronized String summary() {
            int total = sources.values().stream().mapToInt(Integer::intValue).sum();
            return total + " 笔，配额 " + used + "/" + LIMIT + "，网络 " + networks.size();
        }
    }

    private static final class Lane {
        final Source source;
        final ArrayDeque<CompoundTag> pending = new ArrayDeque<>();
        int failures;
        Lane(Source source) { this.source = source; }
    }

    private record Retry(long due, long serial, Lane lane) {}
    private final Budget players = new Budget(64, 128);
    private final Budget pulses = new Budget(16, 64);
    private final Map<Source, Lane> lanes = new HashMap<>();
    private final Map<UUID, Lane> running = new HashMap<>();
    private final EnumMap<Kind, LinkedHashMap<UUID, ArrayDeque<Lane>>> ready = new EnumMap<>(Kind.class);
    private final PriorityQueue<Retry> sleeping = new PriorityQueue<>(Comparator.comparingLong(Retry::due)
        .thenComparingLong(Retry::serial));
    private int nextKind;
    private long tick, serial;

    OrderDispatch(List<CompoundTag> restored) {
        for (Kind kind : KINDS) { ready.put(kind, new LinkedHashMap<>()); }
        for (var data : restored) {
            Source source = Source.of(data);
            if (source.kind != Kind.VERIFY) { budget(source).acquire(source, true); }
            accepted(data);
        }
    }

    private Budget budget(Source source) { return source.kind == Kind.PULSE ? pulses : players; }

    boolean acquire(CompoundTag request) {
        Source source = Source.of(request);
        return budget(source).acquire(source, false);
    }

    void rejected(CompoundTag request) {
        Source source = Source.of(request);
        budget(source).release(source);
    }

    void accepted(CompoundTag data) {
        String state = data.getString("state");
        if (!state.equals("queued") && !state.equals("checkpoint")) {
            throw new IllegalArgumentException("Cannot dispatch " + state);
        }
        Source source = Source.of(data);
        Lane lane = lanes.get(source);
        if (lane == null) {
            lane = new Lane(source);
            lanes.put(source, lane);
            ready(lane);
        }
        lane.pending.addLast(data);
    }

    private void ready(Lane lane) {
        ready.get(lane.source.kind).computeIfAbsent(lane.source.network, ignored -> new ArrayDeque<>()).addLast(lane);
    }

    void advance() {
        tick++;
        while (!sleeping.isEmpty() && sleeping.element().due <= tick) { ready(sleeping.remove().lane); }
    }

    CompoundTag poll() {
        for (int i = 0; i < KINDS.length; i++) {
            var networks = ready.get(KINDS[nextKind]);
            nextKind = (nextKind + 1) % KINDS.length;
            var first = networks.pollFirstEntry();
            if (first == null) { continue; }
            var group = first.getValue();
            var lane = group.removeFirst();
            if (!group.isEmpty()) { networks.put(first.getKey(), group); }
            var data = lane.pending.removeFirst();
            if (running.putIfAbsent(data.getUUID("id"), lane) != null) {
                throw new IllegalStateException("Create order already running");
            }
            return data;
        }
        return null;
    }

    enum Delay { BLOCKED, WORLD, STARTUP }

    /** Only before the first extraction attempt, or to repeat a read-only checkpoint check. */
    void defer(CompoundTag data, Delay reason) {
        var lane = Objects.requireNonNull(running.remove(data.getUUID("id")));
        lane.pending.addFirst(data);
        // Independent workers request a safe Post window next tick. Do not miss that window.
        int delay = switch (reason) {
            case WORLD -> 1;
            case STARTUP -> 5;
            case BLOCKED -> Math.min(200, 5 << Math.min(6, lane.failures));
        };
        if (reason == Delay.BLOCKED && lane.failures < 6) { lane.failures++; }
        sleeping.add(new Retry(tick + delay, serial++, lane));
    }

    void finished(UUID id) {
        Lane lane = running.remove(id);
        // New gauge orders and administrator acknowledgements have no dispatch reservation.
        if (lane == null) { return; }
        if (lane.source.kind != Kind.VERIFY) { budget(lane.source).release(lane.source); }
        if (lane.pending.isEmpty()) { lanes.remove(lane.source); }
        else {
            lane.failures = 0;
            ready(lane);
        }
    }

    /** Read-only operator summary. Never loads a world or opens the order directory. */
    List<String> summary() {
        var lines = new ArrayList<String>();
        lines.add("红石 " + pulses.summary() + "｜玩家 " + players.summary());
        lines.add("处理中 " + running.size() + "，退避来源 " + sleeping.size() + "。以下列出等候最多的 8 个来源");
        var delays = new HashMap<Lane, Long>();
        for (var retry : sleeping) { delays.put(retry.lane, retry.due - tick); }
        lanes.values().stream().filter(lane -> lane.source.kind != Kind.VERIFY && !lane.pending.isEmpty())
            .sorted(Comparator.comparingInt((Lane lane) -> lane.pending.size()).reversed()).limit(8).forEach(lane -> {
                var key = lane.source;
                lines.add((key.kind == Kind.PULSE ? "红石 " : "玩家 ") + key.level + " " + BlockPos.of(key.pos).toShortString()
                    + "｜网络 " + key.network + "｜等待 " + lane.pending.size() + " 笔"
                    + (delays.containsKey(lane) ? "，" + delays.get(lane) + " tick 后重试" : ""));
            });
        return lines;
    }
}
