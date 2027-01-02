package cn.disy920.dimparallel_factory.core;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Create sometimes looks up an absent ID by passing null (e.g. SignalEdgeGroup.removeIntersection).
 * No entry is registered with a null key. Preserve these misses when replacing a HashMap.
 */
public final class ConcurrentLookupMap<K, V> extends ConcurrentHashMap<K, V> {
    public ConcurrentLookupMap() {}

    public ConcurrentLookupMap(Map<? extends K, ? extends V> source) {
        super(source);
    }

    @Override
    public V get(Object key) {
        return key == null ? null : super.get(key);
    }

    @Override
    public boolean containsKey(Object key) {
        return key != null && super.containsKey(key);
    }

    @Override
    public V remove(Object key) {
        return key == null ? null : super.remove(key);
    }
}
