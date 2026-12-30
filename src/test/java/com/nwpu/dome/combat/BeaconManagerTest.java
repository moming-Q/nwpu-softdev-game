package com.nwpu.dome.combat;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BeaconManagerTest {

    @Test
    void shouldLoadBeaconHpFromLevelConfigForAllThreeLevels() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();

        assertEquals(100, new BeaconManager(bus, cfg, 1).getMaxHp());
        assertEquals(120, new BeaconManager(bus, cfg, 2).getMaxHp());
        assertEquals(150, new BeaconManager(bus, cfg, 3).getMaxHp());
    }

    @Test
    void shouldApplyPeriodicSiegeDamageAtDefenseLineAndPublishEvents() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        EnemyCombatSystem combat = new EnemyCombatSystem(bus, cfg);
        BeaconManager beacon = new BeaconManager(bus, cfg, 1);
        List<GameEvent.BeaconDamaged> events = new ArrayList<>();
        bus.subscribe(GameEvent.BeaconDamaged.class, events::add);

        EnemyEntity mite = combat.spawnEnemy(1, BeaconManager.DEFENSE_LINE_X + 50.0, 508.0, 18.0);

        // 未抵达防线 x <= 240 不扣血
        assertEquals(0, beacon.updateSiege(1.0, List.of(mite), null));
        assertEquals(100, beacon.getHp());

        // 抵达防线立刻触发首次攻城 -6
        mite.setPosition(BeaconManager.DEFENSE_LINE_X, 508.0);
        assertEquals(6, beacon.updateSiege(0.1, List.of(mite), null));
        assertEquals(94, beacon.getHp());
        assertEquals(1, events.size());
        assertEquals(6, events.getFirst().amount());
        assertEquals(94, events.getFirst().remainingHp());
        assertTrue(beacon.getHitWarningRemaining() > 0.0);

        // 周期未满不重复扣血
        assertEquals(0, beacon.updateSiege(1.0, List.of(mite), null));
        assertEquals(94, beacon.getHp());

        // 满 1.40s 再次攻城 -6
        assertEquals(6, beacon.updateSiege(0.4, List.of(mite), null));
        assertEquals(88, beacon.getHp());
        assertEquals(2, events.size());
    }

    @Test
    void shieldedRustHoundShouldDealDoubleSiegeDamage() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        EnemyCombatSystem combat = new EnemyCombatSystem(bus, cfg);
        BeaconManager beacon = new BeaconManager(bus, cfg, 2);

        EnemyEntity hound = combat.spawnEnemy(4, BeaconManager.DEFENSE_LINE_X, 506.0, 26.0);
        assertTrue(hound.isShielded());

        int firstHit = beacon.updateSiege(0.1, List.of(hound), null);
        assertEquals(28, firstHit, "带盾锈犬攻城伤害应翻倍为 14 * 2 = 28");

        hound.setShielded(false);
        int secondHit = beacon.updateSiege(BeaconManager.SIEGE_ATTACK_INTERVAL, List.of(hound), null);
        assertEquals(14, secondHit, "破盾后锈犬攻城恢复基础 14");
    }

    @Test
    void stunnedOrExplodingOrKnockedBackEnemyShouldNotSiege() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        EnemyCombatSystem combat = new EnemyCombatSystem(bus, cfg);
        BeaconManager beacon = new BeaconManager(bus, cfg, 1);

        EnemyEntity mite = combat.spawnEnemy(1, BeaconManager.DEFENSE_LINE_X - 10.0, 508.0, 18.0);
        mite.applyStun(2.0);
        assertEquals(0, beacon.updateSiege(0.5, List.of(mite), null));

        EnemyEntity rat = combat.spawnEnemy(3, BeaconManager.DEFENSE_LINE_X - 20.0, 512.0, 20.0);
        assertTrue(combat.beginExplosion(rat.getId()));
        assertEquals(0, beacon.updateSiege(0.5, List.of(rat), null));

        // 解除眩晕先击中一次，再击退到防线外清除冷却
        mite.updateControlTimers(2.5);
        assertEquals(6, beacon.updateSiege(0.1, List.of(mite), null));
        mite.setPosition(350.0, 508.0);
        assertEquals(0, beacon.updateSiege(0.1, List.of(mite), null));
        mite.setPosition(BeaconManager.DEFENSE_LINE_X - 10.0, 508.0);
        assertEquals(6, beacon.updateSiege(0.1, List.of(mite), null), "击退回防线后应重新触发攻城");
    }

    @Test
    void shouldRespectWorldInvincibleAndLocalInvincibleFlags() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        BattleWorld world = new BattleWorld(cfg, bus, 1, GameMode.DUAL_SYNC);
        BeaconManager beacon = new BeaconManager(bus, cfg, 1);

        world.toggleBeaconInvincible();
        assertEquals(0, beacon.applyDamage(50, world));
        assertEquals(100, beacon.getHp());
        assertEquals(1, beacon.getBlockedHitsWhenInvincible());

        world.toggleBeaconInvincible();
        beacon.setInvincible(true);
        assertEquals(0, beacon.applyDamage(50, world));
        assertEquals(100, beacon.getHp());
        assertEquals(2, beacon.getBlockedHitsWhenInvincible());

        beacon.setInvincible(false);
        assertEquals(40, beacon.applyDamage(40, world));
        assertEquals(60, beacon.getHp());
    }

    @Test
    void shouldClampToZeroMarkDefeatedAndClampHealing() {
        SimpleEventBus bus = new SimpleEventBus();
        BeaconManager beacon = new BeaconManager(bus, 80);

        assertEquals(20, beacon.applyDamage(20, null));
        assertEquals(20, beacon.heal(50));
        assertEquals(80, beacon.getHp());

        assertEquals(80, beacon.applyDamage(999, null));
        assertEquals(0, beacon.getHp());
        assertTrue(beacon.isDefeated());
        assertEquals(0, beacon.applyDamage(10, null));
        assertEquals(0, beacon.heal(20), "信标归零战败后不能继续治疗");
        assertEquals(100, beacon.getTotalDamageTaken(), "累计承伤应为 20 + 80 = 100");
    }
}
