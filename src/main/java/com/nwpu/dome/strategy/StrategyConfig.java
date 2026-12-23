package com.nwpu.dome.strategy;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.Element;

import java.util.Locale;

/**
 * M2 内部配置读取工具。
 *
 * <p>M2 不修改 {@link ConfigRepository}，所有数值都通过其 {@code getConfigValue}
 * 读取；配置缺失或格式错误时使用调用方给出的默认值，保证测试与 M2 独立开发
 * 不受 M4 数据库进度影响。</p>
 */
final class StrategyConfig {

    private StrategyConfig() {
    }

    static int intValue(ConfigRepository config, String key, int defaultValue) {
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

    static double doubleValue(ConfigRepository config, String key, double defaultValue) {
        String raw = config.getConfigValue(key, Double.toString(defaultValue));
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        try {
            double parsed = Double.parseDouble(raw.trim());
            return Double.isFinite(parsed) ? parsed : defaultValue;
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    static Element elementValue(ConfigRepository config, String key, Element defaultValue) {
        String raw = config.getConfigValue(key, defaultValue.name());
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        try {
            return Element.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return defaultValue;
        }
    }

    /** 把卡牌 A/B 两个 id 组合成一个无碰撞的配对键，供合成配方与 AI 共用。 */
    static long pairKey(int cardAId, int cardBId) {
        return ((long) cardAId << Integer.SIZE) ^ (cardBId & 0xFFFFFFFFL);
    }
}
