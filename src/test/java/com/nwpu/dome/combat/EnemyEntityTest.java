
package com.nwpu.dome.combat;

import com.nwpu.dome.api.ConfigRepository;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EnemyEntityTest {

    private ConfigRepository.EnemyDef createDefinition() {
        return new ConfigRepository.EnemyDef(
                1, "灰螨", 60, 68.0, 6,
                4, 100, "SWARM_DUST",
                false, false, false
        );
    }

    @Test
    void shouldInitializeFromEnemyDefinition() {
        EnemyEntity enemy = new EnemyEntity(
                1, createDefinition(), 100.0, 200.0
        );

        assertEquals(1, enemy.getId());
        assertEquals("灰螨", enemy.getName());
        assertEquals(60, enemy.getHp());
        assertEquals(60, enemy.getMaxHp());
        assertEquals(100.0, enemy.getX());
        assertEquals(200.0, enemy.getY());
        assertEquals(EnemyState.SPAWNING, enemy.getState());
        assertTrue(enemy.isAlive());
    }

    @Test
    void shouldReduceHpWhenTakingDamage() {
        EnemyEntity enemy = new EnemyEntity(
                1, createDefinition(), 100.0, 200.0
        );

        int actualDamage = enemy.takeDamage(20);

        assertEquals(20, actualDamage);
        assertEquals(40, enemy.getHp());
        assertTrue(enemy.isAlive());
    }

    @Test
    void shouldEnterDeadStateWhenHpReachesZero() {
        EnemyEntity enemy = new EnemyEntity(
                1, createDefinition(), 100.0, 200.0
        );

        int actualDamage = enemy.takeDamage(100);

        assertEquals(60, actualDamage);
        assertEquals(0, enemy.getHp());
        assertEquals(EnemyState.DEAD, enemy.getState());
        assertFalse(enemy.isAlive());
        assertEquals(0, enemy.takeDamage(10));
    }

    @Test
    void shouldNotAllowDeadEnemyToRecoverItsState() {
        EnemyEntity enemy = new EnemyEntity(
                1, createDefinition(), 100.0, 200.0
        );

        enemy.takeDamage(60);
        enemy.setState(EnemyState.APPROACHING);

        assertEquals(EnemyState.DEAD, enemy.getState());
    }

    @Test
    void shouldApplyAndUpdateStunTimer() {
        EnemyEntity enemy = new EnemyEntity(
                1, createDefinition(), 100.0, 200.0
        );

        enemy.applyStun(2.0);

        assertTrue(enemy.isStunned());
        assertEquals(2.0, enemy.getStunRemaining());

        enemy.updateControlTimers(0.5);

        assertTrue(enemy.isStunned());
        assertEquals(1.5, enemy.getStunRemaining(), 0.0001);

        enemy.updateControlTimers(2.0);

        assertFalse(enemy.isStunned());
        assertEquals(0.0, enemy.getStunRemaining());
    }

    @Test
    void shouldKeepTheLongerControlDuration() {
        EnemyEntity enemy = new EnemyEntity(
                1, createDefinition(), 100.0, 200.0
        );

        enemy.applyStun(3.0);
        enemy.applyStun(1.0);

        assertEquals(3.0, enemy.getStunRemaining());
    }

    @Test
    void shouldApplyAndUpdateSlowTimer() {
        EnemyEntity enemy = new EnemyEntity(
                1, createDefinition(), 100.0, 200.0
        );

        enemy.applySlow(4.0);
        enemy.updateControlTimers(1.5);

        assertTrue(enemy.isSlowed());
        assertEquals(2.5, enemy.getSlowRemaining(), 0.0001);
    }

    @Test
    void shouldRejectNegativeDamageAndInvalidDuration() {
        EnemyEntity enemy = new EnemyEntity(
                1, createDefinition(), 100.0, 200.0
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> enemy.takeDamage(-1)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> enemy.applyStun(-1.0)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> enemy.updateControlTimers(Double.NaN)
        );
    }
}
