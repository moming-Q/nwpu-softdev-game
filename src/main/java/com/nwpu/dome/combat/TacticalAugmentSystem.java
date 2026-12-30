package com.nwpu.dome.combat;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 波间/精英【战地增幅 · 三选一】轻量肉鸽词条叠加系统（M3）。
 *
 * <p>零修改冻结 {@code api} 契约与 SQLite 表结构，基于确定性种子随机抽选 3 条不重复词条；
 * 所有词条均支持叠加并实时影响阿锈攻速/伤害/冷却、破绽倍率与双层信标火力。</p>
 */
public final class TacticalAugmentSystem {

    public enum Augment {
        OVERCLOCK_DRILL("过载刃", "阿锈攻速 +22%，近战伤害 +20%"),
        ARC_FINISHER("三段电弧", "第 3 段重斩自动射出穿透电弧剑气"),
        BREAK_MASTER("破绽大师", "破绽暴击倍率 +0.6x"),
        DODGE_SURGE("极闪充能", "冲刺/剑气冷却 -25%，极闪额外 +8 蓝尘"),
        IRON_BASTION("铁壁反震", "弹反冷却 -35%，立刻回 35HP 与信标 15HP"),
        TWIN_BEACON("双联信标炮", "信标自动炮命中额外触发溅射冲击波"),
        TACTICAL_SUPPLY("战术补给", "立刻获得 +32 蓝尘且共鸣点数 +1"),
        EMBER_AEGIS("余烬护盾", "阿锈生命上限 +30 并回满，受击无敌 +30%");

        public final String title;
        public final String description;

        Augment(String title, String description) {
            this.title = title;
            this.description = description;
        }
    }

    private final Random random;
    private final Map<Augment, Integer> acquired = new EnumMap<>(Augment.class);
    private List<Augment> pendingOptions = List.of();
    private String triggerTitle = "";
    /** 本次三选一是否已经使用过“换一批”机会（每次弹窗仅一次）。 */
    private boolean rerollUsed = false;

    public TacticalAugmentSystem(long seed) {
        this.random = new Random(seed ^ 0xA063E27L);
    }

    /** 若当前无待选词条，则使用确定性随机抽取 3 个不重复增幅项弹出选择。 */
    public boolean offerChoices(String title) {
        if (!pendingOptions.isEmpty()) {
            return false;
        }
        this.pendingOptions = pickChoices(List.of());
        this.triggerTitle = title == null || title.isBlank() ? "战地增幅 · 三选一" : title;
        this.rerollUsed = false;
        return true;
    }

    /**
     * 消耗本弹窗唯一一次“换一批”机会，重新抽取 3 个与当前选项不同的增幅项。
     *
     * @return true 表示成功换牌；无待选、已换过或候选池不足时返回 false
     */
    public boolean rerollChoices() {
        if (pendingOptions.isEmpty() || rerollUsed) {
            return false;
        }
        List<Augment> replacement = pickChoices(pendingOptions);
        if (replacement.size() < Math.min(3, Augment.values().length)) {
            return false;
        }
        this.pendingOptions = replacement;
        this.rerollUsed = true;
        return true;
    }

    public boolean canReroll() {
        return !pendingOptions.isEmpty() && !rerollUsed;
    }

    public boolean isRerollUsed() {
        return rerollUsed;
    }

    private List<Augment> pickChoices(List<Augment> excluded) {
        Augment[] all = Augment.values();
        List<Augment> pool = new ArrayList<>(all.length);
        for (Augment a : all) {
            if (excluded == null || !excluded.contains(a)) {
                pool.add(a);
            }
        }
        if (pool.size() < 3) {
            // 极端情况下（配置词条不足）退化为全池抽取，保证三选一仍可继续
            pool.clear();
            for (Augment a : all) {
                pool.add(a);
            }
        }
        List<Augment> picked = new ArrayList<>(3);
        while (picked.size() < 3 && !pool.isEmpty()) {
            int idx = random.nextInt(pool.size());
            picked.add(pool.remove(idx));
        }
        return List.copyOf(picked);
    }

    public boolean hasPendingChoice() {
        return !pendingOptions.isEmpty();
    }

    public List<Augment> getPendingOptions() {
        return pendingOptions;
    }

    public String getTriggerTitle() {
        return triggerTitle;
    }

    /** 选择指定索引词条并累加到已获得清单，返回被选中的词条；非法索引返回 {@code null}。 */
    public Augment choose(int index) {
        if (index < 0 || index >= pendingOptions.size()) {
            return null;
        }
        Augment chosen = pendingOptions.get(index);
        acquired.merge(chosen, 1, Integer::sum);
        pendingOptions = List.of();
        triggerTitle = "";
        return chosen;
    }

    public int countOf(Augment augment) {
        return augment == null ? 0 : acquired.getOrDefault(augment, 0);
    }

    public List<Augment> getAcquiredAugments() {
        List<Augment> list = new ArrayList<>();
        for (Map.Entry<Augment, Integer> e : acquired.entrySet()) {
            for (int i = 0; i < e.getValue(); i++) {
                list.add(e.getKey());
            }
        }
        return List.copyOf(list);
    }

    public double getMeleeDamageMultiplier() {
        return 1.0 + countOf(Augment.OVERCLOCK_DRILL) * 0.20;
    }

    public double getAttackCooldownScale() {
        return Math.pow(0.78, countOf(Augment.OVERCLOCK_DRILL));
    }

    public double getBreakMultiplierBonus() {
        return countOf(Augment.BREAK_MASTER) * 0.60;
    }

    public double getSkillCooldownScale() {
        return Math.pow(0.75, countOf(Augment.DODGE_SURGE));
    }

    public int getPerfectDodgeBonusDust() {
        return countOf(Augment.DODGE_SURGE) * 8;
    }

    public double getParryCooldownScale() {
        return Math.pow(0.65, countOf(Augment.IRON_BASTION));
    }

    public double getHurtInvulnScale() {
        return 1.0 + countOf(Augment.EMBER_AEGIS) * 0.30;
    }

    public int getMaxHpBonus() {
        return countOf(Augment.EMBER_AEGIS) * 30;
    }

    public boolean hasArcFinisher() {
        return countOf(Augment.ARC_FINISHER) > 0;
    }

    public boolean hasTwinBeacon() {
        return countOf(Augment.TWIN_BEACON) > 0;
    }
}
