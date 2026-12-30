package com.nwpu.dome.engine;

import com.nwpu.dome.api.AssetKeys;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.BlendMode;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.ArcType;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.Optional;

/**
 * 前哨失守失败演出：防御塔水晶崩解 → 巨塔整体崩塌 → 07 与阿锈吐血并飞天逃离。
 *
 * <p>纯 Canvas {@code SRC_OVER} 绘制，不修改任何战斗逻辑、回放序列或 API 契约；
 * 由 {@code EngineBattleStarter} 在战败结算前触发，播放完毕后回调进入结算页。</p>
 */
public final class DefeatCinematicOverlay {

    public static final double DURATION = 3.00;
    public static final double CRYSTAL_SHATTER_TIME = 0.10;
    public static final double TOWER_COLLAPSE_START = 0.26;
    public static final double TOWER_COLLAPSE_END = 1.42;
    public static final double CHARACTER_HIT_TIME = 0.52;
    public static final double CHARACTER_FLIGHT_START = 0.84;
    public static final double CHARACTER_FLIGHT_END = 2.35;
    public static final double BANNER_START_TIME = 1.42;

    private static final double W = 1280.0;
    private static final double H = 720.0;
    private static final double TOWER_SIZE = SpriteRenderer.BEACON_TOWER_DRAW_HEIGHT;
    private static final int CRYSTAL_SHARDS = 20;
    private static final int BLOOD_DROPS = 12;

    private static final Color SKY_TOP = Color.web("#090609");
    private static final Color SKY_MID = Color.web("#21090D");
    private static final Color SKY_LOW = Color.web("#13070B");
    private static final Color GROUND_DARK = Color.rgb(5, 5, 8, 0.97);
    private static final Color GROUND_RIM = Color.rgb(160, 55, 48, 0.34);
    private static final Color DUST_DARK = Color.rgb(22, 16, 18, 0.58);
    private static final Color DUST_WARM = Color.rgb(75, 52, 48, 0.34);
    private static final Color BLOOD_RED = Color.web("#B90F23");
    private static final Color BLOOD_DARK = Color.web("#710915");
    private static final Color CRYSTAL_CYAN = Color.web("#7CEBEA");
    private static final Color CRYSTAL_WHITE = Color.web("#F6FFFF");
    private static final Color CRYSTAL_RED = Color.web("#F05A63");
    private static final Color BANNER_RED = Color.web("#E3424E");
    private static final Color BANNER_BONE = Color.web("#F2E7D5");
    private static final Color SHADOW = Color.rgb(0, 0, 0, 0.52);
    private static final Color[] CRYSTAL_COLORS = {CRYSTAL_CYAN, CRYSTAL_WHITE, CRYSTAL_RED};
    private static final Font FONT_BANNER = Font.font("STSong", FontWeight.BOLD, 46.0);
    private static final Font FONT_BANNER_SUB = Font.font("Georgia", FontWeight.BOLD, 13.0);

    private static final LinearGradient SKY_GRADIENT = new LinearGradient(
            0.0, 0.0, 0.0, 1.0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, SKY_TOP),
            new Stop(0.62, SKY_MID),
            new Stop(1.0, SKY_LOW)
    );

    private final AssetManager assetManager;

    private boolean active;
    private double elapsed;
    private double beaconX;
    private double beaconY;
    private double captainX;
    private double captainY;
    private double lowerX;
    private double lowerY;
    private Runnable onComplete;
    private boolean completionDispatched;

    public DefeatCinematicOverlay(AssetManager assetManager) {
        this.assetManager = assetManager;
    }

    public void setOnComplete(Runnable onComplete) {
        this.onComplete = onComplete;
    }

    public boolean isActive() {
        return active;
    }

    public double getElapsed() {
        return elapsed;
    }

    public void trigger(double beaconX, double beaconY,
                        double captainX, double captainY,
                        double lowerX, double lowerY) {
        this.beaconX = beaconX;
        this.beaconY = beaconY;
        this.captainX = captainX;
        this.captainY = captainY;
        this.lowerX = lowerX;
        this.lowerY = lowerY;
        this.elapsed = 0.0;
        this.active = true;
        this.completionDispatched = false;
    }

    public void update(double dt) {
        if (!active) {
            return;
        }
        elapsed += Math.max(0.0, dt);
        if (elapsed >= DURATION) {
            elapsed = DURATION;
            active = false;
            if (!completionDispatched) {
                completionDispatched = true;
                Runnable callback = onComplete;
                if (callback != null) {
                    callback.run();
                }
            }
        }
    }

    public void skip() {
        if (!active) {
            return;
        }
        elapsed = DURATION;
        active = false;
        if (!completionDispatched) {
            completionDispatched = true;
            Runnable callback = onComplete;
            if (callback != null) {
                callback.run();
            }
        }
    }

    public void render(GraphicsContext g) {
        if (g == null || !active) {
            return;
        }
        double t = Math.max(0.0, Math.min(DURATION, elapsed));
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);

        drawBackdrop(g, t);
        drawTowerCollapse(g, t);
        drawCrystalShards(g, t);
        drawCharacters(g, t);
        drawBanner(g, t);
        drawFinalFade(g, t);
        g.restore();
    }

    private void drawBackdrop(GraphicsContext g, double t) {
        // 失败瞬间直接切入暗红失守场景，避免角色/巨塔在残留战场上叠影
        double cover = 1.0;
        g.save();
        g.setGlobalAlpha(cover);
        g.setFill(SKY_GRADIENT);
        g.fillRect(0.0, 0.0, W, H);

        // 血月/失守余烬：塔后缓缓脉动的暗红辉光
        double pulse = 0.5 + 0.5 * Math.sin(t * 3.1);
        g.setGlobalAlpha(cover * (0.16 + 0.05 * pulse));
        g.setFill(Color.web("#8E1622"));
        g.fillOval(beaconX - 270.0, beaconY - 620.0, 540.0, 540.0);
        g.setGlobalAlpha(cover * 0.20);
        g.setFill(Color.web("#4A0D14"));
        g.fillOval(beaconX - 430.0, beaconY - 760.0, 860.0, 860.0);

        // 地面与远处废墟轮廓
        g.setGlobalAlpha(cover);
        g.setFill(GROUND_DARK);
        g.fillRect(0.0, beaconY - 12.0, W, H - beaconY + 12.0);
        g.setStroke(GROUND_RIM);
        g.setLineWidth(1.4);
        g.strokeLine(0.0, beaconY - 12.0, W, beaconY - 12.0);
        g.setFill(Color.rgb(9, 9, 14, 0.96));
        g.fillPolygon(new double[]{0.0, 110.0, 200.0, 290.0, 430.0, 620.0, 800.0, 990.0, 1170.0, 1280.0},
                new double[]{beaconY - 12.0, beaconY - 42.0, beaconY - 30.0, beaconY - 54.0,
                        beaconY - 34.0, beaconY - 48.0, beaconY - 28.0, beaconY - 44.0,
                        beaconY - 26.0, beaconY - 38.0}, 10);
        g.restore();
        g.setGlobalAlpha(1.0);
    }

    private void drawTowerCollapse(GraphicsContext g, double t) {
        Image tower = resolveTowerImage();
        double collapse = clamp01((t - TOWER_COLLAPSE_START)
                / (TOWER_COLLAPSE_END - TOWER_COLLAPSE_START));
        double tiltDeg = collapse <= 0.0 ? 0.0 : 76.0 * collapse * collapse;
        double wobble = collapse <= 0.0 ? Math.sin(t * 94.0) * 1.7 * clamp01(t / 0.26) : 0.0;
        double drop = collapse > 0.0 ? 18.0 * collapse * collapse : 0.0;

        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        g.translate(beaconX + wobble, beaconY + drop);
        g.rotate(tiltDeg);
        if (tower != null) {
            double footRatio = assetManager != null
                    ? assetManager.getUnifiedFootBaselineRatio(AssetManager.SHEET_BEACON_TOWER, true)
                    : 0.98;
            g.drawImage(tower, -TOWER_SIZE * 0.5, -TOWER_SIZE * footRatio, TOWER_SIZE, TOWER_SIZE);
        } else {
            drawFallbackTower(g);
        }
        g.restore();

        // 崩塔砸地冲击环与扬尘
        if (collapse > 0.18) {
            double d = clamp01((collapse - 0.18) / 0.82);
            double radius = 74.0 + 250.0 * d;
            g.setGlobalAlpha((1.0 - d) * 0.52);
            g.setStroke(Color.rgb(232, 95, 78, 0.52));
            g.setLineWidth(2.6 * (1.0 - d * 0.55));
            g.strokeArc(beaconX - radius, beaconY - radius * 0.24 - 4.0,
                    radius * 2.0, radius * 0.48, 0.0, 360.0, ArcType.OPEN);
            g.setGlobalAlpha(1.0);
        }
        drawCollapseDust(g, t);
    }

    private Image resolveTowerImage() {
        if (assetManager == null) {
            return null;
        }
        Optional<Image[]> frames = assetManager.getAutoFlipbookFrames(AssetManager.SHEET_BEACON_TOWER);
        if (frames.isPresent() && frames.get().length > 0) {
            return frames.get()[0];
        }
        return assetManager.getImage(AssetKeys.PROP_BEACON_TOWER).orElse(null);
    }

    private static void drawFallbackTower(GraphicsContext g) {
        g.setFill(Color.web("#17252B"));
        g.fillPolygon(new double[]{-42.0, -22.0, 0.0, 22.0, 42.0},
                new double[]{0.0, -300.0, -372.0, -300.0, 0.0}, 5);
        g.setFill(Color.web("#7CEBEA"));
        g.fillPolygon(new double[]{0.0, 18.0, 0.0, -18.0},
                new double[]{-352.0, -328.0, -300.0, -328.0}, 4);
    }

    private void drawCollapseDust(GraphicsContext g, double t) {
        double start = TOWER_COLLAPSE_START + 0.18;
        double local = t - start;
        if (local <= 0.0) {
            return;
        }
        g.save();
        for (int i = 0; i < 7; i++) {
            double phase = (local * (0.84 + i * 0.05) + i * 0.13) % 1.0;
            double side = i % 2 == 0 ? 1.0 : -1.0;
            double dx = beaconX + side * (34.0 + i * 19.0 + phase * 120.0);
            double dy = beaconY - 6.0 - phase * (22.0 + (i % 3) * 10.0);
            double radius = (20.0 + i * 4.0) * (0.52 + phase * 0.92);
            g.setGlobalAlpha((1.0 - phase) * 0.44);
            g.setFill(i % 3 == 0 ? DUST_WARM : DUST_DARK);
            g.fillOval(dx - radius * 1.15, dy - radius * 0.56, radius * 2.3, radius * 1.12);
        }
        g.setGlobalAlpha(1.0);
        g.restore();
    }

    private void drawCrystalShards(GraphicsContext g, double t) {
        double tipX = beaconX;
        double tipY = SpriteRenderer.resolveBeaconTipY(beaconY);

        // 水晶先亮起、再崩解：短暂的青白核心闪光
        if (t < CRYSTAL_SHATTER_TIME + 0.42) {
            double glowT = clamp01(t / 0.22);
            double glowAlpha = 1.0 - clamp01((t - 0.18) / 0.34);
            if (glowAlpha > 0.0) {
                Image orb = assetManager != null ? assetManager.getSoftGlowOrb() : null;
                if (orb != null) {
                    double r = 34.0 + 90.0 * glowT;
                    g.setGlobalAlpha(glowAlpha * 0.78);
                    g.drawImage(orb, tipX - r, tipY - r, r * 2.0, r * 2.0);
                }
                g.setGlobalAlpha(glowAlpha);
                g.setFill(CRYSTAL_CYAN);
                g.fillPolygon(new double[]{tipX, tipX + 14.0, tipX, tipX - 14.0},
                        new double[]{tipY - 38.0, tipY, tipY + 34.0, tipY}, 4);
                g.setFill(CRYSTAL_WHITE);
                g.fillPolygon(new double[]{tipX, tipX + 6.0, tipX, tipX - 6.0},
                        new double[]{tipY - 26.0, tipY, tipY + 20.0, tipY}, 4);
                g.setGlobalAlpha(1.0);
            }
        }

        double local = t - CRYSTAL_SHATTER_TIME;
        if (local <= 0.0 || local > 1.35) {
            return;
        }
        double progress = local / 1.35;
        g.save();
        for (int i = 0; i < CRYSTAL_SHARDS; i++) {
            double radians = -Math.PI * 0.5 + (i - CRYSTAL_SHARDS * 0.5) * 0.17
                    + Math.sin(i * 3.17) * 0.22;
            double speed = 172.0 + (i % 6) * 33.0;
            double x = tipX + Math.cos(radians) * speed * local;
            double y = tipY + Math.sin(radians) * speed * local * 0.66 + 310.0 * local * local;
            if (y > H + 40.0) {
                continue;
            }
            double size = (i % 3 == 0 ? 10.0 : 6.5) * (1.0 - progress * 0.42);
            double alpha = (1.0 - progress) * (0.72 + (i % 3) * 0.12);
            g.setGlobalAlpha(alpha);
            g.setFill(CRYSTAL_COLORS[i % CRYSTAL_COLORS.length]);
            g.save();
            g.translate(x, y);
            g.rotate((i * 37.0 + local * 290.0));
            g.fillPolygon(new double[]{0.0, size * 0.55, 0.0, -size * 0.55},
                    new double[]{-size, 0.0, size, 0.0}, 4);
            g.restore();
        }
        g.setGlobalAlpha(1.0);
        g.restore();
    }

    private void drawCharacters(GraphicsContext g, double t) {
        Image captain = image(AssetKeys.CHAR_UPPER_CAPTAIN);
        Image vanguard = image(AssetKeys.CHAR_LOWER_VANGUARD);

        // 07：上平台中弹 → 吐血 → 向右上天空逃离
        drawCharacter(g, captain, captainX, captainY, 76.0, 96.0, t,
                CHARACTER_HIT_TIME, CHARACTER_FLIGHT_START, 2.28,
                W + 120.0, -190.0, 42.0, true);
        // 阿锈：下层地面中弹 → 吐血 → 向左上天空逃离（即使纯策略模式也保留双人失守叙事）
        drawCharacter(g, vanguard, lowerX, lowerY, 138.0, 138.0, t,
                CHARACTER_HIT_TIME + 0.05, CHARACTER_FLIGHT_START + 0.05, 2.32,
                -130.0, -210.0, -48.0, false);

        drawBloodVomit(g, captainX + 24.0, captainY - 88.0, t, 1.0);
        drawBloodVomit(g, lowerX + 40.0, lowerY - 112.0, t, 1.0);
    }

    private Image image(String key) {
        if (assetManager == null) {
            return null;
        }
        return assetManager.getImage(key).orElse(null);
    }

    private void drawCharacter(GraphicsContext g, Image sprite,
                               double startX, double startY, double w, double h,
                               double t, double hitTime, double flightStart, double flightEnd,
                               double targetX, double targetY, double flightRotationDeg,
                               boolean captain) {
        double flight = clamp01((t - flightStart) / Math.max(0.001, flightEnd - flightStart));
        double x = startX;
        double y = startY;
        double rotation = 0.0;
        double alpha = 1.0;
        if (t >= flightStart) {
            double ease = flight * flight;
            x = startX + (targetX - startX) * ease;
            y = startY + (targetY - startY) * ease;
            rotation = flightRotationDeg * ease;
            alpha = 1.0 - smoothstep(0.82, 1.0, flight);
        } else if (t >= hitTime) {
            double hit = (t - hitTime) / Math.max(0.001, flightStart - hitTime);
            x += Math.sin((t - hitTime) * 68.0) * 7.0 * (1.0 - hit * 0.45);
            y += Math.sin((t - hitTime) * 53.0) * 4.0;
            rotation = (captain ? -5.0 : 7.0) * clamp01(hit * 1.4);
        }
        if (alpha <= 0.005) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        g.translate(x, y - h * 0.5);
        if (Math.abs(rotation) > 0.01) {
            g.rotate(rotation);
        }
        g.setGlobalAlpha(alpha);
        if (sprite != null) {
            g.drawImage(sprite, -w * 0.5, -h * 0.5, w, h);
        } else {
            drawFallbackCharacter(g, w, h, captain);
        }
        g.restore();
    }

    private static void drawFallbackCharacter(GraphicsContext g, double w, double h, boolean captain) {
        g.setFill(captain ? Color.web("#24323C") : Color.web("#27343B"));
        g.fillRoundRect(-w * 0.35, -h * 0.5, w * 0.7, h * 0.82, 5.0, 5.0);
        g.setFill(Color.web("#D5DDD9"));
        g.fillOval(-w * 0.22, -h * 0.42, w * 0.44, h * 0.36);
        g.setFill(Color.web("#E56B52"));
        g.fillRect(-w * 0.22, -h * 0.42, w * 0.44, h * 0.08);
    }

    private void drawBloodVomit(GraphicsContext g, double mouthX, double mouthY,
                                double t, double direction) {
        double local = t - CHARACTER_HIT_TIME;
        if (local <= 0.0 || local > 0.72) {
            return;
        }
        double progress = local / 0.72;
        g.save();
        // 血箭主束
        g.setGlobalAlpha((1.0 - progress) * 0.88);
        g.setStroke(BLOOD_RED);
        g.setLineWidth(5.5 * (1.0 - progress * 0.55));
        g.strokeLine(mouthX, mouthY, mouthX + direction * (54.0 + 70.0 * progress),
                mouthY + 24.0 * progress - 26.0 * progress * progress);
        for (int i = 0; i < BLOOD_DROPS; i++) {
            double angle = -0.42 + (i % 5) * 0.21;
            double speed = 195.0 + (i % 4) * 58.0;
            double x = mouthX + direction * Math.cos(angle) * speed * local;
            double y = mouthY + Math.sin(angle) * speed * local * 0.62
                    + 360.0 * local * local;
            double radius = (i % 3 == 0 ? 4.6 : 3.2) * (1.0 - progress * 0.35);
            g.setGlobalAlpha((1.0 - progress) * (0.72 + (i % 2) * 0.14));
            g.setFill(i % 3 == 0 ? BLOOD_RED : BLOOD_DARK);
            g.fillOval(x - radius, y - radius, radius * 2.0, radius * 2.0);
        }
        g.setGlobalAlpha(1.0);
        g.restore();
    }

    private void drawBanner(GraphicsContext g, double t) {
        double local = t - BANNER_START_TIME;
        if (local <= 0.0) {
            return;
        }
        double in = clamp01(local / 0.26);
        double out = clamp01((DURATION - 0.32 - t) / 0.36);
        double alpha = Math.max(0.0, Math.min(in, out));
        if (alpha <= 0.005) {
            return;
        }
        g.save();
        g.setGlobalAlpha(alpha);
        double bandY = 430.0;
        g.setFill(Color.rgb(7, 5, 8, 0.84));
        g.fillRect(0.0, bandY, W, 118.0);
        g.setStroke(Color.rgb(210, 69, 76, 0.68));
        g.setLineWidth(1.0);
        g.strokeLine(0.0, bandY, W, bandY);
        g.strokeLine(0.0, bandY + 118.0, W, bandY + 118.0);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_BANNER);
        g.setFill(SHADOW);
        g.fillText("防 线 失 守", W * 0.5 + 3.0, bandY + 63.0 + 3.0);
        g.setFill(BANNER_RED);
        g.fillText("防 线 失 守", W * 0.5, bandY + 63.0);
        g.setFont(FONT_BANNER_SUB);
        g.setFill(BANNER_BONE);
        g.fillText("T H E   B E A C O N   H A S   F A L L E N", W * 0.5, bandY + 94.0);
        g.restore();
    }

    private static void drawFinalFade(GraphicsContext g, double t) {
        double fade = clamp01((t - (DURATION - 0.34)) / 0.34);
        if (fade <= 0.0) {
            return;
        }
        g.save();
        g.setGlobalAlpha(fade);
        g.setFill(Color.rgb(0, 0, 0, 1.0));
        g.fillRect(0.0, 0.0, W, H);
        g.restore();
    }

    private static double clamp01(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    private static double smoothstep(double edge0, double edge1, double x) {
        if (edge1 <= edge0) {
            return x >= edge1 ? 1.0 : 0.0;
        }
        double t = clamp01((x - edge0) / (edge1 - edge0));
        return t * t * (3.0 - 2.0 * t);
    }
}