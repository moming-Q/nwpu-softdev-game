package com.nwpu.dome.strategy;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository.CardDef;
import com.nwpu.dome.api.ConfigRepository.CardRecipe;
import com.nwpu.dome.api.ConfigRepository.LevelDef;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.PlayerView;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpperStrategySystemTest {

    private static CardDef card(int id, String name, int level, int rarity, int weight,
                                double power, int ashDelta) {
        return new CardDef(id, name, Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY,
                rarity, level, weight, "TEST", power, 3.0, ashDelta);
    }

    private static LevelDef level(int initialBlueDust) {
        return new LevelDef(1, "测试关", "测试章", 100, initialBlueDust, List.of());
    }

    private static TestConfigRepository baseConfig(int id) {
        return new TestConfigRepository()
                .cards(card(101, "白垩热熔弹 I", 1, 1, 100, 55.0, -8),
                        card(201, "白垩热熔弹 II", 2, 2, 0, 92.0, -12))
                .recipes(new CardRecipe(101, 101, 201, 0))
                .levels(level(id));
    }

    private static List<CardView> cardsOf(UpperStrategySystem system, int cardDefId) {
        return system.snapshotHandCards().stream()
                .filter(card -> card.cardDefId() == cardDefId)
                .toList();
    }

    @Test
    void initialResourcesAndEnemyKillRewards() {
        SimpleEventBus bus = new SimpleEventBus();
        UpperStrategySystem system = new UpperStrategySystem(
                bus, new InMemoryConfigRepository(), new ZeroRandom(), 1);
        assertEquals(36, system.blueDust());
        assertEquals(35, system.ashMark());
        assertEquals(2, system.suppressorCount());
        assertEquals(20, system.nextDrawCost());

        bus.publish(new GameEvent.EnemyKilled(1, 1, 0.0, 0.0, 4, 100, false));
        assertEquals(40, system.blueDust());
    }

    @Test
    void drawsAndMergesOneLevelCard() {
        SimpleEventBus bus = new SimpleEventBus();
        UpperStrategySystem system = new UpperStrategySystem(
                bus, baseConfig(100), new ZeroRandom(), 1);
        system.setAutoSupplyEnabled(false);
        TestWorldView world = new TestWorldView();

        system.handle(new Command.DrawCard(), world);
        system.update(UpperStrategySystem.EMERGENCY_SUPPLY_COOLDOWN_SECONDS, world);
        system.handle(new Command.DrawCard(), world);
        assertEquals(2, system.handSize());
        assertEquals(60, system.blueDust());
        assertEquals(20, system.nextDrawCost());

        system.handle(new Command.MergeCard(0, 1), world);
        assertEquals(1, system.handSize());
        assertEquals(1, system.ultimatePoints());
        assertEquals(201, system.snapshotHandCards().getFirst().cardDefId());
    }

    @Test
    void castsCardPublishesEffectAndChangesAshMark() {
        SimpleEventBus bus = new SimpleEventBus();
        List<GameEvent.AreaEffectRequest> areas = new ArrayList<>();
        List<GameEvent.WeaponEnchanted> enchants = new ArrayList<>();
        bus.subscribe(GameEvent.AreaEffectRequest.class, areas::add);
        bus.subscribe(GameEvent.WeaponEnchanted.class, enchants::add);
        UpperStrategySystem system = new UpperStrategySystem(
                bus, baseConfig(100), new ZeroRandom(), 1);
        TestWorldView world = new TestWorldView();
        world.lower = new PlayerView(true, 360.0, 510.0, 1, 100, 100, false, null, 0.0);

        system.handle(new Command.DrawCard(), world);
        system.handle(new Command.CastCard(0, 500.0, 300.0, true), world);

        assertEquals(0, system.handSize());
        assertEquals(27, system.ashMark());
        assertEquals(1, areas.size());
        assertEquals(1, enchants.size());
        assertEquals(55, areas.getFirst().baseAmount());
    }

    @Test
    void drawsOnlyWhenHandHasRoom() {
        UpperStrategySystem system = new UpperStrategySystem(
                new SimpleEventBus(), baseConfig(999), new ZeroRandom(), 1);
        system.setAutoSupplyEnabled(false);
        TestWorldView world = new TestWorldView();
        for (int i = 0; i < 6; i++) {
            system.handle(new Command.DrawCard(), world);
            system.update(UpperStrategySystem.EMERGENCY_SUPPLY_COOLDOWN_SECONDS, world);
        }
        assertEquals(6, system.handSize());
        assertEquals(879, system.blueDust());

        system.handle(new Command.DrawCard(), world);
        assertEquals(6, system.handSize());
        assertEquals(879, system.blueDust());
        assertEquals(0.0, system.getEmergencySupplyCooldownRemaining(), 1e-9);
    }

    @Test
    void insufficientBlueDustDoesNotDraw() {
        UpperStrategySystem system = new UpperStrategySystem(
                new SimpleEventBus(), baseConfig(0), new ZeroRandom(), 1);
        system.handle(new Command.DrawCard(), new TestWorldView());
        assertEquals(0, system.handSize());
        assertEquals(0, system.blueDust());
    }

    @Test
    void levelTwoPairEntersWaitingBranchAndSelectBranchResolves() {
        TestConfigRepository config = new TestConfigRepository()
                .cards(card(201, "白垩热熔弹 II", 2, 2, 100, 92.0, -12),
                        card(301, "白垩焚天矩阵", 3, 3, 0, 165.0, -18),
                        card(302, "余烬熔甲射线", 3, 3, 0, 140.0, -14))
                .recipes(new CardRecipe(201, 201, 301, 0),
                        new CardRecipe(201, 201, 302, 1))
                .levels(level(40));
        UpperStrategySystem system = new UpperStrategySystem(
                new SimpleEventBus(), config, new ZeroRandom(), 1);
        system.setAutoSupplyEnabled(false);
        TestWorldView world = new TestWorldView();

        system.handle(new Command.DrawCard(), world);
        system.update(UpperStrategySystem.EMERGENCY_SUPPLY_COOLDOWN_SECONDS, world);
        system.handle(new Command.DrawCard(), world);
        system.handle(new Command.MergeCard(0, 1), world);
        assertTrue(system.snapshotHandCards().getFirst().awaitingBranchChoice());

        system.handle(new Command.SelectBranch(1, 1), world);
        CardView resolved = system.snapshotHandCards().getFirst();
        assertEquals(302, resolved.cardDefId());
        assertFalse(resolved.awaitingBranchChoice());
    }

    @Test
    void fiveMergesFeedUltimateAndConsumeBlueDust() {
        SimpleEventBus bus = new SimpleEventBus();
        List<GameEvent.AreaEffectRequest> areas = new ArrayList<>();
        bus.subscribe(GameEvent.AreaEffectRequest.class, areas::add);
        UpperStrategySystem system = new UpperStrategySystem(
                bus, baseConfig(999), new ZeroRandom(), 1);
        system.setAutoSupplyEnabled(false);
        TestWorldView world = new TestWorldView();

        for (int i = 0; i < 3; i++) {
            system.handle(new Command.DrawCard(), world);
            system.update(UpperStrategySystem.EMERGENCY_SUPPLY_COOLDOWN_SECONDS, world);
            system.handle(new Command.DrawCard(), world);
            system.update(UpperStrategySystem.EMERGENCY_SUPPLY_COOLDOWN_SECONDS, world);
            List<CardView> baseCards = cardsOf(system, 101);
            assertEquals(2, baseCards.size());
            system.handle(new Command.MergeCard(
                    baseCards.get(0).slotIndex(), baseCards.get(1).slotIndex()), world);
        }
        assertEquals(3, system.ultimatePoints());
        assertEquals(3, system.handSize());

        system.handle(new Command.CastUltimate(), world);
        assertEquals(0, system.ultimatePoints());
        assertEquals(839, system.blueDust());
        assertEquals(1, areas.size());
        assertEquals(2000.0, areas.getFirst().radius());
    }

    @Test
    void suppressorCanBeUsedTwice() {
        UpperStrategySystem system = new UpperStrategySystem(
                new SimpleEventBus(), new InMemoryConfigRepository(), new ZeroRandom(), 1);
        system.handle(new Command.UseSuppressor(), new TestWorldView());
        system.handle(new Command.UseSuppressor(), new TestWorldView());
        assertEquals(0, system.suppressorCount());
        assertEquals(5, system.ashMark());
        system.handle(new Command.UseSuppressor(), new TestWorldView());
        assertEquals(0, system.suppressorCount());
    }

    /** 抽取第一张牌的确定性随机源（M2-测试用的带种子实现）。 */
    private static final class ZeroRandom extends Random {
        @Override
        public double nextDouble() {
            return 0.0;
        }
    }
}
