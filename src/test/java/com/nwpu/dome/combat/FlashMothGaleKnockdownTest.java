package com.nwpu.dome.combat;

import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FlashMothGaleKnockdownTest {

    private SimpleEventBus eventBus;
    private EnemyCombatSystem combatSystem;

    @BeforeEach
    void setUp() {
        eventBus = new SimpleEventBus();
        combatSystem = new EnemyCombatSystem(
                eventBus,
                new InMemoryConfigRepository()
        );
    }

    @Test
    void galeKnockbackShouldGroundFlashMothForThreeSeconds() {
        EnemyEntity flashMoth = combatSystem.spawnEnemy(
                2, 100.0, 100.0, 20.0
        );

        assertTrue(flashMoth.isAirborne());

        eventBus.publish(new GameEvent.StatusRequest(
                flashMoth.getId(),
                Element.GALE_KNOCKBACK,
                3.0
        ));

        assertFalse(flashMoth.isAirborne());
        assertEquals(EnemyState.GROUNDED, flashMoth.getState());

        combatSystem.update(2.9, null);
        assertFalse(flashMoth.isAirborne());

        combatSystem.update(0.1, null);
        assertTrue(flashMoth.isAirborne());
        assertEquals(EnemyState.AIRBORNE, flashMoth.getState());
    }

    @Test
    void galeAreaEffectShouldGroundFlashMoth() {
        EnemyEntity flashMoth = combatSystem.spawnEnemy(
                2, 100.0, 100.0, 20.0
        );

        eventBus.publish(new GameEvent.AreaEffectRequest(
                100.0,
                100.0,
                30.0,
                1,
                Element.GALE_KNOCKBACK,
                EcologyFaction.NEUTRAL,
                3.0
        ));

        assertFalse(flashMoth.isAirborne());
        assertEquals(EnemyState.GROUNDED, flashMoth.getState());
    }

    @Test
    void galeKnockbackShouldNotAffectGroundedEnemy() {
        EnemyEntity groundedEnemy = combatSystem.spawnEnemy(
                1, 100.0, 100.0, 20.0
        );

        assertFalse(groundedEnemy.isAirborne());

        eventBus.publish(new GameEvent.StatusRequest(
                groundedEnemy.getId(),
                Element.GALE_KNOCKBACK,
                3.0
        ));

        assertEquals(EnemyState.APPROACHING, groundedEnemy.getState());
    }
}