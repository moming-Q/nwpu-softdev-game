package com.nwpu.dome.system;

import javafx.animation.AnimationTimer;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.BlendMode;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;

import java.util.Random;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 悬浮晶体标题徽记组件（纯 {@link BlendMode#SRC_OVER}，30FPS 轻量微动，零 {@code setEffect}）。
 *
 * <p>包装新版 {@code title_logo_above_the_dome.png}，叠加轻柔呼吸悬浮、周期性沿裂隙斜切的
 * 冷青星芒扫光，以及 12 颗环绕漂浮的菱形冷青/古铜微晶粒，让主菜单与登录页标题鲜活高级。</p>
 */
public final class FloatingTitleEmblem extends StackPane {

    private static final Logger LOGGER = Logger.getLogger(FloatingTitleEmblem.class.getName());
    private static final long FRAME_INTERVAL_NANOS = 33_333_333L; // ~30 FPS
    private static final int MOTES = 12;
    private static final Color CYAN_CRYSTAL = Color.web("#5EEAD4");
    private static final Color GOLD_DUST = Color.web("#E2C285");
    private static final Color STAR_CORE = Color.rgb(230, 255, 249, 0.94);
    private static final Color PRISM_CYAN_TL = Color.web("#E4FFF9");
    private static final Color PRISM_CYAN_BL = Color.web("#1C5F5B");
    private static final Color PRISM_CYAN_BR = Color.web("#2EA89C");
    private static final Color PRISM_GOLD_TL = Color.web("#FFF5D6");
    private static final Color PRISM_GOLD_BL = Color.web("#7A5B2C");
    private static final Color PRISM_GOLD_BR = Color.web("#B69052");
    private final double[] triX = new double[3];
    private final double[] triY = new double[3];

    private final ImageView logoView;
    private final Canvas fxCanvas;
    private final double baseWidth;
    private final double baseHeight;
    private final double[] polyX = new double[4];
    private final double[] polyY = new double[4];
    private final OrbitMote[] motes = new OrbitMote[MOTES];
    private final AnimationTimer timer;

    private double elapsed = 0.0;
    private long lastNanos = 0L;
    private boolean running = false;

    public FloatingTitleEmblem(Image logoImage, double fitWidth) {
        this.baseWidth = Math.max(120.0, fitWidth);
        double aspect = (logoImage != null && logoImage.getWidth() > 0)
                ? (logoImage.getHeight() / logoImage.getWidth())
                : 0.575;
        this.baseHeight = this.baseWidth * aspect;

        setAlignment(Pos.CENTER);
        setMouseTransparent(true);
        setPrefSize(this.baseWidth, this.baseHeight);
        setMaxSize(this.baseWidth, this.baseHeight);
        setMinSize(this.baseWidth, this.baseHeight);

        this.logoView = new ImageView(logoImage);
        this.logoView.setPreserveRatio(true);
        this.logoView.setFitWidth(this.baseWidth);
        this.logoView.setSmooth(true);
        this.logoView.setMouseTransparent(true);

        this.fxCanvas = new Canvas(this.baseWidth + 24.0, this.baseHeight + 20.0);
        this.fxCanvas.setMouseTransparent(true);
        this.fxCanvas.setManaged(false);
        this.fxCanvas.setLayoutX(-12.0);
        this.fxCanvas.setLayoutY(-10.0);

        initMotes();
        getChildren().addAll(logoView, fxCanvas);

        this.timer = new AnimationTimer() {
            @Override
            public void handle(long now) {
                if (lastNanos == 0L) {
                    lastNanos = now;
                    renderFx();
                    return;
                }
                long delta = now - lastNanos;
                if (delta < FRAME_INTERVAL_NANOS) {
                    return;
                }
                double dt = Math.min(0.08, delta / 1_000_000_000.0);
                lastNanos = now;
                elapsed += dt;
                logoView.setTranslateY(Math.sin(elapsed * 1.45) * 2.4);
                renderFx();
            }
        };

        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                renderFx();
                start();
            } else {
                stop();
            }
        });
    }

    private void start() {
        if (running) {
            return;
        }
        running = true;
        lastNanos = 0L;
        try {
            timer.start();
        } catch (Throwable ex) {
            LOGGER.log(Level.FINE, "无头环境下跳过标题徽记动画", ex);
        }
    }

    private void stop() {
        if (!running) {
            return;
        }
        running = false;
        try {
            timer.stop();
        } catch (Throwable ex) {
            LOGGER.log(Level.FINE, "停止标题徽记动画跳过异常", ex);
        }
    }

    private void initMotes() {
        Random rng = new Random(0x7171E075L);
        for (int i = 0; i < MOTES; i++) {
            OrbitMote m = new OrbitMote();
            m.xNorm = 0.08 + rng.nextDouble() * 0.84;
            m.yNorm = 0.14 + rng.nextDouble() * 0.72;
            m.riseSpeed = 0.032 + rng.nextDouble() * 0.048;
            m.swayAmp = 0.012 + rng.nextDouble() * 0.018;
            m.size = 2.2 + rng.nextDouble() * 3.1;
            m.phase = rng.nextDouble() * Math.PI * 2.0;
            m.spinDeg = (rng.nextDouble() - 0.5) * 58.0;
            m.gold = rng.nextDouble() < 0.35;
            motes[i] = m;
        }
    }

    private void renderFx() {
        double w = fxCanvas.getWidth();
        double h = fxCanvas.getHeight();
        if (w <= 1 || h <= 1) {
            return;
        }
        GraphicsContext g = fxCanvas.getGraphicsContext2D();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        g.clearRect(0, 0, w, h);

        double bob = logoView.getTranslateY();

        // 1. 沿穹顶裂隙斜角周期性扫过一道冷青星芒（4.6s 周期）
        double cycle = (elapsed % 4.6) / 4.6;
        if (cycle < 0.32) {
            double t = cycle / 0.32;
            double sx = w * (0.37 + 0.25 * t);
            double sy = h * (0.79 - 0.62 * t) + bob;
            double a = Math.sin(t * Math.PI) * 0.86;
            double starR = 7.0 + 7.0 * Math.sin(t * Math.PI);
            drawStar(g, sx, sy, starR, a);
        }

        // 2. 裂隙中心微弱常驻呼吸星点
        double corePulse = 0.32 + 0.38 * (0.5 + 0.5 * Math.sin(elapsed * 2.8));
        drawStar(g, w * 0.505, h * 0.45 + bob, 5.2, corePulse);

        // 3. 12 颗环绕漂浮的 4 切面立体八面体微晶粒（零圆圈光晕）
        for (int i = 0; i < MOTES; i++) {
            OrbitMote m = motes[i];
            double yPos = m.yNorm - ((elapsed * m.riseSpeed + m.phase * 0.1) % 0.68);
            if (yPos < 0.04) {
                yPos += 0.68;
            }
            double xPos = m.xNorm + Math.sin(elapsed * 1.15 + m.phase) * m.swayAmp;
            double fadeEdge = Math.min(1.0, Math.min((yPos - 0.04) / 0.12, (0.76 - yPos) / 0.12));
            double twinkle = 0.45 + 0.55 * Math.sin(elapsed * 2.4 + m.phase);
            double alpha = Math.max(0.0, fadeEdge * twinkle * 0.82);
            if (alpha <= 0.02) {
                continue;
            }
            double px = xPos * w;
            double py = yPos * h + bob;
            double r = m.size * 1.12;
            double hw = r * 0.50;
            double midY = -r * 0.12;
            g.save();
            g.setGlobalAlpha(alpha);
            g.translate(px, py);
            g.rotate(elapsed * m.spinDeg + m.phase * 40.0);
            triX[0] = 0.0; triY[0] = -r;
            triX[1] = -hw; triY[1] = r * 0.08;
            triX[2] = 0.0; triY[2] = midY;
            g.setFill(m.gold ? PRISM_GOLD_TL : PRISM_CYAN_TL);
            g.fillPolygon(triX, triY, 3);
            triX[0] = 0.0; triY[0] = -r;
            triX[1] = hw; triY[1] = -r * 0.08;
            triX[2] = 0.0; triY[2] = midY;
            g.setFill(m.gold ? GOLD_DUST : CYAN_CRYSTAL);
            g.fillPolygon(triX, triY, 3);
            triX[0] = -hw; triY[0] = r * 0.08;
            triX[1] = 0.0; triY[1] = r;
            triX[2] = 0.0; triY[2] = midY;
            g.setFill(m.gold ? PRISM_GOLD_BL : PRISM_CYAN_BL);
            g.fillPolygon(triX, triY, 3);
            triX[0] = hw; triY[0] = -r * 0.08;
            triX[1] = 0.0; triY[1] = r;
            triX[2] = 0.0; triY[2] = midY;
            g.setFill(m.gold ? PRISM_GOLD_BR : PRISM_CYAN_BR);
            g.fillPolygon(triX, triY, 3);
            g.setStroke(STAR_CORE);
            g.setLineWidth(0.75);
            g.strokeLine(0.0, -r, 0.0, midY);
            g.restore();
        }
    }

    private void drawStar(GraphicsContext g, double cx, double cy, double r, double alpha) {
        g.save();
        g.setGlobalAlpha(alpha);
        g.setFill(STAR_CORE);
        polyX[0] = cx;
        polyY[0] = cy - r;
        polyX[1] = cx + r * 0.17;
        polyY[1] = cy;
        polyX[2] = cx;
        polyY[2] = cy + r;
        polyX[3] = cx - r * 0.17;
        polyY[3] = cy;
        g.fillPolygon(polyX, polyY, 4);
        polyX[0] = cx - r * 0.85;
        polyY[0] = cy;
        polyX[1] = cx;
        polyY[1] = cy - r * 0.14;
        polyX[2] = cx + r * 0.85;
        polyY[2] = cy;
        polyX[3] = cx;
        polyY[3] = cy + r * 0.14;
        g.fillPolygon(polyX, polyY, 4);
        g.restore();
    }

    private static final class OrbitMote {
        double xNorm;
        double yNorm;
        double riseSpeed;
        double swayAmp;
        double size;
        double phase;
        double spinDeg;
        boolean gold;
    }
}
