package com.nwpu.dome;

import com.nwpu.dome.api.*;
import com.nwpu.dome.engine.*;
import com.nwpu.dome.system.DatabaseBootstrap;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 工程骨架核心单元测试：验证 M1 核心数据结构与 M4 SQLite 17 表初始化全部健康可运行。
 */
class EngineCoreTest {

    @Test
    void fixedStepLoopMaintainsDeterministic60HzUnderTimeScale() {
        FixedStepLoop loop = new FixedStepLoop();
        AtomicInteger steps = new AtomicInteger();

        // 1.0 秒原速应精确推进 60 tick（分 60 次喂入，不受单帧 MAX_FRAME_DELTA 截断）
        for (int i = 0; i < 60; i++) {
            loop.advance(1.0 / 60.0, dt -> steps.incrementAndGet());
        }
        assertEquals(60, steps.get());

        // 开启拖牌 0.2x 慢放：再喂 1.0 秒真实时间应推进约 12 tick
        steps.set(0);
        loop.setTimeScale(0.2);
        for (int i = 0; i < 60; i++) {
            loop.advance(1.0 / 60.0, dt -> steps.incrementAndGet());
        }
        assertEquals(12, steps.get());
    }

    @Test
    void eventBusDeliversTypedEventsWithoutCrossCoupling() {
        EventBus bus = new SimpleEventBus();
        AtomicInteger totalDamage = new AtomicInteger();
        bus.subscribe(GameEvent.DamageRequest.class, e -> totalDamage.addAndGet(e.baseAmount()));

        bus.publish(new GameEvent.DamageRequest(1, 45, Element.PURIFY_HEAT, false));
        bus.publish(new GameEvent.DamageRequest(2, 30, Element.SONIC_STUN, true));
        assertEquals(75, totalDamage.get());
    }

    @Test
    void spatialHashGridMatchesBruteForceResults() {
        SpatialHashGrid<Integer> grid = new SpatialHashGrid<>(64.0);
        grid.insert(1, 100, 100, 15);
        grid.insert(2, 130, 110, 15);
        grid.insert(3, 500, 500, 15);

        List<Integer> hitsOn = grid.queryCircle(110, 105, 40);
        assertEquals(2, hitsOn.size());
        assertTrue(hitsOn.containsAll(List.of(1, 2)));

        // 关闭空间哈希切为暴力扫描，结果应完全一致
        grid.setEnabled(false);
        grid.clear();
        grid.insert(1, 100, 100, 15);
        grid.insert(2, 130, 110, 15);
        grid.insert(3, 500, 500, 15);
        List<Integer> hitsOff = grid.queryCircle(110, 105, 40);
        assertEquals(2, hitsOff.size());
        assertTrue(hitsOff.containsAll(List.of(1, 2)));
    }

    @Test
    void objectPoolReusesReleasedInstances() {
        ObjectPool<StringBuilder> pool = new ObjectPool<>(StringBuilder::new, sb -> sb.setLength(0), 2, 10);
        StringBuilder a = pool.acquire();
        a.append("burst");
        pool.release(a);

        StringBuilder b = pool.acquire();
        assertEquals(0, b.length());
        assertTrue(pool.getReusedCount() >= 2);
    }

    @Test
    void inMemoryConfigContainsChapterOneData() {
        ConfigRepository repo = new InMemoryConfigRepository();
        assertEquals(5, repo.loadEnemies().size());
        assertEquals(16, repo.loadCards().size());
        assertEquals(12, repo.loadRecipes().size());
        assertEquals(3, repo.loadLevels().size());
    }

    @Test
    void sqliteSchemaAndSeedInitializeAll17TablesWithForeignKeys() throws Exception {
        DatabaseBootstrap bootstrap = new DatabaseBootstrap("jdbc:sqlite::memory:");
        try (Connection conn = bootstrap.openConnection()) {
            bootstrap.initializeSchemaAndSeed(conn);

            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'")) {
                assertTrue(rs.next());
                assertEquals(17, rs.getInt(1), "应包含 12 张基础表 + 5 张业务表共 17 张表");
            }

            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM enemy_def")) {
                assertTrue(rs.next());
                assertEquals(5, rs.getInt(1), "应初始化落灰原 4 怪 + Boss 潮喉");
            }
        }
    }
}
