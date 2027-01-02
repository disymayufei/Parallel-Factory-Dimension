package cn.disy920.dimparallel_factory.freight;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/** One scope per actual level block-entity pass. All reservations are committed or released here. */
public final class FreightBelts {
    private static final ThreadLocal<FreightBelts> CURRENT = new ThreadLocal<>();
    private final ServerLevel level;
    private final FreightNetwork network;
    private final List<FreightNetwork.Hold> holds = new ArrayList<>();
    private Probe probe;
    private Object inventory, transported;
    private Object behaviour;
    private TerminalEntity destination;
    private ItemStack input;

    public interface Probe {
        Source inspect(ServerLevel level, Object inventory, Object transported, Object behaviour, TerminalEntity terminal, ItemStack offer);
    }

    public interface Source {
        Object identity();
        boolean stamp(CompoundTag tag);
        boolean valid();
        boolean unchanged();
        void withdraw();
        void markWithdrawn();
        void undo();
        void notifyTransfer();
    }

    private FreightBelts(ServerLevel level, FreightNetwork network) {
        this.level = level;
        this.network = network;
    }

    public static void tick(ServerLevel level, Runnable action) {
        var network = FreightNetwork.get(level.getServer());
        var parent = CURRENT.get();
        if (network == null || parent != null) {
            // A reentrant level tick must not inherit an outer funnel or commit its holds.
            if (parent != null) {
                CURRENT.remove();
            }
            try {
                action.run();
            } finally {
                if (parent != null) {
                    CURRENT.set(parent);
                }
            }
            return;
        }
        var scope = new FreightBelts(level, network);
        CURRENT.set(scope);
        boolean finished = false;
        try {
            action.run();
            finished = true;
        } finally {
            CURRENT.remove();
            if (!scope.holds.isEmpty()) {
                try {
                    if (finished) {
                        network.flushBelts(scope.holds);
                    }
                } finally {
                    for (var hold : scope.holds) {
                        hold.release();
                    }
                }
            }
        }
    }

    public static FreightBelts current() {
        return CURRENT.get();
    }

    public void enter(Probe probe, Object inventory, Object transported) {
        this.probe = probe;
        this.inventory = inventory;
        this.transported = transported;
    }

    public boolean inFunnel() {
        return probe != null;
    }

    public void leave() {
        probe = null;
        inventory = transported = null;
    }

    public boolean bind(Object behaviour, TerminalEntity destination, ItemStack input) {
        if (probe == null || this.behaviour != null) {
            return false;
        }
        this.behaviour = behaviour;
        this.destination = destination;
        this.input = input;
        return true;
    }

    public void unbind() {
        behaviour = null;
        destination = null;
        input = null;
    }

    static Source inspect(FreightNetwork network, TerminalEntity sender, ItemStack offer) {
        var scope = CURRENT.get();
        if (scope == null || scope.probe == null || scope.network != network || sender.getLevel() != scope.level
                || scope.destination != sender || scope.input != offer || scope.holds.size() >= FreightFrames.BATCH_LIMIT) {
            return null;
        }
        scope.input = null;
        return scope.probe.inspect(scope.level, scope.inventory, scope.transported, scope.behaviour, sender, offer);
    }

    static void reserve(FreightNetwork.Hold hold) {
        CURRENT.get().holds.add(hold);
    }
}
