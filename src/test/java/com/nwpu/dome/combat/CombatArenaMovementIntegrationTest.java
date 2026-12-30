package com.nwpu.dome.combat;

import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 验证飞行与群聚行为确实由战场更新循环接入。 */
class CombatArenaMovementIntegrationTest {

    private CombatArenaStub createArena(SimpleEventBus eventBus) {
        return new CombatArenaStub(eventBus, new InMemoryConfigRepository());
    }

    @Test
    void airborneFlashMothShouldMoveTowardBeaconDuringArenaUpdate() {
        SimpleEventBus eventBus = new SimpleEventBus();
        CombatArenaStub arena = createArena(eventBus);
        EnemyEntity moth = arena.spawnEnemy(2, 500.0, 300.0, 18.0);
        double beforeX = moth.getX();
        double beforeY = moth.getY();

        arena.update(0.25, null);

        assertTrue(moth.getX() < beforeX, "闪蛾应向信标方向减小 X 坐标");
        assertTrue(moth.getY() > beforeY, "闪蛾位于信标上方，应向信标增加 Y 坐标");
        assertEquals(78.0 * 0.25,
                Math.hypot(moth.getX() - beforeX, moth.getY() - beforeY),
                1e-6,
                "战场更新应使用敌人配置中的飞行速度");
    }

    @Test
    void groundedFlashMothShouldResumeMovingAfterThreeSecondKnockdown() {
        SimpleEventBus eventBus = new SimpleEventBus();
        CombatArenaStub arena = createArena(eventBus);
        EnemyEntity moth = arena.spawnEnemy(2, 500.0, 300.0, 18.0);

        eventBus.publish(new GameEvent.DamageRequest(
                moth.getId(), 1, Element.PURIFY_HEAT, false
        ));
        assertFalse(moth.isAirborne());
        assertEquals(EnemyState.GROUNDED, moth.getState());

        double groundedX = moth.getX();
        double groundedY = moth.getY();
        arena.update(2.5, null);

        assertEquals(groundedX, moth.getX(), 1e-9,
                "落地期间闪蛾不应继续飞行");
        assertEquals(groundedY, moth.getY(), 1e-9,
                "落地期间闪蛾不应继续飞行");

        arena.update(0.51, null);

        assertTrue(moth.isAirborne(), "落地满三秒后应恢复飞行状态");
        assertEquals(EnemyState.AIRBORNE, moth.getState());
        assertTrue(Math.hypot(moth.getX() - groundedX, moth.getY() - groundedY) > 0.0,
                "恢复飞行的同一帧应重新开始移动");
    }

    @Test
    void swarmEnemiesShouldMoveDuringArenaUpdateAndRespectStun() {
        SimpleEventBus eventBus = new SimpleEventBus();
        CombatArenaStub arena = createArena(eventBus);
        EnemyEntity first = arena.spawnEnemy(1, 1080.0, 500.0, 18.0);
        EnemyEntity second = arena.spawnEnemy(1, 1120.0, 510.0, 18.0);

        eventBus.publish(new GameEvent.StatusRequest(
                first.getId(), Element.SONIC_STUN, 1.0
        ));

        double firstX = first.getX();
        double firstY = first.getY();
        double secondX = second.getX();
        double secondY = second.getY();

        arena.update(0.2, null);

        assertEquals(firstX, first.getX(), 1e-9,
                "眩晕中的群聚敌人不应移动");
        assertEquals(firstY, first.getY(), 1e-9,
                "眩晕中的群聚敌人不应移动");
        assertTrue(Math.hypot(second.getX() - secondX, second.getY() - secondY) > 0.0,
                "未受控的群聚敌人应继续执行群聚移动");
    }
}
