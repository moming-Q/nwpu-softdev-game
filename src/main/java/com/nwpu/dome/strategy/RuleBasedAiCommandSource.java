package com.nwpu.dome.strategy;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.CommandSource;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.ConfigRepository.CardDef;
import com.nwpu.dome.api.ConfigRepository.CardRecipe;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.PlayerView;
import com.nwpu.dome.api.WorldView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * M2 规则打分 AI：可托管上层卡牌，也可驱动下层近战先锋。
 *
 * <p>上层决策顺序：等待分支选择 &gt; 释放共鸣大招 &gt; 同名合成 &gt; 出牌 &gt; 抽卡。
 * 下层决策：接近最近敌人并攻击；下层指令仅在 {@link PlayerView#active()} 时产生。</p>
 *
 * <p>AI 不直接修改任何实体，只输出标准 {@link Command}，因此与本地键鼠、回放
 * 使用同一套主循环管线。</p>
 */
public final class RuleBasedAiCommandSource implements CommandSource {

    private final Map<Integer, CardDef> cardsById;
    private final Set<Long> mergeablePairs;
    private final int maxHandSize;
    private final int upperDecisionIntervalTicks;
    private final int ultimatePointsRequired;
    private final int ultimateDustCost;
    private final double clusterRadius;

    private boolean upperAi;
    private boolean lowerAi;
    private long lastUpperDecisionTick = -1L;
    private BooleanSupplier bossChargingSupplier = () -> false;

    public RuleBasedAiCommandSource(ConfigRepository config) {
        this(config, true, false);
    }

    public RuleBasedAiCommandSource(ConfigRepository config, boolean upperAi, boolean lowerAi) {
        Objects.requireNonNull(config, "config 不能为空");
        this.cardsById = new HashMap<>();
        for (CardDef card : config.loadCards()) {
            if (card != null) {
                cardsById.put(card.id(), card);
            }
        }
        this.mergeablePairs = new HashSet<>();
        for (CardRecipe recipe : config.loadRecipes()) {
            if (recipe != null) {
                mergeablePairs.add(StrategyConfig.pairKey(recipe.cardAId(), recipe.cardBId()));
            }
        }
        this.maxHandSize = Math.max(1, StrategyConfig.intValue(config, "hand.max_size", 6));
        this.upperDecisionIntervalTicks = Math.max(1,
                StrategyConfig.intValue(config, "ai.decision_interval_ticks", 6));
        this.ultimatePointsRequired = Math.max(1,
                StrategyConfig.intValue(config, "ultimate.points_required", 5));
        this.ultimateDustCost = Math.max(0,
                StrategyConfig.intValue(config, "ultimate.dust_cost", 30));
        this.clusterRadius = Math.max(1.0,
                StrategyConfig.doubleValue(config, "ai.cluster_radius", 160.0));
        this.upperAi = upperAi;
        this.lowerAi = lowerAi;
    }

    public void setUpperAi(boolean upperAi) {
        this.upperAi = upperAi;
    }

    public void setLowerAi(boolean lowerAi) {
        this.lowerAi = lowerAi;
    }

    public boolean isUpperAi() {
        return upperAi;
    }

    public boolean isLowerAi() {
        return lowerAi;
    }

    public void setBossChargingSupplier(BooleanSupplier supplier) {
        this.bossChargingSupplier = supplier == null ? () -> false : supplier;
    }

    public void reset() {
        lastUpperDecisionTick = -1L;
    }

    @Override
    public List<Command> poll(WorldView world, long tick) {
        if (world == null) {
            return List.of();
        }
        List<Command> commands = new ArrayList<>(2);

        if (lowerAi) {
            Command lower = decideLower(world);
            if (lower != null) {
                commands.add(lower);
            }
        }

        if (upperAi && isUpperDecisionDue(tick)) {
            Command upper = decideUpper(world);
            if (upper != null) {
                commands.add(upper);
            }
            lastUpperDecisionTick = tick;
        }
        return commands.isEmpty() ? List.of() : List.copyOf(commands);
    }

    private boolean isUpperDecisionDue(long tick) {
        return lastUpperDecisionTick < 0L
                || tick < lastUpperDecisionTick
                || tick - lastUpperDecisionTick >= upperDecisionIntervalTicks;
    }

    private Command decideUpper(WorldView world) {
        List<CardView> hand = world.handCards() == null ? List.of() : world.handCards();
        if (hand.isEmpty() && world.blueDust() < world.nextDrawCost()) {
            return null;
        }

        for (CardView card : hand) {
            if (card.awaitingBranchChoice()) {
                return new Command.SelectBranch(card.slotIndex(), chooseBranchIndex(world, card));
            }
        }

        List<EnemyView> liveEnemies = liveEnemies(world);
        // 1. Boss 蓄力期最高优先打断（优先于合成与普通出牌）
        if (bossChargingSupplier.getAsBoolean() && !liveEnemies.isEmpty()) {
            EnemyView boss = liveEnemies.stream().filter(EnemyView::boss).findFirst().orElse(null);
            if (boss != null) {
                CardView stun = findElementCard(hand, Element.SONIC_STUN);
                if (stun != null) {
                    return castAt(stun, boss.x(), boss.y(), world);
                }
            }
        }

        // 2. 有怪且群聚/Boss 才放共鸣大招，无怪绝不空放
        if (!liveEnemies.isEmpty()
                && world.ultimatePoints() >= ultimatePointsRequired
                && world.blueDust() >= ultimateDustCost
                && (liveEnemies.size() >= 3 || liveEnemies.stream().anyMatch(EnemyView::boss))) {
            return new Command.CastUltimate();
        }

        // 3. 优先合成同级牌
        Command merge = decideMerge(hand);
        if (merge != null) {
            return merge;
        }

        // 4. 有怪才出牌
        Command cast = decideCast(world, hand, liveEnemies);
        if (cast != null) {
            return cast;
        }

        if (hand.size() < maxHandSize && world.blueDust() >= world.nextDrawCost()) {
            return new Command.DrawCard();
        }
        return null;
    }

    private Command decideMerge(List<CardView> hand) {
        for (int i = 0; i < hand.size(); i++) {
            CardView first = hand.get(i);
            if (first.awaitingBranchChoice() || first.level() >= 3) {
                continue;
            }
            for (int j = i + 1; j < hand.size(); j++) {
                CardView second = hand.get(j);
                if (second.awaitingBranchChoice() || second.level() >= 3) {
                    continue;
                }
                if (first.cardDefId() == second.cardDefId()
                        && mergeablePairs.contains(StrategyConfig.pairKey(
                                first.cardDefId(), second.cardDefId()))) {
                    return new Command.MergeCard(first.slotIndex(), second.slotIndex());
                }
            }
        }
        return null;
    }

    private Command decideCast(WorldView world, List<CardView> hand, List<EnemyView> liveEnemies) {
        if (liveEnemies.isEmpty()) {
            return null;
        }
        EnemyView boss = liveEnemies.stream().filter(EnemyView::boss).findFirst().orElse(null);
        if (boss != null) {
            CardView stun = findElementCard(hand, Element.SONIC_STUN);
            if (stun != null) {
                return castAt(stun, boss.x(), boss.y(), world);
            }
        }

        EnemyView shielded = liveEnemies.stream()
                .filter(EnemyView::shielded)
                .findFirst()
                .orElse(null);
        if (shielded != null) {
            CardView heat = findElementCard(hand, Element.PURIFY_HEAT);
            if (heat != null) {
                return castAt(heat, shielded.x(), shielded.y(), world);
            }
        }

        List<EnemyView> cluster = findCluster(liveEnemies);
        if (cluster.size() >= 3) {
            CardView areaCard = findHighestPowerCard(hand, true);
            if (areaCard != null) {
                double centerX = cluster.stream().mapToDouble(EnemyView::x).average().orElse(640.0);
                double centerY = cluster.stream().mapToDouble(EnemyView::y).average().orElse(400.0);
                return castAt(areaCard, centerX, centerY, world);
            }
        }

        CardView singleCard = findHighestPowerCard(hand, false);
        if (singleCard == null) {
            return null;
        }
        EnemyView target = nearestToBeacon(liveEnemies);
        return castAt(singleCard, target.x(), target.y(), world);
    }

    private Command castAt(CardView card, double targetX, double targetY, WorldView world) {
        boolean enchantLower = world.lower() != null && world.lower().active();
        return new Command.CastCard(card.slotIndex(), targetX, targetY, enchantLower);
    }

    private CardView findElementCard(List<CardView> hand, Element element) {
        for (CardView card : hand) {
            if (!card.awaitingBranchChoice() && card.element() == element) {
                return card;
            }
        }
        return null;
    }

    private CardView findHighestPowerCard(List<CardView> hand, boolean areaPreferred) {
        CardView best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (CardView card : hand) {
            if (card.awaitingBranchChoice()) {
                continue;
            }
            CardDef def = cardsById.get(card.cardDefId());
            if (def == null) {
                continue;
            }
            double score = def.powerValue();
            if (areaPreferred && (def.element() == Element.GALE_KNOCKBACK
                    || def.element() == Element.SPORE_SLOW
                    || def.element() == Element.PURIFY_HEAT)) {
                score += 20.0;
            }
            if (score > bestScore) {
                best = card;
                bestScore = score;
            }
        }
        return best;
    }

    private List<EnemyView> findCluster(List<EnemyView> liveEnemies) {
        List<EnemyView> best = List.of();
        for (EnemyView center : liveEnemies) {
            List<EnemyView> cluster = new ArrayList<>();
            for (EnemyView other : liveEnemies) {
                double dx = center.x() - other.x();
                double dy = center.y() - other.y();
                if (dx * dx + dy * dy <= clusterRadius * clusterRadius) {
                    cluster.add(other);
                }
            }
            if (cluster.size() > best.size()) {
                best = List.copyOf(cluster);
            }
        }
        return best.size() >= 3 ? best : List.of();
    }

    private EnemyView nearestToBeacon(List<EnemyView> enemies) {
        EnemyView best = null;
        for (EnemyView enemy : enemies) {
            if (best == null || enemy.x() < best.x()
                    || (enemy.x() == best.x() && enemy.id() < best.id())) {
                best = enemy;
            }
        }
        return best;
    }

    private Command decideLower(WorldView world) {
        PlayerView lower = world.lower();
        if (lower == null || !lower.active() || lower.downed()) {
            return null;
        }
        List<EnemyView> liveEnemies = liveEnemies(world);
        if (liveEnemies.isEmpty()) {
            return null;
        }
        EnemyView target = nearestToPlayer(lower, liveEnemies);
        double dx = target.x() - lower.x();
        double dy = target.y() - lower.y();
        if (Math.abs(dx) <= 95.0 && Math.abs(dy) <= 80.0) {
            return new Command.Attack();
        }
        if (Math.abs(dx) <= 5.0) {
            return null;
        }
        return new Command.Move(dx > 0.0 ? 1 : -1);
    }

    private EnemyView nearestToPlayer(PlayerView lower, List<EnemyView> enemies) {
        EnemyView best = null;
        double bestDistanceSquared = Double.POSITIVE_INFINITY;
        for (EnemyView enemy : enemies) {
            double dx = enemy.x() - lower.x();
            double dy = enemy.y() - lower.y();
            double distanceSquared = dx * dx + dy * dy;
            if (best == null
                    || distanceSquared < bestDistanceSquared
                    || (distanceSquared == bestDistanceSquared && enemy.id() < best.id())) {
                best = enemy;
                bestDistanceSquared = distanceSquared;
            }
        }
        return best;
    }

    private int chooseBranchIndex(WorldView world, CardView card) {
        List<EnemyView> liveEnemies = liveEnemies(world);
        return switch (card.element()) {
            case PURIFY_HEAT -> liveEnemies.stream().anyMatch(EnemyView::shielded) ? 1 : 0;
            case SPORE_SLOW -> liveEnemies.size() >= 3 ? 0 : 1;
            case SONIC_STUN -> liveEnemies.stream().anyMatch(EnemyView::boss) ? 0 : 1;
            case GALE_KNOCKBACK -> world.beaconHp() * 2 < world.beaconMaxHp() ? 1 : 0;
        };
    }

    private static List<EnemyView> liveEnemies(WorldView world) {
        if (world.enemies() == null) {
            return List.of();
        }
        return world.enemies().stream()
                .filter(enemy -> enemy != null && enemy.hp() > 0)
                .toList();
    }
}
