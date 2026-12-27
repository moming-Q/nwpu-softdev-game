package com.nwpu.dome.engine;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.Optional;

/**
 * 纯 Canvas 仿《女神异闻录 5》大招 Cut-in 特写动画层（0.65 秒，60 FPS 零视频解码）。
 *
 * <p><b>职责：</b>
 * 当拓荒者释放天穹共鸣大招时，在固定 1280×720 逻辑画布上播放一段 0.65 秒的高对比度斜向条幅特写：
 * {@code 0.00~0.10s} 黑幕压暗 + {@code -12°} 纯黑平行四边形条幅从右侧 Ease-Out-Cubic 猛切入 + 发光锯齿亮边 + 14 条高速斜向速度线；
 * {@code 0.10~0.48s} 条幅内滑入拓荒者 07 特写立绘（缺图时自动绘制兜帽 + 琥珀面罩 + 荧光青目矢量剪影）+ 右侧弹性缩放砸出粗体艺术大字并伴随 2px 微抖；
 * {@code 0.48s} 精确触发一次 {@code onImpact} 结算回调并叠加 2 帧纯白闪帧（{@code 0.48~0.513s}）；
 * {@code 0.48~0.65s} 条幅上下撕裂飞出并淡出。
 * </p>
 *
 * <p><b>设计原因：</b>
 * JavaFX 内置 {@code MediaPlayer} 在教室投影仪与跨平台打包环境中容易出现黑屏、解码卡顿或音画不同步问题，
 * 而纯 Canvas 矢量/贴图混合动画体积接近零、启动延迟为 0ms、帧耗时极低且可按灰纹值实时切换三大主题色。
 * 渲染热路径严禁调用 {@code GraphicsContext.setEffect(...)}，所有 {@link Color}、{@link Font} 及多边形顶点数组均预缓存复用，
 * 构造期不创建任何 {@code Canvas}/{@code Stage}/{@code Image}，确保无头单元测试安全通过。
 * </p>
 *
 * <p><b>答辩怎么讲：</b>
 * “为了避免视频解码坑，我们用纯 Canvas 数学缓动实现了 0.65 秒的 P5 风格大招 Cut-in：
 * 前 0.55 秒冻结底层战斗世界时钟让视觉焦点完全收束，第 0.48 秒在全屏 2 帧白闪瞬间精确触发伤害与清屏回调，
 * 三种主题（白垩焚天/苔庭共鸣/信标脉冲）还与灰纹系统实时联动，既炸裂又稳跑 60 FPS。”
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

    /** Cut-in 阶段节点与几何参数。 */
    private static final double SLIDE_IN_END = 0.10;
    private static final double MAX_DT_STEP = 0.10;
    private static final double BANNER_CENTER_Y = 360.0;
    /** v0.6 霸屏半身特写条幅半高（由 136 扩至 162，总高 324px）。 */
    public static final double BANNER_HALF_HEIGHT = 162.0;
    /** v0.6 霸屏特写立绘尺寸（480×480 动态裁切构图，占满左中 50% 视觉权重）。 */
    public static final double PORTRAIT_DRAW_SIZE = 480.0;
    private static final double BANNER_SLANT_DEG = -12.0;
    private static final double BANNER_WIDTH_EXT = 180.0;
    private static final double BANNER_HALF_SPAN_X = LOGICAL_WIDTH * 0.5 + BANNER_WIDTH_EXT;
    private static final double SLIDE_START_OFFSET_X = 1480.0;
    private static final double PORTRAIT_SLIDE_DIST = 280.0;
    private static final double SHAKE_AMPLITUDE_PX = 2.4;

    /** 拓荒者 07 Cut-in 立绘资源逻辑键名。 */
    private static final String CUTIN_SPRITE_KEY = AssetManager.SPRITE_CAPTAIN_CUTIN;

    /**
     * 大招 Cut-in 主题风格，按释放瞬间的灰纹值自动选择。
     */
    public enum Theme {
        /** 灰纹 <= 30：净化白垩烈焰主题。 */
        PURIFY,
        /** 灰纹 >= 70：共生苔庭青翠主题。 */
        SYMBIOSIS,
        /** 31..69：平衡信标脉冲主题。 */
        RESONANCE
    }

    // 预缓存颜色常量（零每帧分配）
    private static final Color COLOR_BANNER_BLACK = Color.rgb(6, 8, 12, 0.97);
    private static final Color COLOR_BANNER_SPLIT_EDGE = Color.rgb(255, 255, 255, 0.90);
    private static final Color COLOR_PURE_WHITE = Color.rgb(255, 255, 255, 1.0);
    private static final Color COLOR_SHADOW_TEXT = Color.rgb(0, 0, 0, 0.85);
    private static final Color COLOR_SILHOUETTE_DARK = Color.rgb(12, 16, 22, 1.0);
    private static final Color COLOR_SILHOUETTE_MID = Color.rgb(26, 33, 44, 1.0);
    private static final Color COLOR_SILHOUETTE_RIM = Color.rgb(220, 236, 248, 0.24);
    private static final Color COLOR_MASK_AMBER = Color.web("#F3B05A");
    private static final Color COLOR_MASK_AMBER_DARK = Color.web("#8E551C");
    private static final Color COLOR_VISOR_CYAN = Color.web("#4AF2E8");
    private static final Color COLOR_VISOR_CORE = Color.rgb(235, 255, 255, 0.96);

    // 三大主题预缓存主色 / 柔光边色 / 暗底衬色
    private static final Color ACCENT_PURIFY = Color.web("#F3B05A");
    private static final Color GLOW_PURIFY = Color.rgb(243, 176, 90, 0.34);
    private static final Color TINT_PURIFY = Color.rgb(243, 176, 90, 0.14);

    private static final Color ACCENT_SYMBIOSIS = Color.web("#66E0D0");
    private static final Color GLOW_SYMBIOSIS = Color.rgb(102, 224, 208, 0.34);
    private static final Color TINT_SYMBIOSIS = Color.rgb(102, 224, 208, 0.14);

    private static final Color ACCENT_RESONANCE = Color.web("#7DD3FC");
    private static final Color GLOW_RESONANCE = Color.rgb(125, 211, 252, 0.34);
    private static final Color TINT_RESONANCE = Color.rgb(125, 211, 252, 0.14);

    // 三大主题大字文案
    private static final String TITLE_PURIFY = "白 垩 焚 天 · PURIFY";
    private static final String TITLE_SYMBIOSIS = "苔 庭 共 鸣 · SYMBIOSIS";
    private static final String TITLE_RESONANCE = "信 标 脉 冲 · RESONANCE";
    private static final String SUB_PURIFY = "OMEGA OVERRIDE // PURIFICATION PROTOCOL";
    private static final String SUB_SYMBIOSIS = "BIOSPHERE LINK // MYCELIUM HARMONIC";
    private static final String SUB_RESONANCE = "BEACON PULSE // EQUILIBRIUM DRIVE";

    // 预缓存字体常量
    private static final Font FONT_TITLE = Font.font("Microsoft YaHei UI", FontWeight.EXTRA_BOLD, 62);
    private static final Font FONT_SUBTITLE = Font.font("Consolas", FontWeight.BOLD, 17);
    private static final Font FONT_TAG = Font.font("Consolas", FontWeight.BOLD, 14);

    // 预缓存 22 条高速斜向速度线参数（基准 Y、线宽、速度倍率、长度、透明度系数）
    private static final int SPEED_LINE_COUNT = 22;
    private static final double[] SPEED_LINE_Y = {
            -148, -134, -120, -106, -92, -78, -64, -50, -36, -22, -8,
            6, 20, 34, 48, 62, 76, 90, 104, 118, 132, 148
    };
    private static final double[] SPEED_LINE_WIDTH = {
            3.2, 1.4, 2.8, 1.8, 3.8, 1.5, 2.6, 4.4, 1.6, 2.2, 3.6,
            1.4, 2.9, 1.7, 4.2, 1.5, 2.5, 3.4, 1.6, 2.8, 1.5, 3.2
    };
    private static final double[] SPEED_LINE_SPEED = {
            3800, 2700, 4400, 3100, 4800, 2900, 3900, 5100, 2600, 4100, 3400,
            2800, 4500, 3200, 4900, 2700, 4000, 4600, 3000, 4200, 2900, 3700
    };
    private static final double[] SPEED_LINE_LEN = {
            340, 210, 420, 260, 480, 200, 330, 520, 220, 370, 290,
            210, 430, 250, 490, 200, 350, 410, 240, 380, 220, 360
    };
    private static final double[] SPEED_LINE_ALPHA = {
            0.72, 0.36, 0.68, 0.44, 0.84, 0.34, 0.56, 0.88, 0.38, 0.62, 0.74,
            0.36, 0.66, 0.46, 0.86, 0.34, 0.58, 0.76, 0.42, 0.64, 0.38, 0.70
    };

    // 预缓存平行四边形条幅锯齿边顶点（局部坐标，以条幅中心 (0,0) 为原点，先旋转 -12° 绘制）
    private static final int SAWTOOTH_SEGMENTS = 32;
    private static final double SAWTOOTH_STEP_X = (BANNER_HALF_SPAN_X * 2.0) / SAWTOOTH_SEGMENTS;
    private static final double[] TOP_EDGE_X = new double[SAWTOOTH_SEGMENTS * 2 + 1];
    private static final double[] TOP_EDGE_Y = new double[SAWTOOTH_SEGMENTS * 2 + 1];
    private static final double[] BOTTOM_EDGE_X = new double[SAWTOOTH_SEGMENTS * 2 + 1];
    private static final double[] BOTTOM_EDGE_Y = new double[SAWTOOTH_SEGMENTS * 2 + 1];

    // 预缓存完整条幅闭合填充顶点（供主条幅与剪裁区域复用）
    private static final double[] BANNER_FILL_X = {
            -BANNER_HALF_SPAN_X, BANNER_HALF_SPAN_X, BANNER_HALF_SPAN_X, -BANNER_HALF_SPAN_X
    };
    private static final double[] BANNER_FILL_Y = {
            -BANNER_HALF_HEIGHT, -BANNER_HALF_HEIGHT, BANNER_HALF_HEIGHT, BANNER_HALF_HEIGHT
    };

    // 预缓存拓荒者 07 高对比矢量剪影多边形（局部坐标，中心约 (0, 0)）
    private static final double[] HOOD_X = {
            -118, -104, -76, -34, 18, 66, 98, 114, 138, 152, -148, -138
    };
    private static final double[] HOOD_Y = {
            138, 42, -52, -106, -118, -94, -44, 18, 68, 138, 138, 86
    };
    private static final double[] FACE_SHADOW_X = {
            -56, -42, -4, 42, 68, 72, 46, -10, -52
    };
    private static final double[] FACE_SHADOW_Y = {
            -26, -68, -82, -68, -22, 26, 70, 74, 34
    };
    private static final double[] MASK_X = {
            -38, -14, 30, 56, 48, 22, -16, -42
    };
    private static final double[] MASK_Y = {
            16, 4, 8, 22, 56, 74, 68, 46
    };
    private static final double[] VISOR_BAR_X = {
            -64, 86, 96, -54
    };
    private static final double[] VISOR_BAR_Y = {
            -28, -22, -8, -14
    };
    private static final double[] VISOR_FLARE_X = {
            -290, 440, 430, -300
    };
    private static final double[] VISOR_FLARE_Y = {
            -84, -76, -66, -74
    };
    private static final double[] VISOR_NEEDLE_X = {
            -250, 470, 466, -254
    };
    private static final double[] VISOR_NEEDLE_Y = {
            -78, -73, -70, -75
    };

    static {
        for (int i = 0; i <= SAWTOOTH_SEGMENTS; i++) {
            double x = -BANNER_HALF_SPAN_X + i * SAWTOOTH_STEP_X;
            int idx = i * 2;
            TOP_EDGE_X[idx] = x;
            TOP_EDGE_Y[idx] = -BANNER_HALF_HEIGHT;
            BOTTOM_EDGE_X[idx] = x;
            BOTTOM_EDGE_Y[idx] = BANNER_HALF_HEIGHT;
            if (i < SAWTOOTH_SEGMENTS) {
                double midX = x + SAWTOOTH_STEP_X * 0.5;
                double toothH = (i % 2 == 0) ? 18.0 : 11.0;
                TOP_EDGE_X[idx + 1] = midX;
                TOP_EDGE_Y[idx + 1] = -BANNER_HALF_HEIGHT - toothH;
                BOTTOM_EDGE_X[idx + 1] = midX;
                BOTTOM_EDGE_Y[idx + 1] = BANNER_HALF_HEIGHT + toothH;
            }
        }
    }

    private final AssetManager assetManager;

    private boolean active = false;
    private double elapsed = 0.0;
    private Theme activeTheme = Theme.RESONANCE;
    private boolean impactFired = false;
    private Runnable onImpact = null;

    /**
     * 构造 Cut-in 动画层。
     *
     * @param assetManager 贴图资源管理器，允许传入 {@code null}（缺图时自动回退至矢量剪影兜底）
     */
    public P5CutInOverlay(AssetManager assetManager) {
        this.assetManager = assetManager;
    }

    /**
     * 依据当前灰纹值自动映射主题并触发 Cut-in 特写。
     *
     * @param ashMark  当前灰纹值（{@code <= 30} 净化 / {@code >= 70} 共生 / 其余平衡共振）
     * @param onImpact 在 {@link #IMPACT_TIME}（0.48s）时刻触发一次的结算回调，可为 {@code null}
     */
    public void trigger(int ashMark, Runnable onImpact) {
        Theme theme;
        if (ashMark <= 30) {
            theme = Theme.PURIFY;
        } else if (ashMark >= 70) {
            theme = Theme.SYMBIOSIS;
        } else {
            theme = Theme.RESONANCE;
        }
        trigger(theme, onImpact);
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
     * 在固定 1280×720 逻辑画布上绘制 Cut-in 全流程动画（零 {@code setEffect}）。
     *
     * @param g JavaFX Canvas 绘图上下文，为 {@code null} 或当前未激活时直接返回
     */
    public void render(GraphicsContext g) {
        if (!active || g == null) {
            return;
        }

        final Color accent = getAccentColor(activeTheme);
        final Color glow = getGlowColor(activeTheme);
        final Color tint = getTintColor(activeTheme);
        final String title = getTitleText(activeTheme);
        final String subtitle = getSubtitleText(activeTheme);

        g.save();

        if (elapsed < IMPACT_TIME) {
            renderIntroAndHold(g, accent, glow, tint, title, subtitle);
        } else {
            renderTearOutAndFlash(g, accent, glow, tint, title, subtitle);
        }

        g.restore();
    }

    private void renderIntroAndHold(GraphicsContext g,
                                    Color accent,
                                    Color glow,
                                    Color tint,
                                    String title,
                                    String subtitle) {
        // 1. 55% 黑幕压暗，迅速聚焦视觉中心
        double scrimAlpha = (elapsed < SLIDE_IN_END)
                ? 0.55 * easeOutCubic(elapsed / SLIDE_IN_END)
                : 0.55;
        g.setFill(Color.rgb(4, 7, 12, scrimAlpha));
        g.fillRect(0.0, 0.0, LOGICAL_WIDTH, LOGICAL_HEIGHT);

        // 2. 计算条幅横向切入位移与 2px 高频微抖
        double slideProgress = (elapsed < SLIDE_IN_END)
                ? easeOutCubic(elapsed / SLIDE_IN_END)
                : 1.0;
        double bannerShiftX = (1.0 - slideProgress) * SLIDE_START_OFFSET_X;
        double shakeX = 0.0;
        double shakeY = 0.0;
        if (elapsed >= SLIDE_IN_END) {
            shakeX = Math.sin(elapsed * 210.0) * SHAKE_AMPLITUDE_PX;
            shakeY = Math.cos(elapsed * 270.0) * SHAKE_AMPLITUDE_PX;
        }

        g.save();
        g.translate(LOGICAL_WIDTH * 0.5 + bannerShiftX + shakeX, BANNER_CENTER_Y + shakeY);
        g.rotate(BANNER_SLANT_DEG);

        // 3. 发光外层锯齿边 + 纯黑平行四边形底条幅 + 主题色微光暗衬
        drawGlowingSawtoothEdges(g, accent, glow);
        g.setFill(COLOR_BANNER_BLACK);
        g.fillPolygon(BANNER_FILL_X, BANNER_FILL_Y, 4);
        g.setFill(tint);
        g.fillPolygon(BANNER_FILL_X, BANNER_FILL_Y, 4);

        // 4. 22 条高速斜向速度线
        drawSpeedLines(g, accent, elapsed);

        // 5. 条幅内霸屏半身特写立绘（480×480 占满左中 50% 视觉权重）与大字（0.10~0.48s 激活）
        if (elapsed >= SLIDE_IN_END) {
            double holdTime = elapsed - SLIDE_IN_END;
            double portraitT = clamp01(holdTime / 0.16);
            double portraitShiftX = -PORTRAIT_SLIDE_DIST * (1.0 - easeOutCubic(portraitT));

            g.save();
            g.beginPath();
            g.rect(-BANNER_HALF_SPAN_X, -BANNER_HALF_HEIGHT, BANNER_HALF_SPAN_X * 2.0, BANNER_HALF_HEIGHT * 2.0);
            g.clip();
            renderPortrait(g, -260.0 + portraitShiftX, 16.0, accent);
            g.restore();

            // 右侧大字弹性缩放砸出（1.48x -> 1.0x）
            double textT = clamp01(holdTime / 0.14);
            double textScale = 1.48 - 0.48 * easeOutBack(textT);
            double textAlpha = clamp01(holdTime / 0.06);
            renderArtHeadline(g, 245.0, 14.0, textScale, textAlpha, accent, title, subtitle);
        }

        // 6. 上下双层锐利主亮线收边（主题色 + 纯白内锋）
        g.setStroke(accent);
        g.setLineWidth(5.5);
        g.strokeLine(-BANNER_HALF_SPAN_X, -BANNER_HALF_HEIGHT, BANNER_HALF_SPAN_X, -BANNER_HALF_HEIGHT);
        g.strokeLine(-BANNER_HALF_SPAN_X, BANNER_HALF_HEIGHT, BANNER_HALF_SPAN_X, BANNER_HALF_HEIGHT);
        g.setStroke(COLOR_PURE_WHITE);
        g.setLineWidth(1.8);
        g.strokeLine(-BANNER_HALF_SPAN_X, -BANNER_HALF_HEIGHT + 4.0, BANNER_HALF_SPAN_X, -BANNER_HALF_HEIGHT + 4.0);
        g.strokeLine(-BANNER_HALF_SPAN_X, BANNER_HALF_HEIGHT - 4.0, BANNER_HALF_SPAN_X, BANNER_HALF_HEIGHT - 4.0);

        g.restore();
    }

    private void renderTearOutAndFlash(GraphicsContext g,
                                       Color accent,
                                       Color glow,
                                       Color tint,
                                       String title,
                                       String subtitle) {
        double tearProgress = clamp01((elapsed - IMPACT_TIME) / (TOTAL_DURATION - IMPACT_TIME));
        double tearEase = tearProgress * tearProgress;
        double fadeAlpha = 1.0 - tearProgress;

        // 1. 黑幕淡出
        g.setFill(Color.rgb(4, 7, 12, 0.55 * fadeAlpha));
        g.fillRect(0.0, 0.0, LOGICAL_WIDTH, LOGICAL_HEIGHT);

        // 2. 条幅沿中线撕裂为上下两半并反向飞出
        double splitGap = tearEase * 290.0;
        double driftX = tearEase * 140.0;

        // 上半条幅向上左撕裂
        g.save();
        g.setGlobalAlpha(fadeAlpha);
        g.translate(LOGICAL_WIDTH * 0.5 - driftX, BANNER_CENTER_Y - splitGap);
        g.rotate(BANNER_SLANT_DEG);
        g.beginPath();
        g.rect(-BANNER_HALF_SPAN_X, -BANNER_HALF_HEIGHT - 24.0, BANNER_HALF_SPAN_X * 2.0, BANNER_HALF_HEIGHT + 24.0);
        g.clip();
        drawGlowingSawtoothEdges(g, accent, glow);
        g.setFill(COLOR_BANNER_BLACK);
        g.fillPolygon(BANNER_FILL_X, BANNER_FILL_Y, 4);
        g.setFill(tint);
        g.fillPolygon(BANNER_FILL_X, BANNER_FILL_Y, 4);
        drawSpeedLines(g, accent, elapsed);
        renderPortrait(g, -260.0, 16.0, accent);
        renderArtHeadline(g, 245.0, 14.0, 1.0 + tearEase * 0.14, 1.0, accent, title, subtitle);
        g.setStroke(accent);
        g.setLineWidth(5.5);
        g.strokeLine(-BANNER_HALF_SPAN_X, -BANNER_HALF_HEIGHT, BANNER_HALF_SPAN_X, -BANNER_HALF_HEIGHT);
        g.setStroke(COLOR_BANNER_SPLIT_EDGE);
        g.setLineWidth(2.6);
        g.strokeLine(-BANNER_HALF_SPAN_X, -1.0, BANNER_HALF_SPAN_X, -1.0);
        g.restore();

        // 下半条幅向下右撕裂
        g.save();
        g.setGlobalAlpha(fadeAlpha);
        g.translate(LOGICAL_WIDTH * 0.5 + driftX, BANNER_CENTER_Y + splitGap);
        g.rotate(BANNER_SLANT_DEG);
        g.beginPath();
        g.rect(-BANNER_HALF_SPAN_X, 0.0, BANNER_HALF_SPAN_X * 2.0, BANNER_HALF_HEIGHT + 24.0);
        g.clip();
        drawGlowingSawtoothEdges(g, accent, glow);
        g.setFill(COLOR_BANNER_BLACK);
        g.fillPolygon(BANNER_FILL_X, BANNER_FILL_Y, 4);
        g.setFill(tint);
        g.fillPolygon(BANNER_FILL_X, BANNER_FILL_Y, 4);
        drawSpeedLines(g, accent, elapsed);
        renderPortrait(g, -260.0, 16.0, accent);
        renderArtHeadline(g, 245.0, 14.0, 1.0 + tearEase * 0.14, 1.0, accent, title, subtitle);
        g.setStroke(accent);
        g.setLineWidth(5.5);
        g.strokeLine(-BANNER_HALF_SPAN_X, BANNER_HALF_HEIGHT, BANNER_HALF_SPAN_X, BANNER_HALF_HEIGHT);
        g.setStroke(COLOR_BANNER_SPLIT_EDGE);
        g.setLineWidth(2.6);
        g.strokeLine(-BANNER_HALF_SPAN_X, 1.0, BANNER_HALF_SPAN_X, 1.0);
        g.restore();

        // 3. 0.48~0.513s 全屏 2 帧纯白爆发闪帧
        if (elapsed <= FLASH_END_TIME) {
            double flashT = clamp01((elapsed - IMPACT_TIME) / (FLASH_END_TIME - IMPACT_TIME));
            double flashAlpha = 0.96 - flashT * 0.45;
            g.setGlobalAlpha(flashAlpha);
            g.setFill(COLOR_PURE_WHITE);
            g.fillRect(0.0, 0.0, LOGICAL_WIDTH, LOGICAL_HEIGHT);
            g.setGlobalAlpha(1.0);
        }
    }

    private void drawGlowingSawtoothEdges(GraphicsContext g, Color accent, Color glow) {
        // 用粗半透明折线模拟外发光（避免 setEffect 离屏拷贝开销）
        g.setStroke(glow);
        g.setLineWidth(12.0);
        g.strokePolyline(TOP_EDGE_X, TOP_EDGE_Y, TOP_EDGE_X.length);
        g.strokePolyline(BOTTOM_EDGE_X, BOTTOM_EDGE_Y, BOTTOM_EDGE_X.length);

        g.setFill(accent);
        g.fillPolygon(TOP_EDGE_X, TOP_EDGE_Y, TOP_EDGE_X.length);
        g.fillPolygon(BOTTOM_EDGE_X, BOTTOM_EDGE_Y, BOTTOM_EDGE_X.length);
    }

    private void drawSpeedLines(GraphicsContext g, Color accent, double timeSec) {
        double wrapSpan = BANNER_HALF_SPAN_X * 2.0 + 480.0;
        for (int i = 0; i < SPEED_LINE_COUNT; i++) {
            double y = SPEED_LINE_Y[i];
            double len = SPEED_LINE_LEN[i];
            double raw = (timeSec * SPEED_LINE_SPEED[i] + i * 213.0) % wrapSpan;
            double xRight = BANNER_HALF_SPAN_X + 240.0 - raw;
            double xLeft = xRight - len;

            g.setGlobalAlpha(SPEED_LINE_ALPHA[i]);
            g.setStroke((i % 3 == 0) ? COLOR_PURE_WHITE : accent);
            g.setLineWidth(SPEED_LINE_WIDTH[i]);
            g.strokeLine(xLeft, y, xRight, y);
        }
        g.setGlobalAlpha(1.0);
    }

    private void renderPortrait(GraphicsContext g, double cx, double cy, Color accent) {
        Image portrait = null;
        if (assetManager != null) {
            Optional<Image> imgOpt = assetManager.getImage(CUTIN_SPRITE_KEY);
            if (imgOpt.isPresent()) {
                portrait = imgOpt.get();
            }
        }

        g.save();
        g.translate(cx, cy);
        // 反向微旋使人物在倾斜条幅内保持挺拔动势
        g.rotate(-BANNER_SLANT_DEG * 0.45);

        if (portrait != null) {
            // 480×480 霸屏半身特写：人脸双目护目镜与抬手星盘占满左中 50% 视觉权重（全量纯 SRC_OVER）
            double targetH = PORTRAIT_DRAW_SIZE;
            double aspect = portrait.getHeight() > 0.0 ? (portrait.getWidth() / portrait.getHeight()) : 1.0;
            double targetW = targetH * aspect;
            g.drawImage(portrait, -targetW * 0.50, -218.0, targetW, targetH);

            // 贯穿双目护目镜的锐利青白水平光闪拉丝（外层荧光青 + 内芯纯白锋芒）
            g.setFill(COLOR_VISOR_CYAN);
            g.setGlobalAlpha(0.50);
            g.fillPolygon(VISOR_FLARE_X, VISOR_FLARE_Y, 4);
            g.setFill(COLOR_VISOR_CORE);
            g.setGlobalAlpha(0.95);
            g.fillPolygon(VISOR_NEEDLE_X, VISOR_NEEDLE_Y, 4);
            g.setGlobalAlpha(1.0);
        } else {
            // 高对比矢量剪影兜底：兜帽深色剪影 + 琥珀呼吸面罩 + 荧光青目横贯高光条
            g.setFill(accent);
            g.setGlobalAlpha(0.22);
            g.fillOval(-150.0, -135.0, 300.0, 270.0);
            g.setGlobalAlpha(1.0);

            g.setFill(COLOR_SILHOUETTE_DARK);
            g.fillPolygon(HOOD_X, HOOD_Y, HOOD_X.length);
            g.setStroke(COLOR_SILHOUETTE_RIM);
            g.setLineWidth(3.0);
            g.strokePolygon(HOOD_X, HOOD_Y, HOOD_X.length);

            g.setFill(COLOR_SILHOUETTE_MID);
            g.fillPolygon(FACE_SHADOW_X, FACE_SHADOW_Y, FACE_SHADOW_X.length);

            // 琥珀呼吸面罩与散热格栅
            g.setFill(COLOR_MASK_AMBER);
            g.fillPolygon(MASK_X, MASK_Y, MASK_X.length);
            g.setStroke(COLOR_MASK_AMBER_DARK);
            g.setLineWidth(2.6);
            g.strokePolygon(MASK_X, MASK_Y, MASK_X.length);
            g.strokeLine(-26, 30, 36, 34);
            g.strokeLine(-20, 44, 30, 48);
            g.strokeLine(-12, 58, 22, 60);

            // 荧光青目横贯高光条与破框锋芒
            g.setFill(COLOR_VISOR_CYAN);
            g.setGlobalAlpha(0.32);
            g.fillPolygon(VISOR_FLARE_X, VISOR_FLARE_Y, 4);
            g.setGlobalAlpha(1.0);
            g.fillPolygon(VISOR_BAR_X, VISOR_BAR_Y, 4);
            g.setFill(COLOR_VISOR_CORE);
            g.fillRect(-48.0, -21.0, 128.0, 5.5);
        }

        g.restore();
    }

    private void renderArtHeadline(GraphicsContext g,
                                   double cx,
                                   double cy,
                                   double scale,
                                   double alpha,
                                   Color accent,
                                   String title,
                                   String subtitle) {
        g.save();
        g.translate(cx, cy);
        g.scale(scale, scale);
        g.setGlobalAlpha(alpha);
        g.setTextAlign(TextAlignment.CENTER);

        // 顶部小铭牌标签
        g.setFill(accent);
        g.fillRect(-260.0, -68.0, 198.0, 22.0);
        g.setFill(COLOR_BANNER_BLACK);
        g.setFont(FONT_TAG);
        g.fillText("PIONEER-07 // OVERDRIVE", -161.0, -52.0);

        // P5 式双层描边 + 硬阴影艺术大字（厚黑描边 -> 深黑偏移底 -> 主题色偏移 -> 纯白核心）
        g.setFont(FONT_TITLE);
        g.setStroke(COLOR_BANNER_BLACK);
        g.setLineWidth(9.0);
        g.strokeText(title, 4.0, 4.0);
        g.setFill(COLOR_SHADOW_TEXT);
        g.fillText(title, 8.0, 8.0);

        g.setStroke(accent);
        g.setLineWidth(4.0);
        g.strokeText(title, 2.5, 2.5);
        g.setFill(accent);
        g.fillText(title, 3.0, 3.0);

        g.setFill(COLOR_PURE_WHITE);
        g.fillText(title, 0.0, 0.0);

        // 主题色动能下划线与副标题
        g.setFill(accent);
        g.fillRect(-290.0, 24.0, 580.0, 6.0);
        g.setFill(COLOR_PURE_WHITE);
        g.fillRect(-290.0, 24.0, 175.0, 6.0);

        g.setFont(FONT_SUBTITLE);
        g.setStroke(COLOR_BANNER_BLACK);
        g.setLineWidth(3.5);
        g.strokeText(subtitle, 0.0, 54.0);
        g.setFill(accent);
        g.fillText(subtitle, 0.0, 54.0);

        g.restore();
    }

    private static Color getAccentColor(Theme theme) {
        return switch (theme) {
            case PURIFY -> ACCENT_PURIFY;
            case SYMBIOSIS -> ACCENT_SYMBIOSIS;
            case RESONANCE -> ACCENT_RESONANCE;
        };
    }

    private static Color getGlowColor(Theme theme) {
        return switch (theme) {
            case PURIFY -> GLOW_PURIFY;
            case SYMBIOSIS -> GLOW_SYMBIOSIS;
            case RESONANCE -> GLOW_RESONANCE;
        };
    }

    private static Color getTintColor(Theme theme) {
        return switch (theme) {
            case PURIFY -> TINT_PURIFY;
            case SYMBIOSIS -> TINT_SYMBIOSIS;
            case RESONANCE -> TINT_RESONANCE;
        };
    }

    private static String getTitleText(Theme theme) {
        return switch (theme) {
            case PURIFY -> TITLE_PURIFY;
            case SYMBIOSIS -> TITLE_SYMBIOSIS;
            case RESONANCE -> TITLE_RESONANCE;
        };
    }

    private static String getSubtitleText(Theme theme) {
        return switch (theme) {
            case PURIFY -> SUB_PURIFY;
            case SYMBIOSIS -> SUB_SYMBIOSIS;
            case RESONANCE -> SUB_RESONANCE;
        };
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
