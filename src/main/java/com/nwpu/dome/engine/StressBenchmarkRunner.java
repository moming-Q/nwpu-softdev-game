package com.nwpu.dome.engine;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * M1 压测引擎与全矩阵无头基准测试器（Stress Benchmark Runner）。
 *
 * <p><b>职责：</b>
 * <ul>
 *     <li><b>画布实时交互压测：</b>按 {@code {0, 500, 1000, 2000}} 四档动态生成可复现的压测实体群与脉冲粒子，
 *     配合热键实时切换 {@link SpatialHashGrid} 与 {@link ObjectPool}，在战道画布上直观呈现性能变化。</li>
 *     <li><b>无头全矩阵基准测试：</b>在隔离的临时实例上跑完 {@code 3 档位 × 2 哈希 × 2 对象池 = 12} 组压测，
 *     统计平均耗时、P95 耗时、每 tick 候选检测数、对象池新建/复用/复用率与估算 FPS，
 *     并导出带 UTF-8 BOM 的中文表头 CSV，方便 Excel 直接双击打开用于课程报告与答辩 PPT。</li>
 * </ul>
 * </p>
 *
 * <p><b>优化原理：</b>
 * <ul>
 *     <li>使用固定随机种子 {@code 20261222L} 保证每次切换档位或重复导出 CSV 都可复现相同分布。</li>
 *     <li>压测实体渲染采用 4 组预缓存低饱和度荧光色板批绘制 {@code fillRect}，严禁使用 {@code setEffect}；
 *     查询阶段复用 {@code queryScratch} 列表，活跃粒子回收使用 O(1) 交换删除。</li>
 *     <li>关闭对象池时每次直接 {@code new BurstParticle()} 且不回收入池，真实对比复用率与堆分配差异。</li>
 * </ul>
 * </p>
 *
 * <p><b>答辩怎么讲：</b>按下 F4 切换至 2000 实体后，现场依次按 F9 关/开空间哈希、F10 关/开对象池，
 * 再按 F11 一键导出 12 组全矩阵 CSV。可以用 P95 耗时说明尾延迟稳定性，用候选检测数说明算法从
 * O(N×Q) 降到局部邻域查询，用复用率说明对象池消除了高频脉冲粒子分配。</p>
 */
public final class StressBenchmarkRunner {

    public static final int[] ENTITY_TIERS = {0, 500, 1000, 2000};

    public static final double MIN_X = 160.0;
    public static final double MAX_X = 1250.0;
    public static final double MIN_Y = 140.0;
    public static final double MAX_Y = 520.0;

    private static final long FIXED_SEED = 20261222L;
    private static final double GRID_CELL_SIZE = 64.0;
    private static final int QUERIES_PER_TICK = 60;
    private static final int QUERY_COLS = 10;
    private static final int QUERY_ROWS = 6;
    private static final double QUERY_RADIUS = 70.0;
    private static final double FIXED_DT = 1.0 / 60.0;

    private static final int PARTICLE_INITIAL_CAPACITY = 256;
    private static final int PARTICLE_MAX_CAPACITY = 2048;
    private static final int MAX_SPAWN_PER_TICK = 240;

    // 预缓存低饱和度荧光色板与粒子色，渲染热路径零对象分配
    private static final Color[] ENTITY_COLORS = {
            Color.rgb(94, 214, 198, 0.78),
            Color.rgb(122, 184, 224, 0.78),
            Color.rgb(218, 178, 108, 0.76),
            Color.rgb(176, 152, 222, 0.76)
    };
    private static final Color PARTICLE_COLOR = Color.rgb(198, 240, 234, 0.62);

    /**
     * 全矩阵单行基准测试结果。
     */
    public record BenchmarkRow(
            int entityCount,
            boolean spatialHashOn,
            boolean objectPoolOn,
            int ticksMeasured,
            double avgTickMs,
            double p95TickMs,
            long avgCandidatesPerTick,
            long poolCreated,
            long poolReused,
            double poolReuseRate,
            double estimatedFps
    ) {}

    /**
     * 轻量可变压测实体结构。
     */
    static final class SimEntity {
        int id;
        double x;
        double y;
        double vx;
        double vy;
        double radius;
        int colorIndex;
    }

    /**
     * 由 {@link ObjectPool} 托管的脉冲粒子结构。
     */
    static final class BurstParticle {
        double x;
        double y;
        double vx;
        double vy;
        double life;
        double maxLife;

        void reset() {
            x = 0.0;
            y = 0.0;
            vx = 0.0;
            vy = 0.0;
            life = 0.0;
            maxLife = 0.0;
        }
    }

    private final Random random = new Random(FIXED_SEED);
    private final SpatialHashGrid<SimEntity> grid = new SpatialHashGrid<>(GRID_CELL_SIZE);
    private final ObjectPool<BurstParticle> particlePool = new ObjectPool<>(
            BurstParticle::new,
            BurstParticle::reset,
            PARTICLE_INITIAL_CAPACITY,
            PARTICLE_MAX_CAPACITY
    );

    private final List<SimEntity> entities = new ArrayList<>();
    private final List<SimEntity> queryScratch = new ArrayList<>(128);
    private final List<BurstParticle> activeParticles = new ArrayList<>(512);

    private final double[] queryXs = new double[QUERIES_PER_TICK];
    private final double[] queryYs = new double[QUERIES_PER_TICK];

    private long lastTickCandidatesChecked = 0L;
    private double lastTickQueryMs = 0.0;
    private long manualUnpooledCreated = 0L;
    private int spawnCursor = 0;

    public StressBenchmarkRunner() {
        initQueryPoints();
    }

    private void initQueryPoints() {
        double width = MAX_X - MIN_X;
        double height = MAX_Y - MIN_Y;
        int idx = 0;
        for (int row = 0; row < QUERY_ROWS; row++) {
            double y = MIN_Y + (row + 0.5) * (height / QUERY_ROWS);
            for (int col = 0; col < QUERY_COLS; col++) {
                double x = MIN_X + (col + 0.5) * (width / QUERY_COLS);
                queryXs[idx] = x;
                queryYs[idx] = y;
                idx++;
            }
        }
    }

    /**
     * 在 {0, 500, 1000, 2000} 档位之间循环切换实体数量。
     */
    public int cycleEntityTier() {
        int current = entities.size();
        int nextTier = ENTITY_TIERS[0];
        for (int i = 0; i < ENTITY_TIERS.length; i++) {
            if (current == ENTITY_TIERS[i]) {
                nextTier = ENTITY_TIERS[(i + 1) % ENTITY_TIERS.length];
                break;
            }
            if (current < ENTITY_TIERS[i]) {
                nextTier = ENTITY_TIERS[i];
                break;
            }
        }
        setEntityCount(nextTier);
        return nextTier;
    }

    /**
     * 使用固定种子重新生成指定数量的压测实体，并重置查询与对象池统计。
     */
    public void setEntityCount(int count) {
        int target = Math.max(0, count);
        entities.clear();
        releaseAllActiveParticles();
        grid.clear();
        queryScratch.clear();
        lastTickCandidatesChecked = 0L;
        lastTickQueryMs = 0.0;
        manualUnpooledCreated = 0L;
        particlePool.resetStats();
        spawnCursor = 0;

        if (target == 0) {
            return;
        }

        // 重置确定性种子，确保任意档位切换均可复现同一分布
        random.setSeed(FIXED_SEED + target * 31L);
        double width = MAX_X - MIN_X;
        double height = MAX_Y - MIN_Y;
        for (int i = 0; i < target; i++) {
            SimEntity e = new SimEntity();
            e.id = i;
            // 混入约 2% 较大半径实体，验证 SpatialHashGrid 的最大半径扩格保护
            e.radius = (i % 50 == 0) ? (12.0 + random.nextDouble() * 4.0) : (4.0 + random.nextDouble() * 3.0);
            double minX = MIN_X + e.radius;
            double maxX = MAX_X - e.radius;
            double minY = MIN_Y + e.radius;
            double maxY = MAX_Y - e.radius;
            e.x = minX + random.nextDouble() * Math.max(1.0, maxX - minX);
            e.y = minY + random.nextDouble() * Math.max(1.0, maxY - minY);

            double angle = random.nextDouble() * Math.PI * 2.0;
            double speed = 42.0 + random.nextDouble() * 88.0;
            e.vx = Math.cos(angle) * speed;
            e.vy = Math.sin(angle) * speed;
            e.colorIndex = i % ENTITY_COLORS.length;
            entities.add(e);
        }
        // 确保初始坐标严格处于战道内部
        if (width <= 0 || height <= 0) {
            throw new IllegalStateException("战道边界配置无效");
        }
    }

    public int getEntityCount() {
        return entities.size();
    }

    public void toggleSpatialHash() {
        setSpatialHashEnabled(!grid.isEnabled());
    }

    public void setSpatialHashEnabled(boolean enabled) {
        grid.setEnabled(enabled);
    }

    public boolean isSpatialHashEnabled() {
        return grid.isEnabled();
    }

    public void toggleObjectPool() {
        setObjectPoolEnabled(!particlePool.isEnabled());
    }

    public void setObjectPoolEnabled(boolean enabled) {
        particlePool.setEnabled(enabled);
        particlePool.resetStats();
        manualUnpooledCreated = 0L;
    }

    public boolean isObjectPoolEnabled() {
        return particlePool.isEnabled();
    }

    /**
     * 推进一帧压测逻辑：移动反弹、构建网格、60 次范围索敌查询与脉冲粒子更新/发射。
     */
    public void update(double dt) {
        if (entities.isEmpty()) {
            if (!activeParticles.isEmpty()) {
                releaseAllActiveParticles();
            }
            lastTickCandidatesChecked = 0L;
            lastTickQueryMs = 0.0;
            return;
        }

        double stepDt = Math.max(0.0, dt);

        // 1. 移动所有 SimEntity 并在战道边界内反弹
        int n = entities.size();
        for (int i = 0; i < n; i++) {
            SimEntity e = entities.get(i);
            e.x += e.vx * stepDt;
            e.y += e.vy * stepDt;

            double minX = MIN_X + e.radius;
            double maxX = MAX_X - e.radius;
            double minY = MIN_Y + e.radius;
            double maxY = MAX_Y - e.radius;

            if (e.x < minX) {
                e.x = minX;
                e.vx = Math.abs(e.vx);
            } else if (e.x > maxX) {
                e.x = maxX;
                e.vx = -Math.abs(e.vx);
            }

            if (e.y < minY) {
                e.y = minY;
                e.vy = Math.abs(e.vy);
            } else if (e.y > maxY) {
                e.y = maxY;
                e.vy = -Math.abs(e.vy);
            }
        }

        // 2. 重建空间哈希网格
        grid.clear();
        for (int i = 0; i < n; i++) {
            SimEntity e = entities.get(i);
            grid.insert(e, e.x, e.y, e.radius);
        }

        // 3. 使用复用列表执行固定 60 次均匀分布的范围索敌查询（半径 70px）
        long queryStartNs = System.nanoTime();
        long candidates = 0L;
        for (int q = 0; q < QUERIES_PER_TICK; q++) {
            grid.queryCircleInto(queryXs[q], queryYs[q], QUERY_RADIUS, queryScratch);
            candidates += grid.getLastCandidatesChecked();
        }
        lastTickQueryMs = (System.nanoTime() - queryStartNs) / 1_000_000.0;
        lastTickCandidatesChecked = candidates;

        // 4. 更新活跃粒子并回收过期粒子（关闭对象池时不回收）
        boolean poolOn = particlePool.isEnabled();
        for (int i = activeParticles.size() - 1; i >= 0; i--) {
            BurstParticle p = activeParticles.get(i);
            p.x += p.vx * stepDt;
            p.y += p.vy * stepDt;
            p.life -= stepDt;
            if (p.life <= 0.0) {
                int lastIdx = activeParticles.size() - 1;
                activeParticles.set(i, activeParticles.get(lastIdx));
                activeParticles.remove(lastIdx);
                if (poolOn) {
                    particlePool.release(p);
                }
            }
        }

        // 5. 每 tick 发射脉冲粒子；关闭对象池时直接 new 且不回收，真实对比复用率与分配量
        int spawnCount = Math.min(n / 5, MAX_SPAWN_PER_TICK);
        for (int i = 0; i < spawnCount; i++) {
            SimEntity source = entities.get(spawnCursor % n);
            spawnCursor++;

            BurstParticle p;
            if (poolOn) {
                p = particlePool.acquire();
            } else {
                p = new BurstParticle();
                manualUnpooledCreated++;
            }

            double angle = random.nextDouble() * Math.PI * 2.0;
            double speed = 28.0 + random.nextDouble() * 64.0;
            p.x = source.x;
            p.y = source.y;
            p.vx = Math.cos(angle) * speed;
            p.vy = Math.sin(angle) * speed;
            p.maxLife = 0.25 + random.nextDouble() * 0.25;
            p.life = p.maxLife;
            activeParticles.add(p);
        }
    }

    /**
     * 零 {@code setEffect}、零每帧对象分配的批渲染压测层。
     */
    public void render(GraphicsContext g) {
        if (entities.isEmpty() && activeParticles.isEmpty()) {
            return;
        }

        int n = entities.size();
        for (int colorIdx = 0; colorIdx < ENTITY_COLORS.length; colorIdx++) {
            g.setFill(ENTITY_COLORS[colorIdx]);
            for (int i = 0; i < n; i++) {
                SimEntity e = entities.get(i);
                if (e.colorIndex != colorIdx) {
                    continue;
                }
                double size = Math.max(3.0, e.radius * 1.4);
                double half = size * 0.5;
                g.fillRect(e.x - half, e.y - half, size, size);
            }
        }

        if (!activeParticles.isEmpty()) {
            g.setFill(PARTICLE_COLOR);
            int pCount = activeParticles.size();
            for (int i = 0; i < pCount; i++) {
                BurstParticle p = activeParticles.get(i);
                double d = p.maxLife > 0.0 ? 2.0 + 2.4 * (p.life / p.maxLife) : 2.5;
                double half = d * 0.5;
                g.fillOval(p.x - half, p.y - half, d, d);
            }
        }
    }

    public long getLastTickCandidatesChecked() {
        return lastTickCandidatesChecked;
    }

    public double getLastTickQueryMs() {
        return lastTickQueryMs;
    }

    public double getPoolReuseRate() {
        return particlePool.isEnabled() ? particlePool.getReuseRate() : 0.0;
    }

    public long getPoolCreatedCount() {
        return particlePool.isEnabled() ? particlePool.getCreatedCount() : manualUnpooledCreated;
    }

    public long getPoolReusedCount() {
        return particlePool.isEnabled() ? particlePool.getReusedCount() : 0L;
    }

    public int getActiveParticleCount() {
        return activeParticles.size();
    }

    /**
     * 使用默认预热 20 tick、正式测量 60 tick 执行全矩阵 12 组无头基准测试。
     */
    public List<BenchmarkRow> runFullBenchmarkMatrix() {
        return runFullBenchmarkMatrix(20, 60);
    }

    /**
     * 依次测试 {500, 1000, 2000} × {空间哈希 ON/OFF} × {对象池 ON/OFF} 共 12 组配置。
     * 每组均使用独立临时 {@link StressBenchmarkRunner}，不会污染当前画布交互状态。
     */
    public List<BenchmarkRow> runFullBenchmarkMatrix(int warmupTicks, int measureTicks) {
        int safeWarmup = Math.max(0, warmupTicks);
        int safeMeasure = Math.max(1, measureTicks);
        int[] benchmarkCounts = {500, 1000, 2000};
        boolean[] flags = {true, false};

        List<BenchmarkRow> rows = new ArrayList<>(12);
        for (int entityCount : benchmarkCounts) {
            for (boolean hashOn : flags) {
                for (boolean poolOn : flags) {
                    StressBenchmarkRunner runner = new StressBenchmarkRunner();
                    runner.setEntityCount(entityCount);
                    runner.setSpatialHashEnabled(hashOn);
                    runner.setObjectPoolEnabled(poolOn);

                    for (int w = 0; w < safeWarmup; w++) {
                        runner.update(FIXED_DT);
                    }

                    // 预热后清空池统计，使 CSV 精确反映测量窗口内的分配与复用表现
                    runner.particlePool.resetStats();
                    runner.manualUnpooledCreated = 0L;

                    double[] samplesMs = new double[safeMeasure];
                    double sumMs = 0.0;
                    long sumCandidates = 0L;

                    for (int m = 0; m < safeMeasure; m++) {
                        long t0 = System.nanoTime();
                        runner.update(FIXED_DT);
                        double elapsedMs = (System.nanoTime() - t0) / 1_000_000.0;
                        samplesMs[m] = elapsedMs;
                        sumMs += elapsedMs;
                        sumCandidates += runner.getLastTickCandidatesChecked();
                    }

                    Arrays.sort(samplesMs);
                    int p95Index = Math.min(safeMeasure - 1, Math.max(0, (int) Math.ceil(safeMeasure * 0.95) - 1));
                    double avgTickMs = sumMs / safeMeasure;
                    double p95TickMs = samplesMs[p95Index];
                    long avgCandidates = sumCandidates / safeMeasure;
                    double estimatedFps = avgTickMs <= 0.0 ? 9999.0 : Math.min(9999.0, 1000.0 / avgTickMs);

                    rows.add(new BenchmarkRow(
                            entityCount,
                            hashOn,
                            poolOn,
                            safeMeasure,
                            avgTickMs,
                            p95TickMs,
                            avgCandidates,
                            runner.getPoolCreatedCount(),
                            runner.getPoolReusedCount(),
                            runner.getPoolReuseRate(),
                            estimatedFps
                    ));
                }
            }
        }
        return rows;
    }

    /**
     * 将基准矩阵导出为带 UTF-8 BOM 与中文表头的 CSV 文件，便于 Excel 直接双击打开无乱码。
     */
    public Path exportBenchmarkCsv(Path outputPath, List<BenchmarkRow> rows) throws IOException {
        Path parent = outputPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try (BufferedWriter writer = Files.newBufferedWriter(outputPath, StandardCharsets.UTF_8)) {
            writer.write('\uFEFF');
            writer.write("实体数量,空间哈希,对象池,采样Tick数,平均耗时(ms),P95耗时(ms),平均每Tick候选检测数,对象池新建次数,对象池复用次数,对象池复用率(%),估算FPS");
            writer.newLine();
            for (BenchmarkRow row : rows) {
                writer.write(String.format(
                        Locale.ROOT,
                        "%d,%s,%s,%d,%.4f,%.4f,%d,%d,%d,%.2f,%.1f",
                        row.entityCount(),
                        row.spatialHashOn() ? "ON" : "OFF",
                        row.objectPoolOn() ? "ON" : "OFF",
                        row.ticksMeasured(),
                        row.avgTickMs(),
                        row.p95TickMs(),
                        row.avgCandidatesPerTick(),
                        row.poolCreated(),
                        row.poolReused(),
                        row.poolReuseRate() * 100.0,
                        row.estimatedFps()
                ));
                writer.newLine();
            }
        }
        return outputPath;
    }

    private void releaseAllActiveParticles() {
        boolean poolOn = particlePool.isEnabled();
        if (poolOn) {
            for (int i = 0; i < activeParticles.size(); i++) {
                particlePool.release(activeParticles.get(i));
            }
        }
        activeParticles.clear();
    }
}
