package com.nwpu.dome.combat;

import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EnemyCombatSystemRushExplodeTest {

    @Test
    void ratShouldEnterExplodingStateOnlyOnce() {
        SimpleEventBus eventBus = new SimpleEventBus();
        EnemyCombatSystem system = new EnemyCombatSystem(
                eventBus,
                new InMemoryConfigRepository()
        );
        EnemyEntity rat = system.spawnEnemy(3, 100.0, 410.0, 18.0);

        assertTrue(system.beginExplosion(rat.getId()));
        assertEquals(EnemyState.EXPLODING, rat.getState());
        assertFalse(system.beginExplosion(rat.getId()));
    }

    @Test
    void selfDestructionShouldUseNormalEnemyKilledPipelineExactlyOnce() {
        SimpleEventBus eventBus = new SimpleEventBus();
        EnemyCombatSystem system = new EnemyCombatSystem(
                eventBus,
                new InMemoryConfigRepository()
        );
        EnemyEntity rat = system.spawnEnemy(3, 100.0, 410.0, 18.0);
        List<GameEvent.EnemyKilled> killed = new ArrayList<>();
        eventBus.subscribe(GameEvent.EnemyKilled.class, killed::add);

        assertTrue(system.destroyEnemy(rat.getId()));
        assertFalse(rat.isAlive());
        assertEquals(1, killed.size());
        assertEquals(3, killed.getFirst().enemyDefId());
        assertEquals(7, killed.getFirst().blueDustReward());
        assertEquals(180, killed.getFirst().scoreReward());
        assertFalse(system.destroyEnemy(rat.getId()));
        assertEquals(1, killed.size());
    }
}
