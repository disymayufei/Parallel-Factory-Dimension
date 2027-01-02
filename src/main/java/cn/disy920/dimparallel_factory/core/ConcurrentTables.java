package cn.disy920.dimparallel_factory.core;

import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

/** These tables have readers which outlive the initial get/iterator call. */
public final class ConcurrentTables {
    private ConcurrentTables() {}

    public static <E> java.util.Collection<E> recipes(java.util.Collection<E> original) {
        if (original instanceof java.util.Set<E> set) {
            // Reads via addAll/toArray must see a stable copy even during cache population.
            return java.util.Collections.synchronizedSet(set);
        }
        return java.util.Collections.synchronizedCollection(original);
    }

    /** The toolgun removes constraints via Iterator.remove(). Preserve insertion order and
     * remove only the exact instance seen in the snapshot. Never call physics under the map lock. */
    public static <K, V> java.util.Collection<V> orderedValues(Map<K, V> table) {
        java.util.LinkedHashMap<K, V> snapshot;
        synchronized (table) {
            snapshot = new java.util.LinkedHashMap<>(table);
        }
        return new java.util.AbstractCollection<>() {
            @Override public int size() {
                return snapshot.size();
            }

            @Override public java.util.Iterator<V> iterator() {
                var it = snapshot.entrySet().iterator();
                return new java.util.Iterator<>() {
                    private Map.Entry<K, V> last;

                    @Override public boolean hasNext() {
                        return it.hasNext();
                    }

                    @Override public V next() {
                        last = it.next();
                        return last.getValue();
                    }

                    @Override public void remove() {
                        if (last == null) {
                            throw new IllegalStateException();
                        }
                        synchronized (table) {
                            if (table.get(last.getKey()) == last.getValue()) {
                                table.remove(last.getKey());
                            }
                        }
                        it.remove();
                        last = null;
                    }
                };
            }
        };
    }

    /** Null means a miss. A cached negative recipe is a hit whose only element is null. */
    public static Object[] recipeEntry(Map<?, ?> table, Object key) {
        synchronized (table) {
            return table.containsKey(key) ? new Object[] {table.get(key)} : null;
        }
    }

    public static <K> long addTo(it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap<K> table, K key, long delta) {
        synchronized (table) {
            return table.addTo(key, delta);
        }
    }

    public static <V> V getOrDefault(Map<?, V> table, Object key, V fallback) {
        synchronized (table) {
            return table.getOrDefault(key, fallback);
        }
    }

    public static int size(Map<?, ?> table) {
        synchronized (table) {
            return table.size();
        }
    }

    public static <K, V> V put(Map<K, V> table, K key, V value) {
        synchronized (table) {
            return table.put(key, value);
        }
    }

    public static Object get(Map<?, ?> table, Object key) {
        synchronized (table) {
            return table.get(key);
        }
    }

    public static boolean containsKey(Map<?, ?> table, Object key) {
        synchronized (table) {
            return table.containsKey(key);
        }
    }

    public static Object remove(Map<?, ?> table, Object key) {
        synchronized (table) {
            return table.remove(key);
        }
    }

    public static void clear(Map<?, ?> table) {
        synchronized (table) {
            table.clear();
        }
    }

    public static <K,V> Map<K,V> concurrentMap(Map<K,V> targets) {
        return new ConcurrentHashMap<>(targets);
    }

    public static <E> Queue<E> monitors(Queue<E> watching) {
        return new ConcurrentLinkedQueue<>(watching);
    }

    public static <E> List<E> maids(List<E> maids) {
        return new CopyOnWriteArrayList<>(maids);
    }
}
