package com.nwpu.dome.strategy;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.MatchResult;

import java.util.Objects;

/**
 * M2 灰纹值、共鸣大招、抑制剂与结局倾向状态机。
 *
 * <p>灰纹值范围 0–100：白垩净化牌通常为负增量，苔庭共生牌通常为正增量；
 * 抑制剂提供一次性的降温。灰纹值同时决定通关后的叙事结局分支。</p>
 *
 * <p>共鸣大招条件：大招点数达到配置值且当前蓝尘不少于配置消耗。
 * 本类只负责点数与条件判断，蓝尘的扣除由 {@code UpperStrategySystem} 统一执行。</p>
 */
public final class AshMarkAndUltimateSystem {

    private final EventBus eventBus;

    private final int initialAshMark;
    private final int purifyThreshold;
    private final int symbiosisThreshold;
    private int ultimatePointsRequired;
    private int ultimateDustCost;
    private final int initialSuppressorCount;
    private final int suppressorAshReduction;

    private int ashMark;
    private int ultimatePoints;
    private int suppressorCount;

    public AshMarkAndUltimateSystem(ConfigRepository config, EventBus eventBus) {
        Objects.requireNonNull(config, "config 不能为空");
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus 不能为空");

        this.initialAshMark = clamp(StrategyConfig.intValue(config, "ash_mark.initial", 35));
        this.purifyThreshold = clamp(StrategyConfig.intValue(config, "ash_mark.purify_ending", 30));
        this.symbiosisThreshold = clamp(StrategyConfig.intValue(config, "ash_mark.symbiosis_ending", 70));
        this.ultimatePointsRequired = Math.max(1,
                StrategyConfig.intValue(config, "ultimate.points_required", 3));
        this.ultimateDustCost = Math.max(0,
                StrategyConfig.intValue(config, "ultimate.dust_cost", 40));
        this.initialSuppressorCount = Math.max(0,
                StrategyConfig.intValue(config, "suppressor.initial_count", 2));
        this.suppressorAshReduction = Math.max(0,
                StrategyConfig.intValue(config, "suppressor.ash_reduce", 15));

        this.ashMark = initialAshMark;
        this.suppressorCount = initialSuppressorCount;
    }

    /**
     * 修改灰纹值，自动钳制在 0–100 并发布 {@link GameEvent.AshMarkChanged}。
     */
    public int addAshMark(int delta, EcologyFaction sourceFaction) {
        int oldValue = ashMark;
        int newValue = clamp(oldValue + delta);
        ashMark = newValue;
        if (newValue != oldValue) {
            eventBus.publish(new GameEvent.AshMarkChanged(oldValue, newValue, sourceFaction));
        }
        return newValue;
    }

    /** 增加大招点数（严格钳制上限为 {@code ultimatePointsRequired}）；合成一次牌调用 {@code addUltimatePoints(1)}。 */
    public void addUltimatePoints(int delta) {
        if (delta == 0) {
            return;
        }
        ultimatePoints = Math.max(0, Math.min(ultimatePointsRequired, ultimatePoints + delta));
    }

    public int ashMark() {
        return ashMark;
    }

    public int ultimatePoints() {
        return ultimatePoints;
    }

    public int suppressorCount() {
        return suppressorCount;
    }

    public int ultimatePointsRequired() {
        return ultimatePointsRequired;
    }

    public int ultimateDustCost() {
        return ultimateDustCost;
    }

    /** 运行期动态覆盖共鸣大招所需点数与蓝尘（供进阶实战节奏配置使用）。 */
    public void setUltimateRequirements(int pointsRequired, int dustCost) {
        this.ultimatePointsRequired = Math.max(1, pointsRequired);
        this.ultimateDustCost = Math.max(0, dustCost);
        this.ultimatePoints = Math.min(this.ultimatePoints, this.ultimatePointsRequired);
    }

    public int purifyThreshold() {
        return purifyThreshold;
    }

    public int symbiosisThreshold() {
        return symbiosisThreshold;
    }

    public boolean canCastUltimate(int blueDust) {
        return ultimatePoints >= ultimatePointsRequired && blueDust >= ultimateDustCost;
    }

    /**
     * 扣除一次共鸣大招的点数。调用方应在广播大招效果前确认蓝尘足够。
     *
     * @return true 表示成功扣除；false 表示点数不足
     */
    public boolean consumeUltimatePoints() {
        if (ultimatePoints < ultimatePointsRequired) {
            return false;
        }
        ultimatePoints = 0;
        return true;
    }

    /**
     * 消耗一枚抑制剂降温。
     *
     * @return true 表示成功使用；false 表示已经没有抑制剂
     */
    public boolean useSuppressor() {
        if (suppressorCount <= 0) {
            return false;
        }
        suppressorCount--;
        addAshMark(-suppressorAshReduction, EcologyFaction.NEUTRAL);
        return true;
    }

    /**
     * 根据胜负与当前灰纹值判定结局倾向。阈值默认为 30 / 70。
     */
    public MatchResult.EndingBranch resolveEnding(boolean victory) {
        if (!victory) {
            return MatchResult.EndingBranch.DEFEAT;
        }
        if (ashMark <= purifyThreshold) {
            return MatchResult.EndingBranch.PURIFY_DAWN;
        }
        if (ashMark >= symbiosisThreshold) {
            return MatchResult.EndingBranch.SYMBIOSIS_GATE;
        }
        return MatchResult.EndingBranch.BALANCED_RETURN;
    }

    /** 重开一局，把手牌资源恢复到初始配置。 */
    public void reset() {
        ashMark = initialAshMark;
        ultimatePoints = 0;
        suppressorCount = initialSuppressorCount;
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(100, value));
    }
}
