package com.nwpu.dome.engine;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameSystem;
import com.nwpu.dome.api.MatchResult;
import com.nwpu.dome.api.WorldView;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * M1 单局对局统计采集器（实现 {@link GameSystem}）。
 *
 * <p><b>职责：</b>
 * <ul>
 *     <li>通过监听 {@link EventBus} 的 {@link GameEvent.EnemyKilled} 事件汇总真实击杀统计
 *         （自动过滤 {@code enemyId < 0} 的演示蓝尘补给事件，保证外键合法）；</li>
 *     <li>在 {@link #handle(Command, WorldView)} 与 {@link #update(double, WorldView)} 中观测手牌快照变化，
 *         无侵入统计每张卡牌的抽取数、施放数与合成次数；</li>
 *     <li>对局结束时调用 {@link #buildMatchResult(BattleWorld, ConfigRepository, long, boolean)}
 *         输出不可变 {@link MatchResult}，供 M4 {@code MatchRecordDao.saveMatch} 单事务落库。</li>
 * </ul>
 * </p>
 *
 * <p><b>设计原因：</b>无需修改 M2 {@code UpperStrategySystem} 或 M3 战斗模块源码，即可通过统一命令与事件管道
 * 收集精确且满足 SQLite {@code PRAGMA foreign_keys = ON} 约束的对局明细。</p>
 *
 * <p><b>答辩怎么讲：</b>“这是连接战斗内核与数据库结算的‘黑匣子记账员’。它在主循环里旁路观测每一条出牌、合成指令和击杀事件，
 * 结束时一键生成带合法外键 ID 的结算单交给 M4 单事务写入 SQLite 的 4 张关联表。”</p>
 */
public final class MatchStatsCollector implements GameSystem {

    private final Map<Integer, MutableCardStat> cardStats = new LinkedHashMap<>();
    private final Map<Integer, MutableEnemyStat> enemyStats = new LinkedHashMap<>();
    private final Map<Integer, Integer> lastHandCardBySlot = new HashMap<>();

    private boolean pendingDrawCapture = false;

    public MatchStatsCollector(EventBus eventBus) {
        if (eventBus != null) {
            eventBus.subscribe(GameEvent.EnemyKilled.class, this::onEnemyKilled);
        }
    }

    private void onEnemyKilled(GameEvent.EnemyKilled event) {
        if (event == null || event.enemyId() < 0 || event.enemyDefId() <= 0) {
            return;
        }
        MutableEnemyStat stat = enemyStats.computeIfAbsent(event.enemyDefId(), ignored -> new MutableEnemyStat());
        stat.killed++;
        if (event.byMelee()) {
            stat.meleeKills++;
        }
    }

    @Override
    public void handle(Command command, WorldView world) {
        if (command == null || world == null) {
            return;
        }
        switch (command) {
            case Command.DrawCard ignored -> {
                snapshotSlots(world);
                pendingDrawCapture = true;
            }
            case Command.CastCard cast -> {
                CardView card = findCard(world, cast.slotIndex());
                if (card != null && !card.awaitingBranchChoice() && card.cardDefId() > 0) {
                    cardStats.computeIfAbsent(card.cardDefId(), ignored -> new MutableCardStat()).castCount++;
                }
            }
            case Command.MergeCard merge -> {
                CardView from = findCard(world, merge.fromSlot());
                CardView to = findCard(world, merge.toSlot());
                if (from != null && to != null
                        && from.slotIndex() != to.slotIndex()
                        && !from.awaitingBranchChoice()
                        && !to.awaitingBranchChoice()
                        && from.cardDefId() == to.cardDefId()
                        && from.level() < 3
                        && from.cardDefId() > 0) {
                    cardStats.computeIfAbsent(from.cardDefId(), ignored -> new MutableCardStat()).merged++;
                }
            }
            default -> {
                // 其他指令不计入卡牌统计
            }
        }
    }

    @Override
    public void update(double dt, WorldView world) {
        if (world == null) {
            return;
        }
        if (pendingDrawCapture) {
            for (CardView card : world.handCards()) {
                if (card == null || card.cardDefId() <= 0) {
                    continue;
                }
                Integer previousCardId = lastHandCardBySlot.get(card.slotIndex());
                if (previousCardId == null || previousCardId != card.cardDefId()) {
                    cardStats.computeIfAbsent(card.cardDefId(), ignored -> new MutableCardStat()).drawn++;
                    break;
                }
            }
            pendingDrawCapture = false;
        }
        snapshotSlots(world);
    }

    /**
     * 基于当前战局快照与配置阈值构建不可变结算单。
     */
    public MatchResult buildMatchResult(BattleWorld world,
                                        ConfigRepository config,
                                        long randomSeed,
                                        boolean victory) {
        Objects.requireNonNull(world, "world 不能为空");
        Objects.requireNonNull(config, "config 不能为空");

        int purifyThreshold = parseIntConfig(config, "ash_mark.purify_ending", 30);
        int symbiosisThreshold = parseIntConfig(config, "ash_mark.symbiosis_ending", 70);
        int finalAsh = Math.max(0, Math.min(100, world.ashMark()));

        MatchResult.EndingBranch branch;
        if (!victory) {
            branch = MatchResult.EndingBranch.DEFEAT;
        } else if (finalAsh <= purifyThreshold) {
            branch = MatchResult.EndingBranch.PURIFY_DAWN;
        } else if (finalAsh >= symbiosisThreshold) {
            branch = MatchResult.EndingBranch.SYMBIOSIS_GATE;
        } else {
            branch = MatchResult.EndingBranch.BALANCED_RETURN;
        }

        Map<Integer, MatchResult.CardStatDelta> cardOut = new LinkedHashMap<>();
        for (Map.Entry<Integer, MutableCardStat> entry : cardStats.entrySet()) {
            MutableCardStat s = entry.getValue();
            cardOut.put(entry.getKey(), new MatchResult.CardStatDelta(s.drawn, s.castCount, s.merged));
        }

        Map<Integer, MatchResult.EnemyStatDelta> enemyOut = new LinkedHashMap<>();
        for (Map.Entry<Integer, MutableEnemyStat> entry : enemyStats.entrySet()) {
            MutableEnemyStat s = entry.getValue();
            enemyOut.put(entry.getKey(), new MatchResult.EnemyStatDelta(s.killed, s.leaked, s.meleeKills));
        }

        double durationSeconds = Math.max(0.0, world.tick() * FixedStepLoop.FIXED_DT);
        return new MatchResult(
                world.getLevelId(),
                randomSeed,
                world.mode(),
                victory,
                branch,
                Math.max(0, world.getScore()),
                Math.max(0, world.beaconHp()),
                finalAsh,
                durationSeconds,
                Map.copyOf(cardOut),
                Map.copyOf(enemyOut)
        );
    }

    private void snapshotSlots(WorldView world) {
        lastHandCardBySlot.clear();
        for (CardView card : world.handCards()) {
            if (card != null && card.cardDefId() > 0) {
                lastHandCardBySlot.put(card.slotIndex(), card.cardDefId());
            }
        }
    }

    private static CardView findCard(WorldView world, int slotIndex) {
        for (CardView card : world.handCards()) {
            if (card != null && card.slotIndex() == slotIndex) {
                return card;
            }
        }
        return null;
    }

    private static int parseIntConfig(ConfigRepository config, String key, int defaultValue) {
        String raw = config.getConfigValue(key, Integer.toString(defaultValue));
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    private static final class MutableCardStat {
        int drawn = 0;
        int castCount = 0;
        int merged = 0;
    }

    private static final class MutableEnemyStat {
        int killed = 0;
        int leaked = 0;
        int meleeKills = 0;
    }
}
