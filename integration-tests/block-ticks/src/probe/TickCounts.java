package probe;

/** Owned by a single level traversal. Never shared between parallel worlds. */
public interface TickCounts {
    void tickProbe$visit();
}
