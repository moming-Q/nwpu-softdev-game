package com.nwpu.dome.system;

/**
 * 外部试玩测试版（Playtest Mode）全局模式开关。
 *
 * <p>默认答辩完整版始终为 {@code false}；仅当 JVM 参数显式传入 {@code -Ddome.playtest=true}
 * 或启动参数包含 {@code --playtest} 时启用，屏蔽登录/注册、统计看板、管理后台及开发作弊热键，
 * 提供纯净开箱即用的游戏试玩体验。</p>
 */
public final class PlaytestMode {

    public static final String PROPERTY_KEY = "dome.playtest";
    public static final String CLI_FLAG = "--playtest";
    public static final String BADGE_TEXT = "试玩测试版 v0.6.5";

    private static volatile Boolean testOverride;

    private PlaytestMode() {
    }

    /** 当前是否处于外部纯游玩试玩测试模式。 */
    public static boolean isEnabled() {
        Boolean override = testOverride;
        if (override != null) {
            return override;
        }
        return "true".equalsIgnoreCase(System.getProperty(PROPERTY_KEY, "false").trim());
    }

    /** 供单元测试安全覆写开关（测试结束后必须在 {@code @AfterEach} 调用 {@link #resetFromSystemProperty()}）。 */
    public static void setEnabledForTest(boolean enabled) {
        testOverride = enabled;
    }

    /** 清除测试覆写，恢复从 JVM 系统属性 {@code dome.playtest} 实时读取。 */
    public static void resetFromSystemProperty() {
        testOverride = null;
    }
}
