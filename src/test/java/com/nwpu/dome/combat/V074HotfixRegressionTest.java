package com.nwpu.dome.combat;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.combat.BeaconManager;
import com.nwpu.dome.combat.CombatArenaSystem;
import com.nwpu.dome.combat.EnemyCombatSystem;
import com.nwpu.dome.combat.EnemyEntity;
import com.nwpu.dome.combat.TacticalAugmentSystem;
import com.nwpu.dome.combat.TideThroatBossController;
import com.nwpu.dome.combat.WaveSpawner;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.engine.SpriteRenderer;
import com.nwpu.dome.system.ViewportScaler;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * v0.7.4 实机热修复专项回归测试：
 * 1) 根治 1-3 Boss 刚出场被 TWIN_BEACON 同步递归秒杀 + 0.60s 登场霸体保护 + 单击血量上限；
 * 2) 防御塔最右端（DEFENSE_LINE_X=192）触碰判定：小怪/精英即刻扣血并进入死亡状态绝不穿塔，Boss 不自杀不穿塔；
 * 3) 敌怪与 Boss 移速整体下调（小兵/精英 -17%..-18%，Boss -29.4%）；
 * 4) 蓄力预警红环严格绑定 SpriteRenderer.computeEnemyVisualCenterY；
 * 5) 16:10 (1920×1200) ViewportScaler.wrap 全铺满零黑边。
 */
class V074HotfixRegressionTest {

    @Test
    void twinBeaconSplashNeverRecursivelyOneShotsBossAndSpawnProtectionBlocksFrame0() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        CombatArenaSystem arena = new CombatArenaSystem(bus, cfg, 3, GameMode.AI_ASSIST_LOWER, 20261229L);
        arena.enableEnhancedCombatMode();
        BattleWorld world = new BattleWorld(cfg, bus, 3, GameMode.AI_ASSIST_LOWER);

        // 获取 TWIN_BEACON 词条（历史上触发 onAfterDamage -> AreaEffectRequest 同步无限递归秒杀 Boss！）
        arena.getAugmentSystem().offerChoices("测试");
        int twinIdx = -1;
        while (twinIdx < 0) {
            List<TacticalAugmentSystem.Augment> opts = arena.getAugmentSystem().getPendingOptions();
            for (int i = 0; i < opts.size(); i++) {
                if (opts.get(i) == TacticalAugmentSystem.Augment.TWIN_BEACON) {
                    twinIdx = i;
                    break;
                }
            }
            if (twinIdx < 0) {
                arena.selectAugment(0);
                arena.getAugmentSystem().offerChoices("重抽");
            }
        }
        arena.selectAugment(twinIdx);
        assertTrue(arena.getAugmentSystem().hasTwinBeacon());

        // 召唤 1-3 Boss（第 0 帧：处于 0.60s 登场保护期）
        EnemyEntity boss = arena.getEnemyCombatSystem().spawnEnemy(
                WaveSpawner.TIDE_THROAT_BOSS_ID, WaveSpawner.BOSS_SPAWN_X, WaveSpawner.BOSS_Y, WaveSpawner.RADIUS_BOSS);
        int maxHp = boss.getMaxHp();
        arena.getBossController().bindBoss(boss, 3);
        assertTrue(arena.getBossController().isSpawnProtected());

        // 登场瞬间吃高额范围伤害 + 大招，绝不能扣血或暴毙
        bus.publish(new GameEvent.AreaEffectRequest(
                boss.getX(), boss.getY(), 200.0, 400, Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 0.0));
        assertTrue(boss.isAlive(), "Boss 登场 0.60s 保护期内绝不应被秒杀");
        assertEquals(maxHp, boss.getHp(), "Boss 登场保护期内应免疫爆发伤害");

        // 推进 0.65s 解除保护后吃一次带 TWIN_BEACON 溅射的远程伤害（不再无限递归！）
        arena.update(0.65, world);
        assertFalse(arena.getBossController().isSpawnProtected());
        int hpBefore = boss.getHp();
        bus.publish(new GameEvent.DamageRequest(boss.getId(), 180, Element.PURIFY_HEAT, false));
        assertTrue(boss.isAlive(), "TWIN_BEACON 溅射绝不能递归秒杀 Boss");
        int dealt = hpBefore - boss.getHp();
        assertTrue(dealt > 0 && dealt <= 220, "单次 180 伤害 + 一次 14 溅射应在合理范围: dealt=" + dealt);

        // 极端单次 999999 伤害仍受 25% 单击上限保护
        int beforeMega = boss.getHp();
        bus.publish(new GameEvent.DamageRequest(boss.getId(), 999_999, Element.PURIFY_HEAT, false));
        assertTrue(beforeMega - boss.getHp() <= (int) Math.ceil(maxHp * TideThroatBossController.MAX_SINGLE_HIT_HP_RATIO),
                "单击血量上限 sanity check 必须生效");
        assertTrue(boss.isAlive());
    }

    @Test
    void towerRightEdgeKillsNormalAndEliteImmediatelyWithoutCrossingAndBossNeverSuicides() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        CombatArenaSystem arena = new CombatArenaSystem(bus, cfg, 3, GameMode.AI_ASSIST_LOWER, 20261229L);
        arena.enableEnhancedCombatMode();
        BattleWorld world = new BattleWorld(cfg, bus, 3, GameMode.AI_ASSIST_LOWER);

        int startHp = arena.getBeaconHp();
        EnemyEntity mite = arena.getEnemyCombatSystem().spawnEnemy(
                WaveSpawner.GRAY_MITE_ID, BeaconManager.DEFENSE_LINE_X + WaveSpawner.RADIUS_MITE - 4.0,
                WaveSpawner.GROUND_MITE_Y, WaveSpawner.RADIUS_MITE);
        EnemyEntity rat = arena.getEnemyCombatSystem().spawnEnemy(
                WaveSpawner.SPORE_RAT_ID, BeaconManager.DEFENSE_LINE_X + WaveSpawner.RADIUS_RAT - 2.0,
                WaveSpawner.GROUND_RAT_Y, WaveSpawner.RADIUS_RAT);
        EnemyEntity boss = arena.getEnemyCombatSystem().spawnEnemy(
                WaveSpawner.TIDE_THROAT_BOSS_ID, BeaconManager.DEFENSE_LINE_X + 10.0,
                WaveSpawner.BOSS_Y, WaveSpawner.RADIUS_BOSS);
        arena.getBossController().bindBoss(boss, 3);

        arena.update(0.05, world);
        assertFalse(mite.isAlive(), "普通灰螨触及防御塔最右端应立刻死亡消散");
        assertFalse(rat.isAlive(), "孢鼠触及防御塔最右端应立刻死亡消散");
        assertTrue(arena.getBeaconHp() < startHp, "触塔必须扣除防御塔血量");
        assertTrue(boss.isAlive(), "Boss 触塔绝不能一碰自杀");
        assertTrue(boss.getX() >= BeaconManager.DEFENSE_LINE_X + WaveSpawner.RADIUS_BOSS - 0.01,
                "Boss 绝不允许穿塔或越过 DEFENSE_LINE_X");
    }

    @Test
    void enemyAndBossMoveSpeedsMatchSlowerTunedValues() {
        ConfigRepository cfg = new InMemoryConfigRepository();
        List<ConfigRepository.EnemyDef> defs = cfg.loadEnemies();
        assertEquals(56.0, findSpeed(defs, 1), 1e-6);
        assertEquals(64.0, findSpeed(defs, 2), 1e-6);
        assertEquals(92.0, findSpeed(defs, 3), 1e-6);
        assertEquals(48.0, findSpeed(defs, 4), 1e-6);
        assertEquals(24.0, findSpeed(defs, 5), 1e-6);
    }

    @Test
    void groundChargeRingCenterAndFullBleedViewportScaleStayExact() {
        double miteCy = SpriteRenderer.computeEnemyVisualCenterY(1, 508.0, 78.0, false, false);
        assertEquals(SpriteRenderer.GROUND_Y - 78.0 * 0.36, miteCy, 0.001);
        double bossCy = SpriteRenderer.computeEnemyVisualCenterY(5, 474.0, 416.0, false, true);
        assertEquals(SpriteRenderer.BOSS_FOOT_Y - 416.0 * 0.44, bossCy, 0.001);
        double mothCy = SpriteRenderer.computeEnemyVisualCenterY(2, 340.0, 96.0, true, false);
        assertEquals(340.0, mothCy, 0.001);

        // 验证 16:10 虚拟尺寸逻辑无黑边
        double s = ViewportScaler.computeScale(1920.0, 1200.0);
        assertEquals(1.5, s, 1e-6);
        assertEquals(1280.0, 1920.0 / s, 1e-6);
        assertEquals(800.0, 1200.0 / s, 1e-6);
        assertEquals(376.0, SpriteRenderer.BEACON_TOWER_DRAW_HEIGHT, 0.001);
        assertEquals(192.0, BeaconManager.DEFENSE_LINE_X, 0.001);

        // 确认 ViewportScaler.wrap 返回非空容器且不抛异常
        StackPane wrapped = ViewportScaler.wrap(new Pane());
        assertNotNull(wrapped);
    }

    private static double findSpeed(List<ConfigRepository.EnemyDef> defs, int id) {
        return defs.stream().filter(d -> d.id() == id).findFirst().orElseThrow().speed();
    }
}
