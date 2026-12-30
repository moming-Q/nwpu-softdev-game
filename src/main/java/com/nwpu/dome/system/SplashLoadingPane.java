package com.nwpu.dome.system;

import com.nwpu.dome.engine.AssetManager;
import javafx.animation.AnimationTimer;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.application.Platform;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.BlendMode;
import javafx.scene.image.Image;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;
import javafx.util.Duration;

import java.io.InputStream;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 60FPS 零卡顿启动加载页（纯 {@link BlendMode#SRC_OVER}，零 {@code setEffect} / {@code ColorAdjust}）。
 *
 * <p>仅在构造期同步加载 4 张轻量启动贴图（底幕、同心外环、同心内环晶核、新版标题徽记），
 * 确保双击启动 80ms 内立刻铺满全屏流畅运转；重资源与 SQLite 初始化完全在后台守护线程
 * 执行，通过线程安全的 {@link #updateProgress(double, String)} 推送真实进度里程碑。</p>
 */
public final class SplashLoadingPane extends StackPane {

    private static final Logger LOGGER = Logger.getLogger(SplashLoadingPane.class.getName());
    public static final double MIN_DISPLAY_SECONDS = 2.0;
    public static final double RING_CLOSE_SECONDS = 0.24;
    public static final double FADE_OUT_SECONDS = 0.45;
    private static final double OUTER_DEG_PER_SEC = 8.0;
    private static final double INNER_DEG_PER_SEC = -14.0;
    private static final int PARTICLE_COUNT = 38;

    private static final Color BG_ABYSS = Color.web("#08141A");
    private static final Color GOLD = Color.web("#C6A468");
    private static final Color GOLD_BRIGHT = Color.web("#E2C285");
    private static final Color CYAN = Color.web("#52D6B8");
    private static final Color CYAN_SOFT = Color.web("#8EEBDD");
    private static final Color TEXT_BONE = Color.web("#EDF2F4");
    private static final Color TEXT_MUTED = Color.web("#9BB0C1");
    private static final Color TRACK_BG = Color.rgb(14, 32, 41, 0.84);
    private static final Color TRACK_BORDER = Color.rgb(198, 164, 104, 0.45);
    private static final LinearGradient FALLBACK_BG = new LinearGradient(
            0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.web("#071218")),
            new Stop(0.55, Color.web("#0D1E26")),
            new Stop(1.0, Color.web("#081217")));
    private static final RadialGradient VIGNETTE = new RadialGradient(
            0, 0, 0.5, 0.42, 0.72, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(8, 20, 26, 0.0)),
            new Stop(0.62, Color.rgb(8, 20, 26, 0.16)),
            new Stop(1.0, Color.rgb(4, 10, 14, 0.76)));
    private static final RadialGradient CENTER_HALO = new RadialGradient(
            0, 0, 0.5, 0.5, 0.5, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(82, 214, 184, 0.24)),
            new Stop(0.45, Color.rgb(198, 164, 104, 0.10)),
            new Stop(1.0, Color.rgb(8, 20, 26, 0.0)));
    private static final LinearGradient FILL_GRAD = new LinearGradient(
            0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, GOLD),
            new Stop(0.62, CYAN),
            new Stop(1.0, Color.web("#D4FFF4")));
    private static final Font FONT_TITLE_FALLBACK = Font.font("STSong", FontWeight.BOLD, 54.0);
    private static final Font FONT_SUB_FALLBACK = Font.font("STSong", FontWeight.NORMAL, 14.0);
    private static final Font FONT_STAGE = Font.font("Microsoft YaHei UI", FontWeight.NORMAL, 13.0);
    private static final Font FONT_PERCENT = Font.font("Consolas", FontWeight.BOLD, 13.0);

    private final Canvas canvas = new Canvas();
    private final Image bgDome;
    private final Image outerRing;
    private final Image innerRing;
    private final Image titleLogo;
    private final CrystalMote[] motes = new CrystalMote[PARTICLE_COUNT];
    private static final Color PRISM_CYAN_TL = Color.web("#E4FFF9");
    private static final Color PRISM_CYAN_TR = Color.web("#5EEAD4");
    private static final Color PRISM_CYAN_BL = Color.web("#1C5F5B");
    private static final Color PRISM_CYAN_BR = Color.web("#2EA89C");
    private static final Color PRISM_GOLD_TL = Color.web("#FFF5D6");
    private static final Color PRISM_GOLD_TR = Color.web("#E2C285");
    private static final Color PRISM_GOLD_BL = Color.web("#7A5B2C");
    private static final Color PRISM_GOLD_BR = Color.web("#B69052");
    private static final Color PRISM_GOLD_SPEC = Color.web("#FFF8E4");
    private final double[] facetX = new double[3];
    private final double[] facetY = new double[3];
    private final double[] diamondX = new double[4];
    private final double[] diamondY = new double[4];
    private final AtomicBoolean completeDispatched = new AtomicBoolean(false);

    private volatile double targetProgress = 0.0;
    private volatile String customStageText = "";
    private volatile boolean bootReady = false;
    private volatile Runnable onCompleteCallback;

    private double displayProgress = 0.0;
    private double elapsedSeconds = 0.0;
    private double finishPhaseElapsed = 0.0;
    private boolean finishingPhase = false;
    private boolean fadeStarted = false;
    private AnimationTimer timer;
    private long lastNanos = 0L;

    public SplashLoadingPane() {
        this(true);
    }

    public SplashLoadingPane(boolean loadImages) {
        setMinSize(0, 0);
        setStyle("-fx-background-color: #08141A;");
        if (loadImages) {
            this.bgDome = loadLightImage(AssetManager.UI_SPLASH_BG_DOME);
            this.outerRing = loadLightImage(AssetManager.UI_SPLASH_ASTROLABE_OUTER);
            this.innerRing = loadLightImage(AssetManager.UI_SPLASH_ASTROLABE_INNER);
            this.titleLogo = loadLightImage(AssetManager.UI_TITLE_LOGO);
        } else {
            this.bgDome = null;
            this.outerRing = null;
            this.innerRing = null;
            this.titleLogo = null;
        }
        initMotes();

        canvas.setManaged(false);
        canvas.setMouseTransparent(true);
        canvas.widthProperty().bind(widthProperty());
        canvas.heightProperty().bind(heightProperty());
        getChildren().add(canvas);

        widthProperty().addListener((obs, o, n) -> render());
        heightProperty().addListener((obs, o, n) -> render());

        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                render();
                startTimer();
            } else {
                stop();
            }
        });
    }

    /** 根据真实加载进度映射 5 段世界观自检文案。 */
    public static String resolveStageLabel(double progress01) {
        double p = clamp01(progress01);
        if (p < 0.20) {
            return "校准地穹裂隙坐标 · 核验本地档案库";
        }
        if (p < 0.50) {
            return "重构前哨信标与塔罗阵列";
        }
        if (p < 0.80) {
            return "同步落灰原战区与异兽档案";
        }
        if (p < 0.99) {
            return "共鸣灰纹音频频段";
        }
        return "地穹已就绪 · 接入前哨总控";
    }

    /** 线程安全推送后台加载进度（严禁在后台线程触碰 UI 节点，仅写 volatile 字段）。 */
    public void updateProgress(double progress01, String stageText) {
        double clamped = clamp01(progress01);
        if (clamped > this.targetProgress) {
            this.targetProgress = clamped;
        }
        if (stageText != null && !stageText.isBlank()) {
            this.customStageText = stageText;
        }
    }

    /** 通知启动页后台数据库与全部资源已就绪，满足最短展示时长后播放收环脉冲与淡出。 */
    public void markBootReady(Runnable onSplashComplete) {
        this.onCompleteCallback = onSplashComplete;
        this.targetProgress = 1.0;
        this.customStageText = resolveStageLabel(1.0);
        this.bootReady = true;
    }

    public double getDisplayProgress() {
        return displayProgress;
    }

    public boolean isCompleted() {
        return completeDispatched.get();
    }

    /** 供无头单元测试以确定步长推进加载页动画与状态机。 */
    public void stepForTest(double dt) {
        if (!Double.isFinite(dt) || dt <= 0.0) {
            return;
        }
        advance(dt, true);
    }

    public void stop() {
        if (timer != null) {
            try {
                timer.stop();
            } catch (Throwable ex) {
                LOGGER.log(Level.FINE, "停止启动加载页定时器跳过异常", ex);
            }
            timer = null;
        }
        lastNanos = 0L;
    }

    private void startTimer() {
        if (timer != null) {
            return;
        }
        lastNanos = 0L;
        timer = new AnimationTimer() {
            @Override
            public void handle(long now) {
                if (lastNanos == 0L) {
                    lastNanos = now;
                    render();
                    return;
                }
                double dt = Math.min(0.05, Math.max(0.0, (now - lastNanos) / 1_000_000_000.0));
                lastNanos = now;
                advance(dt, false);
                render();
            }
        };
        try {
            timer.start();
        } catch (Throwable ex) {
            LOGGER.log(Level.FINE, "无头环境下跳过启动加载页 AnimationTimer", ex);
        }
    }

    private void advance(double dt, boolean headless) {
        elapsedSeconds += dt;
        double target = targetProgress;
        double lerpRate = bootReady ? 5.2 : 3.2;
        displayProgress += (target - displayProgress) * Math.min(1.0, dt * lerpRate);
        if (bootReady && target >= 0.999 && displayProgress >= 0.992) {
            displayProgress = 1.0;
        }
        updateMotes(dt);

        if (bootReady && elapsedSeconds >= MIN_DISPLAY_SECONDS && displayProgress >= 0.995) {
            if (!finishingPhase) {
                finishingPhase = true;
                finishPhaseElapsed = 0.0;
            }
            finishPhaseElapsed += dt;
            if (finishPhaseElapsed >= RING_CLOSE_SECONDS && !fadeStarted) {
                fadeStarted = true;
                if (headless) {
                    dispatchCompleteOnce(true);
                } else {
                    startFadeOut();
                }
            }
        }
    }

    private void startFadeOut() {
        stop();
        FadeTransition ft = new FadeTransition(Duration.seconds(FADE_OUT_SECONDS), this);
        ft.setFromValue(1.0);
        ft.setToValue(0.0);
        ft.setInterpolator(Interpolator.EASE_IN);
        ft.setOnFinished(e -> dispatchCompleteOnce(false));
        try {
            ft.play();
        } catch (Throwable ex) {
            LOGGER.log(Level.FINE, "无头环境下跳过启动加载页淡出动画", ex);
            dispatchCompleteOnce(false);
        }
    }

    private void dispatchCompleteOnce(boolean sync) {
        if (!completeDispatched.compareAndSet(false, true)) {
            return;
        }
        stop();
        Runnable cb = onCompleteCallback;
        onCompleteCallback = null;
        if (cb == null) {
            return;
        }
        if (sync || Platform.isFxApplicationThread()) {
            cb.run();
        } else {
            try {
                Platform.runLater(cb);
            } catch (IllegalStateException ex) {
                cb.run();
            }
        }
    }

    private void render() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        if (w <= 2.0 || h <= 2.0) {
            return;
        }
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        g.clearRect(0, 0, w, h);

        // 1. 全屏底幕（1.00 -> 1.04 极缓呼吸缓推，零黑边 cover 裁切）
        if (bgDome != null) {
            double zoom = 1.0 + 0.02 + 0.02 * Math.sin(elapsedSeconds * 0.42);
            double iw = bgDome.getWidth();
            double ih = bgDome.getHeight();
            double baseScale = Math.max(w / iw, h / ih) * zoom;
            double sw = w / baseScale;
            double sh = h / baseScale;
            double sx = (iw - sw) * 0.5;
            double sy = (ih - sh) * 0.5;
            g.drawImage(bgDome, sx, sy, sw, sh, 0, 0, w, h);
        } else {
            g.setFill(FALLBACK_BG);
            g.fillRect(0, 0, w, h);
        }
        g.setFill(VIGNETTE);
        g.fillRect(0, 0, w, h);

        // 2. 38 颗平滑漂移的冷青晶屑与古铜微尘
        drawMotes(g, w, h);

        // 3. 居中同心双环星盘（上移至 29.5% 并留足间距，与下方标题绝不遮挡）
        double cx = w * 0.5;
        double cy = h * 0.295;
        double ringUnit = Math.min(w, h) * 0.345;
        double finishT = finishingPhase ? clamp01(finishPhaseElapsed / RING_CLOSE_SECONDS) : 0.0;
        double ringContract = 1.0 - 0.14 * (finishT * finishT);
        double breathe = 1.0 + 0.03 * Math.sin(elapsedSeconds * 2.1);

        // 柔光光晕底托
        double haloSize = ringUnit * 1.48 * (1.0 + 0.08 * finishT);
        g.save();
        g.setGlobalAlpha(0.75 + 0.20 * Math.sin(elapsedSeconds * 1.8));
        g.setFill(CENTER_HALO);
        g.fillOval(cx - haloSize * 0.5, cy - haloSize * 0.5, haloSize, haloSize);
        g.restore();

        if (outerRing != null) {
            double outerSz = ringUnit * 1.06 * ringContract;
            g.save();
            g.translate(cx, cy);
            g.rotate((elapsedSeconds * OUTER_DEG_PER_SEC) % 360.0);
            g.setGlobalAlpha(0.95);
            g.drawImage(outerRing, -outerSz * 0.5, -outerSz * 0.5, outerSz, outerSz);
            g.restore();
        } else {
            double r = ringUnit * 0.48 * ringContract;
            g.setStroke(GOLD);
            g.setLineWidth(2.4);
            g.strokeOval(cx - r, cy - r, r * 2, r * 2);
        }

        if (innerRing != null) {
            double innerSz = ringUnit * 0.70 * breathe * ringContract;
            g.save();
            g.translate(cx, cy);
            g.rotate((elapsedSeconds * INNER_DEG_PER_SEC) % 360.0);
            g.drawImage(innerRing, -innerSz * 0.5, -innerSz * 0.5, innerSz, innerSz);
            g.restore();
        } else {
            double r = ringUnit * 0.24 * breathe * ringContract;
            g.setStroke(CYAN);
            g.setLineWidth(2.0);
            g.strokeOval(cx - r, cy - r, r * 2, r * 2);
        }

        // 满 100% 时释放一道克制金青细环脉冲
        if (finishingPhase && finishT > 0.01) {
            double pulseR = ringUnit * (0.34 + 0.56 * finishT);
            double pulseAlpha = (1.0 - finishT) * 0.85;
            g.save();
            g.setGlobalAlpha(pulseAlpha);
            g.setStroke(CYAN_SOFT);
            g.setLineWidth(2.6 * (1.0 - 0.5 * finishT));
            g.strokeOval(cx - pulseR, cy - pulseR, pulseR * 2, pulseR * 2);
            double innerPulseR = pulseR * 0.88;
            g.setStroke(GOLD_BRIGHT);
            g.setLineWidth(1.4);
            g.strokeOval(cx - innerPulseR, cy - innerPulseR, innerPulseR * 2, innerPulseR * 2);
            g.restore();
        }

        // 4. 新版晶裂哥特标题（严格居中于中轴线，与星盘下缘与进度条均保持充足留白）
        double titleTopY = h * 0.515 + Math.sin(elapsedSeconds * 1.45) * 2.2;
        if (titleLogo != null) {
            double targetH = Math.min(h * 0.255, 224.0);
            double targetW = targetH * (titleLogo.getWidth() / Math.max(1.0, titleLogo.getHeight()));
            double maxLogoW = w * 0.42;
            if (targetW > maxLogoW) {
                targetW = maxLogoW;
                targetH = targetW * (titleLogo.getHeight() / Math.max(1.0, titleLogo.getWidth()));
            }
            double tx = cx - targetW * 0.5;
            double ty = titleTopY;
            g.drawImage(titleLogo, tx, ty, targetW, targetH);
            // 沿裂隙角度周期性闪过一道克制的晶光星芒（无廉价圆圈）
            double glintPhase = (elapsedSeconds % 3.8) / 3.8;
            if (glintPhase < 0.36) {
                double gt = glintPhase / 0.36;
                double gx = tx + targetW * (0.36 + 0.30 * gt);
                double gy = ty + targetH * (0.76 - 0.60 * gt);
                double ga = Math.sin(gt * Math.PI) * 0.78;
                drawFourPointStar(g, gx, gy, 9.5 + 5.5 * Math.sin(gt * Math.PI), ga);
            }
        } else {
            g.setTextAlign(TextAlignment.CENTER);
            g.setFill(TEXT_BONE);
            g.setFont(FONT_TITLE_FALLBACK);
            g.fillText("地 穹 之 上", cx, titleTopY + 92.0);
            g.setFill(GOLD);
            g.setFont(FONT_SUB_FALLBACK);
            g.fillText("A B O V E   T H E   D O M E", cx, titleTopY + 120.0);
        }

        // 5. 极细古铜冷青进度轨（严格居中，配两端对称古铜竖刻）
        double barW = Math.min(460.0, w * 0.38);
        double barH = 3.5;
        double barX = cx - barW * 0.5;
        double barY = h * 0.875;
        double p = clamp01(displayProgress);

        g.setFill(TRACK_BG);
        g.fillRect(barX, barY, barW, barH);
        g.setStroke(TRACK_BORDER);
        g.setLineWidth(1.0);
        g.strokeRect(barX - 1.0, barY - 1.0, barW + 2.0, barH + 2.0);
        g.setStroke(GOLD);
        g.setLineWidth(1.6);
        g.strokeLine(barX - 5.0, barY - 4.0, barX - 5.0, barY + barH + 4.0);
        g.strokeLine(barX + barW + 5.0, barY - 4.0, barX + barW + 5.0, barY + barH + 4.0);

        double fillW = barW * p;
        if (fillW > 0.5) {
            g.setFill(FILL_GRAD);
            g.fillRect(barX, barY, fillW, barH);
            // 游标旋转菱形晶体
            double cursorX = barX + fillW;
            double cursorY = barY + barH * 0.5;
            double dr = 6.2 + 1.0 * Math.sin(elapsedSeconds * 5.2);
            diamondX[0] = cursorX;
            diamondY[0] = cursorY - dr;
            diamondX[1] = cursorX + dr * 0.72;
            diamondY[1] = cursorY;
            diamondX[2] = cursorX;
            diamondY[2] = cursorY + dr;
            diamondX[3] = cursorX - dr * 0.72;
            diamondY[3] = cursorY;
            g.setFill(CYAN_SOFT);
            g.fillPolygon(diamondX, diamondY, 4);
            g.setStroke(Color.WHITE);
            g.setLineWidth(0.9);
            g.strokePolygon(diamondX, diamondY, 4);
        }

        String stageLabel = customStageText.isBlank() ? resolveStageLabel(p) : customStageText;
        g.setFont(FONT_STAGE);
        g.setFill(TEXT_MUTED);
        g.setTextAlign(TextAlignment.LEFT);
        g.fillText(stageLabel, barX, barY - 10.0);

        int pct = (int) Math.round(p * 100.0);
        g.setFont(FONT_PERCENT);
        g.setFill(GOLD_BRIGHT);
        g.setTextAlign(TextAlignment.RIGHT);
        g.fillText(String.format(Locale.ROOT, "%02d%%", pct), barX + barW, barY - 10.0);
    }

    private void drawMotes(GraphicsContext g, double w, double h) {
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            CrystalMote m = motes[i];
            double twinkle = 0.50 + 0.50 * Math.sin(elapsedSeconds * m.twinkleSpeed + m.phase);
            double px = m.x * w;
            double py = m.y * h;
            g.save();
            g.setGlobalAlpha(m.baseAlpha * twinkle);
            if (m.diamond) {
                g.translate(px, py);
                g.rotate(elapsedSeconds * m.spinDeg + m.phase * 45.0);
                double r = m.size * 1.15;
                drawCrystalPrism(g, r, m.gold);
                if (twinkle > 0.82) {
                    drawFourPointStar(g, 0.0, -r, r * 0.85, (twinkle - 0.82) / 0.18 * 0.85);
                }
            } else {
                g.setFill(m.gold ? GOLD : CYAN_SOFT);
                g.fillOval(px - m.size * 0.45, py - m.size * 0.45, m.size * 0.9, m.size * 0.9);
            }
            g.restore();
        }
    }

    /** 绘制 4 切面立体八面体晶屑（零圆圈光晕，零每帧对象分配）。 */
    private void drawCrystalPrism(GraphicsContext g, double r, boolean gold) {
        double hw = r * 0.50;
        double pyTop = -r;
        double pyBot = r;
        double midY = -r * 0.12;
        facetX[0] = 0.0; facetY[0] = pyTop;
        facetX[1] = -hw; facetY[1] = r * 0.08;
        facetX[2] = 0.0; facetY[2] = midY;
        g.setFill(gold ? PRISM_GOLD_TL : PRISM_CYAN_TL);
        g.fillPolygon(facetX, facetY, 3);

        facetX[0] = 0.0; facetY[0] = pyTop;
        facetX[1] = hw; facetY[1] = -r * 0.08;
        facetX[2] = 0.0; facetY[2] = midY;
        g.setFill(gold ? PRISM_GOLD_TR : PRISM_CYAN_TR);
        g.fillPolygon(facetX, facetY, 3);

        facetX[0] = -hw; facetY[0] = r * 0.08;
        facetX[1] = 0.0; facetY[1] = pyBot;
        facetX[2] = 0.0; facetY[2] = midY;
        g.setFill(gold ? PRISM_GOLD_BL : PRISM_CYAN_BL);
        g.fillPolygon(facetX, facetY, 3);

        facetX[0] = hw; facetY[0] = -r * 0.08;
        facetX[1] = 0.0; facetY[1] = pyBot;
        facetX[2] = 0.0; facetY[2] = midY;
        g.setFill(gold ? PRISM_GOLD_BR : PRISM_CYAN_BR);
        g.fillPolygon(facetX, facetY, 3);

        g.setStroke(gold ? PRISM_GOLD_SPEC : Color.WHITE);
        g.setLineWidth(0.75);
        g.strokeLine(0.0, pyTop, 0.0, midY);
        g.strokeLine(0.0, pyTop, -hw, r * 0.08);
    }

    private void drawFourPointStar(GraphicsContext g, double cx, double cy, double r, double alpha) {
        g.save();
        g.setGlobalAlpha(alpha);
        g.setFill(Color.rgb(220, 255, 248, 0.90));
        diamondX[0] = cx;
        diamondY[0] = cy - r;
        diamondX[1] = cx + r * 0.18;
        diamondY[1] = cy;
        diamondX[2] = cx;
        diamondY[2] = cy + r;
        diamondX[3] = cx - r * 0.18;
        diamondY[3] = cy;
        g.fillPolygon(diamondX, diamondY, 4);
        diamondX[0] = cx - r * 0.85;
        diamondY[0] = cy;
        diamondX[1] = cx;
        diamondY[1] = cy - r * 0.15;
        diamondX[2] = cx + r * 0.85;
        diamondY[2] = cy;
        diamondX[3] = cx;
        diamondY[3] = cy + r * 0.15;
        g.fillPolygon(diamondX, diamondY, 4);
        g.restore();
    }

    private void initMotes() {
        Random rng = new Random(0x2026075L);
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            CrystalMote m = new CrystalMote();
            resetMote(m, rng, true);
            motes[i] = m;
        }
    }

    private void resetMote(CrystalMote m, Random rng, boolean randomY) {
        m.x = rng.nextDouble();
        m.y = randomY ? rng.nextDouble() : (1.03 + rng.nextDouble() * 0.06);
        m.vx = (rng.nextDouble() - 0.5) * 0.012;
        m.vy = -(0.014 + rng.nextDouble() * 0.028);
        m.diamond = rng.nextDouble() < 0.42;
        m.gold = rng.nextDouble() < 0.36;
        m.size = m.diamond ? (2.6 + rng.nextDouble() * 3.8) : (1.4 + rng.nextDouble() * 2.4);
        m.baseAlpha = 0.25 + rng.nextDouble() * 0.52;
        m.twinkleSpeed = 1.6 + rng.nextDouble() * 2.8;
        m.phase = rng.nextDouble() * Math.PI * 2.0;
        m.spinDeg = (rng.nextDouble() - 0.5) * 42.0;
    }

    private void updateMotes(double dt) {
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            CrystalMote m = motes[i];
            m.x += (m.vx + Math.sin(elapsedSeconds * 0.8 + m.phase) * 0.005) * dt;
            m.y += m.vy * dt;
            if (m.y < -0.05) {
                m.y = 1.05;
                m.x = (m.x + 0.37) % 1.0;
            }
            if (m.x < -0.04) {
                m.x = 1.04;
            } else if (m.x > 1.04) {
                m.x = -0.04;
            }
        }
    }

    private static Image loadLightImage(String assetKey) {
        try (InputStream in = SplashLoadingPane.class.getResourceAsStream("/assets/" + assetKey)) {
            if (in == null) {
                return null;
            }
            Image img = new Image(in);
            return img.isError() ? null : img;
        } catch (Throwable ex) {
            LOGGER.log(Level.FINE, "加载启动页轻量贴图失败，自动降级为几何绘制: " + assetKey, ex);
            return null;
        }
    }

    private static double clamp01(double v) {
        if (!Double.isFinite(v)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, v));
    }

    private static final class CrystalMote {
        double x;
        double y;
        double vx;
        double vy;
        double size;
        double baseAlpha;
        double twinkleSpeed;
        double phase;
        double spinDeg;
        boolean diamond;
        boolean gold;
    }
}
