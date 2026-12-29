package com.nwpu.dome.engine;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.BlendMode;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;

import java.util.Optional;

/**
 * 2D 漫撕风「三层视差动态拼接」大招 Cut-in 特写动画层（0.65 秒，60 FPS 零视频解码）。
 *
 * <p><b>三层视差构图（全量纯 {@link BlendMode#SRC_OVER}，零 {@code setEffect}，零系统字体大字）：</b>
 * <ul>
 *     <li><b>底层</b>：{@code ui/cutin_banner_bg.png} 漫撕风斜切横幅（宽 1360px 延出 1280 屏外绝不露断口，
 *     {@code 0.00~0.11s} 自右侧快速横向切入展开）。</li>
 *     <li><b>中层</b>：{@code sprites/pioneer_07_cutin.png} 07 二次元漫撕半身立绘破框（靠左 {@code x≈80..460}，
 *     {@code dx: -90 → 0} 滑入刹车并轻微推进 {@code 1.00 → 1.05}，银发与星盘法球破框探出横幅上边缘）。</li>
 *     <li><b>顶层</b>：三主题刀锋艺术字（{@code ui/cutin_title_{purify,beacon,moss}.png}，居中于右侧
 *     {@code x=520..1160}，{@code dx: +110 → 0} 反向高速切入并轻微过冲回弹，与左侧 07 形成对冲构图）。</li>
 * </ul>
 * {@code 0.48s} 精确触发一次 {@code onImpact} 结算回调（衔接全屏 {@code vfx_ult_*} 主特效）并叠加 2 帧纯白闪帧；
 * {@code 0.48~0.65s} 三层视差微扩退场。
 * </p>
 */
public final class P5CutInOverlay {

    /** 固定逻辑画布宽度（1280×720）。 */
    public static final double LOGICAL_WIDTH = 1280.0;
    /** 固定逻辑画布高度（1280×720）。 */
    public static final double LOGICAL_HEIGHT = 720.0;

    /** 特写总时长（秒）。 */
    public static final double TOTAL_DURATION = 0.65;
    /** 冻结世界逻辑时钟的持续时长（秒）。 */
    public static final double WORLD_FREEZE_DURATION = 0.55;
    /** 触发 {@code onImpact} 爆发结算回调的精确时刻（秒）。 */
    public static final double IMPACT_TIME = 0.48;
    /** 2 帧纯白闪帧结束时刻（约 0.48 + 2/60 秒）。 */
    public static final double FLASH_END_TIME = 0.513;

    /** 兼容既有单测的几何标定常量。 */
    public static final double BANNER_HALF_HEIGHT = 162.0;
    public static final double PORTRAIT_DRAW_SIZE = 480.0;

    private static final double MAX_DT_STEP = 0.10;
    private static final double BANNER_CENTER_Y = 368.0;
    private static final double BANNER_TARGET_W = 1360.0;
    private static final double BANNER_MAX_H = 516.0;
    private static final double BANNER_IN_END = 0.11;

    private static final double PORTRAIT_IN_START = 0.04;
    private static final double PORTRAIT_IN_END = 0.22;
    private static final double PORTRAIT_TARGET_H = 446.0;
    private static final double PORTRAIT_CENTER_X = 298.0;
    private static final double PORTRAIT_CENTER_Y = 318.0;

    private static final double TITLE_IN_START = 0.07;
    private static final double TITLE_IN_END = 0.24;
    private static final double TITLE_TARGET_W = 575.0;
    private static final double TITLE_CENTER_X = 915.0;
    private static final double TITLE_CENTER_Y = 378.0;

    private static final double SHAKE_AMPLITUDE_PX = 1.6;
    private static final String CUTIN_SPRITE_KEY = AssetManager.SPRITE_CAPTAIN_CUTIN;

    /**
     * 大招 Cut-in 主题风格，按释放瞬间的灰纹值自动选择。
     */
    public enum Theme {
        /** 灰纹 <= 30：净化白垩焚天主题。 */
        PURIFY,
        /** 灰纹 >= 70：共生苔庭共鸣主题。 */
        SYMBIOSIS,
        /** 31..69：平衡信标脉冲主题。 */
        RESONANCE
    }

    private static final Color COLOR_SCRIM = Color.rgb(4, 7, 12, 1.0);
    private static final Color COLOR_PURE_WHITE = Color.rgb(255, 255, 255, 1.0);
    private static final Color COLOR_FALLBACK_DARK = Color.rgb(14, 32, 41, 0.96);
    private static final Color COLOR_FALLBACK_RIM = Color.web("#66E0D0");

    private final AssetManager assetManager;

    private boolean active = false;
    private double elapsed = 0.0;
    private Theme activeTheme = Theme.RESONANCE;
    private boolean impactFired = false;
    private Runnable onImpact = null;

    /**
     * 构造 Cut-in 动画层。
     *
     * @param assetManager 贴图资源管理器，允许传入 {@code null}（无资源环境安全兜底）
     */
    public P5CutInOverlay(AssetManager assetManager) {
        this.assetManager = assetManager;
    }

    /** 依据当前灰纹值映射对应主题（{@code <= 30} 白垩焚天 / {@code >= 70} 苔庭共鸣 / 其余信标脉冲）。 */
    public static Theme resolveTheme(int ashMark) {
        if (ashMark <= 30) {
            return Theme.PURIFY;
        }
        if (ashMark >= 70) {
            return Theme.SYMBIOSIS;
        }
        return Theme.RESONANCE;
    }

    /**
     * 依据当前灰纹值自动映射主题并触发 Cut-in 特写。
     *
     * @param ashMark  当前灰纹值（{@code <= 30} 净化 / {@code >= 70} 共生 / 其余平衡共振）
     * @param onImpact 在 {@link #IMPACT_TIME}（0.48s）时刻触发一次的结算回调，可为 {@code null}
     */
    public void trigger(int ashMark, Runnable onImpact) {
        trigger(resolveTheme(ashMark), onImpact);
    }

    /**
     * 指定主题触发 Cut-in 特写动画。
     *
     * @param theme    目标主题（{@code null} 时默认 {@link Theme#RESONANCE}）
     * @param onImpact 在 {@link #IMPACT_TIME}（0.48s）时刻触发一次的结算回调，可为 {@code null}
     */
    public void trigger(Theme theme, Runnable onImpact) {
        this.activeTheme = (theme == null) ? Theme.RESONANCE : theme;
        this.onImpact = onImpact;
        this.elapsed = 0.0;
        this.active = true;
        this.impactFired = false;
    }

    /**
     * 立即中断并复位 Cut-in 状态，丢弃尚未执行的回调。
     */
    public void cancel() {
        this.active = false;
        this.elapsed = 0.0;
        this.impactFired = false;
        this.onImpact = null;
    }

    /**
     * 推进 Cut-in 动画计时器（使用真实帧耗时，避免被世界冻结或慢放影响）。
     *
     * @param realDt 真实帧间隔秒数，单步钳制上限 {@code 0.1s}
     */
    public void update(double realDt) {
        if (!active || realDt <= 0.0) {
            return;
        }
        elapsed += Math.min(realDt, MAX_DT_STEP);

        if (!impactFired && elapsed >= IMPACT_TIME) {
            impactFired = true;
            Runnable callback = this.onImpact;
            this.onImpact = null;
            if (callback != null) {
                callback.run();
            }
        }

        if (active && elapsed >= TOTAL_DURATION) {
            active = false;
            onImpact = null;
        }
    }

    /**
     * 在固定 1280×720 逻辑画布上绘制三层视差漫撕 Cut-in 全流程动画（纯 {@code SRC_OVER}，零 {@code setEffect}）。
     */
    public void render(GraphicsContext g) {
        if (!active || g == null) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);

        if (elapsed < IMPACT_TIME) {
            renderIntroAndHold(g);
        } else {
            renderExitAndFlash(g);
        }

        g.restore();
    }

    private void renderIntroAndHold(GraphicsContext g) {
        // 0. 压暗黑幕迅速收束视觉焦点
        double scrimAlpha = 0.58 * easeOutCubic(clamp01(elapsed / BANNER_IN_END));
        g.setGlobalAlpha(scrimAlpha);
        g.setFill(COLOR_SCRIM);
        g.fillRect(0.0, 0.0, LOGICAL_WIDTH, LOGICAL_HEIGHT);
        g.setGlobalAlpha(1.0);

        double shakeX = 0.0;
        double shakeY = 0.0;
        if (elapsed >= BANNER_IN_END) {
            shakeX = Math.sin(elapsed * 195.0) * SHAKE_AMPLITUDE_PX;
            shakeY = Math.cos(elapsed * 245.0) * SHAKE_AMPLITUDE_PX;
        }

        // 1. 底层：漫撕风斜切横幅（1360px 宽延出左右屏外，右侧快速横向切入展开）
        double bannerT = easeOutCubic(clamp01(elapsed / BANNER_IN_END));
        double bannerDx = (1.0 - bannerT) * 1280.0;
        double bannerScaleY = 0.72 + 0.28 * bannerT;
        drawBannerLayer(g, LOGICAL_WIDTH * 0.5 + bannerDx + shakeX, BANNER_CENTER_Y + shakeY,
                1.0, bannerScaleY, 1.0);

        // 2. 中层：07 漫撕半身立绘破框（无顶部裁剪，左侧高速滑入刹车 dx: -90 -> 0，轻微推进 1.00 -> 1.05）
        if (elapsed >= PORTRAIT_IN_START) {
            double pInT = easeOutCubic(clamp01((elapsed - PORTRAIT_IN_START) / (PORTRAIT_IN_END - PORTRAIT_IN_START)));
            double pHoldT = clamp01((elapsed - PORTRAIT_IN_START) / (IMPACT_TIME - PORTRAIT_IN_START));
            double pDx = -90.0 * (1.0 - pInT);
            double pScale = 1.00 + 0.05 * pHoldT;
            double pAlpha = clamp01((elapsed - PORTRAIT_IN_START) / 0.06);
            drawPortraitLayer(g, PORTRAIT_CENTER_X + pDx + shakeX * 0.65, PORTRAIT_CENTER_Y + shakeY * 0.55,
                    pScale, pAlpha);
        }

        // 3. 顶层：三主题刀锋艺术字对冲（右侧反向高速切入 dx: +110 -> 0，轻微过冲回弹）
        if (elapsed >= TITLE_IN_START) {
            double tIn = clamp01((elapsed - TITLE_IN_START) / (TITLE_IN_END - TITLE_IN_START));
            double tEase = easeOutBack(tIn);
            double tDx = 110.0 * (1.0 - tEase);
            double tScale = 1.14 - 0.14 * tEase;
            double tAlpha = clamp01((elapsed - TITLE_IN_START) / 0.05);
            drawTitleLayer(g, TITLE_CENTER_X + tDx + shakeX * 1.1, TITLE_CENTER_Y + shakeY * 0.9,
                    tScale, tAlpha);
        }
    }

    private void renderExitAndFlash(GraphicsContext g) {
        double outT = clamp01((elapsed - IMPACT_TIME) / (TOTAL_DURATION - IMPACT_TIME));
        double outEase = outT * outT;
        double fadeAlpha = 1.0 - outT;

        // 黑幕淡出
        g.setGlobalAlpha(0.58 * fadeAlpha);
        g.setFill(COLOR_SCRIM);
        g.fillRect(0.0, 0.0, LOGICAL_WIDTH, LOGICAL_HEIGHT);

        // 三层视差微扩分离退场
        drawBannerLayer(g, LOGICAL_WIDTH * 0.5, BANNER_CENTER_Y,
                1.0 + 0.07 * outEase, 1.0 + 0.07 * outEase, fadeAlpha);
        drawPortraitLayer(g, PORTRAIT_CENTER_X - 36.0 * outEase, PORTRAIT_CENTER_Y,
                1.05 + 0.03 * outEase, fadeAlpha);
        drawTitleLayer(g, TITLE_CENTER_X + 44.0 * outEase, TITLE_CENTER_Y,
                1.0 + 0.08 * outEase, fadeAlpha);

        // 0.48~0.513s 全屏 2 帧纯白爆发闪帧（无缝衔接 0.48s onImpact 全屏大招特效）
        if (elapsed <= FLASH_END_TIME) {
            double flashT = clamp01((elapsed - IMPACT_TIME) / (FLASH_END_TIME - IMPACT_TIME));
            double flashAlpha = 0.90 - flashT * 0.45;
            g.setGlobalAlpha(flashAlpha);
            g.setFill(COLOR_PURE_WHITE);
            g.fillRect(0.0, 0.0, LOGICAL_WIDTH, LOGICAL_HEIGHT);
        }
        g.setGlobalAlpha(1.0);
    }

    private void drawBannerLayer(GraphicsContext g, double cx, double cy,
                                 double scaleX, double scaleY, double alpha) {
        if (alpha <= 0.005) {
            return;
        }
        Image banner = resolveImage(AssetManager.UI_CUTIN_BANNER_BG);
        g.save();
        g.setGlobalAlpha(alpha);
        g.translate(cx, cy);
        g.scale(scaleX, scaleY);
        if (banner != null && banner.getWidth() > 0.0 && banner.getHeight() > 0.0) {
            double aspect = banner.getHeight() / banner.getWidth();
            double drawW = BANNER_TARGET_W;
            double drawH = Math.min(BANNER_MAX_H, drawW * aspect);
            g.drawImage(banner, -drawW * 0.5, -drawH * 0.5, drawW, drawH);
        } else {
            // 仅无图/无头环境极简兜底
            g.setFill(COLOR_FALLBACK_DARK);
            g.fillRect(-BANNER_TARGET_W * 0.5, -BANNER_HALF_HEIGHT, BANNER_TARGET_W, BANNER_HALF_HEIGHT * 2.0);
            g.setStroke(COLOR_FALLBACK_RIM);
            g.setLineWidth(3.0);
            g.strokeLine(-BANNER_TARGET_W * 0.5, -BANNER_HALF_HEIGHT, BANNER_TARGET_W * 0.5, -BANNER_HALF_HEIGHT);
            g.strokeLine(-BANNER_TARGET_W * 0.5, BANNER_HALF_HEIGHT, BANNER_TARGET_W * 0.5, BANNER_HALF_HEIGHT);
        }
        g.restore();
    }

    private void drawPortraitLayer(GraphicsContext g, double cx, double cy, double scale, double alpha) {
        if (alpha <= 0.005) {
            return;
        }
        Image portrait = resolveImage(CUTIN_SPRITE_KEY);
        if (portrait == null || portrait.getWidth() <= 0.0 || portrait.getHeight() <= 0.0) {
            return;
        }
        double aspect = portrait.getWidth() / portrait.getHeight();
        double drawH = PORTRAIT_TARGET_H;
        double drawW = drawH * aspect;
        g.save();
        g.setGlobalAlpha(alpha);
        g.translate(cx, cy);
        g.scale(scale, scale);
        g.drawImage(portrait, -drawW * 0.5, -drawH * 0.5, drawW, drawH);
        g.restore();
    }

    private void drawTitleLayer(GraphicsContext g, double cx, double cy, double scale, double alpha) {
        if (alpha <= 0.005) {
            return;
        }
        String key = resolveTitleAssetKey(activeTheme);
        Image titleImg = resolveImage(key);
        if (titleImg == null || titleImg.getWidth() <= 0.0 || titleImg.getHeight() <= 0.0) {
            return;
        }
        double aspect = titleImg.getHeight() / titleImg.getWidth();
        double drawW = TITLE_TARGET_W;
        double drawH = drawW * aspect;
        g.save();
        g.setGlobalAlpha(alpha);
        g.translate(cx, cy);
        g.scale(scale, scale);
        g.drawImage(titleImg, -drawW * 0.5, -drawH * 0.5, drawW, drawH);
        g.restore();
    }

    /** 按灰纹主题映射刀锋艺术字资源键名。 */
    public static String resolveTitleAssetKey(Theme theme) {
        if (theme == null) {
            return AssetManager.UI_CUTIN_TITLE_BEACON;
        }
        return switch (theme) {
            case PURIFY -> AssetManager.UI_CUTIN_TITLE_PURIFY;
            case SYMBIOSIS -> AssetManager.UI_CUTIN_TITLE_MOSS;
            case RESONANCE -> AssetManager.UI_CUTIN_TITLE_BEACON;
        };
    }

    private Image resolveImage(String key) {
        if (assetManager == null || key == null) {
            return null;
        }
        Optional<Image> opt = assetManager.getImage(key);
        return opt.orElse(null);
    }

    private static double easeOutCubic(double t) {
        double inv = 1.0 - clamp01(t);
        return 1.0 - inv * inv * inv;
    }

    private static double easeOutBack(double t) {
        double x = clamp01(t) - 1.0;
        double c1 = 1.70158;
        double c3 = c1 + 1.0;
        return 1.0 + c3 * x * x * x + c1 * x * x;
    }

    private static double clamp01(double value) {
        if (value <= 0.0) {
            return 0.0;
        }
        if (value >= 1.0) {
            return 1.0;
        }
        return value;
    }

    /** 当前特写动画是否处于激活播放态。 */
    public boolean isActive() {
        return active;
    }

    /** 当前是否应当冻结底层战斗世界逻辑时钟（0.00~0.55s）。 */
    public boolean isWorldFrozen() {
        return active && elapsed < WORLD_FREEZE_DURATION;
    }

    /** 返回当前特写已经播放的秒数。 */
    public double getElapsed() {
        return elapsed;
    }

    /** 返回当前（或最近一次）触发的特写主题。 */
    public Theme getActiveTheme() {
        return activeTheme;
    }

    /** 返回 {@code onImpact} 回调是否已经触发过。 */
    public boolean isImpactFired() {
        return impactFired;
    }
}
