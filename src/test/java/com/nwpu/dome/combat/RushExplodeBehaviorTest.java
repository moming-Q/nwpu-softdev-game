package com.nwpu.dome.combat;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RushExplodeBehaviorTest {

    private final RushExplodeBehavior behavior = new RushExplodeBehavior();

    private EnemyEntity createRat(double x, double y) {
        ConfigRepository.EnemyDef definition =
                new InMemoryConfigRepository().loadEnemies().stream()
                        .filter(enemy -> enemy.id() == 3)
                        .findFirst()
                        .orElseThrow();
        EnemyEntity rat = new EnemyEntity(1, definition, x, y);
        rat.setState(EnemyState.APPROACHING);
        return rat;
    }

    @Test
    void ratShouldChargeTowardBeaconAtConfiguredSpeed() {
        EnemyEntity rat = createRat(200.0, 410.0);
        RushExplodeBehavior.Movement movement =
                behavior.moveToward(rat, 78.0, 410.0, 0.5);

        assertFalse(movement.shouldExplode());
        assertEquals(112.0 * 0.5, Math.abs(movement.dx()), 1e-9);
        assertEquals(0.0, movement.dy(), 1e-9);
        assertEquals(144.0, rat.getX(), 1e-9);
    }

    @Test
    void ratShouldStopAtTriggerRadiusWithoutOvershooting() {
        EnemyEntity rat = createRat(150.0, 410.0);
        behavior.moveToward(rat, 78.0, 410.0, 1.0);

        assertEquals(
                RushExplodeBehavior.TEMP_TRIGGER_RADIUS,
                Math.hypot(rat.getX() - 78.0, rat.getY() - 410.0),
                1e-9
        );
    }

    @Test
    void ratInsideTriggerRadiusShouldRequestExplosion() {
        EnemyEntity rat = createRat(100.0, 410.0);
        RushExplodeBehavior.Movement movement =
                behavior.calculate(rat, 78.0, 410.0, 0.1);

        assertTrue(movement.shouldExplode());
        assertEquals(0.0, movement.dx());
        assertEquals(0.0, movement.dy());
    }

    @Test
    void stunnedOrExplodingRatShouldNotMove() {
        EnemyEntity stunned = createRat(200.0, 410.0);
        stunned.applyStun(1.0);
        assertEquals(0.0,
                behavior.calculate(stunned, 78.0, 410.0, 0.5).dx());

        EnemyEntity exploding = createRat(200.0, 410.0);
        exploding.setState(EnemyState.EXPLODING);
        assertEquals(0.0,
                behavior.calculate(exploding, 78.0, 410.0, 0.5).dx());
    }

    @Test
    void nonRatEnemyShouldNotUseRushExplodeBehavior() {
        ConfigRepository.EnemyDef miteDefinition =
                new InMemoryConfigRepository().loadEnemies().getFirst();
        EnemyEntity mite = new EnemyEntity(1, miteDefinition, 200.0, 410.0);

        RushExplodeBehavior.Movement movement =
                behavior.calculate(mite, 78.0, 410.0, 0.5);

        assertEquals(0.0, movement.dx());
        assertFalse(movement.shouldExplode());
    }

    @Test
    void explosionRadiusShouldDetectInsideAndOutsideTargets() {
        assertTrue(behavior.isWithinExplosionRadius(0, 0, 72, 0));
        assertFalse(behavior.isWithinExplosionRadius(0, 0, 72.01, 0));
    }

    @Test
    void shouldRejectInvalidDeltaAndCoordinates() {
        EnemyEntity rat = createRat(200.0, 410.0);
        assertThrows(IllegalArgumentException.class,
                () -> behavior.calculate(rat, 0, 0, -0.1));
        assertThrows(IllegalArgumentException.class,
                () -> behavior.calculate(rat, Double.NaN, 0, 0.1));
    }
}
