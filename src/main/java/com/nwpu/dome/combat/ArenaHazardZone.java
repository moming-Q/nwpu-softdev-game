package com.nwpu.dome.combat;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.PlayerView;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.BlendMode;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

/**
 * 三关环境差异化数据驱动组件（M3）。
 *
 * <p>所有关键倍率均从 {@link ConfigRepository} 读取，支持 M4 后台热更新后下一局立刻生效：</p>
 * <ul>
 *     <li>1-1 灰井出口：中段固定上升气流区（降低重力，方便起跳空中劈砍闪蛾）；</li>
 *     <li>1-2 玻璃化公路：中后段玻璃化滑面区（冲刺滑行更远，地面绘制角色低透明倒影）；</li>
 *     <li>1-3 潮喉沙渊：周期贴地沙潮波（提前 1.2s 预警，灰纹 &gt;= 70 时再提前 0.35s）。</li>
 * </ul>
 *
 * <p>纯确定性计算（零 {@code Math.random()}、零 {@code System.nanoTime()}），渲染仅用 {@link BlendMode#SRC_OVER}。</p>
 */
public final class ArenaHazardZone {

    public static final String KEY_L1_UPDRAFT_GRAVITY = "hazard.l1_updraft_gravity_scale";
    public static final String KEY_L2_GLASS_DASH = "hazard.l2_glass_dash_scale";
    public static final String KEY_L3_SANDTIDE_INTERVAL = "hazard.l3_sandtide_interval";

    public static final double DEFAULT_UPDRAFT_GRAVITY_SCALE = 0.55;
    public static final double DEFAULT_GLASS_DASH_SCALE = 1.35;
    public static final double DEFAULT_SANDTIDE_INTERVAL = 14.0;

    public static final double UPDRAFT_MIN_X = 520.0;
    public static final double UPDRAFT_MAX_X = 780.0;
    public static final double GLASS_MIN_X = 600.0;
    public static final double GLASS_MAX_X = 1060.0;
    public static final double SANDTIDE_WARNING_SECONDS = 1.2;
    public static final double ASH_SYMBIOSIS_EARLY_WARN_BONUS = 0.35;
    private static final int ASH_SYMBIOSIS_THRESHOLD = 70;
    private static final double GROUND_Y = 510.0;

    // 预缓存颜色与字体（零每帧堆分配）
    private static final Color UPDRAFT_BG = Color.rgb(122, 186, 198, 0.10);
    private static final Color UPDRAFT_LINE = Color.rgb(168, 232, 238, 0.42);
    private static final Color UPDRAFT_VENT = Color.rgb(102, 224, 208, 0.55);

    private static final Color GLASS_SURFACE = Color.rgb(196, 228, 255, 0.22);
    private static final Color GLASS_STREAK = Color.rgb(232, 246, 255, 0.48);
    private static final Color GLASS_REFLECT_BODY = Color.rgb(180, 226, 255, 0.22);
    private static final Color GLASS_REFLECT_VISOR = Color.rgb(126, 249, 255, 0.22);

    private static final Color SAND_WARN_FILL = Color.rgb(229, 50, 75, 0.20);
    private static final Color SAND_WARN_BORDER = Color.rgb(229, 50, 75, 0.88);
    private static final Color SAND_WARN_TEXT = Color.web("#FFD166");
    private static final Color LABEL_INK = Color.rgb(14, 32, 41, 0.90);
    private static final Color LABEL_LIGHT = Color.rgb(228, 244, 250, 0.94);

    private static final Font FONT_LABEL = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 11.5);
    private static final Font FONT_WARN = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 13);

    private final int levelId;
    private final double updraftGravityScale;
    private final double glassDashScale;
    private final double sandtideInterval;

    private double elapsedInCycle;
    private boolean sandtideWarningActive;
    private double sandtideWarningProgress;
    private int sandtideTriggeredCount;
    private com.nwpu.dome.engine.AssetManager assetManager;

    public ArenaHazardZone(int levelId, ConfigRepository config) {
        this.levelId = levelId;
        this.updraftGravityScale = parsePositiveDouble(
                config, KEY_L1_UPDRAFT_GRAVITY, DEFAULT_UPDRAFT_GRAVITY_SCALE, 0.15, 2.0);
        this.glassDashScale = parsePositiveDouble(
                config, KEY_L2_GLASS_DASH, DEFAULT_GLASS_DASH_SCALE, 0.5, 3.0);
        this.sandtideInterval = parsePositiveDouble(
                config, KEY_L3_SANDTIDE_INTERVAL, DEFAULT_SANDTIDE_INTERVAL, 2.0, 60.0);
    }

    private static double parsePositiveDouble(ConfigRepository config,
                                              String key,
                                              double fallback,
                                              double min,
                                              double max) {
        if (config == null) {
            return fallback;
        }
        String raw = config.getConfigValue(key, Double.toString(fallback));
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            double value = Double.parseDouble(raw.trim());
            if (!Double.isFinite(value) || value <= 0.0) {
                return fallback;
            }
            return Math.max(min, Math.min(max, value));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    public void setAssetManager(com.nwpu.dome.engine.AssetManager assetManager) {
        this.assetManager = assetManager;
    }

    public int getLevelId() {
        return levelId;
    }

    public double getUpdraftGravityScale() {
        return updraftGravityScale;
    }

    public double getGlassDashScale() {
        return glassDashScale;
    }

    public double getSandtideInterval() {
        return sandtideInterval;
    }

    public boolean isInUpdraftZone(double x) {
        return levelId == 1 && x >= UPDRAFT_MIN_X && x <= UPDRAFT_MAX_X;
    }

    public boolean isInGlassZone(double x) {
        return levelId == 2 && x >= GLASS_MIN_X && x <= GLASS_MAX_X;
    }

    /** 返回指定横坐标处的重力缩放系数（1-1 上升气流区内返回配置值，其余为 1.0）。 */
    public double gravityScaleAt(double x) {
        return isInUpdraftZone(x) ? updraftGravityScale : 1.0;
    }

    /** 返回指定横坐标处的冲刺速度缩放系数（1-2 玻璃滑面区内返回配置值，其余为 1.0）。 */
    public double dashSpeedScaleAt(double x) {
        return isInGlassZone(x) ? glassDashScale : 1.0;
    }

    /**
     * 推进 1-3 沙潮波周期计时；预警结束需发射贴地沙潮波时返回 {@code true}。
     */
    public boolean update(double dt, int ashMark) {
        if (levelId != 3 || !Double.isFinite(dt) || dt <= 0.0) {
            sandtideWarningActive = false;
            sandtideWarningProgress = 0.0;
            return false;
        }
        elapsedInCycle += dt;
        double warnWindow = SANDTIDE_WARNING_SECONDS
                + (ashMark >= ASH_SYMBIOSIS_THRESHOLD ? ASH_SYMBIOSIS_EARLY_WARN_BONUS : 0.0);
        warnWindow = Math.min(warnWindow, sandtideInterval * 0.85);
        double warnStart = sandtideInterval - warnWindow;

        if (elapsedInCycle >= sandtideInterval) {
            elapsedInCycle -= sandtideInterval;
            sandtideWarningActive = false;
            sandtideWarningProgress = 0.0;
            sandtideTriggeredCount++;
            return true;
        }
        if (elapsedInCycle >= warnStart) {
            sandtideWarningActive = true;
            sandtideWarningProgress = Math.max(0.0, Math.min(1.0, (elapsedInCycle - warnStart) / warnWindow));
        } else {
            sandtideWarningActive = false;
            sandtideWarningProgress = 0.0;
        }
        return false;
    }

    public boolean isSandtideWarningActive() {
        return sandtideWarningActive;
    }

    public double getSandtideWarningProgress() {
        return sandtideWarningProgress;
    }

    public double getElapsedInCycle() {
        return elapsedInCycle;
    }

    public int getSandtideTriggeredCount() {
        return sandtideTriggeredCount;
    }

    public void reset() {
        elapsedInCycle = 0.0;
        sandtideWarningActive = false;
        sandtideWarningProgress = 0.0;
        sandtideTriggeredCount = 0;
    }

    /** 纯 Canvas SRC_OVER 渲染当前关卡环境区域特效与预警。 */
    public void render(GraphicsContext g, PlayerView lower, double elapsedSeconds) {
        if (g == null) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);

        if (levelId == 1) {
            renderUpdraftZone(g, elapsedSeconds);
        } else if (levelId == 2) {
            renderGlassZone(g, lower, elapsedSeconds);
        } else if (levelId == 3 && sandtideWarningActive) {
            renderSandtideWarning(g, elapsedSeconds);
        }
        g.restore();
    }

    private void renderUpdraftZone(GraphicsContext g, double elapsedSeconds) {
        double w = UPDRAFT_MAX_X - UPDRAFT_MIN_X;
        g.setFill(UPDRAFT_BG);
        g.fillRect(UPDRAFT_MIN_X, 270.0, w, 258.0);

        // 地面贴地处轻叠低透明缓慢旋转的 512px 风旋涡贴图（纯 SRC_OVER）
        if (assetManager != null) {
            javafx.scene.image.Image vortex = assetManager
                    .getImage(com.nwpu.dome.engine.VfxFlipbookEngine.VFX_WIND_VORTEX).orElse(null);
            if (vortex != null) {
                g.save();
                g.translate((UPDRAFT_MIN_X + UPDRAFT_MAX_X) * 0.5, 514.0);
                g.scale(1.25, 0.24);
                g.rotate((elapsedSeconds * 42.0) % 360.0);
                g.setGlobalAlpha(0.24);
                g.drawImage(vortex, -110.0, -110.0, 220.0, 220.0);
                g.restore();
            }
        }

        // 8 条确定性上升气流流线（已移除底部生硬青色实心横条）
        g.setStroke(UPDRAFT_LINE);
        g.setLineWidth(1.8);
        for (int i = 0; i < 8; i++) {
            double lx = UPDRAFT_MIN_X + 20.0 + i * ((w - 40.0) / 7.0);
            double phase = (elapsedSeconds * 1.15 + i * 0.23) % 1.0;
            double bottomY = 516.0 - phase * 220.0;
            double topY = bottomY - 38.0;
            double alpha = Math.sin(phase * Math.PI);
            g.setGlobalAlpha(alpha * 0.65);
            g.strokeLine(lx, bottomY, lx + Math.sin(elapsedSeconds * 3.0 + i) * 6.0, topY);
        }
        g.setGlobalAlpha(1.0);
        // 提示标签开场显示 3.0s，随后 0.8s 柔和淡出，不再常驻屏幕正中
        double labelAlpha = computeIntroLabelAlpha(elapsedSeconds);
        if (labelAlpha > 0.01) {
            g.setGlobalAlpha(labelAlpha);
            drawOutlinedLabel(g, "上升气流区 · 起跳滞空对空", (UPDRAFT_MIN_X + UPDRAFT_MAX_X) * 0.5, 286.0, FONT_LABEL, LABEL_LIGHT);
            g.setGlobalAlpha(1.0);
        }
    }

    private void renderGlassZone(GraphicsContext g, PlayerView lower) {
        renderGlassZone(g, lower, 0.0);
    }

    private void renderGlassZone(GraphicsContext g, PlayerView lower, double elapsedSeconds) {
        double w = GLASS_MAX_X - GLASS_MIN_X;
        g.setFill(GLASS_SURFACE);
        g.fillRect(GLASS_MIN_X, 514.0, w, 20.0);

        g.setStroke(GLASS_STREAK);
        g.setLineWidth(1.6);
        for (double sx = GLASS_MIN_X + 18.0; sx < GLASS_MAX_X - 30.0; sx += 72.0) {
            g.strokeLine(sx, 530.0, sx + 38.0, 516.0);
        }

        // 阿锈位于玻璃化公路上时，在地面线下方绘制柔和冷青渐变倒影（告别旧版硬方块倒影）
        if (lower != null && lower.active() && !lower.downed() && isInGlassZone(lower.x())) {
            double airLift = Math.max(0.0, GROUND_Y - lower.y());
            double fade = Math.max(0.28, 1.0 - airLift / 220.0);
            double rx = lower.x();
            double ry = GROUND_Y + 24.0;
            g.setGlobalAlpha(0.32 * fade);
            g.setFill(GLASS_REFLECT_BODY);
            g.fillOval(rx - 28.0 * fade, ry - 4.0, 56.0 * fade, 16.0);
            g.fillOval(rx - 18.0 * fade, ry + 8.0, 36.0 * fade, 24.0 * fade);
            g.setFill(GLASS_REFLECT_VISOR);
            g.fillOval(rx - 9.0, ry + 2.0, 18.0, 5.0);
            g.setGlobalAlpha(1.0);
        }
        double labelAlpha = computeIntroLabelAlpha(elapsedSeconds);
        if (labelAlpha > 0.01) {
            g.setGlobalAlpha(labelAlpha);
            drawOutlinedLabel(g, "玻璃化滑面 · 冲刺滑行 +35%", (GLASS_MIN_X + GLASS_MAX_X) * 0.5, 472.0, FONT_LABEL, LABEL_LIGHT);
            g.setGlobalAlpha(1.0);
        }
    }

    private static double computeIntroLabelAlpha(double elapsedSeconds) {
        if (elapsedSeconds <= 3.0) {
            return 1.0;
        }
        if (elapsedSeconds >= 3.8) {
            return 0.0;
        }
        return (3.8 - elapsedSeconds) / 0.8;
    }

    private void renderSandtideWarning(GraphicsContext g, double elapsedSeconds) {
        double pulse = 0.55 + 0.45 * Math.sin(elapsedSeconds * 16.0);
        g.setFill(SAND_WARN_FILL);
        g.setGlobalAlpha(0.45 + 0.45 * pulse);
        g.fillRect(240.0, 492.0, 1020.0, 32.0);
        g.setGlobalAlpha(1.0);
        g.setStroke(SAND_WARN_BORDER);
        g.setLineWidth(2.2);
        g.strokeRect(240.0, 492.0, 1020.0, 32.0);

        // 右向左预警推进线
        double progressX = 1260.0 - 1020.0 * sandtideWarningProgress;
        g.setLineWidth(3.0);
        g.strokeLine(progressX, 488.0, progressX, 528.0);

        drawOutlinedLabel(g, "沙潮来袭 · 准备跳跃!", 750.0, 484.0, FONT_WARN, SAND_WARN_TEXT);
    }

    private static void drawOutlinedLabel(GraphicsContext g, String text, double x, double y,
                                          Font font, Color fill) {
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(font);
        g.setStroke(LABEL_INK);
        g.setLineWidth(3.4);
        g.strokeText(text, x, y);
        g.setFill(fill);
        g.fillText(text, x, y);
    }
}
