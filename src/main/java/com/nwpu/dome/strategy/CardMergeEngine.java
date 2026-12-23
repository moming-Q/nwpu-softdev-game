package com.nwpu.dome.strategy;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.ConfigRepository.CardDef;
import com.nwpu.dome.api.ConfigRepository.CardRecipe;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * M2 六格手牌与同名同级合成引擎。
 *
 * <p>规则：</p>
 * <ul>
 *   <li>手牌固定为配置项 {@code hand.max_size} 个槽位，默认 6 格；</li>
 *   <li>1 级 + 1 级 → 2 级，直接升阶；</li>
 *   <li>2 级 + 2 级 → 依据 {@link CardRecipe} 进入 3 级二选一待选状态，
 *       由 {@code SelectBranch} 指令确定最终卡牌；</li>
 *   <li>3 级卡不可继续合成；</li>
 *   <li>合成失败不会修改手牌，保证 UI 与回放状态稳定。</li>
 * </ul>
 */
public final class CardMergeEngine {

    public record MergeResult(
            boolean merged,
            String message,
            int fromSlot,
            int toSlot,
            CardDef resultCard,
            boolean awaitingBranchChoice,
            List<Integer> branchOptionCardIds
    ) {
        public MergeResult {
            branchOptionCardIds = branchOptionCardIds == null
                    ? List.of()
                    : List.copyOf(branchOptionCardIds);
        }
    }

    public record BranchResult(
            boolean selected,
            String message,
            int slotIndex,
            CardDef resultCard
    ) {
    }

    private final Map<Integer, CardDef> cardsById;
    private final Map<Long, List<CardRecipe>> recipesByPair;
    private final List<Slot> slots;
    private final int maxHandSize;

    public CardMergeEngine(ConfigRepository config) {
        Objects.requireNonNull(config, "config 不能为空");
        this.maxHandSize = Math.max(1, StrategyConfig.intValue(config, "hand.max_size", 6));
        this.cardsById = new LinkedHashMap<>();
        for (CardDef card : config.loadCards()) {
            if (card != null) {
                cardsById.put(card.id(), card);
            }
        }
        this.recipesByPair = new HashMap<>();
        for (CardRecipe recipe : config.loadRecipes()) {
            if (recipe == null) {
                continue;
            }
            long key = StrategyConfig.pairKey(recipe.cardAId(), recipe.cardBId());
            recipesByPair.computeIfAbsent(key, ignored -> new ArrayList<>()).add(recipe);
        }
        for (List<CardRecipe> recipes : recipesByPair.values()) {
            recipes.sort(Comparator.comparingInt(CardRecipe::branchOptionIndex));
        }
        this.slots = new ArrayList<>(maxHandSize);
        for (int i = 0; i < maxHandSize; i++) {
            slots.add(new Slot());
        }
    }

    /** 加入一张牌；手牌已满时返回 false，不改变手牌。 */
    public boolean addCard(CardDef card) {
        if (card == null) {
            return false;
        }
        int empty = firstEmptySlot();
        if (empty < 0) {
            return false;
        }
        Slot slot = slots.get(empty);
        slot.card = card;
        slot.awaitingBranchChoice = false;
        slot.branchOptionCardIds = List.of();
        return true;
    }

    /**
     * 合成两个槽位。{@code toSlot} 保留升级后的牌，{@code fromSlot} 清空。
     */
    public MergeResult merge(int fromSlot, int toSlot) {
        if (!isValidSlot(fromSlot) || !isValidSlot(toSlot)) {
            return failure(fromSlot, toSlot, "手牌槽位超出范围");
        }
        if (fromSlot == toSlot) {
            return failure(fromSlot, toSlot, "不能和自己合成");
        }
        Slot from = slots.get(fromSlot);
        Slot to = slots.get(toSlot);
        if (from.card == null || to.card == null) {
            return failure(fromSlot, toSlot, "空槽位不能合成");
        }
        if (from.awaitingBranchChoice || to.awaitingBranchChoice) {
            return failure(fromSlot, toSlot, "等待分支选择的卡牌不能合成");
        }
        if (from.card.id() != to.card.id()) {
            return failure(fromSlot, toSlot, "只有同名同级卡牌可以合成");
        }
        if (from.card.level() >= 3) {
            return failure(fromSlot, toSlot, "三级卡牌已达到最高等级");
        }

        List<CardRecipe> recipes = recipesByPair.getOrDefault(
                StrategyConfig.pairKey(from.card.id(), to.card.id()), List.of());
        if (recipes.isEmpty()) {
            return failure(fromSlot, toSlot, "没有对应的合成配方");
        }

        List<Integer> options = new ArrayList<>();
        for (CardRecipe recipe : recipes) {
            CardDef result = cardsById.get(recipe.resultCardId());
            if (result != null) {
                options.add(result.id());
            }
        }
        if (options.isEmpty()) {
            return failure(fromSlot, toSlot, "合成结果卡牌不存在");
        }

        boolean awaitingBranch = from.card.level() == 2 && options.size() > 1;
        CardDef resultCard = cardsById.get(options.get(0));
        if (resultCard == null) {
            return failure(fromSlot, toSlot, "合成结果卡牌不存在");
        }

        from.clear();
        to.card = resultCard;
        to.awaitingBranchChoice = awaitingBranch;
        to.branchOptionCardIds = awaitingBranch ? List.copyOf(options) : List.of();

        return new MergeResult(
                true,
                awaitingBranch ? "合成成功，请选择三级分支" : "合成成功",
                fromSlot,
                toSlot,
                resultCard,
                awaitingBranch,
                to.branchOptionCardIds
        );
    }

    /** 对处于待分支状态的槽位选择最终三级卡牌。 */
    public BranchResult selectBranch(int slotIndex, int branchIndex) {
        if (!isValidSlot(slotIndex)) {
            return new BranchResult(false, "手牌槽位超出范围", slotIndex, null);
        }
        Slot slot = slots.get(slotIndex);
        if (slot.card == null || !slot.awaitingBranchChoice) {
            return new BranchResult(false, "该槽位没有等待分支选择", slotIndex, null);
        }
        if (branchIndex < 0 || branchIndex >= slot.branchOptionCardIds.size()) {
            return new BranchResult(false, "分支编号无效", slotIndex, null);
        }
        CardDef chosen = cardsById.get(slot.branchOptionCardIds.get(branchIndex));
        if (chosen == null) {
            return new BranchResult(false, "分支结果卡牌不存在", slotIndex, null);
        }
        slot.card = chosen;
        slot.awaitingBranchChoice = false;
        slot.branchOptionCardIds = List.of();
        return new BranchResult(true, "分支已确认", slotIndex, chosen);
    }

    /**
     * 从槽位取出一张可施放的牌；空槽或待分支槽返回 null。
     */
    public CardDef removeCard(int slotIndex) {
        if (!isValidSlot(slotIndex)) {
            return null;
        }
        Slot slot = slots.get(slotIndex);
        if (slot.card == null || slot.awaitingBranchChoice) {
            return null;
        }
        CardDef removed = slot.card;
        slot.clear();
        return removed;
    }

    public CardDef getCard(int slotIndex) {
        if (!isValidSlot(slotIndex)) {
            return null;
        }
        return slots.get(slotIndex).card;
    }

    public List<CardDef> branchOptions(int slotIndex) {
        if (!isValidSlot(slotIndex)) {
            return List.of();
        }
        Slot slot = slots.get(slotIndex);
        if (slot.card == null || !slot.awaitingBranchChoice) {
            return List.of();
        }
        List<CardDef> options = new ArrayList<>(slot.branchOptionCardIds.size());
        for (Integer id : slot.branchOptionCardIds) {
            CardDef card = cardsById.get(id);
            if (card != null) {
                options.add(card);
            }
        }
        return List.copyOf(options);
    }

    /** 供 HUD/AI 与 M1 只读视图使用的不可变快照。 */
    public List<CardView> snapshot() {
        List<CardView> views = new ArrayList<>();
        for (int i = 0; i < slots.size(); i++) {
            Slot slot = slots.get(i);
            if (slot.card == null) {
                continue;
            }
            CardDef card = slot.card;
            views.add(new CardView(
                    i,
                    card.id(),
                    card.name(),
                    card.element(),
                    card.faction(),
                    card.level(),
                    card.rarity(),
                    slot.awaitingBranchChoice
            ));
        }
        return List.copyOf(views);
    }

    public int size() {
        int count = 0;
        for (Slot slot : slots) {
            if (slot.card != null) {
                count++;
            }
        }
        return count;
    }

    public boolean isFull() {
        return size() >= maxHandSize;
    }

    public int maxHandSize() {
        return maxHandSize;
    }

    public void reset() {
        for (Slot slot : slots) {
            slot.clear();
        }
    }

    private boolean isValidSlot(int slotIndex) {
        return slotIndex >= 0 && slotIndex < slots.size();
    }

    private int firstEmptySlot() {
        for (int i = 0; i < slots.size(); i++) {
            if (slots.get(i).card == null) {
                return i;
            }
        }
        return -1;
    }

    private static MergeResult failure(int fromSlot, int toSlot, String message) {
        return new MergeResult(false, message, fromSlot, toSlot, null, false, List.of());
    }

    private static final class Slot {
        private CardDef card;
        private boolean awaitingBranchChoice;
        private List<Integer> branchOptionCardIds = List.of();

        private void clear() {
            card = null;
            awaitingBranchChoice = false;
            branchOptionCardIds = List.of();
        }
    }
}
