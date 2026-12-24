
package com.nwpu.dome.combat;

import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CombatArenaStubTest {

    private static final double INITIAL_X = 1180.0;
    private static final double INITIAL_Y = 512.0;

    private CombatArenaStub createArena(SimpleEventBus eventBus) {
        return new CombatArenaStub(
                eventBus,
                new InMemoryConfigRepository()
        );
    }

    @Test
    void grayMiteShouldMoveTowardBeacon() {
        SimpleEventBus eventBus = new SimpleEventBus();
        CombatArenaStub arena = createArena(eventBus);

        var before = arena.snapshotEnemies().get(0);

        arena.update(0.5, null);

        var after = arena.snapshotEnemies().get(0);

        assertTrue(after.x() < before.x(),
                "灰螨应该朝信标方向移动，X 坐标应减小");

        assertTrue(after.y() < before.y(),
                "灰螨应该朝信标方向移动，Y 坐标应减小");

        double distance = Math.hypot(
                after.x() - before.x(),
                after.y() - before.y()
        );

        assertEquals(68.0 * 0.5, distance, 1e-6,
                "灰螨移动距离应符合配置速度");
    }

    @Test
    void stunnedGrayMiteShouldNotMove() {
        SimpleEventBus eventBus = new SimpleEventBus();
        CombatArenaStub arena = createArena(eventBus);

        var before = arena.snapshotEnemies().get(0);

        eventBus.publish(
                new GameEvent.StatusRequest(
                        before.id(),
                        Element.SONIC_STUN,
                        2.0
                )
        );

        arena.update(0.1, null);

        var after = arena.snapshotEnemies().get(0);

        assertEquals(before.x(), after.x(), 1e-9,
                "眩晕中的灰螨不能移动");

        assertEquals(before.y(), after.y(), 1e-9,
                "眩晕中的灰螨不能移动");
    }

    @Test
    void grayMiteShouldNotMoveWhenDeltaTimeIsZero() {
        SimpleEventBus eventBus = new SimpleEventBus();
        CombatArenaStub arena = createArena(eventBus);

        var before = arena.snapshotEnemies().get(0);

        arena.update(0.0, null);

        var after = arena.snapshotEnemies().get(0);

        assertEquals(before.x(), after.x(), 1e-9);
        assertEquals(before.y(), after.y(), 1e-9);
    }
}
