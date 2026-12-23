package com.nwpu.dome.strategy;

import com.nwpu.dome.api.ConfigRepository.CardDef;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CardEffectDispatcherTest {

    private static CardDef find(InMemoryConfigRepository config, int id) {
        return config.loadCards().stream()
                .filter(card -> card.id() == id)
                .findFirst()
                .orElseThrow();
    }

    @Test
    void cardPublishesAreaEffectAndOptionalEnchant() {
        InMemoryConfigRepository config = new InMemoryConfigRepository();
        SimpleEventBus bus = new SimpleEventBus();
        List<GameEvent.AreaEffectRequest> areas = new ArrayList<>();
        List<GameEvent.WeaponEnchanted> enchants = new ArrayList<>();
        bus.subscribe(GameEvent.AreaEffectRequest.class, areas::add);
        bus.subscribe(GameEvent.WeaponEnchanted.class, enchants::add);

        CardEffectDispatcher dispatcher = new CardEffectDispatcher(bus, config);
        dispatcher.dispatchCard(find(config, 101), 500.0, 300.0, true, true);

        assertEquals(1, areas.size());
        GameEvent.AreaEffectRequest area = areas.getFirst();
        assertEquals(500.0, area.centerX());
        assertEquals(300.0, area.centerY());
        assertEquals(150.0, area.radius());
        assertEquals(55, area.baseAmount());
        assertEquals(Element.PURIFY_HEAT, area.element());
        assertEquals(EcologyFaction.CHALK_PURIFY, area.faction());
        assertEquals(3.0, area.statusSeconds());

        assertEquals(1, enchants.size());
        assertEquals(Element.PURIFY_HEAT, enchants.getFirst().element());
        assertEquals(EcologyFaction.CHALK_PURIFY, enchants.getFirst().faction());
        assertEquals(6.0, enchants.getFirst().seconds());
    }

    @Test
    void enchantIsSkippedWhenLowerIsInactiveOrNotRequested() {
        InMemoryConfigRepository config = new InMemoryConfigRepository();
        SimpleEventBus bus = new SimpleEventBus();
        List<GameEvent.WeaponEnchanted> enchants = new ArrayList<>();
        bus.subscribe(GameEvent.WeaponEnchanted.class, enchants::add);
        CardEffectDispatcher dispatcher = new CardEffectDispatcher(bus, config);

        dispatcher.dispatchCard(find(config, 102), 300.0, 400.0, true, false);
        dispatcher.dispatchCard(find(config, 102), 300.0, 400.0, false, true);
        assertTrue(enchants.isEmpty());
    }

    @Test
    void ultimatePublishesLargeSonicBurst() {
        InMemoryConfigRepository config = new InMemoryConfigRepository();
        SimpleEventBus bus = new SimpleEventBus();
        List<GameEvent.AreaEffectRequest> areas = new ArrayList<>();
        bus.subscribe(GameEvent.AreaEffectRequest.class, areas::add);

        new CardEffectDispatcher(bus, config).dispatchUltimate();
        assertEquals(1, areas.size());
        GameEvent.AreaEffectRequest area = areas.getFirst();
        assertEquals(640.0, area.centerX());
        assertEquals(360.0, area.centerY());
        assertEquals(2000.0, area.radius());
        assertEquals(160, area.baseAmount());
        assertEquals(Element.SONIC_STUN, area.element());
        assertEquals(2.0, area.statusSeconds());
    }
}
