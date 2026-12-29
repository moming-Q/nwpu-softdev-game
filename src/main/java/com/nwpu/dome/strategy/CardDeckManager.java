package com.nwpu.dome.strategy;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.ConfigRepository.CardDef;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * M2 加权抽卡、费用递增与连续非稀有保底。
 *
 * <p>抽卡规则：</p>
 * <ul>
 *   <li>只从 {@code weight > 0} 的卡池抽取；</li>
 *   <li>按 {@code weight / sum(weight)} 加权；</li>
 *   <li>连续 {@code draw.pity_threshold} 次没有抽到稀有（{@code rarity >= 2}）
 *       时，下一次抽取强制从稀有池中按权重产生；</li>
 *   <li>第 n 张牌的费用为 {@code baseCost + n * costStep}，默认 10、12、14……；</li>
 *   <li>所有随机结果都来自外部注入的 {@link Random}，保证同种子可回放。</li>
 * </ul>
 */
public final class CardDeckManager {

    /** 一次抽卡的结果：抽到的卡、本次费用、是否由保底触发。 */
    public record DrawResult(CardDef card, int cost, boolean pityTriggered) {
        public DrawResult {
            Objects.requireNonNull(card, "card 不能为空");
        }
    }

    private final List<CardDef> drawPool;
    private final List<CardDef> level1Pool;
    private final List<CardDef> rarePool;
    private final int pityThreshold;
    private final int baseCost;
    private final int costStep;

    private Random random;
    private int drawCount;
    private int consecutiveNonRare;

    public CardDeckManager(ConfigRepository config, Random random) {
        Objects.requireNonNull(config, "config 不能为空");
        this.random = Objects.requireNonNull(random, "random 不能为空");

        this.drawPool = config.loadCards().stream()
                .filter(card -> card != null && card.weight() > 0)
                .sorted(Comparator.comparingInt(CardDef::id))
                .toList();
        if (drawPool.isEmpty()) {
            throw new IllegalArgumentException("卡池为空：至少需要一张 weight > 0 的卡牌");
        }
        List<CardDef> l1 = drawPool.stream()
                .filter(card -> card.level() == 1)
                .sorted(Comparator.comparingInt(CardDef::id))
                .toList();
        this.level1Pool = l1.isEmpty() ? drawPool : l1;
        this.rarePool = drawPool.stream()
                .filter(card -> card.rarity() >= 2)
                .toList();
        this.pityThreshold = StrategyConfig.intValue(config, "draw.pity_threshold", 10);
        this.baseCost = StrategyConfig.intValue(config, "draw.base_cost", 20);
        this.costStep = StrategyConfig.intValue(config, "draw.cost_step", 0);
    }

    /**
     * 执行一次抽卡。调用方负责检查手牌上限与蓝尘是否足够。
     */
    public DrawResult draw() {
        boolean forceRare = pityThreshold > 0
                && consecutiveNonRare >= pityThreshold
                && !rarePool.isEmpty();
        List<CardDef> pool = forceRare ? rarePool : drawPool;
        CardDef selected = weightedPick(pool);
        int cost = nextDrawCost();

        drawCount++;
        if (selected.rarity() >= 2) {
            consecutiveNonRare = 0;
        } else {
            consecutiveNonRare++;
        }
        return new DrawResult(selected, cost, forceRare);
    }

    /**
     * 免费抽取 1 张 1 级基础起手牌（不递增 {@code drawCount}、不涨价、不影响保底计数）。
     */
    public CardDef drawFreeStarterCard() {
        return weightedPick(level1Pool);
    }

    /**
     * 从 1 级卡池（101–104）按权重不放回抽取 {@code count} 张互不相同的卡牌。
     * 若需求数量超过卡池大小（例如合成单卡测试配置），耗尽后自动重填候选池。
     * 不递增 {@code drawCount}、不改变保底计数。
     */
    public List<CardDef> drawDistinctLevel1Cards(int count) {
        if (count <= 0) {
            return List.of();
        }
        List<CardDef> picked = new ArrayList<>(count);
        List<CardDef> remaining = new ArrayList<>(level1Pool);
        for (int i = 0; i < count; i++) {
            if (remaining.isEmpty()) {
                remaining.addAll(level1Pool);
            }
            CardDef card = weightedPick(remaining);
            picked.add(card);
            remaining.remove(card);
        }
        return List.copyOf(picked);
    }

    /**
     * 从 1 级卡池按权重抽取 1 张补给牌（供 7s 自动补给与精英爆牌使用，不影响 {@code drawCount} 与保底）。
     */
    public CardDef drawLevel1SupplyCard() {
        return weightedPick(level1Pool);
    }

    private CardDef weightedPick(List<CardDef> pool) {
        long totalWeight = 0L;
        for (CardDef card : pool) {
            totalWeight += Math.max(0, card.weight());
        }
        if (totalWeight <= 0L) {
            throw new IllegalStateException("卡池总权重必须大于 0");
        }
        long roll = (long) (random.nextDouble() * totalWeight);
        if (roll >= totalWeight) {
            roll = totalWeight - 1L;
        }
        long cursor = 0L;
        for (CardDef card : pool) {
            cursor += Math.max(0, card.weight());
            if (roll < cursor) {
                return card;
            }
        }
        return pool.getLast();
    }

    /** 下一次抽卡费用：Cost(n) = base + n * step。 */
    public int nextDrawCost() {
        return baseCost + drawCount * costStep;
    }

    /** 当前是否至少能支付下一次抽卡费用。 */
    public boolean canAfford(int blueDust) {
        return blueDust >= nextDrawCost();
    }

    public int drawCount() {
        return drawCount;
    }

    public int consecutiveNonRare() {
        return consecutiveNonRare;
    }

    public int pityThreshold() {
        return pityThreshold;
    }

    /** 距离下一次强制稀有还差多少次非稀有抽取；未启用保底时返回 -1。 */
    public int drawsUntilPity() {
        if (pityThreshold <= 0 || rarePool.isEmpty()) {
            return -1;
        }
        return Math.max(0, pityThreshold - consecutiveNonRare);
    }

    public int drawPoolSize() {
        return drawPool.size();
    }

    public int rarePoolSize() {
        return rarePool.size();
    }

    /** 重开一局：只重置计数，不改变注入的随机源。 */
    public void reset() {
        drawCount = 0;
        consecutiveNonRare = 0;
    }

    /** 重开一局并显式指定新种子，便于测试与回放重建。 */
    public void reset(long seed) {
        this.random = new Random(seed);
        reset();
    }
}
