package cn.disy920.dimparallel_factory.core;

import java.util.AbstractMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Create opens a capture with put and closes it with remove in a finally block.
 * Block.popResource reads the same view synchronously. A nested use may target
 * the same block, so retain the enclosing capture until the inner one closes.
 */
public final class DropCaptureMap<K, V> extends AbstractMap<K, V> {
    private record Frame<K, V>(K key, V value, Frame<K, V> parent) {}

    private final ThreadLocal<Frame<K, V>> top = new ThreadLocal<>();

    @Override
    public V get(Object key) {
        for (var frame = top.get(); frame != null; frame = frame.parent()) {
            if (frame.key().equals(key)) {
                return frame.value();
            }
        }
        return null;
    }

    @Override
    public V put(K key, V value) {
        var previous = get(key);
        top.set(new Frame<>(key, value, top.get()));
        return previous;
    }

    @Override
    public V remove(Object key) {
        var frame = top.get();
        if (frame == null || !frame.key().equals(key)) {
            return null;
        }
        if (frame.parent() == null) {
            top.remove();
        } else {
            top.set(frame.parent());
        }
        return frame.value();
    }

    @Override
    public Set<Map.Entry<K, V>> entrySet() {
        var snapshot = new HashMap<K, V>();
        for (var frame = top.get(); frame != null; frame = frame.parent()) {
            snapshot.putIfAbsent(frame.key(), frame.value());
        }
        return Map.copyOf(snapshot).entrySet();
    }
}
