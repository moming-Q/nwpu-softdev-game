package com.nwpu.dome.engine;

import com.nwpu.dome.api.AssetKeys;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.BlendMode;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.Optional;
import java.util.Random;

/**
 * 电影级战败崩毁与双角色撤离演出（总时长 {@code 2.05s}，纯 {@link BlendMode#SRC_OVER}，
 * 零 {@code setEffect} / {@code ColorAdjust}，零每帧对象分配）。
 *
 * <p>严格保持与协作者 v0.8.1 {@code DefeatCinematicOverlay} 100% 一致的公开 API 签名，
 * 可零冲突直接替换升级。4 段连贯演出：
 * <ol>
 *     <li>{@code 0.00s–0.48s} · 塔尖水晶崩解（{@code 0.25x} 慢动作 + 6 帧透明青晶爆裂 + 16 颗下坠晶屑）</li>
 *     <li>{@code 0.48s–1.15s} · 防御塔三段切片断裂倾倒崩塌（炭黑尘烟 + 暗金碎石 + 低矮冒烟残骸）</li>
 *     <li>{@code 0.95s–1.65s} · 阿锈与 07 克制暗红微闪受击 + 冷青星盘光阵左上方双光束撤离</li>
 *     <li>{@code 1.65s–2.05s} · 深青墨暗幕合拢，平滑回调 {@code onComplete} 进入战败结算页</li>
 * </ol></p>
 */
public final class DefeatCinematicOverlay {

    public static final double DURATION = 2.05;
    public static final double SKIP_UNLOCK_TIME = 0.85;
    public static final double CRYSTAL_SHATTER_END = 0.48;
    public static final double TOWER_HIDE_TIME = 0.44;
    public static final double TOWER_COLLAPSE_START = 0.48;
    public static final double TOWER_COLLAPSE_END = 1.15;
    public static final double CHARACTER_TAKEOVER_TIME = 0.95;
    public static final double CHARACTER_FLIGHT_START = 1.24;
    public static final double CHARACTER_FLIGHT_END = 1.65;
    public static final double BGM_CROSSFADE_TIME = 1.20;
    public static final double FADE_CLOSE_START = 1.65;

    private static final int SHARD_COUNT = 16;
    private static final int DUST_COUNT = 24;
    private static final int DEBRIS_COUNT = 18;
    private static final int BLOOD_SPARK_COUNT = 8;

    private static final Color SCRIM_DARK = Color.web("#08141A");
    private static final Color SCRIM_CLOSE = Color.web("#0E2029");
    private static final Color CYAN_CORE = Color.web("#52D6B8");
    private static final Color CYAN_BRIGHT = Color.web("#E0FFF8");
    private static final Color GOLD = Color.web("#E2C285");
    private static final Color GOLD_DARK = Color.web("#8E7245");
    private static final Color DUST_DARK = Color.rgb(26, 36, 44, 0.78);
    private static final Color DUST_MID = Color.rgb(50, 67, 76, 0.62);
    private static final Color RUBBLE_DARK = Color.web("#182128");
    private static final Color RUBBLE_EDGE = Color.web("#3D4B54");
    private static final Color CRIMSON_RESTRAINED = Color.rgb(198, 46, 66, 0.72);
    private static final Color FRACTURE_GLOW = Color.rgb(142, 240, 224, 0.85);
    private static final Color TEXT_GOLD = Color.web("#E2C285");
    private static final Color TEXT_SUB = Color.web("#A8BFC8");
    private static final RadialGradient SHATTER_FALLBACK_GLOW = new RadialGradient(
            0, 0, 0.5, 0.5, 0.5, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(224, 255, 248, 0.90)),
            new Stop(0.45, Color.rgb(82, 214, 184, 0.52)),
            new Stop(1.0, Color.rgb(8, 20, 26, 0.0)));
    private static final LinearGradient BEAM_TRAIL_GRAD = new LinearGradient(
            0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(224, 255, 248, 0.92)),
            new Stop(0.45, Color.rgb(82, 214, 184, 0.58)),
            new Stop(1.0, Color.rgb(82, 214, 184, 0.0)));
    private static final Font FONT_CAPTION = Font.font("STSong", FontWeight.BOLD, 22.0);
    private static final Font FONT_SUB = Font.font("Microsoft YaHei UI", FontWeight.NORMAL, 12.5);

    private final AssetManager assetManager;
    private final CrystalShard[] shards = new CrystalShard[SHARD_COUNT];
    private final DustPlume[] dust = new DustPlume[DUST_COUNT];
    private final DebrisChunk[] debris = new DebrisChunk[DEBRIS_COUNT];
    private final MicroSpark[] sparks = new MicroSpark[BLOOD_SPARK_COUNT];
    private final double[] polyX = new double[4];
    private final double[] polyY = new double[4];

    private boolean active = false;
    private double elapsed = 0.0;
    private double beaconX = 132.0;
    private double beaconY = 518.0;
    private double captainX = 248.0;
    private double captainY = 292.0;
    private double lowerX = -1.0;
    private double lowerY = 518.0;
    private double shakeOffsetX = 0.0;
    private double shakeOffsetY = 0.0;
    private boolean completionDispatched = false;
    private boolean bgmCrossfadeDispatched = false;
    private boolean collapseSfxDispatched = false;
    private Runnable onComplete;
    private Runnable onBgmCrossfadeCue;
    private Runnable onTowerCollapseSfxCue;

    public DefeatCinematicOverlay(AssetManager assetManager) {
        this.assetManager = assetManager;
        for (int i = 0; i < SHARD_COUNT; i++) shards[i] = new CrystalShard();
        for (int i = 0; i < DUST_COUNT; i++) dust[i] = new DustPlume();
        for (int i = 0; i < DEBRIS_COUNT; i++) debris[i] = new DebrisChunk();
        for (int i = 0; i < BLOOD_SPARK_COUNT; i++) sparks[i] = new MicroSpark();
    }

    public void setOnComplete(Runnable onComplete) {
        this.onComplete = onComplete;
    }

    public void setOnBgmCrossfadeCue(Runnable onBgmCrossfadeCue) {
        this.onBgmCrossfadeCue = onBgmCrossfadeCue;
    }

    public void setOnTowerCollapseSfxCue(Runnable onTowerCollapseSfxCue) {
        this.onTowerCollapseSfxCue = onTowerCollapseSfxCue;
    }

    public boolean isActive() {
        return active;
    }

    public double getElapsed() {
        return elapsed;
    }

    public boolean canUserSkip() {
        return active && elapsed >= SKIP_UNLOCK_TIME;
    }

    public boolean isHidingIntactBeacon() {
        return active && elapsed >= TOWER_HIDE_TIME;
    }

    public boolean isTakingOverCharacters() {
        return active && elapsed >= CHARACTER_TAKEOVER_TIME;
    }

    public double getWorldTimeScale() {
        if (!active) {
            return 1.0;
        }
        return elapsed < CRYSTAL_SHATTER_END ? 0.25 : 0.0;
    }

    public double getHudDimAlpha() {
        if (!active) {
            return 1.0;
        }
        double t = smoothstep(0.0, 0.28, elapsed);
        return 1.0 - 0.86 * t;
    }

    public double getCameraShakeOffsetX() {
        return shakeOffsetX;
    }

    public double getCameraShakeOffsetY() {
        return shakeOffsetY;
    }

    public void trigger(double beaconX, double beaconY,
                        double captainX, double captainY,
                        double lowerX, double lowerY) {
        this.active = true;
        this.elapsed = 0.0;
        this.beaconX = beaconX;
        this.beaconY = beaconY;
        this.captainX = captainX;
        this.captainY = captainY;
        this.lowerX = lowerX;
        this.lowerY = lowerY;
        this.shakeOffsetX = 0.0;
        this.shakeOffsetY = 0.0;
        this.completionDispatched = false;
        this.bgmCrossfadeDispatched = false;
        this.collapseSfxDispatched = false;
        initParticles();
    }

    public void update(double dt) {
        if (!active || !Double.isFinite(dt) || dt <= 0.0) {
            return;
        }
        double step = Math.min(dt, 0.08);
        elapsed = Math.min(DURATION, elapsed + step);

        // 震屏衰减曲线：水晶碎裂强震 + 塔塌二次重震
        double shatterShake = Math.max(0.0, 1.0 - elapsed / 0.42) * 10.0;
        double collapseLocal = elapsed - 0.56;
        double collapseShake = (collapseLocal >= 0.0 && collapseLocal < 0.48)
                ? (1.0 - collapseLocal / 0.48) * 12.5
                : 0.0;
        double mag = Math.max(shatterShake, collapseShake);
        shakeOffsetX = mag > 0.05 ? Math.sin(elapsed * 97.0) * mag : 0.0;
        shakeOffsetY = mag > 0.05 ? Math.cos(elapsed * 83.0) * mag * 0.72 : 0.0;

        if (!collapseSfxDispatched && elapsed >= 0.50) {
            collapseSfxDispatched = true;
            if (onTowerCollapseSfxCue != null) {
                onTowerCollapseSfxCue.run();
            }
        }
        if (!bgmCrossfadeDispatched && elapsed >= BGM_CROSSFADE_TIME) {
            bgmCrossfadeDispatched = true;
            if (onBgmCrossfadeCue != null) {
                onBgmCrossfadeCue.run();
            }
        }
        if (elapsed >= DURATION) {
            finishOnce();
        }
    }

    public void skip() {
        if (!active) {
            return;
        }
        if (!bgmCrossfadeDispatched) {
            bgmCrossfadeDispatched = true;
            if (onBgmCrossfadeCue != null) {
                onBgmCrossfadeCue.run();
            }
        }
        elapsed = DURATION;
        finishOnce();
    }

    /** 静默取消演出且不触发结算回调（供中途强退/清理资源使用）。 */
    public void cancel() {
        active = false;
        elapsed = 0.0;
        shakeOffsetX = 0.0;
        shakeOffsetY = 0.0;
        onComplete = null;
        onBgmCrossfadeCue = null;
        onTowerCollapseSfxCue = null;
        completionDispatched = true;
    }

    private void finishOnce() {
        if (completionDispatched) {
            return;
        }
        completionDispatched = true;
        active = false;
        shakeOffsetX = 0.0;
        shakeOffsetY = 0.0;
        Runnable cb = onComplete;
        onComplete = null;
        if (cb != null) {
            cb.run();
        }
    }

    public void render(GraphicsContext g) {
        if (!active) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);

        // 全局压暗深青暗幕（外扩 400px 兼容带鱼屏/16:10 零边缝）
        double backdropAlpha = 0.34 * smoothstep(0.0, 0.25, elapsed);
        g.setFill(SCRIM_DARK);
        g.setGlobalAlpha(backdropAlpha);
        g.fillRect(-400.0, -300.0, 2080.0, 1320.0);
        g.setGlobalAlpha(1.0);

        double tipX = SpriteRenderer.resolveBeaconTipX(beaconX);
        double tipY = SpriteRenderer.resolveBeaconTipY(beaconY);

        // Stage 2: 防御塔三段断裂倾倒与低矮冒烟残骸（0.44s 起隐藏原塔并接管）
        if (elapsed >= TOWER_HIDE_TIME) {
            drawTowerCollapseAndRubble(g);
        }

        // Stage 1: 塔尖青晶崩解 6 帧透明 VFX + 16 颗受重力下坠晶屑
        if (elapsed < 1.10) {
            drawCrystalShatter(g, tipX, tipY);
        }

        // Stage 3: 双角色原地受击后仰戒备 + 灰烬余火横扫（彻底移除抽象化光飞走）
        if (elapsed >= CHARACTER_TAKEOVER_TIME) {
            drawCharactersAftermath(g);
        }

        // Stage 4: 深青墨暗幕合拢 + 克制结算引语
        if (elapsed >= FADE_CLOSE_START) {
            double closeT = smoothstep(FADE_CLOSE_START, DURATION, elapsed);
            g.setGlobalAlpha(0.88 * closeT);
            g.setFill(SCRIM_CLOSE);
            g.fillRect(-400.0, -300.0, 2080.0, 1320.0);

            if (closeT > 0.20) {
                double textAlpha = smoothstep(0.20, 0.72, closeT);
                g.setGlobalAlpha(textAlpha);
                g.setTextAlign(TextAlignment.CENTER);
                g.setFill(TEXT_GOLD);
                g.setFont(FONT_CAPTION);
                g.fillText("前 哨 防 线 失 守", 640.0, 344.0);
                g.setFill(TEXT_SUB);
                g.setFont(FONT_SUB);
                g.fillText("信标核心已碎裂 · 前哨阵地沦陷", 640.0, 374.0);
            }
            g.setGlobalAlpha(1.0);
        }

        g.restore();
    }

    private void drawCrystalShatter(GraphicsContext g, double tipX, double tipY) {
        if (elapsed < 0.72) {
            Image[] shatterFrames = resolveShatterFrames();
            double norm = Math.max(0.0, Math.min(1.0, elapsed / 0.68));
            if (shatterFrames != null && shatterFrames.length > 0) {
                int idx = Math.min(shatterFrames.length - 1, (int) (norm * shatterFrames.length));
                double drawSz = 310.0 + 70.0 * norm;
                double alpha = norm > 0.72 ? (1.0 - (norm - 0.72) / 0.28) : 1.0;
                g.save();
                g.setGlobalAlpha(Math.max(0.0, alpha));
                g.drawImage(shatterFrames[idx], tipX - drawSz * 0.5, tipY - drawSz * 0.5, drawSz, drawSz);
                g.restore();
            } else {
                double r = 44.0 + 130.0 * norm;
                g.save();
                g.setGlobalAlpha(Math.max(0.0, 1.0 - norm));
                g.setFill(SHATTER_FALLBACK_GLOW);
                g.fillOval(tipX - r, tipY - r, r * 2.0, r * 2.0);
                g.restore();
            }
        }

        // 16 颗发光青晶/古铜碎屑（抛物线下坠）
        double t = elapsed;
        for (int i = 0; i < SHARD_COUNT; i++) {
            CrystalShard s = shards[i];
            if (t > s.life) {
                continue;
            }
            double px = tipX + s.vx * t;
            double py = tipY + s.vy * t + 0.5 * 520.0 * t * t;
            if (py > beaconY + 4.0) {
                py = beaconY + 4.0;
            }
            double alpha = Math.max(0.0, 1.0 - t / s.life);
            g.save();
            g.setGlobalAlpha(alpha);
            g.translate(px, py);
            g.rotate(s.angleDeg + s.spinDeg * t);
            double r = s.size;
            polyX[0] = 0.0;
            polyY[0] = -r * 1.45;
            polyX[1] = r * 0.55;
            polyY[1] = 0.0;
            polyX[2] = 0.0;
            polyY[2] = r * 1.25;
            polyX[3] = -r * 0.55;
            polyY[3] = 0.0;
            g.setFill(s.gold ? GOLD : CYAN_CORE);
            g.fillPolygon(polyX, polyY, 4);
            g.setStroke(s.gold ? Color.WHITE : CYAN_BRIGHT);
            g.setLineWidth(0.8);
            g.strokePolygon(polyX, polyY, 4);
            g.restore();
        }
    }

    private void drawTowerCollapseAndRubble(GraphicsContext g) {
        double drawSz = SpriteRenderer.BEACON_TOWER_DRAW_HEIGHT;
        double footRatio = assetManager != null
                ? assetManager.getUnifiedFootBaselineRatio(AssetManager.SHEET_BEACON_TOWER, true)
                : 0.94;
        double towerLeft = beaconX - drawSz * 0.5;
        double towerTop = beaconY - drawSz * footRatio;

        double jitterT = clamp01((elapsed - TOWER_HIDE_TIME) / 0.18);
        double fallT = smoothstep(0.60, TOWER_COLLAPSE_END, elapsed);
        double sliceAlpha = 1.0 - 0.85 * smoothstep(0.95, TOWER_COLLAPSE_END + 0.14, elapsed);

        Image towerImg = resolveTowerImage();
        if (sliceAlpha > 0.02) {
            if (towerImg != null) {
                double iw = towerImg.getWidth();
                double ih = towerImg.getHeight();
                // 3 段水平切片：上段(0..34%) 右倾坠落，中段(34..68%) 左错下沉，下段(68..100%) 压扁碎塌
                double[] fracTop = {0.0, 0.34, 0.68};
                double[] fracH = {0.34, 0.34, 0.32};
                double[] targetDx = {44.0, -28.0, 0.0};
                double[] targetDy = {215.0, 128.0, 42.0};
                double[] targetRot = {48.0, -32.0, -6.0};
                double[] jitterSign = {1.0, -1.0, 0.4};

                for (int i = 0; i < 3; i++) {
                    double sy = ih * fracTop[i];
                    double sh = ih * fracH[i];
                    double dy = towerTop + drawSz * fracTop[i];
                    double dh = drawSz * fracH[i];
                    double jx = Math.sin(elapsed * 120.0 + i * 2.1) * 5.5 * (1.0 - fallT) * jitterT * jitterSign[i];
                    double tx = towerLeft + targetDx[i] * fallT + jx;
                    double ty = dy + targetDy[i] * fallT * fallT;
                    double rot = targetRot[i] * fallT;

                    g.save();
                    g.setGlobalAlpha(sliceAlpha);
                    g.translate(tx + drawSz * 0.5, ty + dh * 0.5);
                    g.rotate(rot);
                    g.drawImage(towerImg, 0, sy, iw, sh, -drawSz * 0.5, -dh * 0.5, drawSz, dh);
                    // 断裂接缝冷青裂隙光
                    if (fallT < 0.72 && i < 2) {
                        g.setGlobalAlpha((1.0 - fallT / 0.72) * 0.85 * jitterT);
                        g.setStroke(FRACTURE_GLOW);
                        g.setLineWidth(2.6);
                        g.strokeLine(-38.0, dh * 0.5, 38.0, dh * 0.5);
                    }
                    g.restore();
                }
            } else {
                // 缺图回退：低对比断裂石柱切片
                double yTop = towerTop + 210.0 * fallT * fallT;
                g.save();
                g.setGlobalAlpha(sliceAlpha);
                g.translate(beaconX + 36.0 * fallT, yTop + 120.0);
                g.rotate(42.0 * fallT);
                g.setFill(RUBBLE_DARK);
                g.fillRect(-26.0, -70.0, 52.0, 140.0);
                g.setStroke(GOLD_DARK);
                g.setLineWidth(2.0);
                g.strokeRect(-26.0, -70.0, 52.0, 140.0);
                g.restore();
            }
        }

        // 塌陷后地面低矮冒烟残骸轮廓（绝不留完整立着的塔身）
        double rubbleT = smoothstep(0.66, 0.96, elapsed);
        if (rubbleT > 0.01) {
            g.save();
            g.setGlobalAlpha(rubbleT);
            g.setFill(RUBBLE_DARK);
            polyX[0] = beaconX - 72.0;
            polyY[0] = beaconY + 3.0;
            polyX[1] = beaconX - 38.0;
            polyY[1] = beaconY - 38.0 * rubbleT;
            polyX[2] = beaconX + 18.0;
            polyY[2] = beaconY - 26.0 * rubbleT;
            polyX[3] = beaconX + 68.0;
            polyY[3] = beaconY + 3.0;
            g.fillPolygon(polyX, polyY, 4);
            g.setStroke(RUBBLE_EDGE);
            g.setLineWidth(1.8);
            g.strokePolygon(polyX, polyY, 4);
            // 残骸间残留微弱青晶余烬
            double ember = 0.35 + 0.35 * Math.sin(elapsed * 8.0);
            g.setGlobalAlpha(rubbleT * ember);
            g.setFill(CYAN_CORE);
            g.fillOval(beaconX - 18.0, beaconY - 18.0, 12.0, 5.0);
            g.restore();
        }

        // 暗金碎石与多层炭黑尘烟
        double ct = Math.max(0.0, elapsed - TOWER_COLLAPSE_START);
        for (int i = 0; i < DEBRIS_COUNT; i++) {
            DebrisChunk c = debris[i];
            if (ct > c.life) continue;
            double px = beaconX + c.startDx + c.vx * ct;
            double py = beaconY - c.startH + c.vy * ct + 0.5 * 480.0 * ct * ct;
            if (py > beaconY + 2.0) py = beaconY + 2.0;
            double a = Math.max(0.0, 1.0 - ct / c.life);
            g.save();
            g.setGlobalAlpha(a);
            g.translate(px, py);
            g.rotate(c.spin * ct);
            g.setFill(c.gold ? GOLD_DARK : RUBBLE_EDGE);
            g.fillRect(-c.size * 0.5, -c.size * 0.4, c.size, c.size * 0.8);
            g.restore();
        }
        for (int i = 0; i < DUST_COUNT; i++) {
            DustPlume p = dust[i];
            double local = ct - p.delay;
            if (local <= 0.0 || local > p.life) continue;
            double u = local / p.life;
            double px = beaconX + p.startDx + p.vx * local;
            double py = beaconY - p.startH + p.vy * local;
            double rad = p.radius * (0.65 + 1.05 * u);
            double a = (1.0 - u) * p.maxAlpha;
            g.save();
            g.setGlobalAlpha(a);
            g.setFill(p.light ? DUST_MID : DUST_DARK);
            g.fillOval(px - rad, py - rad * 0.72, rad * 2.0, rad * 1.44);
            g.restore();
        }
    }

    private void drawCharactersAftermath(GraphicsContext g) {
        double dt = elapsed - CHARACTER_TAKEOVER_TIME;
        double shockT = smoothstep(0.0, 0.20, dt);
        double recoverT = smoothstep(0.20, 0.56, dt);
        // 气浪将两位角色从信标方向（左侧 x=132）微微震退 +10px，脚底始终稳踩地面/高台
        double pushRight = 10.0 * shockT - 2.0 * recoverT;
        double crouchY = 1.0 - 0.06 * shockT + 0.02 * recoverT;
        double tiltDeg = 3.5 * shockT - 1.5 * recoverT;
        double hurtFlash = Math.max(0.0, 1.0 - dt / 0.16) * 0.34;

        // 07 上层原彩受击戒备立姿（望向崩塌中的信标）
        drawGroundedWitness(g, captainX, captainY, 92.0, true, pushRight, crouchY, tiltDeg, hurtFlash);
        // 阿锈下层原彩受击戒备立姿（仅在场上存在时）
        if (lowerX > 0.0) {
            drawGroundedWitness(g, lowerX, lowerY, 138.0, false, pushRight, crouchY, tiltDeg, hurtFlash);
        }

        // 从塌陷塔址向右吹散的 14 道冷青/灰金余烬与风尘丝线（烘托悲壮氛围）
        for (int i = 0; i < 14; i++) {
            double phase = (i * 0.055);
            double local = dt - phase;
            if (local <= 0.0 || local > 0.65) continue;
            double u = local / 0.65;
            double px = beaconX + 20.0 + (260.0 + (i % 4) * 90.0) * u;
            double py = beaconY - 40.0 - (i % 5) * 52.0 - 26.0 * Math.sin(u * Math.PI);
            double len = 18.0 + (i % 3) * 12.0;
            g.save();
            g.setGlobalAlpha((1.0 - u) * 0.58);
            g.setStroke(i % 3 == 0 ? CYAN_CORE : (i % 2 == 0 ? GOLD : DUST_MID));
            g.setLineWidth(i % 3 == 0 ? 1.8 : 1.3);
            g.strokeLine(px, py, px - len, py + 4.0);
            g.restore();
        }
    }

    private void drawGroundedWitness(GraphicsContext g, double baseX, double baseY, double height,
                                     boolean captain, double pushRight, double scaleY,
                                     double tiltDeg, double hurtFlash) {
        String key = captain ? AssetKeys.CHAR_UPPER_CAPTAIN : AssetKeys.CHAR_LOWER_VANGUARD;
        Image baseImg = assetManager != null ? assetManager.getImage(key).orElse(null) : null;
        Image redImg = (hurtFlash > 0.02 && assetManager != null)
                ? assetManager.getRedSilhouetteImage(key).orElse(null) : null;
        double drawW = height * (captain ? 0.82 : 1.02);

        g.save();
        g.translate(baseX + pushRight, baseY);
        g.rotate(tiltDeg);
        g.scale(1.0, scaleY);
        if (baseImg != null) {
            g.drawImage(baseImg, -drawW * 0.5, -height, drawW, height);
            if (redImg != null && hurtFlash > 0.02) {
                g.setGlobalAlpha(hurtFlash);
                g.drawImage(redImg, -drawW * 0.5, -height, drawW, height);
            }
        } else {
            g.setFill(Color.web("#2B4150"));
            g.fillOval(-18.0, -height + 8.0, 36.0, 36.0);
            g.fillRect(-14.0, -height + 40.0, 28.0, height - 42.0);
        }
        g.restore();
    }

    private Image[] resolveShatterFrames() {
        if (assetManager == null) {
            return null;
        }
        Optional<Image[]> opt = assetManager.getAutoFlipbookFrames(VfxFlipbookEngine.VFX_BEACON_CRYSTAL_SHATTER);
        return opt.orElse(null);
    }

    private Image resolveTowerImage() {
        if (assetManager == null) {
            return null;
        }
        Optional<Image[]> sheetOpt = assetManager.getAutoFlipbookFrames(AssetManager.SHEET_BEACON_TOWER);
        if (sheetOpt.isPresent() && sheetOpt.get().length > 0) {
            return sheetOpt.get()[0];
        }
        return assetManager.getImage(AssetKeys.PROP_BEACON_TOWER).orElse(null);
    }

    private void initParticles() {
        Random rng = new Random(0xDEAD075L);
        for (int i = 0; i < SHARD_COUNT; i++) {
            CrystalShard s = shards[i];
            double angle = (i / (double) SHARD_COUNT) * Math.PI * 2.0 + (rng.nextDouble() - 0.5) * 0.35;
            double speed = 110.0 + rng.nextDouble() * 195.0;
            s.vx = Math.cos(angle) * speed;
            s.vy = Math.sin(angle) * speed - 75.0;
            s.size = 4.5 + rng.nextDouble() * 6.5;
            s.angleDeg = rng.nextDouble() * 360.0;
            s.spinDeg = (rng.nextDouble() - 0.5) * 340.0;
            s.life = 0.72 + rng.nextDouble() * 0.38;
            s.gold = (i % 4 == 0);
        }
        for (int i = 0; i < DUST_COUNT; i++) {
            DustPlume p = dust[i];
            p.startDx = (rng.nextDouble() - 0.5) * 116.0;
            p.startH = rng.nextDouble() * 140.0;
            p.vx = (rng.nextDouble() - 0.5) * 58.0;
            p.vy = -(22.0 + rng.nextDouble() * 44.0);
            p.radius = 22.0 + rng.nextDouble() * 34.0;
            p.delay = rng.nextDouble() * 0.34;
            p.life = 0.68 + rng.nextDouble() * 0.42;
            p.maxAlpha = 0.42 + rng.nextDouble() * 0.34;
            p.light = (i % 3 == 0);
        }
        for (int i = 0; i < DEBRIS_COUNT; i++) {
            DebrisChunk c = debris[i];
            c.startDx = (rng.nextDouble() - 0.5) * 70.0;
            c.startH = 30.0 + rng.nextDouble() * 210.0;
            c.vx = (rng.nextDouble() - 0.5) * 180.0;
            c.vy = -(40.0 + rng.nextDouble() * 130.0);
            c.size = 5.0 + rng.nextDouble() * 9.0;
            c.spin = (rng.nextDouble() - 0.5) * 360.0;
            c.life = 0.58 + rng.nextDouble() * 0.25;
            c.gold = (i % 3 == 0);
        }
        for (int i = 0; i < BLOOD_SPARK_COUNT; i++) {
            MicroSpark sp = sparks[i];
            sp.vx = -(28.0 + rng.nextDouble() * 72.0);
            sp.vy = -(16.0 + rng.nextDouble() * 48.0);
            sp.size = 2.6 + rng.nextDouble() * 2.8;
            sp.life = 0.28 + rng.nextDouble() * 0.16;
        }
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    private static double smoothstep(double e0, double e1, double x) {
        double t = clamp01((x - e0) / Math.max(1e-6, e1 - e0));
        return t * t * (3.0 - 2.0 * t);
    }

    private static final class CrystalShard {
        double vx, vy, size, angleDeg, spinDeg, life;
        boolean gold;
    }

    private static final class DustPlume {
        double startDx, startH, vx, vy, radius, delay, life, maxAlpha;
        boolean light;
    }

    private static final class DebrisChunk {
        double startDx, startH, vx, vy, size, spin, life;
        boolean gold;
    }

    private static final class MicroSpark {
        double vx, vy, size, life;
    }
}
