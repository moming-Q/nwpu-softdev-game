package com.nwpu.dome.combat;

import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FlashMothUpperHitTest {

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
    void upperSingleTargetHitShouldGroundFlashMothForThreeSeconds() {
        EnemyEntity flashMoth = combatSystem.spawnEnemy(
                2, 100.0, 100.0, 20.0
        );

        assertTrue(flashMoth.isAirborne());

        eventBus.publish(new GameEvent.DamageRequest(
                flashMoth.getId(),
                1,
                Element.PURIFY_HEAT,
                false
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
    void upperAreaHitShouldGroundFlashMoth() {
        EnemyEntity flashMoth = combatSystem.spawnEnemy(
                2, 100.0, 100.0, 20.0
        );

        eventBus.publish(new GameEvent.AreaEffectRequest(
                100.0,
                100.0,
                50.0,
                1,
                Element.PURIFY_HEAT,
                EcologyFaction.NEUTRAL,
                0.0
        ));

        assertFalse(flashMoth.isAirborne());
        assertEquals(EnemyState.GROUNDED, flashMoth.getState());
    }

    @Test
    void lowerMeleeHitShouldNotGroundFlashMoth() {
        EnemyEntity flashMoth = combatSystem.spawnEnemy(
                2, 100.0, 100.0, 20.0
        );

        eventBus.publish(new GameEvent.DamageRequest(
                flashMoth.getId(),
                1,
                Element.PURIFY_HEAT,
                true
        ));

        assertTrue(flashMoth.isAirborne());
        assertEquals(EnemyState.AIRBORNE, flashMoth.getState());
    }
}