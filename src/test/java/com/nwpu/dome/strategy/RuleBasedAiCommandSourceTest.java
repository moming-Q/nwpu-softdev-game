package com.nwpu.dome.strategy;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.PlayerView;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleBasedAiCommandSourceTest {

    private static EnemyView enemy(int id, double x, boolean boss, boolean shielded) {
        return new EnemyView(id, boss ? 5 : 1, boss ? "潮喉" : "灰螨", x, 500.0, 30.0,
                boss ? 1400 : 60, boss ? 1400 : 60, false, shielded, shielded ? 20 : 0,
                false, false, boss, boss ? 2 : 0);
    }

    private static CardView card(int slot, int id, Element element, int level, int rarity, boolean pending) {
        return new CardView(slot, id, "T" + id, element, EcologyFaction.CHALK_PURIFY,
                level, rarity, pending);
    }

    @Test
    void bossThreatPrioritizesSonicStunCard() {
        TestWorldView world = new TestWorldView();
        world.enemies = List.of(enemy(2, 700, false, false), enemy(1, 300, true, false));
        world.handCards = List.of(
                card(0, 103, Element.SONIC_STUN, 1, 2, false),
                card(1, 101, Element.PURIFY_HEAT, 1, 1, false));
        RuleBasedAiCommandSource ai = new RuleBasedAiCommandSource(new InMemoryConfigRepository(), true, false);

        List<Command> commands = ai.poll(world, 0L);
        assertEquals(List.of(new Command.CastCard(0, 300.0, 500.0, false)), commands);
    }

    @Test
    void clusterUsesHighestPowerAreaCardAtCentroid() {
        TestWorldView world = new TestWorldView();
        world.enemies = List.of(enemy(1, 600, false, false), enemy(2, 620, false, false),
                enemy(3, 640, false, false));
        world.handCards = List.of(
                card(0, 101, Element.PURIFY_HEAT, 1, 1, false),
                card(1, 102, Element.SPORE_SLOW, 1, 1, false));
        world.blueDust = 0;
        world.nextDrawCost = 100;
        RuleBasedAiCommandSource ai = new RuleBasedAiCommandSource(new InMemoryConfigRepository(), true, false);

        List<Command> commands = ai.poll(world, 0L);
        assertEquals(List.of(new Command.CastCard(0, 620.0, 500.0, false)), commands);
    }

    @Test
    void mergesBeforeTryingToDraw() {
        TestWorldView world = new TestWorldView();
        world.handCards = List.of(
                card(0, 101, Element.PURIFY_HEAT, 1, 1, false),
                card(1, 101, Element.PURIFY_HEAT, 1, 1, false));
        world.blueDust = 36;
        RuleBasedAiCommandSource ai = new RuleBasedAiCommandSource(new InMemoryConfigRepository(), true, false);

        assertEquals(List.of(new Command.MergeCard(0, 1)), ai.poll(world, 0L));
    }

    @Test
    void awaitingBranchIsResolvedBeforeOtherActions() {
        TestWorldView world = new TestWorldView();
        world.enemies = List.of(enemy(1, 700, true, false));
        world.handCards = List.of(card(2, 203, Element.SONIC_STUN, 2, 2, true));
        RuleBasedAiCommandSource ai = new RuleBasedAiCommandSource(new InMemoryConfigRepository(), true, false);

        assertEquals(List.of(new Command.SelectBranch(2, 0)), ai.poll(world, 0L));
    }

    @Test
    void drawsWhenHandEmptyAndDustIsEnough() {
        TestWorldView world = new TestWorldView();
        world.handCards = List.of();
        world.blueDust = 36;
        RuleBasedAiCommandSource ai = new RuleBasedAiCommandSource(new InMemoryConfigRepository(), true, false);

        assertEquals(List.of(new Command.DrawCard()), ai.poll(world, 0L));
        assertTrue(ai.poll(world, 1L).isEmpty(), "未到 AI 决策间隔时不应重复决策");
    }

    @Test
    void lowerAiMovesTowardEnemyAndAttacksInRange() {
        RuleBasedAiCommandSource ai = new RuleBasedAiCommandSource(new InMemoryConfigRepository(), false, true);
        TestWorldView world = new TestWorldView();
        world.lower = new PlayerView(true, 300.0, 500.0, 1, 100, 100, false, null, 0.0);
        world.enemies = List.of(enemy(1, 700, false, false));

        assertEquals(List.of(new Command.Move(1)), ai.poll(world, 0L));

        world.enemies = List.of(enemy(1, 340, false, false));
        assertEquals(List.of(new Command.Attack()), ai.poll(world, 0L));
    }
}
