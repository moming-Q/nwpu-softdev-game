package com.nwpu.dome.engine;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 通用对象池（Object Pool）。
 *
 * <p><b>职责：</b>统一托管粒子、伤害飘字、弹体等短生命周期高频对象的借用（acquire）与归还（release），
 * 并精确记录新建次数、借用请求次数、复用次数与复用率，支撑 F3 / F10 压测对比。</p>
 *
 * <p><b>优化原理：</b>在战斗峰值或压测脉冲中，每秒可能产生数千个粒子对象；
 * 预热固定数量对象并循环复位复用，可以大幅降低 Eden 区分配速率，避免年轻代 GC 引起的帧率尖刺。
 * 通过 {@link #setEnabled(boolean)} 可动态退化为“每次新建、不回收”，方便采集对比数据。</p>
 *
 * <p><b>答辩怎么讲：</b>展示 F10 开关前后对比——开启对象池时稳态复用率通常可达 99% 以上、
 * 测量窗口内新建次数接近 0；关闭对象池时复用率归零、每秒持续产生大量垃圾对象，
 * 结合 JVM 内存与 P95 帧耗时数据即可直观论证对象池的工程价值。</p>
 */
public final class ObjectPool<T> {

    private final Deque<T> idle = new ArrayDeque<>();
    private final Supplier<T> factory;
    private final Consumer<T> resetter;
    private final int maxCapacity;
    private boolean enabled = true;

    private long acquireCount = 0L;
    private long createdCount = 0L;
    private long reusedCount = 0L;

    public ObjectPool(Supplier<T> factory, Consumer<T> resetter, int initialCapacity, int maxCapacity) {
        this.factory = Objects.requireNonNull(factory, "factory 不能为空");
        this.resetter = Objects.requireNonNull(resetter, "resetter 不能为空");
        this.maxCapacity = Math.max(1, maxCapacity);
        int prefill = Math.min(Math.max(0, initialCapacity), this.maxCapacity);
        // 预热填充不计入 acquireCount，仅记录真实借用请求次数
        for (int i = 0; i < prefill; i++) {
            idle.addLast(factory.get());
            createdCount++;
        }
    }

    public T acquire() {
        acquireCount++;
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

    public long getAcquireCount() {
        return acquireCount;
    }

    public long getCreatedCount() {
        return createdCount;
    }

    public long getReusedCount() {
        return reusedCount;
    }

    public double getReuseRate() {
        return acquireCount == 0L ? 0.0 : (double) reusedCount / acquireCount;
    }

    public void resetStats() {
        acquireCount = 0L;
        createdCount = 0L;
        reusedCount = 0L;
    }

    public int getIdleCount() {
        return idle.size();
    }
}
