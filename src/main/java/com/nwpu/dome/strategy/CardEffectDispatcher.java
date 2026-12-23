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

    private final EventBus eventBus;
    private final ConfigRepository config;

    public CardEffectDispatcher(EventBus eventBus, ConfigRepository config) {
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus 不能为空");
        this.config = Objects.requireNonNull(config, "config 不能为空");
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
                Math.max(0, (int) Math.round(card.powerValue())),
                card.element(),
                card.faction(),
                Math.max(0.0, card.durationSeconds())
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

    private double radiusFor(CardDef card) {
        String effectKey = "card.radius." + card.effectType();
        String elementKey = "card.radius." + card.element().name();

        double override = parsePositive(config.getConfigValue(effectKey, null));
        if (override <= 0.0) {
            override = parsePositive(config.getConfigValue(elementKey, null));
        }
        if (override > 0.0) {
            return override;
        }
        double base = switch (card.element()) {
            case PURIFY_HEAT -> 150.0;
            case SPORE_SLOW -> 180.0;
            case SONIC_STUN -> 130.0;
            case GALE_KNOCKBACK -> 230.0;
        };
        return base + Math.max(0, card.level() - 1) * 15.0;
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
