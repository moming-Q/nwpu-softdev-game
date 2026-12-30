package com.nwpu.dome;

import com.nwpu.dome.engine.ObjectPool;
import com.nwpu.dome.engine.SpatialHashGrid;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 空间哈希与对象池边界补充测试。所有用例只读取公开 API，不修改生产代码。
 */
class EngineCollectionsEdgeCaseTest {

    @Test
    void gridRejectsNonPositiveCellSize() {
        assertThrows(IllegalArgumentException.class, () -> new SpatialHashGrid<Integer>(0));
        assertThrows(IllegalArgumentException.class, () -> new SpatialHashGrid<Integer>(-8));
    }

    @Test
    void gridExpandsQueryByLargestEntityRadius() {
        SpatialHashGrid<String> grid = new SpatialHashGrid<>(32.0);
        grid.insert("large", 80, 10, 40);
        grid.insert("far", 300, 10, 1);

        List<String> hits = grid.queryCircle(0, 0, 45);

        assertTrue(hits.contains("large"));
        assertFalse(hits.contains("far"));
    }

    @Test
    void disablingAndReenablingGridRebuildsIndex() {
        SpatialHashGrid<String> grid = new SpatialHashGrid<>(32.0);
        grid.setEnabled(false);
        grid.insert("rebuilt", 10, 10, 1);

        assertTrue(grid.queryCircle(10, 10, 1).contains("rebuilt"));
        grid.setEnabled(true);

        assertEquals(List.of("rebuilt"), grid.queryCircle(10, 10, 1));
        assertEquals(1L, grid.getLastCandidatesChecked());
    }

    @Test
    void clearResetsSizeRadiusAndCandidateCounter() {
        SpatialHashGrid<Integer> grid = new SpatialHashGrid<>(64.0);
        grid.insert(1, 10, 10, 30);
        grid.queryCircle(10, 10, 5);
        grid.clear();

        assertEquals(0, grid.size());
        assertEquals(0.0, grid.getMaxEntityRadius());
        assertEquals(0L, grid.getLastCandidatesChecked());
        assertTrue(grid.queryCircle(10, 10, 5).isEmpty());
    }

    @Test
    void queryCircleIntoReplacesPreexistingScratchContent() {
        SpatialHashGrid<Integer> grid = new SpatialHashGrid<>(64.0);
        grid.insert(42, 10, 10, 1);
        List<Integer> output = new ArrayList<>(List.of(99, 100));

        grid.queryCircleInto(10, 10, 2, output);

        assertEquals(List.of(42), output);
    }

    @Test
    void negativeEntityRadiusIsNormalizedToZero() {
        SpatialHashGrid<Integer> grid = new SpatialHashGrid<>(64.0);
        grid.insert(7, 10, 10, -12);

        assertEquals(0.0, grid.getMaxEntityRadius());
        assertTrue(grid.queryCircle(10, 10, 0).contains(7));
    }

    @Test
    void negativeQueryRadiusOnlyMatchesSameCenter() {
        SpatialHashGrid<Integer> grid = new SpatialHashGrid<>(64.0);
        grid.insert(1, 10, 10, 2);
        grid.insert(2, 20, 10, 2);

        List<Integer> hits = grid.queryCircle(10, 10, -99);

        assertEquals(List.of(1), hits);
    }

    @Test
    void disabledGridUsesLinearScanAndCountsEveryEntry() {
        SpatialHashGrid<Integer> grid = new SpatialHashGrid<>(64.0);
        grid.insert(1, 10, 10, 1);
        grid.insert(2, 200, 200, 1);
        grid.insert(3, 500, 500, 1);

        grid.setEnabled(false);
        List<Integer> hits = grid.queryCircle(10, 10, 1);

        assertEquals(List.of(1), hits);
        assertEquals(3L, grid.getLastCandidatesChecked());
    }

    @Test
    void objectPoolInitialCapacityIsClampedToMax() {
        ObjectPool<StringBuilder> pool = new ObjectPool<>(
                StringBuilder::new, sb -> sb.setLength(0), 20, 3);

        assertEquals(3, pool.getIdleCount());
        assertEquals(3L, pool.getCreatedCount());
        assertEquals(0L, pool.getAcquireCount());
    }

    @Test
    void disabledPoolCreatesFreshObjectsAndDiscardsReturns() {
        ObjectPool<StringBuilder> pool = new ObjectPool<>(
                StringBuilder::new, sb -> sb.setLength(0), 0, 4);
        pool.setEnabled(false);

        StringBuilder first = pool.acquire();
        pool.release(first);
        StringBuilder second = pool.acquire();

        assertEquals(0, pool.getIdleCount());
        assertTrue(first != second);
        assertEquals(2L, pool.getCreatedCount());
        assertEquals(0L, pool.getReusedCount());
    }

    @Test
    void releasingNullIsIgnoredAndReuseRateStaysZero() {
        ObjectPool<StringBuilder> pool = new ObjectPool<>(
                StringBuilder::new, sb -> sb.setLength(0), 0, 2);
        pool.release(null);

        assertEquals(0, pool.getIdleCount());
        assertEquals(0.0, pool.getReuseRate());
    }

    @Test
    void poolNeverExceedsConfiguredIdleCapacity() {
        ObjectPool<StringBuilder> pool = new ObjectPool<>(
                StringBuilder::new, sb -> sb.setLength(0), 0, 2);
        StringBuilder[] items = new StringBuilder[5];
        for (int i = 0; i < items.length; i++) {
            items[i] = pool.acquire();
        }
        for (StringBuilder item : items) {
            pool.release(item);
        }

        assertEquals(2, pool.getIdleCount());
        assertEquals(5L, pool.getCreatedCount());
    }

    @Test
    void resetStatsKeepsWarmIdleInstances() {
        ObjectPool<StringBuilder> pool = new ObjectPool<>(
                StringBuilder::new, sb -> sb.setLength(0), 2, 4);
        StringBuilder first = pool.acquire();
        StringBuilder second = pool.acquire();
        pool.release(first);
        pool.release(second);
        pool.resetStats();

        assertEquals(2, pool.getIdleCount());
        assertEquals(0L, pool.getAcquireCount());
        assertEquals(0L, pool.getCreatedCount());
        assertEquals(0L, pool.getReusedCount());
        assertEquals(0.0, pool.getReuseRate());
    }
}
