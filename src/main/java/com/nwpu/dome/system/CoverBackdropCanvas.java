package com.nwpu.dome.system;

import javafx.animation.AnimationTimer;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.ArcType;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 废土科幻动态封面背景组件（无 Effect、30FPS 限帧、对象池零热路径分配）。
 *
 * <p>优先加载类路径 {@code /assets/bg/menu_cover.jpg|png} 或本地相对路径
 * {@code assets/bg/menu_cover.jpg|png}；若均不存在，则动态绘制深岩青天空、
 * 破碎地穹剪影、废弃工业信标塔、三道缓慢呼吸的斜向丁达尔光束、雾气层、
 * 45 颗飘落灰烬粒子与底部扫描细线。</p>
 */
public final class CoverBackdropCanvas extends StackPane {

    private static final Logger LOGGER = Logger.getLogger(CoverBackdropCanvas.class.getName());
    private static final long FRAME_INTERVAL_NANOS = 33_333_333L; // ~30 FPS
    private static final int PARTICLE_COUNT = 45;
    private static final int CRYSTAL_MOTE_COUNT = 12;
    private static final String[] CLASSPATH_CANDIDATES = {
            "/assets/bg/menu_cover.jpg",
            "/assets/bg/menu_cover.png"
    };
    private static final String[] FILE_CANDIDATES = {
            "assets/bg/menu_cover.jpg",
            "assets/bg/menu_cover.png"
    };

    // 预缓存色板与渐变，避免热路径每帧分配 Color / LinearGradient
    private static final LinearGradient SKY_GRADIENT = new LinearGradient(
            0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(6, 14, 19)),
            new Stop(0.42, Color.rgb(11, 26, 35)),
            new Stop(0.76, Color.rgb(18, 41, 50)),
            new Stop(1.0, Color.rgb(12, 23, 29))
    );
    private static final LinearGradient COVER_SCRIM = new LinearGradient(
            0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(8, 20, 26, 0.90)),
            new Stop(0.50, Color.rgb(12, 28, 36, 0.56)),
            new Stop(1.0, Color.rgb(14, 32, 41, 0.28))
    );
    private static final RadialGradient HORIZON_GLOW = new RadialGradient(
            0, 0, 0.68, 0.72, 0.56, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(242, 166, 90, 0.20)),
            new Stop(0.38, Color.rgb(94, 234, 212, 0.08)),
            new Stop(1.0, Color.rgb(10, 22, 30, 0.0))
    );
    private static final LinearGradient MIST_BAND = new LinearGradient(
            0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(94, 234, 212, 0.0)),
            new Stop(0.45, Color.rgb(110, 162, 174, 0.10)),
            new Stop(1.0, Color.rgb(10, 20, 27, 0.36))
    );
    private static final Color[] ASH_COLORS = {
            Color.rgb(176, 212, 220, 0.42),
            Color.rgb(138, 176, 188, 0.32),
            Color.rgb(94, 234, 212, 0.28),
            Color.rgb(242, 166, 90, 0.46),
            Color.rgb(218, 234, 238, 0.26)
    };
    private static final Color[] BEAM_COLORS = {
            Color.rgb(242, 166, 90, 0.085),
            Color.rgb(94, 234, 212, 0.060),
            Color.rgb(242, 182, 112, 0.055)
    };
    private static final Color DOME_SILHOUETTE = Color.rgb(9, 20, 27, 0.90);
    private static final Color DOME_RIM = Color.rgb(94, 234, 212, 0.14);
    private static final Color DOME_RIB = Color.rgb(18, 42, 52, 0.56);
    private static final Color RIDGE_FAR = Color.rgb(12, 25, 33, 0.88);
    private static final Color RIDGE_NEAR = Color.rgb(7, 16, 22, 0.96);
    private static final Color TOWER_COLOR = Color.rgb(8, 17, 24, 0.96);
    private static final Color BEACON_AMBER = Color.rgb(242, 166, 90, 0.86);
    private static final Color BEACON_AMBER_HALO = Color.rgb(242, 166, 90, 0.18);
    private static final Color BEACON_CYAN = Color.rgb(94, 234, 212, 0.78);
    private static final Color BEACON_CYAN_HALO = Color.rgb(94, 234, 212, 0.16);
    private static final Color SCANLINE_COLOR = Color.rgb(94, 234, 212, 0.032);
    private static final Color CONTENT_DIM_OVERLAY = Color.rgb(7, 16, 22, 0.42);
    private static final Color TICK_COLOR = Color.rgb(94, 234, 212, 0.16);

    private static final double[] BEAM_X_FRAC = {0.26, 0.56, 0.80};
    private static final double[] BEAM_TOP_WIDTH = {0.06, 0.09, 0.05};
    private static final double[] BEAM_BOTTOM_WIDTH = {0.19, 0.24, 0.15};
    private static final double[] BEAM_PHASE = {0.0, 2.1, 4.3};
    private static final double[] BEAM_SPEED = {0.32, 0.24, 0.38};

    private static final double[] RIDGE_FAR_X = {0.0, 0.12, 0.24, 0.39, 0.52, 0.66, 0.78, 0.91, 1.0};
    private static final double[] RIDGE_FAR_Y = {0.72, 0.67, 0.70, 0.63, 0.68, 0.61, 0.66, 0.64, 0.70};
    private static final double[] RIDGE_NEAR_X = {0.0, 0.14, 0.28, 0.44, 0.60, 0.75, 0.88, 1.0};
    private static final double[] RIDGE_NEAR_Y = {0.82, 0.77, 0.81, 0.78, 0.83, 0.76, 0.80, 0.83};

    private final double[] beamPolyX = new double[4];
    private final double[] beamPolyY = new double[4];
    private final double[] ridgePolyX = new double[12];
    private final double[] ridgePolyY = new double[12];
    private final double[] coolingTowerX = new double[4];
    private final double[] coolingTowerY = new double[4];

    /** 背景暗角压制模式。 */
    public enum ScrimMode {
        /** 裸露 2K 封面原画，仅在左下角柔和压暗承托无框衬线标题。 */
        COVER_EXPOSED,
        /** 内容页压暗模式（战绩/管理/结案卷轴）。 */
        CONTENT_DIM,
        /** 选关全屏实景展示模式（底部与右侧轻压暗）。 */
        LEVEL_SHOWCASE
    }

    private static final LinearGradient COVER_EXPOSED_SCRIM = new LinearGradient(
            0, 1, 0.62, 0.12, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(14, 32, 41, 0.90)),
            new Stop(0.42, Color.rgb(14, 32, 41, 0.44)),
            new Stop(1.0, Color.rgb(14, 32, 41, 0.0))
    );
    private static final LinearGradient LEVEL_TOP_SCRIM = new LinearGradient(
            0.0, 0.0, 0.0, 1.0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(14, 32, 41, 0.78)),
            new Stop(1.0, Color.rgb(14, 32, 41, 0.0))
    );
    private static final LinearGradient LEVEL_RIGHT_SCRIM = new LinearGradient(
            0.0, 0.0, 1.0, 0.0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(10, 14, 18, 0.14)),
            new Stop(0.60, Color.rgb(10, 14, 18, 0.18)),
            new Stop(1.0, Color.rgb(10, 14, 18, 0.72))
    );
    private static final LinearGradient LEVEL_BOTTOM_SCRIM = new LinearGradient(
            0.0, 0.0, 0.0, 1.0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(10, 14, 18, 0.0)),
            new Stop(0.70, Color.rgb(10, 14, 18, 0.12)),
            new Stop(1.0, Color.rgb(10, 14, 18, 0.84))
    );

    private final Canvas canvas = new Canvas();
    private final Map<String, Image> resourceImageCache = new HashMap<>();
    private Image coverImage;
    private final ScrimMode scrimMode;
    private final boolean dimmedForContent;
    private final AshParticle[] particles = new AshParticle[PARTICLE_COUNT];
    private final CrystalMote[] crystalMotes = new CrystalMote[CRYSTAL_MOTE_COUNT];
    private final double[] crystalPolyX = new double[4];
    private final double[] crystalPolyY = new double[4];
    private static final Color CRYSTAL_CYAN = Color.rgb(94, 234, 212, 0.72);
    private static final Color CRYSTAL_GOLD = Color.rgb(226, 194, 133, 0.68);
    private static final Color PRISM_CYAN_TL = Color.web("#E4FFF9");
    private static final Color PRISM_CYAN_TR = Color.web("#5EEAD4");
    private static final Color PRISM_CYAN_BL = Color.web("#1C5F5B");
    private static final Color PRISM_CYAN_BR = Color.web("#2EA89C");
    private static final Color PRISM_CYAN_SPEC = Color.WHITE;
    private static final Color PRISM_GOLD_TL = Color.web("#FFF5D6");
    private static final Color PRISM_GOLD_TR = Color.web("#E2C285");
    private static final Color PRISM_GOLD_BL = Color.web("#7A5B2C");
    private static final Color PRISM_GOLD_BR = Color.web("#B69052");
    private static final Color PRISM_GOLD_SPEC = Color.web("#FFF8E4");
    private final double[] facetX = new double[3];
    private final double[] facetY = new double[3];
    private final Random random = new Random(20260715L);

    private final AnimationTimer timer;
    private boolean running;
    private long lastFrameNanos;
    private double elapsedSeconds;

    public CoverBackdropCanvas() {
        this(ScrimMode.COVER_EXPOSED);
    }

    public CoverBackdropCanvas(boolean dimmedForContent) {
        this(dimmedForContent ? ScrimMode.CONTENT_DIM : ScrimMode.COVER_EXPOSED);
    }

    public CoverBackdropCanvas(ScrimMode scrimMode) {
        this.scrimMode = scrimMode != null ? scrimMode : ScrimMode.COVER_EXPOSED;
        this.dimmedForContent = this.scrimMode == ScrimMode.CONTENT_DIM;
        this.coverImage = loadCoverImage();
        initParticlePool();

        setMinSize(0, 0);
        setMouseTransparent(true);
        getStyleClass().add("m4-backdrop-host");

        canvas.setManaged(false);
        canvas.setMouseTransparent(true);
        canvas.widthProperty().bind(widthProperty());
        canvas.heightProperty().bind(heightProperty());
        getChildren().add(canvas);

        widthProperty().addListener((obs, oldVal, newVal) -> render());
        heightProperty().addListener((obs, oldVal, newVal) -> render());

        this.timer = new AnimationTimer() {
            @Override
            public void handle(long now) {
                if (lastFrameNanos == 0L) {
                    lastFrameNanos = now;
                    render();
                    return;
                }
                long deltaNanos = now - lastFrameNanos;
                if (deltaNanos < FRAME_INTERVAL_NANOS) {
                    return;
                }
                double dt = Math.min(0.08, deltaNanos / 1_000_000_000.0);
                lastFrameNanos = now;
                elapsedSeconds += dt;
                updateParticles(dt);
                render();
            }
        };

        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                render();
                startAnimation();
            } else {
                stopAnimation();
            }
        });
    }

    public boolean hasCoverImage() {
        return coverImage != null;
    }

    /** 实时切换全屏背景图（如选关页在 1-1 / 1-2 / 1-3 2K 实景图之间无缝切换）；缺图时保留默认封面。 */
    public void setBackgroundResource(String classpathResource) {
        if (classpathResource == null || classpathResource.isBlank()) {
            return;
        }
        String normalized = classpathResource.startsWith("/") ? classpathResource : ("/" + classpathResource);
        Image img;
        if (resourceImageCache.containsKey(normalized)) {
            img = resourceImageCache.get(normalized);
        } else {
            img = loadSingleClasspathImage(normalized);
            resourceImageCache.put(normalized, img);
        }
        if (img != null) {
            this.coverImage = img;
            render();
        }
    }

    private static Image loadSingleClasspathImage(String resourcePath) {
        try (InputStream stream = CoverBackdropCanvas.class.getResourceAsStream(resourcePath)) {
            if (stream != null) {
                Image img = new Image(stream);
                if (!img.isError() && img.getWidth() > 0) {
                    return img;
                }
            }
        } catch (Exception ex) {
            LOGGER.log(Level.FINE, "加载指定背景图失败: " + resourcePath, ex);
        }
        return null;
    }

    public void startAnimation() {
        if (!running) {
            running = true;
            lastFrameNanos = 0L;
            timer.start();
        }
    }

    public void stopAnimation() {
        if (running) {
            running = false;
            timer.stop();
        }
    }

    private void initParticlePool() {
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            AshParticle p = new AshParticle();
            resetParticle(p, true);
            particles[i] = p;
        }
        for (int i = 0; i < CRYSTAL_MOTE_COUNT; i++) {
            CrystalMote c = new CrystalMote();
            c.x = random.nextDouble();
            c.y = random.nextDouble();
            c.vx = (random.nextDouble() - 0.5) * 0.008;
            c.vy = -(0.010 + random.nextDouble() * 0.018);
            c.size = 3.0 + random.nextDouble() * 4.0;
            c.phase = random.nextDouble() * Math.PI * 2.0;
            c.spinDeg = (random.nextDouble() - 0.5) * 32.0;
            c.gold = (i % 3 == 0);
            crystalMotes[i] = c;
        }
    }

    private void resetParticle(AshParticle p, boolean randomY) {
        p.x = random.nextDouble();
        p.y = randomY ? random.nextDouble() : -0.04 - random.nextDouble() * 0.08;
        p.vx = 0.008 + random.nextDouble() * 0.022;
        p.vy = 0.018 + random.nextDouble() * 0.036;
        p.size = 1.2 + random.nextDouble() * 2.4;
        p.swayAmp = 0.004 + random.nextDouble() * 0.009;
        p.swayPhase = random.nextDouble() * Math.PI * 2.0;
        p.colorIndex = random.nextInt(ASH_COLORS.length);
    }

    private void updateParticles(double dt) {
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            AshParticle p = particles[i];
            p.x += (p.vx + Math.sin(elapsedSeconds * 1.1 + p.swayPhase) * p.swayAmp) * dt;
            p.y += p.vy * dt;
            if (p.y > 1.05 || p.x > 1.06) {
                resetParticle(p, false);
                if (p.x > 1.06) {
                    p.x = -0.03;
                    p.y = random.nextDouble();
                }
            }
        }
        for (int i = 0; i < CRYSTAL_MOTE_COUNT; i++) {
            CrystalMote c = crystalMotes[i];
            c.x += (c.vx + Math.sin(elapsedSeconds * 0.7 + c.phase) * 0.004) * dt;
            c.y += c.vy * dt;
            if (c.y < -0.05) {
                c.y = 1.05;
                c.x = random.nextDouble();
            }
            if (c.x < -0.04) {
                c.x = 1.04;
            } else if (c.x > 1.04) {
                c.x = -0.04;
            }
        }
    }

    private void render() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        if (w <= 1 || h <= 1) {
            return;
        }
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.clearRect(0, 0, w, h);

        if (coverImage != null) {
            drawCoverImage(gc, coverImage, w, h);
            if (scrimMode == ScrimMode.COVER_EXPOSED) {
                gc.setFill(COVER_EXPOSED_SCRIM);
                gc.fillRect(0, 0, w, h);
            } else if (scrimMode == ScrimMode.LEVEL_SHOWCASE) {
                gc.setFill(LEVEL_TOP_SCRIM);
                gc.fillRect(0, 0, w, 86);
                gc.setFill(LEVEL_RIGHT_SCRIM);
                gc.fillRect(0, 0, w, h);
                gc.setFill(LEVEL_BOTTOM_SCRIM);
                gc.fillRect(0, 0, w, h);
            } else {
                gc.setFill(COVER_SCRIM);
                gc.fillRect(0, 0, w, h);
            }
        } else {
            drawProceduralScene(gc, w, h);
        }

        if (dimmedForContent) {
            gc.setFill(CONTENT_DIM_OVERLAY);
            gc.fillRect(0, 0, w, h);
        }

        drawParticles(gc, w, h);
        if (scrimMode == ScrimMode.CONTENT_DIM) {
            drawScanlinesAndTicks(gc, w, h);
        }
    }

    private void drawCoverImage(GraphicsContext gc, Image img, double w, double h) {
        double iw = img.getWidth();
        double ih = img.getHeight();
        if (iw <= 0 || ih <= 0) {
            gc.setFill(SKY_GRADIENT);
            gc.fillRect(0, 0, w, h);
            return;
        }
        double scale = Math.max(w / iw, h / ih);
        double sw = w / scale;
        double sh = h / scale;
        double sx = (iw - sw) * 0.5;
        double sy = (ih - sh) * 0.5;
        gc.drawImage(img, sx, sy, sw, sh, 0, 0, w, h);
    }

    private void drawProceduralScene(GraphicsContext gc, double w, double h) {
        // 1. 深岩青天空渐变 + 地平线暖琥珀/冷青微光
        gc.setFill(SKY_GRADIENT);
        gc.fillRect(0, 0, w, h);
        gc.setFill(HORIZON_GLOW);
        gc.fillRect(0, 0, w, h);

        // 2. 远处破碎地穹穹顶剪影
        drawBrokenDome(gc, w, h);

        // 3. 远山与中景工业废墟剪影
        drawRidge(gc, w, h, RIDGE_FAR_X, RIDGE_FAR_Y, RIDGE_FAR);
        drawIndustrialTowers(gc, w, h);

        // 4. 三道缓慢呼吸晃动的斜向丁达尔光束
        drawTyndallBeams(gc, w, h);

        // 5. 近景地形与雾气层
        drawRidge(gc, w, h, RIDGE_NEAR_X, RIDGE_NEAR_Y, RIDGE_NEAR);
        double mistDrift = Math.sin(elapsedSeconds * 0.18) * 14.0;
        gc.setFill(MIST_BAND);
        gc.fillRect(0, h * 0.62 + mistDrift * 0.25, w, h * 0.38);
    }

    private void drawBrokenDome(GraphicsContext gc, double w, double h) {
        double cx = w * 0.68;
        double cy = h * 0.80;
        double r = Math.min(w * 0.44, h * 0.72);
        double left = cx - r;
        double top = cy - r;
        double d = r * 2.0;

        // 穹顶主壳（顶部偏右留出破碎缺口）
        gc.setStroke(DOME_SILHOUETTE);
        gc.setLineWidth(Math.max(10.0, r * 0.045));
        gc.strokeArc(left, top, d, d, 118, 66, ArcType.OPEN);
        gc.strokeArc(left, top, d, d, 8, 68, ArcType.OPEN);

        // 细微冷青边缘反光
        gc.setStroke(DOME_RIM);
        gc.setLineWidth(1.6);
        gc.strokeArc(left + 3, top + 3, d - 6, d - 6, 118, 66, ArcType.OPEN);
        gc.strokeArc(left + 3, top + 3, d - 6, d - 6, 8, 68, ArcType.OPEN);

        // 暴露的网格肋梁
        gc.setStroke(DOME_RIB);
        gc.setLineWidth(1.5);
        gc.strokeArc(cx - r * 0.56, top + r * 0.06, r * 1.12, d * 0.94, 108, 72, ArcType.OPEN);
        gc.strokeArc(cx - r * 0.26, top + r * 0.02, r * 0.52, d * 0.98, 2, 74, ArcType.OPEN);
        gc.strokeLine(cx - r * 0.82, cy - r * 0.34, cx + r * 0.82, cy - r * 0.34);
        gc.strokeLine(cx - r * 0.92, cy - r * 0.14, cx + r * 0.92, cy - r * 0.14);
    }

    private void drawIndustrialTowers(GraphicsContext gc, double w, double h) {
        gc.setFill(TOWER_COLOR);

        // 左侧远方信标主塔
        double t1x = w * 0.52;
        double t1Base = h * 0.72;
        double t1h = h * 0.26;
        gc.fillRect(t1x, t1Base - t1h, 14, t1h);
        gc.fillRect(t1x - 10, t1Base - t1h * 0.36, 34, t1h * 0.36);
        gc.fillRect(t1x + 5, t1Base - t1h - h * 0.09, 3, h * 0.09);

        // 中右冷却塔剪影
        double t2x = w * 0.73;
        double t2Base = h * 0.74;
        coolingTowerX[0] = t2x - 28;
        coolingTowerX[1] = t2x - 16;
        coolingTowerX[2] = t2x + 16;
        coolingTowerX[3] = t2x + 28;
        coolingTowerY[0] = t2Base;
        coolingTowerY[1] = t2Base - h * 0.17;
        coolingTowerY[2] = t2Base - h * 0.17;
        coolingTowerY[3] = t2Base;
        gc.fillPolygon(coolingTowerX, coolingTowerY, 4);
        // 右侧通讯天线塔
        double t3x = w * 0.85;
        double t3Base = h * 0.74;
        double t3h = h * 0.31;
        gc.fillRect(t3x, t3Base - t3h, 9, t3h);
        gc.fillRect(t3x - 8, t3Base - t3h * 0.68, 25, 4);
        gc.fillRect(t3x - 6, t3Base - t3h * 0.45, 21, 3);
        gc.fillRect(t3x + 3, t3Base - t3h - h * 0.07, 2.5, h * 0.07);

        // 远景矮厂房
        gc.fillRect(w * 0.57, h * 0.66, w * 0.08, h * 0.10);
        gc.fillRect(w * 0.60, h * 0.62, w * 0.025, h * 0.045);

        // 呼吸信标灯（无 Effect，双层圆模拟微光）
        double pulseA = 0.55 + 0.45 * Math.sin(elapsedSeconds * 2.1);
        double pulseB = 0.50 + 0.50 * Math.sin(elapsedSeconds * 1.45 + 1.8);

        gc.setGlobalAlpha(pulseA);
        gc.setFill(BEACON_AMBER_HALO);
        gc.fillOval(t1x + 6.5 - 11, t1Base - t1h - h * 0.09 - 11, 22, 22);
        gc.setFill(BEACON_AMBER);
        gc.fillOval(t1x + 6.5 - 2.6, t1Base - t1h - h * 0.09 - 2.6, 5.2, 5.2);

        gc.setGlobalAlpha(pulseB);
        gc.setFill(BEACON_CYAN_HALO);
        gc.fillOval(t3x + 4.2 - 10, t3Base - t3h - h * 0.07 - 10, 20, 20);
        gc.setFill(BEACON_CYAN);
        gc.fillOval(t3x + 4.2 - 2.4, t3Base - t3h - h * 0.07 - 2.4, 4.8, 4.8);
        gc.setGlobalAlpha(1.0);
    }

    private void drawTyndallBeams(GraphicsContext gc, double w, double h) {
        for (int i = 0; i < 3; i++) {
            double sway = Math.sin(elapsedSeconds * BEAM_SPEED[i] + BEAM_PHASE[i]) * w * 0.028;
            double alphaPulse = 0.68 + 0.32 * Math.sin(elapsedSeconds * (BEAM_SPEED[i] * 1.6) + BEAM_PHASE[i]);
            double topCx = w * BEAM_X_FRAC[i] + sway;
            double botCx = topCx + w * 0.14 + sway * 0.4;
            double tw = w * BEAM_TOP_WIDTH[i];
            double bw = w * BEAM_BOTTOM_WIDTH[i];

            beamPolyX[0] = topCx - tw * 0.5;
            beamPolyY[0] = 0;
            beamPolyX[1] = topCx + tw * 0.5;
            beamPolyY[1] = 0;
            beamPolyX[2] = botCx + bw * 0.5;
            beamPolyY[2] = h;
            beamPolyX[3] = botCx - bw * 0.5;
            beamPolyY[3] = h;

            gc.setGlobalAlpha(alphaPulse);
            gc.setFill(BEAM_COLORS[i]);
            gc.fillPolygon(beamPolyX, beamPolyY, 4);
        }
        gc.setGlobalAlpha(1.0);
    }

    private void drawRidge(GraphicsContext gc, double w, double h, double[] xs, double[] ys, Color fill) {
        int n = xs.length;
        for (int i = 0; i < n; i++) {
            ridgePolyX[i] = xs[i] * w;
            ridgePolyY[i] = ys[i] * h;
        }
        ridgePolyX[n] = w;
        ridgePolyY[n] = h;
        ridgePolyX[n + 1] = 0;
        ridgePolyY[n + 1] = h;
        gc.setFill(fill);
        gc.fillPolygon(ridgePolyX, ridgePolyY, n + 2);
    }

    private void drawParticles(GraphicsContext gc, double w, double h) {
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            AshParticle p = particles[i];
            gc.setFill(ASH_COLORS[p.colorIndex]);
            double px = p.x * w;
            double py = p.y * h;
            gc.fillOval(px, py, p.size, p.size);
        }
        // 4 切面立体八面体微晶体粒子（零圆圈光晕，靠切面明暗与高光棱线呈现立体晶感）
        for (int i = 0; i < CRYSTAL_MOTE_COUNT; i++) {
            CrystalMote c = crystalMotes[i];
            double twinkle = 0.48 + 0.52 * Math.sin(elapsedSeconds * 1.9 + c.phase);
            double px = c.x * w;
            double py = c.y * h;
            double r = c.size * 1.18;
            double hw = r * 0.50;
            double midY = -r * 0.12;
            gc.save();
            gc.setGlobalAlpha(0.55 + 0.40 * twinkle);
            gc.translate(px, py);
            gc.rotate(elapsedSeconds * c.spinDeg + c.phase * 35.0);

            // 上左受光高光切面
            facetX[0] = 0.0; facetY[0] = -r;
            facetX[1] = -hw; facetY[1] = r * 0.08;
            facetX[2] = 0.0; facetY[2] = midY;
            gc.setFill(c.gold ? PRISM_GOLD_TL : PRISM_CYAN_TL);
            gc.fillPolygon(facetX, facetY, 3);
            // 上右主色切面
            facetX[0] = 0.0; facetY[0] = -r;
            facetX[1] = hw; facetY[1] = -r * 0.08;
            facetX[2] = 0.0; facetY[2] = midY;
            gc.setFill(c.gold ? PRISM_GOLD_TR : PRISM_CYAN_TR);
            gc.fillPolygon(facetX, facetY, 3);
            // 下左背光深色切面
            facetX[0] = -hw; facetY[0] = r * 0.08;
            facetX[1] = 0.0; facetY[1] = r;
            facetX[2] = 0.0; facetY[2] = midY;
            gc.setFill(c.gold ? PRISM_GOLD_BL : PRISM_CYAN_BL);
            gc.fillPolygon(facetX, facetY, 3);
            // 下右次反光切面
            facetX[0] = hw; facetY[0] = -r * 0.08;
            facetX[1] = 0.0; facetY[1] = r;
            facetX[2] = 0.0; facetY[2] = midY;
            gc.setFill(c.gold ? PRISM_GOLD_BR : PRISM_CYAN_BR);
            gc.fillPolygon(facetX, facetY, 3);
            // 锋利高光棱线
            gc.setStroke(c.gold ? PRISM_GOLD_SPEC : PRISM_CYAN_SPEC);
            gc.setLineWidth(0.85);
            gc.strokeLine(0.0, -r, 0.0, midY);
            gc.strokeLine(0.0, -r, -hw, r * 0.08);
            // 峰值闪烁时于顶棱触发细锐四角星芒（无圆形底托）
            if (twinkle > 0.80) {
                double sr = r * (0.72 + (twinkle - 0.80) * 1.8);
                gc.setFill(c.gold ? PRISM_GOLD_SPEC : PRISM_CYAN_SPEC);
                crystalPolyX[0] = 0.0; crystalPolyY[0] = -r - sr;
                crystalPolyX[1] = sr * 0.14; crystalPolyY[1] = -r;
                crystalPolyX[2] = 0.0; crystalPolyY[2] = -r + sr;
                crystalPolyX[3] = -sr * 0.14; crystalPolyY[3] = -r;
                gc.fillPolygon(crystalPolyX, crystalPolyY, 4);
                crystalPolyX[0] = -sr * 0.80; crystalPolyY[0] = -r;
                crystalPolyX[1] = 0.0; crystalPolyY[1] = -r - sr * 0.14;
                crystalPolyX[2] = sr * 0.80; crystalPolyY[2] = -r;
                crystalPolyX[3] = 0.0; crystalPolyY[3] = -r + sr * 0.14;
                gc.fillPolygon(crystalPolyX, crystalPolyY, 4);
            }
            gc.restore();
        }
    }

    private void drawScanlinesAndTicks(GraphicsContext gc, double w, double h) {
        gc.setStroke(SCANLINE_COLOR);
        gc.setLineWidth(1.0);
        double startY = Math.max(0.0, h * 0.72);
        for (double y = startY; y < h; y += 6.0) {
            gc.strokeLine(0, y, w, y);
        }
        gc.setStroke(TICK_COLOR);
        double base = h - 22.0;
        gc.strokeLine(28.0, base, w - 28.0, base);
        for (double x = 28.0; x <= w - 28.0; x += 120.0) {
            gc.strokeLine(x, base - 4.0, x, base + 4.0);
        }
    }

    private static Image loadCoverImage() {
        for (String resourcePath : CLASSPATH_CANDIDATES) {
            try (InputStream stream = CoverBackdropCanvas.class.getResourceAsStream(resourcePath)) {
                if (stream != null) {
                    Image img = new Image(stream);
                    if (!img.isError() && img.getWidth() > 0) {
                        return img;
                    }
                }
            } catch (Exception ex) {
                LOGGER.log(Level.FINE, "加载类路径封面图失败: " + resourcePath, ex);
            }
        }
        for (String filePath : FILE_CANDIDATES) {
            try {
                Path path = Path.of(filePath);
                if (Files.isRegularFile(path)) {
                    Image img = new Image(path.toUri().toString());
                    if (!img.isError() && img.getWidth() > 0) {
                        return img;
                    }
                }
            } catch (Exception ex) {
                LOGGER.log(Level.FINE, "加载本地封面图失败: " + filePath, ex);
            }
        }
        return null;
    }

    private static final class AshParticle {
        double x;
        double y;
        double vx;
        double vy;
        double size;
        double swayAmp;
        double swayPhase;
        int colorIndex;
    }

    private static final class CrystalMote {
        double x;
        double y;
        double vx;
        double vy;
        double size;
        double phase;
        double spinDeg;
        boolean gold;
    }
}
