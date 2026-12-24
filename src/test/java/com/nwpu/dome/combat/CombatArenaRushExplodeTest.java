package com.nwpu.dome.combat;

import com.nwpu.dome.api.*;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class CombatArenaRushExplodeTest {

    private static final class TestWorld implements WorldView {
        @Override public List<EnemyView> enemies() { return List.of(); }
        @Override public PlayerView lower() {
            return new PlayerView(true, 150.0, 410.0, 1,
                    100, 100, false, null, 0.0);
        }
        @Override public List<CardView> handCards() { return List.of(); }
        @Override public GameMode mode() { return GameMode.DUAL_SYNC; }
        @Override public int blueDust() { return 0; }
        @Override public int nextDrawCost() { return 10; }
        @Override public int beaconHp() { return 100; }
        @Override public int beaconMaxHp() { return 100; }
        @Override public int ashMark() { return 0; }
        @Override public int ultimatePoints() { return 0; }
        @Override public int suppressorCount() { return 0; }
        @Override public int currentWave() { return 1; }
        @Override public int totalWaves() { return 1; }
        @Override public long tick() { return 0; }
    }

    @Test
    void ratShouldChargeFuseDamageBeaconAndNotifyPlayerDamageHandlerOnce() {
        SimpleEventBus eventBus = new SimpleEventBus();
        CombatArenaStub arena = new CombatArenaStub(
                eventBus, new InMemoryConfigRepository()
        );
        TestWorld world = new TestWorld();
        List<GameEvent.BeaconDamaged> beaconEvents = new ArrayList<>();
        List<GameEvent.EnemyKilled> killedEvents = new ArrayList<>();
        AtomicInteger playerDamage = new AtomicInteger();

        eventBus.subscribe(GameEvent.BeaconDamaged.class, beaconEvents::add);
        eventBus.subscribe(GameEvent.EnemyKilled.class, killedEvents::add);
        arena.setPlayerDamageHandler(playerDamage::addAndGet);

        EnemyEntity rat = arena.spawnEnemy(3, 150.0, 410.0, 18.0);

        arena.update(1.0, world);
        assertEquals(EnemyState.APPROACHING, rat.getState());
        assertEquals(110.0, rat.getX(), 1e-9);

        arena.update(0.1, world);
        assertEquals(EnemyState.EXPLODING, rat.getState());
        assertTrue(rat.isAlive());

        arena.update(RushExplodeBehavior.TEMP_FUSE_SECONDS, world);

        assertFalse(rat.isAlive());
        assertEquals(1, beaconEvents.size());
        assertEquals(12, beaconEvents.getFirst().amount());
        assertEquals(12, playerDamage.get());
        assertEquals(1, killedEvents.stream()
                .filter(event -> event.enemyDefId() == 3)
                .count());
        assertEquals(1, arena.activeRushExplosionCount());

        arena.update(0.2, world);
        assertEquals(1, beaconEvents.size(), "自爆结算不能重复触发");
        assertEquals(12, playerDamage.get(), "玩家伤害不能重复结算");
    }
}
