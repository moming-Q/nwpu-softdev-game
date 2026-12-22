package com.nwpu.dome.engine;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 通用对象池（复用粒子、伤害飘字与弹体对象，降低高频战斗中的 GC 抖动）。
 * 支持通过 setEnabled(false) 关闭复用，在 F3 压测面板对比内存分配次数。
 */
public final class ObjectPool<T> {

    private final Deque<T> idle = new ArrayDeque<>();
    private final Supplier<T> factory;
    private final Consumer<T> resetter;
    private final int maxCapacity;
    private boolean enabled = true;

    private long createdCount = 0L;
    private long reusedCount = 0L;

    public ObjectPool(Supplier<T> factory, Consumer<T> resetter, int initialCapacity, int maxCapacity) {
        this.factory = Objects.requireNonNull(factory, "factory 不能为空");
        this.resetter = Objects.requireNonNull(resetter, "resetter 不能为空");
        this.maxCapacity = Math.max(1, maxCapacity);
        int prefill = Math.min(Math.max(0, initialCapacity), this.maxCapacity);
        for (int i = 0; i < prefill; i++) {
            idle.addLast(factory.get());
            createdCount++;
        }
    }

    public T acquire() {
        if (enabled && !idle.isEmpty()) {
            reusedCount++;
            return idle.pollFirst();
        }
        createdCount++;
        return factory.get();
    }

    public void release(T item) {
        if (item == null || !enabled) {
            return;
        }
        resetter.accept(item);
        if (idle.size() < maxCapacity) {
            idle.addLast(item);
        }
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public long getCreatedCount() {
        return createdCount;
    }

    public long getReusedCount() {
        return reusedCount;
    }

    public int getIdleCount() {
        return idle.size();
    }
}
