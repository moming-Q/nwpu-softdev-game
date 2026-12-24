
package com.nwpu.dome.combat;

import com.nwpu.dome.api.ConfigRepository;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 灰螨群聚移动行为测试。
 *
 * 覆盖目标趋近、同类聚合、近距离分离、
 * 邻居过滤、移动执行和参数边界检查。
 */
class SwarmMovementBehaviorTest {

    private final SwarmMovementBehavior behavior =
            new SwarmMovementBehavior();

    private EnemyEntity createEnemy(
            int id,
            int defId,
            String name,
            double speed,
            double x,
            double y
    ) {
        ConfigRepository.EnemyDef definition = new ConfigRepository.EnemyDef(
                defId,
                name,
                100,
                speed,
                10,
                5,
                100,
                "TEST",
                false,
                false,
                false
        );

        return new EnemyEntity(id, definition, x, y);
    }

    @Test
    void shouldMoveTowardTargetWhenThereAreNoNeighbors() {
        EnemyEntity self = createEnemy(
                1, 1, "灰螨", 60.0, 0.0, 0.0
        );

        SwarmMovementBehavior.Movement result =
                behavior.calculate(
                        self,
                        List.of(),
                        100.0,
                        0.0,
                        1.0,
                        0.0,
                        0.0,
                        1.0,
                        20.0
                );

        assertEquals(60.0, result.dx(), 1e-9);
        assertEquals(0.0, result.dy(), 1e-9);
    }

    @Test
    void shouldMoveTowardSameTypeGroupWhenCohesionIsEnabled() {
        EnemyEntity self = createEnemy(
                1, 1, "灰螨", 60.0, 0.0, 0.0
        );

        EnemyEntity neighbor = createEnemy(
                2, 1, "灰螨", 60.0, 10.0, 0.0
        );

        SwarmMovementBehavior.Movement result =
                behavior.calculate(
                        self,
                        List.of(neighbor),
                        0.0,
                        0.0,
                        1.0,
                        1.0,
                        0.0,
                        0.0,
                        20.0
                );

        assertTrue(result.dx() > 0.0);
        assertEquals(0.0, result.dy(), 1e-9);
        assertEquals(60.0, Math.hypot(result.dx(), result.dy()), 1e-9);
    }

    @Test
    void shouldMoveAwayFromNearbySameTypeEnemy() {
        EnemyEntity self = createEnemy(
                1, 1, "灰螨", 60.0, 0.0, 0.0
        );

        EnemyEntity neighbor = createEnemy(
                2, 1, "灰螨", 60.0, 5.0, 0.0
        );

        SwarmMovementBehavior.Movement result =
                behavior.calculate(
                        self,
                        List.of(neighbor),
                        0.0,
                        0.0,
                        1.0,
                        0.0,
                        1.0,
                        0.0,
                        10.0
                );

        assertTrue(result.dx() < 0.0);
        assertEquals(0.0, result.dy(), 1e-9);
    }

    @Test
    void shouldIgnoreDifferentEnemyTypes() {
        EnemyEntity self = createEnemy(
                1, 1, "灰螨", 60.0, 0.0, 0.0
        );

        EnemyEntity differentType = createEnemy(
                2, 2, "闪蛾", 60.0, 100.0, 0.0
        );

        SwarmMovementBehavior.Movement result =
                behavior.calculate(
                        self,
                        List.of(differentType),
                        0.0,
                        100.0,
                        1.0,
                        1.0,
                        1.0,
                        0.0,
                        20.0
                );

        assertEquals(0.0, result.dx(), 1e-9);
        assertEquals(0.0, result.dy(), 1e-9);
    }

    @Test
    void shouldIgnoreDeadAndNullNeighbors() {
        EnemyEntity self = createEnemy(
                1, 1, "灰螨", 60.0, 0.0, 0.0
        );

        EnemyEntity deadNeighbor = createEnemy(
                2, 1, "灰螨", 60.0, 10.0, 0.0
        );
        deadNeighbor.takeDamage(100);

        List<EnemyEntity> neighbors =
                Arrays.asList(deadNeighbor, null);

        SwarmMovementBehavior.Movement result =
                behavior.calculate(
                        self,
                        neighbors,
                        0.0,
                        0.0,
                        1.0,
                        1.0,
                        1.0,
                        0.0,
                        20.0
                );

        assertEquals(0.0, result.dx(), 1e-9);
        assertEquals(0.0, result.dy(), 1e-9);
    }

    @Test
    void shouldNotMoveWhenSelfIsDead() {
        EnemyEntity self = createEnemy(
                1, 1, "灰螨", 60.0, 12.0, 18.0
        );

        self.takeDamage(100);

        SwarmMovementBehavior.Movement result =
                behavior.move(
                        self,
                        List.of(),
                        100.0,
                        100.0,
                        1.0,
                        1.0,
                        1.0,
                        1.0,
                        20.0
                );

        assertEquals(0.0, result.dx(), 1e-9);
        assertEquals(0.0, result.dy(), 1e-9);
        assertEquals(12.0, self.getX(), 1e-9);
        assertEquals(18.0, self.getY(), 1e-9);
    }

    @Test
    void shouldApplyCalculatedMovementToEnemyPosition() {
        EnemyEntity self = createEnemy(
                1, 1, "灰螨", 60.0, 0.0, 0.0
        );

        SwarmMovementBehavior.Movement result =
                behavior.move(
                        self,
                        List.of(),
                        0.0,
                        100.0,
                        0.5,
                        0.0,
                        0.0,
                        1.0,
                        20.0
                );

        assertEquals(0.0, result.dx(), 1e-9);
        assertEquals(30.0, result.dy(), 1e-9);
        assertEquals(result.dx(), self.getX(), 1e-9);
        assertEquals(result.dy(), self.getY(), 1e-9);
    }

    @Test
    void shouldReturnZeroMovementWhenDeltaTimeIsZero() {
        EnemyEntity self = createEnemy(
                1, 1, "灰螨", 60.0, 0.0, 0.0
        );

        SwarmMovementBehavior.Movement result =
                behavior.calculate(
                        self,
                        List.of(),
                        100.0,
                        100.0,
                        0.0,
                        1.0,
                        1.0,
                        1.0,
                        20.0
                );

        assertEquals(0.0, result.dx(), 1e-9);
        assertEquals(0.0, result.dy(), 1e-9);
    }

    @Test
    void shouldRejectNegativeDeltaTime() {
        EnemyEntity self = createEnemy(
                1, 1, "灰螨", 60.0, 0.0, 0.0
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> behavior.calculate(
                        self,
                        List.of(),
                        100.0,
                        100.0,
                        -0.1,
                        1.0,
                        1.0,
                        1.0,
                        20.0
                )
        );
    }

    @Test
    void shouldRejectNegativeMovementWeights() {
        EnemyEntity self = createEnemy(
                1, 1, "灰螨", 60.0, 0.0, 0.0
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> behavior.calculate(
                        self,
                        List.of(),
                        100.0,
                        100.0,
                        1.0,
                        -1.0,
                        1.0,
                        1.0,
                        20.0
                )
        );
    }

    @Test
    void shouldRejectInvalidSeparationDistance() {
        EnemyEntity self = createEnemy(
                1, 1, "灰螨", 60.0, 0.0, 0.0
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> behavior.calculate(
                        self,
                        List.of(),
                        100.0,
                        100.0,
                        1.0,
                        1.0,
                        1.0,
                        1.0,
                        -5.0
                )
        );
    }

    @Test
    void shouldRejectNullSelfAndNeighborCollection() {
        assertThrows(
                NullPointerException.class,
                () -> behavior.calculate(
                        null,
                        List.of(),
                        0.0,
                        0.0,
                        1.0,
                        1.0,
                        1.0,
                        1.0,
                        20.0
                )
        );

        EnemyEntity self = createEnemy(
                1, 1, "灰螨", 60.0, 0.0, 0.0
        );

        assertThrows(
                NullPointerException.class,
                () -> behavior.calculate(
                        self,
                        null,
                        0.0,
                        0.0,
                        1.0,
                        1.0,
                        1.0,
                        1.0,
                        20.0
                )
        );
    }
}

