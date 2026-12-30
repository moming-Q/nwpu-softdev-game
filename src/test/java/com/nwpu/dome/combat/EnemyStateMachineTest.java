
package com.nwpu.dome.combat;

import com.nwpu.dome.api.ConfigRepository;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EnemyStateMachineTest {

    private EnemyEntity createEnemy(
            int id,
            String name,
            boolean airborne,
            boolean shielded
    ) {
        ConfigRepository.EnemyDef definition =
                new ConfigRepository.EnemyDef(
                        id,
                        name,
                        100,
                        60.0,
                        10,
                        5,
                        100,
                        "TEST",
                        airborne,
                        shielded,
                        false
                );

        return new EnemyEntity(id, definition, 100.0, 200.0);
    }

    @Test
    void normalEnemyShouldApproachAfterSpawn() {
        EnemyEntity enemy = createEnemy(1, "灰螨", false, false);
        EnemyStateMachine machine = new EnemyStateMachine();

        machine.onSpawn(enemy);

        assertEquals(EnemyState.APPROACHING, enemy.getState());
    }

    @Test
    void airborneEnemyShouldBeKnockedDown() {
        EnemyEntity enemy = createEnemy(2, "闪蛾", true, false);
        EnemyStateMachine machine = new EnemyStateMachine();

        machine.onSpawn(enemy);
        machine.knockDown(enemy);

        assertFalse(enemy.isAirborne());
        assertEquals(EnemyState.GROUNDED, enemy.getState());
    }

    @Test
    void airborneEnemyShouldTakeThreeSecondsToRecover() {
        EnemyEntity enemy = createEnemy(3, "闪蛾", true, false);
        EnemyStateMachine machine = new EnemyStateMachine();

        machine.onSpawn(enemy);
        machine.knockDown(enemy);

        machine.update(enemy, 2.9);

        assertFalse(enemy.isAirborne());
        assertEquals(EnemyState.GROUNDED, enemy.getState());

        machine.update(enemy, 0.1);

        assertTrue(enemy.isAirborne());
        assertEquals(EnemyState.AIRBORNE, enemy.getState());
    }

    @Test
    void armoredEnemyShouldLoseShieldAfterArmorBreak() {
        EnemyEntity enemy = createEnemy(4, "锈犬", false, true);
        EnemyStateMachine machine = new EnemyStateMachine();

        machine.onSpawn(enemy);
        assertTrue(enemy.isShielded());
        assertEquals(EnemyState.SHIELDED, enemy.getState());

        machine.breakArmor(enemy);

        assertFalse(enemy.isShielded());
        assertEquals(EnemyState.ARMOR_BROKEN, enemy.getState());
    }

    @Test
    void deadEnemyShouldNotChangeState() {
        EnemyEntity enemy = createEnemy(5, "灰螨", false, false);
        EnemyStateMachine machine = new EnemyStateMachine();

        machine.onSpawn(enemy);
        enemy.takeDamage(100);

        assertEquals(EnemyState.DEAD, enemy.getState());

        machine.approach(enemy);
        machine.beginWindup(enemy);
        machine.beginAttack(enemy);

        assertEquals(EnemyState.DEAD, enemy.getState());
    }
}
