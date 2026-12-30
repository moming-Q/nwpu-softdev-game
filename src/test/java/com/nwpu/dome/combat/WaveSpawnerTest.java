package com.nwpu.dome.combat;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WaveSpawnerTest {

    @Test
    void shouldLoadLevel1WavesAndSpawnStaggeredMitesMothsAndRats() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        EnemyCombatSystem combat = new EnemyCombatSystem(bus, cfg);
        WaveSpawner spawner = new WaveSpawner(cfg, bus, 1);
        List<GameEvent.WaveOrBossChanged> waveEvents = new ArrayList<>();
        bus.subscribe(GameEvent.WaveOrBossChanged.class, waveEvents::add);

        assertEquals(1, spawner.getLevelId());
        assertEquals(5, spawner.getTotalWaves());
        assertEquals(56, spawner.getTotalPlannedEnemies(),
                "1-1 五波共 6 + 9 + 12 + 15 + 14 = 56 只怪");
        assertEquals(1, spawner.getCurrentWave());
        assertFalse(spawner.isAllWavesCleared());

        // 推进 1.5s 尚未到达第 1 波 2.0s 起始时间
        assertTrue(spawner.update(1.5, combat).isEmpty());
        assertEquals(0, spawner.getSpawnedEnemyCount());

        // 推进至 2.0s 触发第 1 波并生成第一只灰螨
        List<EnemyEntity> firstBatch = spawner.update(0.5, combat);
        assertEquals(1, firstBatch.size());
        assertEquals(1, firstBatch.getFirst().getEnemyDefId());
        assertEquals(1, waveEvents.size());
        assertEquals(1, waveEvents.getFirst().waveSeq());
        assertFalse(waveEvents.getFirst().bossPhaseChanged());

        // 推进完整 90s 覆盖 1-1 全部 5 波起始时间，继续推进到全部刷完
        for (int i = 0; i < 900; i++) {
            spawner.update(0.1, combat);
        }

        assertEquals(5, spawner.getCurrentWave());
        assertEquals(5, waveEvents.size());
        assertTrue(spawner.isAllWavesSpawned());
        assertEquals(56, spawner.getSpawnedEnemyCount());
        assertFalse(spawner.isAllWavesCleared(), "仍有存活敌人时不能判清空");

        // 闪蛾必须生成于空中 y=340
        List<EnemyEntity> moths = combat.getAliveEnemiesSorted().stream()
                .filter(e -> e.getEnemyDefId() == WaveSpawner.FLASH_MOTH_ID)
                .toList();
        assertEquals(6, moths.size());
        for (EnemyEntity moth : moths) {
            assertEquals(WaveSpawner.AIR_MOTH_Y, moth.getY(), 1e-6);
            assertTrue(moth.isAirborne());
        }

        // 清空场上全部敌人后应返回 isAllWavesCleared() == true
        for (EnemyEntity alive : combat.getAliveEnemiesSorted()) {
            combat.destroyEnemy(alive.getId());
        }
        spawner.update(0.0, combat);
        assertTrue(spawner.isAllWavesCleared());
    }

    @Test
    void shouldSpawnRustHoundsInLevel2AndBossInLevel3FinalWave() {
        SimpleEventBus bus2 = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        EnemyCombatSystem combat2 = new EnemyCombatSystem(bus2, cfg);
        WaveSpawner spawner2 = new WaveSpawner(cfg, bus2, 2);

        for (int i = 0; i < 1000; i++) {
            spawner2.update(0.1, combat2);
        }
        long houndCount = combat2.getAliveEnemiesSorted().stream()
                .filter(e -> e.getEnemyDefId() == WaveSpawner.RUST_HOUND_ID)
                .count();
        assertEquals(14, houndCount, "1-2 五波共应生成 3 + 4 + 3 + 4 = 14 只锈犬");
        assertTrue(spawner2.isAllWavesSpawned());

        SimpleEventBus bus3 = new SimpleEventBus();
        EnemyCombatSystem combat3 = new EnemyCombatSystem(bus3, cfg);
        WaveSpawner spawner3 = new WaveSpawner(cfg, bus3, 3);
        List<GameEvent.WaveOrBossChanged> wave3Events = new ArrayList<>();
        bus3.subscribe(GameEvent.WaveOrBossChanged.class, wave3Events::add);

        for (int i = 0; i < 1300; i++) {
            spawner3.update(0.1, combat3);
        }
        long bossCount = combat3.getAliveEnemiesSorted().stream()
                .filter(EnemyEntity::isBoss)
                .count();
        assertEquals(1, bossCount, "1-3 第 6 波最终波应恰好生成 1 只潮喉 Boss");
        assertEquals(6, wave3Events.size());
        assertEquals(1, wave3Events.getLast().bossPhase());
    }

    @Test
    void earlyWaveClearShouldAdvanceNextWaveWithoutWaitingFullDelay() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        EnemyCombatSystem combat = new EnemyCombatSystem(bus, cfg);
        WaveSpawner spawner = new WaveSpawner(cfg, bus, 1);

        // 触发第 1 波并推进刷完 6 只灰螨
        spawner.update(2.0, combat);
        for (int i = 0; i < 80; i++) {
            spawner.update(0.1, combat);
        }
        assertEquals(6, spawner.getSpawnedEnemyCount());
        assertEquals(1, spawner.getCurrentWave());

        // 清光第 1 波全部灰螨
        for (EnemyEntity alive : combat.getAliveEnemiesSorted()) {
            combat.destroyEnemy(alive.getId());
        }

        // 推进喘息期 1.6s（当前总时间仅 11.6s，远早于第 2 波 18.0s）
        for (int i = 0; i < 16; i++) {
            spawner.update(0.1, combat);
        }
        assertEquals(2, spawner.getCurrentWave(), "场空喘息 1.5s 后应提前进入第 2 波");
    }

    @Test
    void demoBossJumpShouldSkipToFinalWaveSpawnSingleBossAndAvoidReentrancy() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        EnemyCombatSystem combat = new EnemyCombatSystem(bus, cfg);
        WaveSpawner spawner = new WaveSpawner(cfg, bus, 1);
        List<GameEvent.WaveOrBossChanged> events = new ArrayList<>();
        bus.subscribe(GameEvent.WaveOrBossChanged.class, e -> {
            events.add(e);
            if (!spawner.isPublishingWaveEvent()) {
                spawner.requestDemoBossJump();
            }
        });

        EnemyEntity boss = spawner.triggerDemoBossWave(combat, true);
        assertNotNull(boss);
        assertTrue(boss.isBoss());
        assertEquals(WaveSpawner.BOSS_SPAWN_X, boss.getX(), 1e-6);
        assertEquals(WaveSpawner.BOSS_Y, boss.getY(), 1e-6);
        assertEquals(5, spawner.getCurrentWave());
        assertTrue(spawner.isDemoBossTriggered());
        assertEquals(1, events.size());

        // 再次调用不会生成第二只 Boss
        assertNull(spawner.triggerDemoBossWave(combat, false));
        long bosses = combat.getAliveEnemiesSorted().stream().filter(EnemyEntity::isBoss).count();
        assertEquals(1, bosses);
    }

    @Test
    void twoSpawnersShouldProduceIdenticalDeterministicSequence() {
        ConfigRepository cfg = new InMemoryConfigRepository();
        SimpleEventBus busA = new SimpleEventBus();
        SimpleEventBus busB = new SimpleEventBus();
        EnemyCombatSystem combatA = new EnemyCombatSystem(busA, cfg);
        EnemyCombatSystem combatB = new EnemyCombatSystem(busB, cfg);
        WaveSpawner spawnerA = new WaveSpawner(cfg, busA, 3);
        WaveSpawner spawnerB = new WaveSpawner(cfg, busB, 3);

        for (int i = 0; i < 1300; i++) {
            List<EnemyEntity> a = spawnerA.update(0.1, combatA);
            List<EnemyEntity> b = spawnerB.update(0.1, combatB);
            assertEquals(a.size(), b.size());
            for (int j = 0; j < a.size(); j++) {
                assertEquals(a.get(j).getEnemyDefId(), b.get(j).getEnemyDefId());
                assertEquals(a.get(j).getX(), b.get(j).getX(), 1e-9);
                assertEquals(a.get(j).getY(), b.get(j).getY(), 1e-9);
            }
        }
        assertEquals(spawnerA.getSpawnedEnemyCount(), spawnerB.getSpawnedEnemyCount());
    }
}
