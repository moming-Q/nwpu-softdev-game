package com.nwpu.dome;

import com.nwpu.dome.engine.ObjectPool;
import com.nwpu.dome.engine.SpatialHashGrid;
import com.nwpu.dome.engine.StressBenchmarkRunner;
import com.nwpu.dome.engine.StressBenchmarkRunner.BenchmarkRow;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M1 性能优化与压测基准单元测试：覆盖空间哈希扩格与重建、对象池复用统计与 12 组全矩阵 CSV 导出。
 */
class StressBenchmarkTest {

    private record CircleEntity(int id, double x, double y, double radius) {}

    @Test
    void spatialHashGridMatchesBruteForceWithLargeRadiusAndQueryCircleInto() {
        List<CircleEntity> entities = new ArrayList<>();
        Random rng = new Random(2026L);
        for (int i = 0; i < 120; i++) {
            double x = rng.nextDouble() * 800.0;
            double y = rng.nextDouble() * 500.0;
            double r = (i % 15 == 0) ? 60.0 : (6.0 + rng.nextDouble() * 10.0);
            entities.add(new CircleEntity(i, x, y, r));
        }
        // 显式放置一个位于相邻单元格但半径 60.0 足以擦边命中的大实体
        entities.add(new CircleEntity(999, 195.0, 100.0, 60.0));

        SpatialHashGrid<Integer> grid = new SpatialHashGrid<>(64.0);
        for (CircleEntity e : entities) {
            grid.insert(e.id(), e.x(), e.y(), e.radius());
        }
        assertEquals(60.0, grid.getMaxEntityRadius(), 1e-9);

        List<Integer> scratch = new ArrayList<>();
        double[][] queries = {
                {110.0, 100.0, 30.0},
                {250.0, 220.0, 70.0},
                {520.0, 380.0, 95.0}
        };

        for (double[] q : queries) {
            grid.setEnabled(true);
            List<Integer> hitsOn = grid.queryCircle(q[0], q[1], q[2]);
            scratch.add(-999);
            grid.queryCircleInto(q[0], q[1], q[2], scratch);

            grid.setEnabled(false);
            List<Integer> hitsOff = grid.queryCircle(q[0], q[1], q[2]);

            Set<Integer> expected = new HashSet<>(hitsOff);
            assertEquals(expected, new HashSet<>(hitsOn), "开启空间哈希应与暴力扫描结果完全一致");
            assertEquals(expected, new HashSet<>(scratch), "queryCircleInto 应与 queryCircle 结果完全一致");
            assertFalse(scratch.contains(-999), "queryCircleInto 应先清空输出列表");
        }
        assertTrue(new HashSet<>(grid.queryCircle(110.0, 100.0, 30.0)).contains(999),
                "应命中跨格大半径实体 999");
    }

    @Test
    void spatialHashGridRebuildsBucketsWhenReEnabled() {
        SpatialHashGrid<Integer> grid = new SpatialHashGrid<>(64.0);
        grid.setEnabled(false);
        grid.insert(1, 100.0, 100.0, 10.0);
        grid.insert(2, 120.0, 105.0, 10.0);
        grid.insert(3, 500.0, 400.0, 10.0);

        List<Integer> offHits = grid.queryCircle(110.0, 100.0, 30.0);
        assertEquals(Set.of(1, 2), new HashSet<>(offHits));

        grid.setEnabled(true);
        List<Integer> onHits = grid.queryCircle(110.0, 100.0, 30.0);
        assertEquals(Set.of(1, 2), new HashSet<>(onHits), "重新开启空间哈希时应自动重建桶索引且不漏检");
    }

    @Test
    void objectPoolTracksReuseRateAndResetStatsSemantics() {
        ObjectPool<StringBuilder> pool = new ObjectPool<>(StringBuilder::new, sb -> sb.setLength(0), 4, 8);
        assertEquals(0L, pool.getAcquireCount(), "预热填充不应计入 acquireCount");
        assertEquals(4L, pool.getCreatedCount());
        assertEquals(0.0, pool.getReuseRate(), 1e-9);
        assertEquals(4, pool.getIdleCount());

        StringBuilder a = pool.acquire();
        StringBuilder b = pool.acquire();
        assertEquals(2L, pool.getAcquireCount());
        assertEquals(2L, pool.getReusedCount());
        assertEquals(1.0, pool.getReuseRate(), 1e-9);

        a.append("test");
        pool.release(a);
        pool.release(b);
        assertEquals(4, pool.getIdleCount());

        pool.resetStats();
        assertEquals(0L, pool.getAcquireCount());
        assertEquals(0L, pool.getCreatedCount());
        assertEquals(0L, pool.getReusedCount());
        assertEquals(0.0, pool.getReuseRate(), 1e-9);
    }

    @Test
    void fullBenchmarkMatrixExportsValidUtf8BomCsvWith12Rows() throws IOException {
        StressBenchmarkRunner runner = new StressBenchmarkRunner();
        List<BenchmarkRow> rows = runner.runFullBenchmarkMatrix(20, 60);
        assertEquals(12, rows.size(), "3 档位 × 2 哈希 × 2 对象池应产出 12 组数据");

        for (int count : new int[]{500, 1000, 2000}) {
            BenchmarkRow hashOnPoolOn = findRow(rows, count, true, true);
            BenchmarkRow hashOffPoolOff = findRow(rows, count, false, false);

            assertTrue(hashOnPoolOn.avgCandidatesPerTick() < hashOffPoolOff.avgCandidatesPerTick() / 2,
                    "实体数 " + count + " 下 SpatialHash ON 的候选检测数应显著低于 OFF");
            assertTrue(hashOnPoolOn.poolReuseRate() > 0.5,
                    "实体数 " + count + " 下 ObjectPool ON 的复用率应显著高于 0.5");
            assertEquals(0.0, hashOffPoolOff.poolReuseRate(), 1e-9,
                    "实体数 " + count + " 下 ObjectPool OFF 的复用率应为 0.0");
        }

        Path csvPath = Path.of(
                System.getProperty("dome.benchmark.dir", "target"),
                "benchmarks",
                "stress-benchmark.csv");
        runner.exportBenchmarkCsv(csvPath, rows);

        assertTrue(Files.exists(csvPath), "应导出基准测试 CSV 文件");
        byte[] bytes = Files.readAllBytes(csvPath);
        assertTrue(bytes.length >= 3
                        && (bytes[0] & 0xFF) == 0xEF
                        && (bytes[1] & 0xFF) == 0xBB
                        && (bytes[2] & 0xFF) == 0xBF,
                "CSV 应以 UTF-8 BOM 开头");

        String content = new String(bytes, StandardCharsets.UTF_8);
        String stripped = content.startsWith("\uFEFF") ? content.substring(1) : content;
        List<String> lines = stripped.lines().filter(l -> !l.isBlank()).toList();
        assertEquals(13, lines.size(), "CSV 应包含 1 行表头 + 12 行数据记录");
        assertTrue(lines.getFirst().contains("实体数量"));
        assertTrue(lines.getFirst().contains("空间哈希"));
        assertTrue(lines.getFirst().contains("对象池"));
    }

    private static BenchmarkRow findRow(List<BenchmarkRow> rows, int entityCount, boolean hashOn, boolean poolOn) {
        return rows.stream()
                .filter(r -> r.entityCount() == entityCount
                        && r.spatialHashOn() == hashOn
                        && r.objectPoolOn() == poolOn)
                .findFirst()
                .orElseThrow(() -> new AssertionError("未找到对应基准行: " + entityCount + "/" + hashOn + "/" + poolOn));
    }
}
