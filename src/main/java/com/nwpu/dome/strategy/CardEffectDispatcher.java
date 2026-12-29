package com.nwpu.dome.strategy;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.ConfigRepository.CardDef;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;

import java.util.Objects;

/**
 * M2 上层卡牌与下层附魔的事件发送器。
 *
 * <p>本类不持有敌人或玩家实体，也不直接扣血；它只把卡牌的战术意图翻译为
 * {@link GameEvent.AreaEffectRequest} / {@link GameEvent.WeaponEnchanted}
 * 发布给 M3 结算，遵守“状态单主人”原则。</p>
 */
public final class CardEffectDispatcher {

    private static final double ULTIMATE_CENTER_X = 640.0;
    private static final double ULTIMATE_CENTER_Y = 360.0;

    /** v0.6 实战质变台阶倍率：L2 = 2.2x L1 伤害/+45px/1.35x控场；L3 >= 4.6x L1 伤害/+95px/1.65x控场。 */
    public static final double ENHANCED_L2_DAMAGE_MULT = 2.2;
    public static final double ENHANCED_L3_DAMAGE_MULT = 4.6;
    public static final double ENHANCED_L2_RADIUS_BONUS = 45.0;
    public static final double ENHANCED_L3_RADIUS_BONUS = 95.0;
    public static final double ENHANCED_L2_DURATION_MULT = 1.35;
    public static final double ENHANCED_L3_DURATION_MULT = 1.65;

    private final EventBus eventBus;
    private final ConfigRepository config;
    private boolean enhancedCombatMode;
    private double cardDamageMultiplier = 1.0;

    public CardEffectDispatcher(EventBus eventBus, ConfigRepository config) {
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus 不能为空");
        this.config = Objects.requireNonNull(config, "config 不能为空");
    }

    /** 开启/关闭 v0.6 实战三阶数值质变倍率（默认 false 保持旧单测 100% 兼容）。 */
    public void setEnhancedCombatMode(boolean enabled) {
        this.enhancedCombatMode = enabled;
    }

    public boolean isEnhancedCombatMode() {
        return enhancedCombatMode;
    }

    /** 设置纯策略模式等专属卡牌伤害倍率（默认 1.0，绝不污染双层同控）。 */
    public void setCardDamageMultiplier(double multiplier) {
        if (Double.isFinite(multiplier) && multiplier > 0.0) {
            this.cardDamageMultiplier = multiplier;
        }
    }

    public double getCardDamageMultiplier() {
        return cardDamageMultiplier;
    }

    /**
     * 施放一张已从手牌取出的卡牌。
     *
     * @param card          卡牌配置
     * @param centerX       目标中心 x
     * @param centerY       目标中心 y
     * @param enchantLower  是否同时附魔下层近战先锋
     * @param lowerActive   当前下层先锋是否激活
     */
    public void dispatchCard(CardDef card,
                             double centerX,
                             double centerY,
                             boolean enchantLower,
                             boolean lowerActive) {
        Objects.requireNonNull(card, "card 不能为空");

        eventBus.publish(new GameEvent.AreaEffectRequest(
                centerX,
                centerY,
                radiusFor(card),
                effectiveDamageFor(card),
                card.element(),
                card.faction(),
                effectiveDurationFor(card)
        ));

        if (enchantLower && lowerActive) {
            double enchantSeconds = StrategyConfig.doubleValue(config, "enchant.duration_seconds", 6.0);
            eventBus.publish(new GameEvent.WeaponEnchanted(
                    card.element(),
                    card.faction(),
                    Math.max(0.0, enchantSeconds)
            ));
        }
    }

    /**
     * 释放共鸣大招：全屏声波爆发。具体伤害与状态由 M3 根据事件结算。
     */
    public void dispatchUltimate() {
        Element element = StrategyConfig.elementValue(config, "ultimate.element", Element.SONIC_STUN);
        int damage = Math.max(0, StrategyConfig.intValue(config, "ultimate.damage", 160));
        double radius = Math.max(1.0, StrategyConfig.doubleValue(config, "ultimate.radius", 2000.0));
        double statusSeconds = Math.max(0.0,
                StrategyConfig.doubleValue(config, "ultimate.status_seconds", 2.0));

        eventBus.publish(new GameEvent.AreaEffectRequest(
                ULTIMATE_CENTER_X,
                ULTIMATE_CENTER_Y,
                radius,
                damage,
                element,
                EcologyFaction.NEUTRAL,
                statusSeconds
        ));
    }

    /** 返回元素对应的 L1 基础法术半径。 */
    public static double baseRadiusFor(Element element) {
        if (element == null) {
            return 150.0;
        }
        return switch (element) {
            case PURIFY_HEAT -> 150.0;
            case SPORE_SLOW -> 180.0;
            case SONIC_STUN -> 130.0;
            case GALE_KNOCKBACK -> 230.0;
        };
    }

    /** 按元素与等级计算静态有效法术半径（供瞄准圈与图鉴与结算保持 100% 一致）。 */
    public static double resolveEffectiveRadius(Element element, int level, boolean enhancedMode) {
        double base = baseRadiusFor(element);
        if (!enhancedMode) {
            return base + Math.max(0, level - 1) * 15.0;
        }
        if (level >= 3) {
            return base + ENHANCED_L3_RADIUS_BONUS;
        }
        if (level == 2) {
            return base + ENHANCED_L2_RADIUS_BONUS;
        }
        return base;
    }

    /** 根据当前开关计算单张卡的有效范围半径。 */
    public double radiusFor(CardDef card) {
        String effectKey = "card.radius." + card.effectType();
        String elementKey = "card.radius." + card.element().name();

        double override = parsePositive(config.getConfigValue(effectKey, null));
        if (override <= 0.0) {
            override = parsePositive(config.getConfigValue(elementKey, null));
        }
        if (override > 0.0) {
            return override;
        }
        return resolveEffectiveRadius(card.element(), card.level(), enhancedCombatMode);
    }

    /** 计算单张卡的有效伤害（关闭实战模式时严格等于原配置值；开启后 L2=2.2x、L3>=4.6x L1 基准，再乘纯策略倍率）。 */
    public int effectiveDamageFor(CardDef card) {
        if (card == null) {
            return 0;
        }
        double raw;
        if (!enhancedCombatMode || card.level() <= 1) {
            raw = Math.max(0.0, card.powerValue());
        } else {
            CardDef l1Base = findLevelOneBaseline(card.element());
            double l1Power = l1Base != null && l1Base.powerValue() > 0.0
                    ? l1Base.powerValue()
                    : defaultL1Power(card.element());
            if (card.level() == 2) {
                raw = Math.max(card.powerValue(), l1Power * ENHANCED_L2_DAMAGE_MULT);
            } else {
                double branchRatio = card.powerValue() / Math.max(1.0, l1Power);
                double l3Mult = ENHANCED_L3_DAMAGE_MULT + Math.max(0.0, branchRatio - 2.6) * 0.6;
                raw = Math.max(card.powerValue(), l1Power * l3Mult);
            }
        }
        return Math.max(0, (int) Math.round(raw * cardDamageMultiplier));
    }

    /** 计算单张卡的有效控场时长（开启实战模式后 L2 >= 1.35x L1、L3 >= 1.65x L1）。 */
    public double effectiveDurationFor(CardDef card) {
        if (card == null) {
            return 0.0;
        }
        double baseDur = Math.max(0.0, card.durationSeconds());
        if (!enhancedCombatMode || card.level() <= 1) {
            return baseDur;
        }
        CardDef l1Base = findLevelOneBaseline(card.element());
        double l1Dur = l1Base != null && l1Base.durationSeconds() > 0.0 ? l1Base.durationSeconds() : baseDur;
        double mult = card.level() >= 3 ? ENHANCED_L3_DURATION_MULT : ENHANCED_L2_DURATION_MULT;
        return Math.max(baseDur, l1Dur * mult);
    }

    private CardDef findLevelOneBaseline(Element element) {
        if (element == null || config.loadCards() == null) {
            return null;
        }
        for (CardDef def : config.loadCards()) {
            if (def != null && def.element() == element && def.level() == 1) {
                return def;
            }
        }
        return null;
    }

    private static double defaultL1Power(Element element) {
        if (element == null) {
            return 40.0;
        }
        return switch (element) {
            case PURIFY_HEAT -> 55.0;
            case SPORE_SLOW -> 30.0;
            case SONIC_STUN -> 42.0;
            case GALE_KNOCKBACK -> 38.0;
        };
    }

    private static double parsePositive(String raw) {
        if (raw == null || raw.isBlank()) {
            return -1.0;
        }
        try {
            double parsed = Double.parseDouble(raw.trim());
            return Double.isFinite(parsed) && parsed > 0.0 ? parsed : -1.0;
        } catch (NumberFormatException ignored) {
            return -1.0;
        }
    }
}
