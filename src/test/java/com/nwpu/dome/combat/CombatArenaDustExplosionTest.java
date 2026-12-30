
package com.nwpu.dome.combat;

import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CombatArenaDustExplosionTest {

    private CombatArenaStub createArena(SimpleEventBus eventBus) {
        return new CombatArenaStub(
                eventBus,
                new InMemoryConfigRepository()
        );
    }

    @Test
    void grayMiteDeathShouldCreateDustExplosion() {
        SimpleEventBus eventBus = new SimpleEventBus();
        CombatArenaStub arena = createArena(eventBus);

        assertEquals(0, arena.activeDustExplosionCount());

        eventBus.publish(
                new GameEvent.EnemyKilled(
                        100,
                        1,
                        300.0,
                        400.0,
                        4,
                        100,
                        false
                )
        );

        assertEquals(
                1,
                arena.activeDustExplosionCount(),
                "灰螨死亡后应该创建一个尘爆"
        );
    }

    @Test
    void nonGrayMiteDeathShouldNotCreateDustExplosion() {
        SimpleEventBus eventBus = new SimpleEventBus();
        CombatArenaStub arena = createArena(eventBus);

        eventBus.publish(
                new GameEvent.EnemyKilled(
                        101,
                        2,
                        300.0,
                        400.0,
                        6,
                        150,
                        false
                )
        );

        assertEquals(
                0,
                arena.activeDustExplosionCount(),
                "非灰螨死亡不应该触发灰螨尘爆"
        );
    }

    @Test
    void finishedDustExplosionShouldBeRemoved() {
        SimpleEventBus eventBus = new SimpleEventBus();
        CombatArenaStub arena = createArena(eventBus);

        eventBus.publish(
                new GameEvent.EnemyKilled(
                        102,
                        1,
                        300.0,
                        400.0,
                        4,
                        100,
                        false
                )
        );

        assertEquals(1, arena.activeDustExplosionCount());

        arena.update(0.55, null);

        assertEquals(
                0,
                arena.activeDustExplosionCount(),
                "尘爆结束后应该从活跃列表中清理"
        );
    }
}
