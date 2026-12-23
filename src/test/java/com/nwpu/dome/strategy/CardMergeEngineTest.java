package com.nwpu.dome.strategy;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.ConfigRepository.CardDef;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CardMergeEngineTest {

    private static CardDef find(InMemoryConfigRepository config, int id) {
        return config.loadCards().stream()
                .filter(card -> card.id() == id)
                .findFirst()
                .orElseThrow();
    }

    @Test
    void levelOnePairMergesDirectlyIntoLevelTwo() {
        InMemoryConfigRepository config = new InMemoryConfigRepository();
        CardMergeEngine engine = new CardMergeEngine(config);
        assertTrue(engine.addCard(find(config, 101)));
        assertTrue(engine.addCard(find(config, 101)));

        CardMergeEngine.MergeResult result = engine.merge(0, 1);
        assertTrue(result.merged());
        assertFalse(result.awaitingBranchChoice());
        assertEquals(201, result.resultCard().id());
        assertNull(engine.getCard(0));
        assertEquals(201, engine.getCard(1).id());
        assertEquals(1, engine.size());
    }

    @Test
    void levelTwoPairWaitsForBranchAndSelectBranchResolvesIt() {
        InMemoryConfigRepository config = new InMemoryConfigRepository();
        CardMergeEngine engine = new CardMergeEngine(config);
        assertTrue(engine.addCard(find(config, 201)));
        assertTrue(engine.addCard(find(config, 201)));

        CardMergeEngine.MergeResult result = engine.merge(0, 1);
        assertTrue(result.merged());
        assertTrue(result.awaitingBranchChoice());
        assertEquals(List.of(301, 302), result.branchOptionCardIds());
        assertEquals(1, engine.size());
        assertEquals(List.of(301, 302),
                engine.branchOptions(1).stream().map(CardDef::id).toList());

        List<CardView> pending = engine.snapshot();
        assertEquals(1, pending.size());
        assertEquals(1, pending.getFirst().slotIndex());
        assertEquals(301, pending.getFirst().cardDefId());
        assertTrue(pending.getFirst().awaitingBranchChoice());
        assertNull(engine.removeCard(1), "待分支选择的牌不能被直接施放");

        CardMergeEngine.BranchResult branch = engine.selectBranch(1, 1);
        assertTrue(branch.selected());
        assertEquals(302, branch.resultCard().id());
        assertEquals(302, engine.getCard(1).id());
        assertFalse(engine.snapshot().getFirst().awaitingBranchChoice());
    }

    @Test
    void invalidMergesDoNotMutateHand() {
        InMemoryConfigRepository config = new InMemoryConfigRepository();
        CardMergeEngine engine = new CardMergeEngine(config);
        engine.addCard(find(config, 101));
        engine.addCard(find(config, 102));
        assertFalse(engine.merge(0, 1).merged());
        assertFalse(engine.merge(0, 0).merged());
        assertFalse(engine.merge(-1, 1).merged());
        assertFalse(engine.merge(0, 99).merged());
        assertNotNull(engine.getCard(0));
        assertNotNull(engine.getCard(1));
        assertEquals(2, engine.size());

        engine.addCard(find(config, 301));
        assertFalse(engine.merge(2, 2).merged());
        engine.reset();
        assertEquals(0, engine.size());
    }

    @Test
    void handIsLimitedToConfiguredSize() {
        InMemoryConfigRepository config = new InMemoryConfigRepository();
        CardMergeEngine engine = new CardMergeEngine(config);
        assertEquals(6, engine.maxHandSize());

        for (int i = 0; i < 6; i++) {
            assertTrue(engine.addCard(find(config, i % 4 + 101)));
        }
        assertTrue(engine.isFull());
        assertFalse(engine.addCard(find(config, 101)));
        assertEquals(6, engine.size());
    }

    @Test
    void branchSelectionRejectsInvalidState() {
        InMemoryConfigRepository config = new InMemoryConfigRepository();
        CardMergeEngine engine = new CardMergeEngine(config);
        assertFalse(engine.selectBranch(0, 0).selected());
        engine.addCard(find(config, 201));
        engine.addCard(find(config, 201));
        engine.merge(0, 1);
        assertFalse(engine.selectBranch(1, -1).selected());
        assertFalse(engine.selectBranch(1, 2).selected());
        assertTrue(engine.selectBranch(1, 0).selected());
        assertFalse(engine.selectBranch(1, 0).selected());
    }
}
