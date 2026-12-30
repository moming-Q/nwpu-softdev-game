package com.nwpu.dome.combat;

import com.nwpu.dome.api.ConfigRepository;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 补充状态机计时器隔离、清理和参数边界测试。 */
class EnemyStateMachineLifecycleTest {

    private EnemyEntity createFlashMoth(int instanceId) {
        ConfigRepository.EnemyDef definition = new ConfigRepository.EnemyDef(
                2,
                "闪蛾",
                80,
                78.0,
                8,
                6,
                150,
                "AIR_FLASH",
                true,
                false,
                false
        );
        return new EnemyEntity(instanceId, definition, 300.0, 200.0);
    }

    @Test
    void groundedTimersShouldBeIndependentForDifferentEnemies() {
        EnemyStateMachine machine = new EnemyStateMachine();
        EnemyEntity first = createFlashMoth(101);
        EnemyEntity second = createFlashMoth(102);

        machine.onSpawn(first);
        machine.onSpawn(second);
        machine.knockDown(first);
        machine.knockDown(second);

        machine.update(first, 2.0);
        machine.update(second, 2.5);

        assertFalse(first.isAirborne());
        assertFalse(second.isAirborne());

        machine.update(first, 1.0);
        assertTrue(first.isAirborne(), "第一只闪蛾应按自己的计时器恢复飞行");
        assertFalse(second.isAirborne(), "第二只闪蛾不应受第一只计时器影响");

        machine.update(second, 0.5);
        assertTrue(second.isAirborne(), "第二只闪蛾应在累计满三秒后恢复飞行");
    }

    @Test
    void removingEnemyShouldClearItsGroundedTimer() {
        EnemyStateMachine machine = new EnemyStateMachine();
        EnemyEntity moth = createFlashMoth(103);

        machine.onSpawn(moth);
        machine.knockDown(moth);
        machine.remove(moth);
        machine.update(moth, 3.0);

        assertFalse(moth.isAirborne(), "移除计时器后不应再自动恢复飞行");
        assertEquals(EnemyState.GROUNDED, moth.getState());
    }

    @Test
    void deadEnemyShouldDiscardGroundedTimerWithoutReviving() {
        EnemyStateMachine machine = new EnemyStateMachine();
        EnemyEntity moth = createFlashMoth(104);

        machine.onSpawn(moth);
        machine.knockDown(moth);
        moth.takeDamage(moth.getHp());
        machine.update(moth, 3.0);

        assertFalse(moth.isAlive());
        assertFalse(moth.isAirborne());
        assertEquals(EnemyState.DEAD, moth.getState());
    }

    @Test
    void updateShouldRejectNegativeOrNonFiniteDelta() {
        EnemyStateMachine machine = new EnemyStateMachine();
        EnemyEntity moth = createFlashMoth(105);

        assertThrows(IllegalArgumentException.class, () -> machine.update(moth, -0.01));
        assertThrows(IllegalArgumentException.class, () -> machine.update(moth, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> machine.update(moth, Double.POSITIVE_INFINITY));
    }

    @Test
    void stateMachineShouldRejectNullEnemyArguments() {
        EnemyStateMachine machine = new EnemyStateMachine();

        assertThrows(NullPointerException.class, () -> machine.onSpawn(null));
        assertThrows(NullPointerException.class, () -> machine.knockDown(null));
        assertThrows(NullPointerException.class, () -> machine.update(null, 0.1));
        assertThrows(NullPointerException.class, () -> machine.remove(null));
    }
}
