package com.nwpu.dome.engine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 均匀网格空间哈希（Uniform Grid Spatial Hash）。
 * 既支持正常 60FPS 高速范围索敌与碰撞判定，也支持在 F3 压测面板中动态关闭（退化为全量扫描）
 * 以直观采集 500/1000/2000 实体下的帧耗时对比数据写入《详细设计说明书》。
 */
public final class SpatialHashGrid<T> {

    public record Entry<T>(T item, double x, double y, double radius) {}

    private final double cellSize;
    private final Map<Long, List<Entry<T>>> buckets = new HashMap<>(256);
    private final List<Entry<T>> allEntries = new ArrayList<>(256);
    private boolean enabled = true;

    public SpatialHashGrid(double cellSize) {
        if (cellSize <= 0) {
            throw new IllegalArgumentException("cellSize 必须大于 0");
        }
        this.cellSize = cellSize;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void clear() {
        buckets.clear();
        allEntries.clear();
    }

    public void insert(T item, double x, double y, double radius) {
        Entry<T> entry = new Entry<>(item, x, y, radius);
        allEntries.add(entry);
        if (!enabled) {
            return;
        }
        int cx = cellCoord(x);
        int cy = cellCoord(y);
        long key = pack(cx, cy);
        buckets.computeIfAbsent(key, k -> new ArrayList<>(8)).add(entry);
    }

    /**
     * 查询以 (x, y) 为圆心、半径 queryRadius 内的候选实体。
     */
    public List<T> queryCircle(double x, double y, double queryRadius) {
        List<T> result = new ArrayList<>();
        if (!enabled) {
            for (Entry<T> e : allEntries) {
                if (intersectsCircle(x, y, queryRadius, e)) {
                    result.add(e.item());
                }
            }
            return result;
        }

        int minCx = cellCoord(x - queryRadius);
        int maxCx = cellCoord(x + queryRadius);
        int minCy = cellCoord(y - queryRadius);
        int maxCy = cellCoord(y + queryRadius);

        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cy = minCy; cy <= maxCy; cy++) {
                List<Entry<T>> bucket = buckets.get(pack(cx, cy));
                if (bucket == null) {
                    continue;
                }
                for (Entry<T> e : bucket) {
                    if (intersectsCircle(x, y, queryRadius, e)) {
                        result.add(e.item());
                    }
                }
            }
        }
        return result;
    }

    public int size() {
        return allEntries.size();
    }

    private boolean intersectsCircle(double x, double y, double queryRadius, Entry<T> e) {
        double dx = e.x() - x;
        double dy = e.y() - y;
        double r = queryRadius + e.radius();
        return dx * dx + dy * dy <= r * r;
    }

    private int cellCoord(double value) {
        return (int) Math.floor(value / cellSize);
    }

    private static long pack(int cx, int cy) {
        return (((long) cx) << 32) ^ (cy & 0xffffffffL);
    }
}
