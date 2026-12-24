
package com.nwpu.dome.combat;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FlashMothFlightBehaviorTest {

    private final FlashMothFlightBehavior behavior =
            new FlashMothFlightBehavior();

    private EnemyEntity createFlashMoth(double x, double y) {
        ConfigRepository configRepository =
                new InMemoryConfigRepository();

        ConfigRepository.EnemyDef definition =
                configRepository.loadEnemies()
                        .stream()
                        .filter(enemy -> enemy.id() == 2)
                        .findFirst()
                        .orElseThrow();

        return new EnemyEntity(1, definition, x, y);
    }

    @Test
    void airborneFlashMothShouldMoveTowardTarget() {
        EnemyEntity moth = createFlashMoth(100.0, 100.0);

        FlashMothFlightBehavior.Movement movement =
                behavior.moveToward(moth, 0.0, 0.0, 0.5);

        assertTrue(movement.dx() < 0.0);
        assertTrue(movement.dy() < 0.0);

        double distance = Math.hypot(
                movement.dx(),
                movement.dy()
        );

        assertEquals(78.0 * 0.5, distance, 1e-6);

        assertEquals(
                100.0 + movement.dx(),
                moth.getX(),
                1e-9
        );

        assertEquals(
                100.0 + movement.dy(),
                moth.getY(),
                1e-9
        );
    }

    @Test
    void groundedFlashMothShouldNotMove() {
        EnemyEntity moth = createFlashMoth(100.0, 100.0);
        moth.setAirborne(false);

        behavior.moveToward(moth, 0.0, 0.0, 0.5);

        assertEquals(100.0, moth.getX(), 1e-9);
        assertEquals(100.0, moth.getY(), 1e-9);
    }

    @Test
    void stunnedFlashMothShouldNotMove() {
        EnemyEntity moth = createFlashMoth(100.0, 100.0);
        moth.applyStun(2.0);

        behavior.moveToward(moth, 0.0, 0.0, 0.5);

        assertEquals(100.0, moth.getX(), 1e-9);
        assertEquals(100.0, moth.getY(), 1e-9);
    }

    @Test
    void flashMothShouldNotMoveWhenDeltaTimeIsZero() {
        EnemyEntity moth = createFlashMoth(100.0, 100.0);

        behavior.moveToward(moth, 0.0, 0.0, 0.0);

        assertEquals(100.0, moth.getX(), 1e-9);
        assertEquals(100.0, moth.getY(), 1e-9);
    }

    @Test
    void flashMothShouldNotOvershootTarget() {
        EnemyEntity moth = createFlashMoth(10.0, 0.0);

        behavior.moveToward(moth, 0.0, 0.0, 1.0);

        assertEquals(0.0, moth.getX(), 1e-9);
        assertEquals(0.0, moth.getY(), 1e-9);
    }
}
