package com.nwpu.dome.strategy;

import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.MatchResult;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AshMarkAndUltimateSystemTest {

    @Test
    void initialResourcesComeFromConfiguration() {
        AshMarkAndUltimateSystem system = new AshMarkAndUltimateSystem(
                new InMemoryConfigRepository(), new SimpleEventBus());
        assertEquals(35, system.ashMark());
        assertEquals(0, system.ultimatePoints());
        assertEquals(2, system.suppressorCount());
        assertEquals(3, system.ultimatePointsRequired());
        assertEquals(40, system.ultimateDustCost());
    }

    @Test
    void ashMarkIsClampedAndPublished() {
        SimpleEventBus bus = new SimpleEventBus();
        List<GameEvent.AshMarkChanged> events = new ArrayList<>();
        bus.subscribe(GameEvent.AshMarkChanged.class, events::add);
        AshMarkAndUltimateSystem system = new AshMarkAndUltimateSystem(new InMemoryConfigRepository(), bus);

        system.addAshMark(-50, EcologyFaction.CHALK_PURIFY);
        assertEquals(0, system.ashMark());
        system.addAshMark(150, EcologyFaction.MOSS_SYMBIOSIS);
        assertEquals(100, system.ashMark());

        assertEquals(2, events.size());
        assertEquals(new GameEvent.AshMarkChanged(35, 0, EcologyFaction.CHALK_PURIFY), events.get(0));
        assertEquals(new GameEvent.AshMarkChanged(0, 100, EcologyFaction.MOSS_SYMBIOSIS), events.get(1));
    }

    @Test
    void suppressorHeatsDownAshMarkUntilExhausted() {
        SimpleEventBus bus = new SimpleEventBus();
        List<GameEvent.AshMarkChanged> events = new ArrayList<>();
        bus.subscribe(GameEvent.AshMarkChanged.class, events::add);
        AshMarkAndUltimateSystem system = new AshMarkAndUltimateSystem(new InMemoryConfigRepository(), bus);

        assertTrue(system.useSuppressor());
        assertTrue(system.useSuppressor());
        assertFalse(system.useSuppressor());
        assertEquals(0, system.suppressorCount());
        assertEquals(5, system.ashMark());
        assertEquals(2, events.size());
        assertEquals(20, events.getFirst().newValue());
        assertEquals(5, events.getLast().newValue());
    }

    @Test
    void ultimateRequiresPointsAndBlueDust() {
        AshMarkAndUltimateSystem system = new AshMarkAndUltimateSystem(
                new InMemoryConfigRepository(), new SimpleEventBus());
        system.addUltimatePoints(2);
        assertFalse(system.canCastUltimate(100));

        system.addUltimatePoints(10);
        assertEquals(3, system.ultimatePoints());
        assertTrue(system.canCastUltimate(40));
        assertFalse(system.canCastUltimate(39));

        assertTrue(system.consumeUltimatePoints());
        assertEquals(0, system.ultimatePoints());
        assertFalse(system.consumeUltimatePoints());
    }

    @Test
    void endingDependsOnVictoryAndAshMarkThresholds() {
        AshMarkAndUltimateSystem system = new AshMarkAndUltimateSystem(
                new InMemoryConfigRepository(), new SimpleEventBus());

        assertTrue(system.resolveEnding(false) == MatchResult.EndingBranch.DEFEAT);
        assertTrue(system.resolveEnding(true) == MatchResult.EndingBranch.BALANCED_RETURN);

        system.addAshMark(-5, EcologyFaction.CHALK_PURIFY);
        assertEquals(30, system.ashMark());
        assertEquals(MatchResult.EndingBranch.PURIFY_DAWN, system.resolveEnding(true));

        system.reset();
        system.addAshMark(35, EcologyFaction.MOSS_SYMBIOSIS);
        assertEquals(70, system.ashMark());
        assertEquals(MatchResult.EndingBranch.SYMBIOSIS_GATE, system.resolveEnding(true));
    }

    @Test
    void resetRestoresInitialResources() {
        AshMarkAndUltimateSystem system = new AshMarkAndUltimateSystem(
                new InMemoryConfigRepository(), new SimpleEventBus());
        system.addAshMark(40, EcologyFaction.MOSS_SYMBIOSIS);
        system.addUltimatePoints(3);
        system.useSuppressor();

        system.reset();
        assertEquals(35, system.ashMark());
        assertEquals(0, system.ultimatePoints());
        assertEquals(2, system.suppressorCount());
    }
}
