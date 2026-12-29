package com.nwpu.dome.engine;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.WorldView;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;

/**
 * 《地穹之上》单屏固定前哨阵地背景与环境飘尘渲染器（M1 视听渲染管线）。
 * <p>
 * <b>职责</b>：以固定逻辑分辨率 1280×720 分层绘制静止的“远景穹顶与山脉 — 中景断裂高架与巨构残柱
 * — 近景拓荒高台堡垒与下层战道”，并仅保留环境氛围动态（60 粒柔和飘落灰烬/孢子粒子、信标脉冲、柔和探照光束微动），
 * 根据局内灰纹值与 Boss 阶段平滑切换氛围色调。
 * 当 {@link AssetManager} 中已放入正式背景 PNG 时自动切换为贴图绘制；缺失时回退为高质感几何剪影。
 * </p>
 * <p>
 * <b>设计原因</b>：
 * 1. 核心玩法是固定单屏前哨塔防而非横版跑酷，背景各层锚定静止可降低视觉干扰、提升弹道与敌人辨识度；
 * 2. 所有 {@link Color}、{@link Font}、{@link LinearGradient} 以及折线顶点数组均在构造/静态期预缓存，
 *    渲染热路径严格零每帧对象分配、零 {@code GraphicsContext.setEffect(...)} 调用，防止 GC 抖动；
 * 3. 60 粒飘尘全部由轻量可变粒子 {@link AshFlake} 与 {@link ObjectPool} 托管复用，飘出屏幕即回收复位；
 * 4. 装饰视觉使用独立的 {@code visualRandom}，绝不污染玩法逻辑随机序列（保障确定性回放）。
 * </p>
 * <p>
 * <b>答辩怎么讲</b>：这是“固定阵地可读性 + 氛围叙事 + 零 GC 性能”示范模块——背景保持静止避免眩晕，
 * 仅靠飘尘、光束与天空色调过渡（白垩净化 &lt;30 暖金 → 平衡 30-70 灰青 → 苔庭共生 &gt;70 幽翠 → Boss 暗红沙暴）
 * 让玩家直觉感知生态路线；底层则用对象池与预缓存渐变实现零 GC 60 FPS 渲染。
 * </p>
 */
public final class ParallaxBackgroundRenderer {

    private static final double W = BattleCanvasView.LOGICAL_WIDTH;
    private static final double H = BattleCanvasView.LOGICAL_HEIGHT;
    private static final double LANE_Y = 530.0;
    private static final double PLATFORM_TOP_Y = 410.0;
    private static final double PLATFORM_RIGHT_X = 300.0;

    private static final int FLAKE_COUNT = 60;
    private static final double FAR_PARALLAX = 0.15;
    private static final double MID_PARALLAX = 0.40;
    private static final double NEAR_PARALLAX = 0.85;
    private static final double GROUND_PARALLAX = 1.00;
    private static final double MID_TILE_W = 640.0;
    private static final double NEAR_TILE_W = 320.0;

    // 预缓存 3 套灰纹生态氛围天空渐变（零每帧分配）
    private static final LinearGradient SKY_LOW_ASH = new LinearGradient(
            0, 0, 0, LANE_Y, false, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.web("#2a241b")),
            new Stop(0.48, Color.web("#5b4933")),
            new Stop(0.84, Color.web("#a78452")),
            new Stop(1.0, Color.web("#d5b67c"))
    );
    private static final LinearGradient SKY_MID_ASH = new LinearGradient(
            0, 0, 0, LANE_Y, false, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.web("#111b24")),
            new Stop(0.50, Color.web("#223442")),
            new Stop(0.86, Color.web("#3a5361")),
            new Stop(1.0, Color.web("#57717b"))
    );
    private static final LinearGradient SKY_HIGH_ASH = new LinearGradient(
            0, 0, 0, LANE_Y, false, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.web("#0d1f1d")),
            new Stop(0.52, Color.web("#163933")),
            new Stop(0.85, Color.web("#235b4d")),
            new Stop(1.0, Color.web("#3f826c"))
    );
    // Boss 沙暴暗红顶雾覆盖层（仅 bossPhase > 0 时按透明度叠加）
    private static final LinearGradient BOSS_MIST_OVERLAY = new LinearGradient(
            0, 0, 0, H, false, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(122, 18, 22, 0.72)),
            new Stop(0.36, Color.rgb(156, 36, 26, 0.34)),
            new Stop(0.68, Color.rgb(90, 20, 18, 0.14)),
            new Stop(1.0, Color.rgb(42, 8, 12, 0.08))
    );
    private static final LinearGradient GROUND_FILL_GRADIENT = new LinearGradient(
            0, LANE_Y, 0, H, false, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.web("#1c2731")),
            new Stop(0.28, Color.web("#121a21")),
            new Stop(1.0, Color.web("#0b1016"))
    );
    private static final LinearGradient PLATFORM_FILL_GRADIENT = new LinearGradient(
            0, PLATFORM_TOP_Y, 0, LANE_Y, false, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.web("#2c3f50")),
            new Stop(1.0, Color.web("#18242e"))
    );
    // v0.7.4 三关浅色辐射氛围薄雾（克制 0.09–0.12 垂直渐变，背景与深色前景实体拉开对比度，纯 SRC_OVER）
    private static final LinearGradient LEVEL1_MIST = new LinearGradient(
            0, 0, 0, H, false, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(228, 238, 234, 0.05)),
            new Stop(0.66, Color.rgb(228, 238, 234, 0.11)),
            new Stop(1.0, Color.rgb(228, 238, 234, 0.08))
    );
    private static final LinearGradient LEVEL2_MIST = new LinearGradient(
            0, 0, 0, H, false, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(245, 249, 248, 0.06)),
            new Stop(0.66, Color.rgb(245, 249, 248, 0.12)),
            new Stop(1.0, Color.rgb(245, 249, 248, 0.08))
    );
    private static final LinearGradient LEVEL3_MIST = new LinearGradient(
            0, 0, 0, H, false, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(243, 217, 184, 0.05)),
            new Stop(0.66, Color.rgb(243, 217, 184, 0.11)),
            new Stop(1.0, Color.rgb(243, 217, 184, 0.09))
    );
    private static final Color MIST_BAND_L1 = Color.rgb(206, 228, 226, 0.11);
    private static final Color MIST_BAND_L2 = Color.rgb(226, 240, 244, 0.12);
    private static final Color MIST_BAND_L3 = Color.rgb(238, 206, 168, 0.11);

    // 预缓存全部颜色与字体
    private static final Color DOME_ARCH_STROKE = Color.rgb(203, 226, 238, 0.16);
    private static final Color FISSURE_STROKE = Color.rgb(235, 245, 250, 0.10);
    private static final Color BEAM_COLOR_WARM = Color.rgb(255, 226, 168, 0.09);
    private static final Color BEAM_COLOR_COOL = Color.rgb(142, 232, 222, 0.08);
    private static final Color BEAM_COLOR_MOSS = Color.rgb(112, 240, 190, 0.08);
    private static final Color BEAM_COLOR_BOSS = Color.rgb(255, 118, 92, 0.10);

    private static final Color RIDGE_LOW_COLOR = Color.web("#66513a", 0.72);
    private static final Color RIDGE_MID_COLOR = Color.web("#1d2c38", 0.78);
    private static final Color RIDGE_HIGH_COLOR = Color.web("#15332d", 0.80);

    private static final Color MID_SILHOUETTE_DARK = Color.web("#121d26", 0.88);
    private static final Color MID_SILHOUETTE_EDGE = Color.rgb(122, 166, 184, 0.22);
    private static final Color ANTENNA_BEACON_COLOR = Color.rgb(245, 130, 96, 0.65);

    private static final Color PLATFORM_OUTLINE = Color.web("#65c8c2", 0.62);
    private static final Color PLATFORM_GRID_COLOR = Color.rgb(132, 228, 220, 0.14);
    private static final Color CAUTION_AMBER = Color.web("#f2a65a", 0.86);
    private static final Color CAUTION_DARK = Color.web("#1c2228", 0.86);
    private static final Color LABEL_COLOR = Color.web("#c7dce6");

    private static final Color LANE_DIVIDER_GLOW = Color.web("#5eead4", 0.22);
    private static final Color LANE_DIVIDER_CORE = Color.web("#5eead4", 0.72);
    private static final Color LANE_SOFT_INK = Color.rgb(14, 32, 41, 0.34);
    private static final Color LANE_SOFT_CYAN = Color.rgb(94, 234, 212, 0.16);
    private static final Color LANE_CRACK_COLOR = Color.rgb(128, 174, 188, 0.20);
    private static final Color LANE_RIPPLE_COLOR = Color.rgb(190, 212, 220, 0.12);

    private static final Color FLAKE_LOW_COLOR = Color.web("#f7dfb0");
    private static final Color FLAKE_MID_COLOR = Color.web("#c8dde4");
    private static final Color FLAKE_HIGH_COLOR = Color.web("#9be8c7");
    private static final Color FLAKE_BOSS_COLOR = Color.web("#ff9b82");

    private static final Font LABEL_FONT = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 13);

    // 预分配复用折线顶点缓冲，避免 fillPolygon 每帧分配数组
    private static final double[] RIDGE_BASE_Y = {
            395, 342, 368, 308, 336, 286, 334, 312, 358, 296, 346, 326, 372, 318, 364, 392
    };
    private final double[] ridgeX = new double[RIDGE_BASE_Y.length + 2];
    private final double[] ridgeY = new double[RIDGE_BASE_Y.length + 2];
    private final double[] beamX = new double[4];
    private final double[] beamY = new double[4];
    private final double[] polyX = new double[6];
    private final double[] polyY = new double[6];

    private final AssetManager assetManager;
    private final Random visualRandom;
    private final ObjectPool<AshFlake> flakePool;
    private final AshFlake[] activeFlakes = new AshFlake[FLAKE_COUNT];

    private double scrollOffset = 0.0;
    private double mistDriftFar = 0.0;
    private double mistDriftNear = 0.0;

    public ParallaxBackgroundRenderer(AssetManager assetManager, Random visualRandom) {
        this.assetManager = Objects.requireNonNull(assetManager, "assetManager 不能为空");
        this.visualRandom = (visualRandom != null) ? visualRandom : new Random(0xD03E2026L);
        this.flakePool = new ObjectPool<>(AshFlake::new, AshFlake::reset, FLAKE_COUNT, FLAKE_COUNT);
        for (int i = 0; i < FLAKE_COUNT; i++) {
            AshFlake flake = flakePool.acquire();
            initFlake(flake, true);
            activeFlakes[i] = flake;
        }
    }

    /**
     * 推进单屏固定前哨阵地的环境氛围动态（60 粒柔和飘落灰烬/孢子粒子）。
     * 背景建筑与地形保持静止，{@code scrollOffset} 恒定锁定为 0.0。
     *
     * @param dt          单步时长（秒）
     * @param scrollSpeed 保留兼容参数（单屏固定阵地下不触发背景滚动或水平强风漂移）
     */
    public void update(double dt, double scrollSpeed) {
        scrollOffset = 0.0;
        if (dt <= 0.0) {
            return;
        }
        double clampedDt = Math.min(dt, 0.1);
        mistDriftFar = (mistDriftFar + 14.0 * clampedDt) % 1280.0;
        mistDriftNear = (mistDriftNear + 28.0 * clampedDt) % 1280.0;

        for (int i = 0; i < FLAKE_COUNT; i++) {
            AshFlake flake = activeFlakes[i];
            flake.driftPhase += clampedDt * flake.swaySpeed;
            flake.x -= flake.speedX * clampedDt;
            // 辐射微尘缓缓飘升，部分灰烬维持轻盈缓降形成层次
            double verticalVel = flake.rising ? -Math.abs(flake.speedY) * 0.55 : flake.speedY;
            flake.y += (verticalVel + Math.sin(flake.driftPhase) * 9.0) * clampedDt;

            if (flake.y > H + 12.0 || flake.y < -18.0 || flake.x < -16.0 || flake.x > W + 24.0) {
                flakePool.release(flake);
                AshFlake recycled = flakePool.acquire();
                initFlake(recycled, false);
                activeFlakes[i] = recycled;
            }
        }
    }

    /**
     * 按关卡测量真实路面顶沿像素后对应的背景上移量（抬升可见路面至 y=518 之上，避免被底部卡槽遮挡）。
     */
    public static double resolveLevelBgShiftUpPx(int levelId) {
        return switch (levelId) {
            case 2 -> 104.0;
            case 3 -> 94.0;
            default -> 62.0;
        };
    }

    /**
     * 按四层视差顺序绘制固定逻辑尺寸 1280×720 的《地穹之上》战场背景。
     */
    public void render(GraphicsContext g, WorldView world, double elapsedSeconds) {
        render(g, world, elapsedSeconds, W, H, 0.0);
    }

    /**
     * 全屏无黑条适配渲染：在任意宽高比（16:9 / 16:10 / 21:9）下铺满 {@code viewW×viewH} 并按关卡上移路面。
     */
    public void render(GraphicsContext g, WorldView world, double elapsedSeconds,
                       double viewW, double viewH, double worldOffsetY) {
        int ashMark = (world != null) ? world.ashMark() : 50;
        int bossPhase = resolveBossPhase(world);
        int rawLevelId = (world instanceof BattleWorld bw) ? bw.getLevelId() : 1;
        int levelId = (world instanceof BattleWorld bw && bw.isEndlessMode())
                ? (((Math.max(1, bw.currentWave()) - 1) % 3) + 1)
                : rawLevelId;
        double effW = Math.max(W, viewW);
        double effH = Math.max(H, viewH);
        double shiftUp = resolveLevelBgShiftUpPx(levelId);

        g.save();
        g.setFill(Color.web("#0E2029"));
        g.fillRect(0.0, 0.0, effW, effH);

        Optional<Image> fullLevelBg = assetManager.getImage(AssetManager.resolveLevelBackgroundKey(levelId));
        if (fullLevelBg.isEmpty()
                && assetManager.getImage(AssetKeys.BG_ASH_PLAIN_MID).isEmpty()
                && assetManager.getImage(AssetKeys.BG_ASH_PLAIN_GROUND).isEmpty()) {
            fullLevelBg = assetManager.getImage(AssetManager.BG_ASH_PLAIN_FAR);
        }

        if (fullLevelBg.isPresent()) {
            drawLevelFramedImage(g, fullLevelBg.get(), effW, effH, worldOffsetY, shiftUp);
        } else {
            g.save();
            g.translate((effW - W) * 0.5, worldOffsetY);
            renderFarLayer(g, ashMark, bossPhase, elapsedSeconds);
            renderMidLayer(g, elapsedSeconds);
            renderNearLayer(g);
            g.restore();
        }

        if (bossPhase > 0) {
            renderBossOverlay(g, bossPhase, elapsedSeconds);
        }
        // 双层缓慢横移的半透明辐射薄雾（60FPS 动态末日氛围层，纯 SRC_OVER 零黑框）
        g.save();
        g.translate((effW - W) * 0.5, worldOffsetY);
        renderDynamicMistBands(g, levelId, elapsedSeconds);
        renderAshFlakes(g, ashMark, bossPhase);
        g.restore();
        // 叠加克制浅色垂直渐变薄雾，拉开背景与深色前景实体明度差（铺满整屏无断缝）
        LinearGradient mist = levelId == 2 ? LEVEL2_MIST : (levelId == 3 ? LEVEL3_MIST : LEVEL1_MIST);
        g.setFill(mist);
        g.fillRect(0.0, 0.0, effW, effH);
        g.restore();
    }

    private void drawLevelFramedImage(GraphicsContext g, Image img, double viewW, double viewH,
                                      double worldOffsetY, double shiftUp) {
        double iw = img.getWidth();
        double ih = img.getHeight();
        if (iw <= 0.0 || ih <= 0.0) {
            return;
        }
        // 锁定 1:1 逻辑比例（仅横向超宽时等比放大），确保 16:9 / 16:10 / 21:9 下三关高台踏板与路面坐标 100% 恒定无漂移
        double scale = Math.max(1.0, Math.max(viewW / iw, H / ih));
        double drawW = iw * scale;
        double drawH = ih * scale;
        double dx = (viewW - drawW) * 0.5;
        double dy = worldOffsetY - shiftUp;
        if (dy > 0.0) {
            // 若超高屏顶部露出微量空隙，用顶沿天空像素平滑延展铺满绝不留黑条
            g.drawImage(img, 0.0, 0.0, iw, Math.min(20.0, ih), dx, 0.0, drawW, dy + 2.0);
        }
        g.drawImage(img, dx, dy, drawW, drawH);
        double imgBottom = dy + drawH;
        if (imgBottom < viewH) {
            // 底沿以下（位于不透明底部 HUD 托盘后方）平滑延展地面底色，确保过渡带无接缝
            g.drawImage(img, 0.0, Math.max(0.0, ih - 24.0), iw, Math.min(24.0, ih),
                    dx, imgBottom - 2.0, drawW, viewH - imgBottom + 2.0);
        }
    }

    private void renderDynamicMistBands(GraphicsContext g, int levelId, double elapsedSeconds) {
        Image cloud = assetManager.getPainterlyCloudPuff();
        Color bandColor = levelId == 2 ? MIST_BAND_L2 : (levelId == 3 ? MIST_BAND_L3 : MIST_BAND_L1);
        double pulseFar = 0.72 + 0.28 * Math.sin(elapsedSeconds * 0.45);
        double pulseNear = 0.76 + 0.24 * Math.cos(elapsedSeconds * 0.62);

        if (cloud != null) {
            // 远层缓慢薄雾（y≈340..495，-14 px/s）
            g.setGlobalAlpha(0.08 * pulseFar);
            for (int i = 0; i < 5; i++) {
                double cx = wrapOffset(i * 320.0 - mistDriftFar, 1600.0) - 180.0;
                double cy = 355.0 + Math.sin(elapsedSeconds * 0.35 + i * 1.4) * 14.0;
                g.drawImage(cloud, cx, cy, 460.0, 145.0);
            }
            // 近层贴地辐射流雾（y≈430..550，-28 px/s）
            g.setGlobalAlpha(0.11 * pulseNear);
            for (int i = 0; i < 6; i++) {
                double cx = wrapOffset(i * 260.0 - mistDriftNear, 1560.0) - 160.0;
                double cy = 438.0 + Math.cos(elapsedSeconds * 0.50 + i * 1.1) * 10.0;
                g.drawImage(cloud, cx, cy, 420.0, 118.0);
            }
        }
        // 极淡横贯雾带托衬
        g.setGlobalAlpha(0.60 * pulseNear);
        g.setFill(bandColor);
        double waveX = wrapOffset(-mistDriftNear * 0.8, 1280.0);
        g.fillOval(waveX - 240.0, 452.0, 740.0, 88.0);
        g.fillOval(waveX - 1520.0, 452.0, 740.0, 88.0);
        g.setGlobalAlpha(1.0);
    }

    public double getScrollOffset() {
        return scrollOffset;
    }

    public ObjectPool<AshFlake> getFlakePool() {
        return flakePool;
    }

    public int getActiveFlakeCount() {
        return activeFlakes.length;
    }

    private void renderFarLayer(GraphicsContext g, int ashMark, int bossPhase, double elapsedSeconds) {
        double farOffset = wrapOffset(scrollOffset * FAR_PARALLAX, W);
        Optional<Image> skyOpt = assetManager.getImage(AssetManager.BG_ASH_PLAIN_FAR);
        if (skyOpt.isEmpty()) {
            skyOpt = assetManager.getImage(AssetKeys.BG_ASH_PLAIN_SKY);
        }
        if (skyOpt.isPresent()) {
            drawTiledLayer(g, skyOpt.get(), farOffset, 0.0, W, H);
            return;
        }

        // 1. 灰纹生态氛围天空渐变
        LinearGradient sky = (ashMark < 30) ? SKY_LOW_ASH : (ashMark > 70 ? SKY_HIGH_ASH : SKY_MID_ASH);
        g.setFill(sky);
        g.fillRect(0.0, 0.0, W, LANE_Y);

        // 2. 地穹裂隙穹顶弧线与微光裂痕
        g.setStroke(DOME_ARCH_STROKE);
        g.setLineWidth(2.2);
        g.strokeArc(-180.0, -390.0, W + 360.0, 620.0, 195.0, 150.0, javafx.scene.shape.ArcType.OPEN);
        g.setStroke(FISSURE_STROKE);
        g.setLineWidth(1.2);
        g.strokeLine(220.0, 0.0, 310.0, 128.0);
        g.strokeLine(310.0, 128.0, 278.0, 196.0);
        g.strokeLine(860.0, 0.0, 815.0, 102.0);
        g.strokeLine(815.0, 102.0, 858.0, 184.0);

        // 3. 微弱地穹探照光束（低开销四边形扫描）
        Color beamColor = (bossPhase > 0)
                ? BEAM_COLOR_BOSS
                : (ashMark < 30 ? BEAM_COLOR_WARM : (ashMark > 70 ? BEAM_COLOR_MOSS : BEAM_COLOR_COOL));
        g.setFill(beamColor);
        drawSearchlight(g, 210.0, 14.0, Math.sin(elapsedSeconds * 0.35) * 95.0 + 48.0, 150.0);
        drawSearchlight(g, 960.0, 12.0, Math.cos(elapsedSeconds * 0.27) * 110.0 - 52.0, 175.0);

        // 4. 远山裂隙折线剪影（0.15x 视差平铺两段）
        Color ridgeColor = (ashMark < 30) ? RIDGE_LOW_COLOR : (ashMark > 70 ? RIDGE_HIGH_COLOR : RIDGE_MID_COLOR);
        g.setFill(ridgeColor);
        drawMountainTile(g, -farOffset);
        drawMountainTile(g, W - farOffset);
    }

    private void renderMidLayer(GraphicsContext g, double elapsedSeconds) {
        double midOffset = wrapOffset(scrollOffset * MID_PARALLAX, MID_TILE_W);
        Optional<Image> midOpt = assetManager.getImage(AssetKeys.BG_ASH_PLAIN_MID);
        if (midOpt.isPresent()) {
            drawTiledLayer(g, midOpt.get(), midOffset, 0.0, W, LANE_Y);
            return;
        }

        double pulse = 0.45 + 0.55 * (0.5 + 0.5 * Math.sin(elapsedSeconds * 2.6));
        for (double baseX = -midOffset; baseX < W + MID_TILE_W; baseX += MID_TILE_W) {
            drawMidRuinsTile(g, baseX, pulse);
        }
    }

    private void renderNearLayer(GraphicsContext g) {
        double nearOffset = wrapOffset(scrollOffset * NEAR_PARALLAX, NEAR_TILE_W);
        double groundOffset = wrapOffset(scrollOffset * GROUND_PARALLAX, NEAR_TILE_W);
        Optional<Image> groundOpt = assetManager.getImage(AssetKeys.BG_ASH_PLAIN_GROUND);
        if (groundOpt.isPresent()) {
            drawTiledLayer(g, groundOpt.get(), groundOffset, LANE_Y - 120.0, W, H - (LANE_Y - 120.0));
        } else {
            // 下层横版战道底面
            g.setFill(GROUND_FILL_GRADIENT);
            g.fillRect(0.0, LANE_Y, W, H - LANE_Y);

            // 近景战道碎裂纹与灰尘波纹（0.85x / 1.0x 双层错速）
            g.setStroke(LANE_RIPPLE_COLOR);
            g.setLineWidth(1.5);
            for (double x = -nearOffset; x < W + NEAR_TILE_W; x += NEAR_TILE_W) {
                g.strokeLine(x + 20.0, LANE_Y + 34.0, x + 135.0, LANE_Y + 34.0);
                g.strokeLine(x + 170.0, LANE_Y + 96.0, x + 286.0, LANE_Y + 96.0);
                g.strokeLine(x + 70.0, LANE_Y + 148.0, x + 210.0, LANE_Y + 148.0);
            }

            g.setStroke(LANE_CRACK_COLOR);
            g.setLineWidth(1.3);
            for (double x = -groundOffset; x < W + NEAR_TILE_W; x += NEAR_TILE_W) {
                g.strokeLine(x + 48.0, LANE_Y + 4.0, x + 76.0, LANE_Y + 38.0);
                g.strokeLine(x + 76.0, LANE_Y + 38.0, x + 64.0, LANE_Y + 62.0);
                g.strokeLine(x + 212.0, LANE_Y + 6.0, x + 194.0, LANE_Y + 44.0);
                g.strokeLine(x + 194.0, LANE_Y + 44.0, x + 224.0, LANE_Y + 78.0);
            }

            // y=530 战道分界发光细线（双层叠加替代 setEffect 发光）
            g.setStroke(LANE_DIVIDER_GLOW);
            g.setLineWidth(6.0);
            g.strokeLine(0.0, LANE_Y, W, LANE_Y);
            g.setStroke(LANE_DIVIDER_CORE);
            g.setLineWidth(1.6);
            g.strokeLine(0.0, LANE_Y, W, LANE_Y);
        }

        // 左侧上层拓荒高台堡垒（斜切轮廓 + 浅青战术网格线 + 警戒条）
        renderUpperPlatform(g);
    }

    private void renderUpperPlatform(GraphicsContext g) {
        // 斜切堡垒主体多边形
        polyX[0] = 0.0;
        polyY[0] = PLATFORM_TOP_Y;
        polyX[1] = PLATFORM_RIGHT_X - 30.0;
        polyY[1] = PLATFORM_TOP_Y;
        polyX[2] = PLATFORM_RIGHT_X;
        polyY[2] = PLATFORM_TOP_Y + 28.0;
        polyX[3] = PLATFORM_RIGHT_X;
        polyY[3] = LANE_Y;
        polyX[4] = 0.0;
        polyY[4] = LANE_Y;
        g.setFill(PLATFORM_FILL_GRADIENT);
        g.fillPolygon(polyX, polyY, 5);

        // 浅青战术网格线
        g.setStroke(PLATFORM_GRID_COLOR);
        g.setLineWidth(1.0);
        for (double gx = 24.0; gx < PLATFORM_RIGHT_X - 8.0; gx += 32.0) {
            double topY = (gx > PLATFORM_RIGHT_X - 30.0)
                    ? PLATFORM_TOP_Y + (gx - (PLATFORM_RIGHT_X - 30.0))
                    : PLATFORM_TOP_Y;
            g.strokeLine(gx, topY + 2.0, gx, LANE_Y - 12.0);
        }
        for (double gy = PLATFORM_TOP_Y + 24.0; gy < LANE_Y - 14.0; gy += 24.0) {
            double rightX = (gy < PLATFORM_TOP_Y + 28.0)
                    ? PLATFORM_RIGHT_X - 30.0 + (gy - PLATFORM_TOP_Y)
                    : PLATFORM_RIGHT_X;
            g.strokeLine(0.0, gy, rightX - 2.0, gy);
        }

        // 平台底部警戒条（交替琥珀/深炭斜块）
        double stripeY = LANE_Y - 10.0;
        for (double sx = 0.0; sx < PLATFORM_RIGHT_X; sx += 24.0) {
            double segW = Math.min(12.0, PLATFORM_RIGHT_X - sx);
            g.setFill(CAUTION_AMBER);
            g.fillRect(sx, stripeY, segW, 8.0);
            if (sx + 12.0 < PLATFORM_RIGHT_X) {
                g.setFill(CAUTION_DARK);
                g.fillRect(sx + 12.0, stripeY, Math.min(12.0, PLATFORM_RIGHT_X - (sx + 12.0)), 8.0);
            }
        }

        // 斜切堡垒边缘描边
        g.setStroke(PLATFORM_OUTLINE);
        g.setLineWidth(2.0);
        g.strokePolygon(polyX, polyY, 5);

        // 战术区域铭牌
        g.setFill(LABEL_COLOR);
        g.setFont(LABEL_FONT);
        g.fillText("上层高台 · 拓荒者 07", 20.0, PLATFORM_TOP_Y + 28.0);
    }

    private void renderBossOverlay(GraphicsContext g, int bossPhase, double elapsedSeconds) {
        double phaseFactor = Math.min(1.0, 0.55 + bossPhase * 0.16);
        double pulse = 0.85 + 0.15 * Math.sin(elapsedSeconds * (2.2 + bossPhase * 0.9));
        g.setGlobalAlpha(phaseFactor * pulse);
        g.setFill(BOSS_MIST_OVERLAY);
        g.fillRect(0.0, 0.0, W, H);
        g.setGlobalAlpha(1.0);
    }

    private void renderAshFlakes(GraphicsContext g, int ashMark, int bossPhase) {
        Color tint = (bossPhase > 0)
                ? FLAKE_BOSS_COLOR
                : (ashMark < 30 ? FLAKE_LOW_COLOR : (ashMark > 70 ? FLAKE_HIGH_COLOR : FLAKE_MID_COLOR));
        g.setFill(tint);
        for (int i = 0; i < FLAKE_COUNT; i++) {
            AshFlake flake = activeFlakes[i];
            g.setGlobalAlpha(flake.alpha);
            double d = flake.radius * 2.0;
            g.fillOval(flake.x - flake.radius, flake.y - flake.radius, d, d);
        }
        g.setGlobalAlpha(1.0);
    }

    private void drawSearchlight(GraphicsContext g, double originX, double topHalfW, double swingOffset, double bottomHalfW) {
        beamX[0] = originX - topHalfW;
        beamY[0] = 0.0;
        beamX[1] = originX + topHalfW;
        beamY[1] = 0.0;
        beamX[2] = originX + swingOffset + bottomHalfW;
        beamY[2] = LANE_Y;
        beamX[3] = originX + swingOffset - bottomHalfW;
        beamY[3] = LANE_Y;
        g.fillPolygon(beamX, beamY, 4);
    }

    private void drawMountainTile(GraphicsContext g, double startX) {
        int n = RIDGE_BASE_Y.length;
        double step = W / (n - 1);
        for (int i = 0; i < n; i++) {
            ridgeX[i] = startX + i * step;
            ridgeY[i] = RIDGE_BASE_Y[i];
        }
        ridgeX[n] = startX + W;
        ridgeY[n] = LANE_Y;
        ridgeX[n + 1] = startX;
        ridgeY[n + 1] = LANE_Y;
        g.fillPolygon(ridgeX, ridgeY, n + 2);
    }

    private void drawMidRuinsTile(GraphicsContext g, double baseX, double beaconPulse) {
        g.setFill(MID_SILHOUETTE_DARK);
        g.setStroke(MID_SILHOUETTE_EDGE);
        g.setLineWidth(1.4);

        // 巨构残柱 1
        g.fillRect(baseX + 54.0, 290.0, 44.0, LANE_Y - 290.0);
        g.strokeLine(baseX + 54.0, 290.0, baseX + 54.0, LANE_Y);

        // 玻璃化断裂高架桥左段
        g.fillRect(baseX + 34.0, 352.0, 224.0, 22.0);
        g.fillRect(baseX + 188.0, 374.0, 30.0, LANE_Y - 374.0);
        // 断裂斜角缺口
        polyX[0] = baseX + 258.0;
        polyY[0] = 352.0;
        polyX[1] = baseX + 292.0;
        polyY[1] = 362.0;
        polyX[2] = baseX + 276.0;
        polyY[2] = 374.0;
        polyX[3] = baseX + 258.0;
        polyY[3] = 374.0;
        g.fillPolygon(polyX, polyY, 4);

        // 高架桥右段（微错落）
        g.fillRect(baseX + 388.0, 344.0, 210.0, 20.0);
        g.fillRect(baseX + 432.0, 364.0, 26.0, LANE_Y - 364.0);
        g.fillRect(baseX + 548.0, 364.0, 32.0, LANE_Y - 364.0);

        // 废墟天线塔
        double antX = baseX + 478.0;
        g.strokeLine(antX, 344.0, antX + 12.0, 228.0);
        g.strokeLine(antX + 24.0, 344.0, antX + 12.0, 228.0);
        g.strokeLine(antX + 4.0, 298.0, antX + 20.0, 298.0);
        g.strokeLine(antX + 8.0, 260.0, antX + 16.0, 260.0);
        g.setFill(ANTENNA_BEACON_COLOR);
        g.setGlobalAlpha(beaconPulse);
        g.fillOval(antX + 9.0, 224.0, 6.0, 6.0);
        g.setGlobalAlpha(1.0);
    }

    private void drawTiledLayer(GraphicsContext g, Image img, double offset, double y, double viewW, double drawH) {
        double imgW = img.getWidth();
        if (imgW <= 0.0) {
            return;
        }
        double wrapped = wrapOffset(offset, imgW);
        for (double x = -wrapped; x < viewW; x += imgW) {
            g.drawImage(img, x, y, imgW, drawH);
        }
    }

    private void drawCoverImage(GraphicsContext g, Image img, double viewW, double viewH) {
        double iw = img.getWidth();
        double ih = img.getHeight();
        if (iw <= 0.0 || ih <= 0.0) {
            return;
        }
        double scale = Math.max(viewW / iw, viewH / ih);
        double sw = viewW / scale;
        double sh = viewH / scale;
        double sx = (iw - sw) * 0.5;
        double sy = (ih - sh) * 0.5;
        g.drawImage(img, sx, sy, sw, sh, 0.0, 0.0, viewW, viewH);
    }

    private void initFlake(AshFlake flake, boolean anywhereOnScreen) {
        flake.x = anywhereOnScreen ? visualRandom.nextDouble() * W : W + visualRandom.nextDouble() * 18.0;
        flake.rising = visualRandom.nextDouble() < 0.42;
        if (!anywhereOnScreen && visualRandom.nextBoolean()) {
            flake.x = visualRandom.nextDouble() * (W + 120.0);
            flake.y = flake.rising ? (LANE_Y + 20.0 + visualRandom.nextDouble() * 40.0) : (-8.0 - visualRandom.nextDouble() * 24.0);
        } else {
            flake.y = anywhereOnScreen ? visualRandom.nextDouble() * H : visualRandom.nextDouble() * LANE_Y;
        }
        flake.radius = 1.1 + visualRandom.nextDouble() * 2.2;
        flake.speedX = 14.0 + visualRandom.nextDouble() * 34.0;
        flake.speedY = 12.0 + visualRandom.nextDouble() * 26.0;
        flake.driftPhase = visualRandom.nextDouble() * Math.PI * 2.0;
        flake.swaySpeed = 1.1 + visualRandom.nextDouble() * 2.0;
        flake.alpha = flake.rising ? (0.16 + visualRandom.nextDouble() * 0.28) : (0.20 + visualRandom.nextDouble() * 0.42);
    }

    private static int resolveBossPhase(WorldView world) {
        if (world == null) {
            return 0;
        }
        int maxPhase = (world instanceof BattleWorld bw) ? bw.getBossPhase() : 0;
        List<EnemyView> enemies = world.enemies();
        if (enemies == null || enemies.isEmpty()) {
            return maxPhase;
        }
        for (int i = 0; i < enemies.size(); i++) {
            EnemyView e = enemies.get(i);
            if (e != null && e.boss() && e.bossPhase() > maxPhase) {
                maxPhase = e.bossPhase();
            }
        }
        return maxPhase;
    }

    private static double wrapOffset(double raw, double tileWidth) {
        double m = raw % tileWidth;
        return (m < 0.0) ? (m + tileWidth) : m;
    }

    /**
     * 轻量可变环境飘尘粒子（由 {@link ObjectPool} 托管复用，杜绝每帧创建对象）。
     */
    public static final class AshFlake {
        double x;
        double y;
        double radius;
        double speedX;
        double speedY;
        double driftPhase;
        double swaySpeed;
        double alpha;
        boolean rising;

        void reset() {
            x = 0.0;
            y = 0.0;
            radius = 1.5;
            speedX = 0.0;
            speedY = 0.0;
            driftPhase = 0.0;
            swaySpeed = 1.0;
            alpha = 0.3;
            rising = false;
        }
    }
}
