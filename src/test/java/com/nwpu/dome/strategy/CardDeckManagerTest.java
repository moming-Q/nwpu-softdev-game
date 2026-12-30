package com.nwpu.dome.strategy;

import com.nwpu.dome.api.ConfigRepository.CardDef;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CardDeckManagerTest {

    private static CardDef card(int id, int rarity, int weight) {
        return new CardDef(id, "T" + id, Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY,
                rarity, 1, weight, "TEST", 10.0, 1.0, 0);
    }

    @Test
    void inMemoryPoolOnlyContainsWeightedCards() {
        CardDeckManager deck = new CardDeckManager(new InMemoryConfigRepository(), new Random(1L));
        assertEquals(4, deck.drawPoolSize());
        assertEquals(2, deck.rarePoolSize());
        assertEquals(20, deck.nextDrawCost());
        deck.draw();
        assertEquals(20, deck.nextDrawCost());
        assertTrue(deck.canAfford(20));
        assertFalse(deck.canAfford(19));
    }

    @Test
    void costIncreasesAsConfigured() {
        TestConfigRepository config = new TestConfigRepository()
                .cards(card(1, 1, 50), card(2, 2, 50))
                .value("draw.pity_threshold", 10)
                .value("draw.base_cost", 10)
                .value("draw.cost_step", 2);
        CardDeckManager deck = new CardDeckManager(config, new Random(2L));
        assertEquals(10, deck.draw().cost());
        assertEquals(12, deck.draw().cost());
        assertEquals(14, deck.draw().cost());
        assertEquals(16, deck.nextDrawCost());
        assertEquals(3, deck.drawCount());
    }

    @Test
    void weightedDistributionMatchesDeclaredWeightsWithoutPity() {
        TestConfigRepository config = new TestConfigRepository()
                .cards(card(1, 1, 50), card(2, 1, 30), card(3, 2, 20))
                .value("draw.pity_threshold", 1_000_000)
                .value("draw.base_cost", 10)
                .value("draw.cost_step", 2);
        CardDeckManager deck = new CardDeckManager(config, new Random(20261223L));

        int draws = 100_000;
        Map<Integer, Integer> counts = new HashMap<>();
        for (int i = 0; i < draws; i++) {
            counts.merge(deck.draw().card().id(), 1, Integer::sum);
        }

        assertEquals(50_000, counts.getOrDefault(1, 0), 900);
        assertEquals(30_000, counts.getOrDefault(2, 0), 800);
        assertEquals(20_000, counts.getOrDefault(3, 0), 700);
        assertEquals(draws, counts.values().stream().mapToInt(Integer::intValue).sum());
    }

    @Test
    void forcesRareAfterConfiguredNonRareRun() {
        TestConfigRepository config = new TestConfigRepository()
                .cards(card(1, 1, 1000), card(2, 2, 1))
                .value("draw.pity_threshold", 10)
                .value("draw.base_cost", 10)
                .value("draw.cost_step", 2);
        CardDeckManager deck = new CardDeckManager(config, new ZeroRandom());

        for (int i = 0; i < 10; i++) {
            CardDeckManager.DrawResult result = deck.draw();
            assertEquals(1, result.card().id());
            assertFalse(result.pityTriggered());
        }
        assertEquals(10, deck.consecutiveNonRare());
        assertEquals(0, deck.drawsUntilPity());

        CardDeckManager.DrawResult forced = deck.draw();
        assertEquals(2, forced.card().id());
        assertTrue(forced.pityTriggered());
        assertEquals(0, deck.consecutiveNonRare());
        assertEquals(10, deck.drawsUntilPity());
    }

    @Test
    void sameSeedProducesSameSequenceAndResetRestoresCounters() {
        CardDeckManager first = new CardDeckManager(new InMemoryConfigRepository(), new Random(42L));
        CardDeckManager second = new CardDeckManager(new InMemoryConfigRepository(), new Random(42L));

        for (int i = 0; i < 100; i++) {
            CardDeckManager.DrawResult a = first.draw();
            CardDeckManager.DrawResult b = second.draw();
            assertEquals(a.card().id(), b.card().id());
            assertEquals(a.cost(), b.cost());
            assertEquals(a.pityTriggered(), b.pityTriggered());
        }

        first.reset();
        assertEquals(0, first.drawCount());
        assertEquals(0, first.consecutiveNonRare());
        assertEquals(20, first.nextDrawCost());
    }

    @Test
    void resetWithSeedReproducesSequence() {
        CardDeckManager deck = new CardDeckManager(new InMemoryConfigRepository(), new Random(7L));
        int[] original = new int[20];
        for (int i = 0; i < original.length; i++) {
            original[i] = deck.draw().card().id();
        }

        deck.reset(7L);
        for (int i = 0; i < original.length; i++) {
            assertEquals(original[i], deck.draw().card().id());
        }
    }

    /** 固定返回 0 的随机源：按卡池排序取第一张，用于确定性保底测试。 */
    private static final class ZeroRandom extends Random {
        @Override
        public double nextDouble() {
            return 0.0;
        }
    }
}
