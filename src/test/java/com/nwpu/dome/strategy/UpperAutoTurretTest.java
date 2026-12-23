package com.nwpu.dome.strategy;

import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpperAutoTurretTest {

    private static EnemyView enemy(int id, double x, double y) {
        return new EnemyView(id, 1, "灰螨", x, y, 18.0, 60, 60,
                false, false, 0, false, false, false, 0);
    }

    @Test
    void attacksNearestEnemyInRangeEveryCooldown() {
        SimpleEventBus bus = new SimpleEventBus();
        List<GameEvent.DamageRequest> shots = new ArrayList<>();
        bus.subscribe(GameEvent.DamageRequest.class, shots::add);
        UpperAutoTurret turret = new UpperAutoTurret(bus, new InMemoryConfigRepository());
        TestWorldView world = new TestWorldView();
        world.enemies = List.of(enemy(2, 900.0, 512.0), enemy(1, 200.0, 512.0));

        turret.update(0.1, world);
        assertEquals(1, shots.size());
        assertEquals(1, shots.getFirst().targetEnemyId());
        assertEquals(18, shots.getFirst().baseAmount());
        assertEquals(Element.PURIFY_HEAT, shots.getFirst().element());
        assertFalse(shots.getFirst().fromMelee());

        turret.update(0.7, world);
        assertEquals(1, shots.size(), "冷却未结束不应开火");
        turret.update(0.2, world);
        assertEquals(2, shots.size());
        assertTrue(turret.cooldownSeconds() > 0.0);
    }

    @Test
    void doesNotAttackWhenNoEnemyIsInRange() {
        SimpleEventBus bus = new SimpleEventBus();
        List<GameEvent.DamageRequest> shots = new ArrayList<>();
        bus.subscribe(GameEvent.DamageRequest.class, shots::add);
        UpperAutoTurret turret = new UpperAutoTurret(bus, new InMemoryConfigRepository());
        TestWorldView world = new TestWorldView();
        world.enemies = List.of(enemy(1, 3000.0, 512.0));

        turret.update(1.0, world);
        assertTrue(shots.isEmpty());
    }
}
