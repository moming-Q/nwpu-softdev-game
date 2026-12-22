package com.nwpu.dome.engine;

import com.nwpu.dome.api.*;
import com.nwpu.dome.replay.ReplayCommandSource;
import javafx.animation.AnimationTimer;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.List;
import java.util.Locale;

/**
 * 逻辑分辨率固定 1280×720、整体等比缩放适配高分屏与教室投影仪的战斗主画布（M1 核心视图）。
 *
 * <p><b>职责：</b>
 * <ul>
 *     <li>通过 JavaFX {@link AnimationTimer} 驱动 {@link BattleSession} 固定 60Hz 主循环与压测器 {@link StressBenchmarkRunner}；</li>
 *     <li>严格按 6 层顺序合批绘制：视差背景 → 贴图/剪影实体 → 子系统叠加层 → 压测实体 → 战局状态栏/慢放边框/瞄准环/Toast → F3 监控面板；</li>
 *     <li>支持鼠标右键按下拖动即时体验 0.2x 拖牌子弹时间与落点圆环预览，松手自动恢复 1.0x 并投递 {@link Command.CastCard}。</li>
 * </ul>
 * </p>
 *
 * <p><b>性能铁律：</b>严禁在每帧调用 {@code GraphicsContext.setEffect(...)}；所有 {@link Color}、{@link Font} 均预缓存为静态常量。
 * 同时拆解记录 {@code logicMs} 与 {@code renderMs}，便于在 F3 面板与答辩演示中定位瓶颈。</p>
 *
 * <p><b>答辩怎么讲：</b>这是整个游戏的“统一画框”。内部逻辑永远按固定 1280×720 坐标计算，
 * 外层根据窗口大小做等比缩放并居中留黑边，所以无论在 2K 笔记本还是 1080P 教室投影仪上，打击判定和画面构图都 100% 一致。</p>
 */
public final class BattleCanvasView extends Pane {

    public static final double LOGICAL_WIDTH = 1280.0;
    public static final double LOGICAL_HEIGHT = 720.0;

    private static final double BEACON_X = 78.0;
    private static final double BEACON_Y = 410.0;
    private static final double CAPTAIN_X = 212.0;
    private static final double CAPTAIN_Y = 410.0;

    // 预缓存全部颜色与字体常量（零每帧分配）
    private static final Color BG_LETTERBOX = Color.web("#0e161d");
    private static final Color TOP_BAR_BG = Color.rgb(10, 16, 22, 0.78);
    private static final Color TOP_BAR_BORDER = Color.rgb(94, 234, 212, 0.30);
    private static final Color TEXT_MAIN = Color.web("#EDF2F4");
    private static final Color TEXT_MUTED = Color.web("#9BB0C1");
    private static final Color ACCENT_PURIFY = Color.web("#f2a65a");
    private static final Color ACCENT_SYMBIOSIS = Color.web("#5eead4");
    private static final Color ACCENT_DUST = Color.web("#7dd3fc");
    private static final Color ACCENT_HP = Color.web("#2ee59d");
    private static final Color ACCENT_DANGER = Color.web("#ef6461");
    private static final Color ACCENT_GOLD = Color.web("#ffd166");
    private static final Color ASH_BAR_TRACK = Color.rgb(255, 255, 255, 0.14);
    private static final Color SLOW_MO_FRAME = Color.rgb(94, 234, 212, 0.55);
    private static final Color AIM_RING_FILL = Color.rgb(94, 234, 212, 0.16);
    private static final Color AIM_RING_STROKE = Color.rgb(94, 234, 212, 0.85);
    private static final Color TOAST_BG = Color.rgb(12, 20, 28, 0.88);
    private static final Color REPLAY_BAR_BG = Color.rgb(12, 20, 28, 0.82);

    private static final Font FONT_HUD_TITLE = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 14);
    private static final Font FONT_HUD_BODY = Font.font("Microsoft YaHei UI", 13);
    private static final Font FONT_HUD_SMALL = Font.font("Microsoft YaHei UI", 11);
    private static final Font FONT_BADGE = Font.font("Consolas", FontWeight.BOLD, 12);

    private final Canvas canvas = new Canvas(LOGICAL_WIDTH, LOGICAL_HEIGHT);
    private final PerformanceHud hud = new PerformanceHud();
    private final BattleSession session;
    private final LocalInputCommandSource localInput;
    private final AssetManager assetManager;
    private final StressBenchmarkRunner stressRunner;
    private final ParallaxBackgroundRenderer parallaxRenderer;
    private final SpriteRenderer spriteRenderer;

    private final boolean recordingMode;
    private AnimationTimer timer;
    private long lastNs = 0L;
    private double elapsedSeconds = 0.0;
    private double lastLogicMs = 0.0;
    private double lastRenderMs = 0.0;

    private double lastMouseX = 640.0;
    private double lastMouseY = 480.0;
    private boolean rightDragging = false;
    private double cachedScale = 1.0;

    /**
     * 兼容旧版 2 参构造方法：自动创建默认的 {@link BattleSession} 与渲染管线。
     */
    public BattleCanvasView(List<GameSystem> systems, WorldView worldView) {
        this(buildDefaultSession(systems, worldView),
                null,
                new AssetManager(),
                new StressBenchmarkRunner());
    }

    /**
     * 完整构造方法：显式注入会话、本地输入源（回放模式可为 null）、贴图管理器与压测引擎。
     */
    public BattleCanvasView(BattleSession session,
                            LocalInputCommandSource localInput,
                            AssetManager assetManager,
                            StressBenchmarkRunner stressRunner) {
        this.session = session;
        this.localInput = localInput;
        this.assetManager = assetManager != null ? assetManager : new AssetManager();
        this.stressRunner = stressRunner != null ? stressRunner : new StressBenchmarkRunner();
        this.parallaxRenderer = new ParallaxBackgroundRenderer(this.assetManager, session.getVisualRandom());
        this.spriteRenderer = new SpriteRenderer(this.assetManager);
        this.recordingMode = !session.isReplaying()
                && session.getCommandSource() instanceof com.nwpu.dome.replay.ReplayRecorder;

        getChildren().add(canvas);
        setStyle("-fx-background-color: #0e161d;");

        widthProperty().addListener((obs, o, n) -> layoutCanvas());
        heightProperty().addListener((obs, o, n) -> layoutCanvas());
        installMouseHandlers();
    }

    private static BattleSession buildDefaultSession(List<GameSystem> systems, WorldView worldView) {
        ConfigRepository config = new InMemoryConfigRepository();
        EventBus bus = new SimpleEventBus();
        BattleWorld world = new BattleWorld(config, bus, 1, worldView.mode());
        world.bindEnemies(worldView::enemies);
        world.bindLowerPlayer(worldView::lower);
        world.bindHandCards(worldView::handCards);
        world.bindBlueDust(worldView::blueDust);
        world.bindAshMark(worldView::ashMark);
        world.bindUltimatePoints(worldView::ultimatePoints);
        world.bindSuppressorCount(worldView::suppressorCount);
        world.bindBeaconHp(worldView::beaconHp);
        world.bindCurrentWave(worldView::currentWave);
        return new BattleSession(1, 20261222L, worldView.mode(), false,
                config, bus, world, systems, (w, t) -> List.of());
    }

    private void installMouseHandlers() {
        canvas.setOnMouseMoved(e -> {
            lastMouseX = clamp(e.getX(), 0.0, LOGICAL_WIDTH);
            lastMouseY = clamp(e.getY(), 0.0, LOGICAL_HEIGHT);
        });
        canvas.setOnMousePressed(e -> {
            lastMouseX = clamp(e.getX(), 0.0, LOGICAL_WIDTH);
            lastMouseY = clamp(e.getY(), 0.0, LOGICAL_HEIGHT);
            if (e.getButton() == MouseButton.SECONDARY && localInput != null && !session.isReplaying()) {
                rightDragging = true;
                localInput.beginCardDrag(0, lastMouseX, lastMouseY);
                session.setDragSlowMotion(true);
            }
        });
        canvas.setOnMouseDragged(e -> {
            lastMouseX = clamp(e.getX(), 0.0, LOGICAL_WIDTH);
            lastMouseY = clamp(e.getY(), 0.0, LOGICAL_HEIGHT);
            if (rightDragging && localInput != null) {
                localInput.updateCardDrag(lastMouseX, lastMouseY);
            }
        });
        canvas.setOnMouseReleased(e -> {
            if (e.getButton() == MouseButton.SECONDARY && rightDragging) {
                rightDragging = false;
                if (localInput != null) {
                    localInput.updateCardDrag(clamp(e.getX(), 0.0, LOGICAL_WIDTH),
                            clamp(e.getY(), 0.0, LOGICAL_HEIGHT));
                    boolean enchantLower = lastMouseY >= 470.0 && session.getWorld().lower().active()
                            && Math.abs(lastMouseX - session.getWorld().lower().x()) <= 60.0;
                    localInput.endCardDrag(true, enchantLower);
                }
                session.setDragSlowMotion(false);
            }
        });
    }

    private void layoutCanvas() {
        double w = getWidth();
        double h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        double scale = Math.min(w / LOGICAL_WIDTH, h / LOGICAL_HEIGHT);
        cachedScale = scale;
        canvas.setScaleX(scale);
        canvas.setScaleY(scale);
        canvas.setLayoutX((w - LOGICAL_WIDTH) / 2.0);
        canvas.setLayoutY((h - LOGICAL_HEIGHT) / 2.0);
    }

    public void start() {
        if (timer != null) {
            return;
        }
        lastNs = 0L;
        timer = new AnimationTimer() {
            @Override
            public void handle(long nowNs) {
                if (lastNs == 0L) {
                    lastNs = nowNs;
                    return;
                }
                double rawDt = (nowNs - lastNs) / 1_000_000_000.0;
                lastNs = nowNs;
                double clampedDt = Math.min(rawDt, 0.25);

                long logicStart = System.nanoTime();
                if (!session.getLoop().isPaused()) {
                    double scaledDt = clampedDt * session.getLoop().getTimeScale();
                    elapsedSeconds += scaledDt;
                    parallaxRenderer.update(scaledDt, 0.0);
                    stressRunner.update(scaledDt);
                }
                session.advance(rawDt);
                lastLogicMs = (System.nanoTime() - logicStart) / 1_000_000.0;

                long renderStart = System.nanoTime();
                renderFrame();
                lastRenderMs = (System.nanoTime() - renderStart) / 1_000_000.0;

                hud.recordFrame(nowNs, lastLogicMs + lastRenderMs);
            }
        };
        timer.start();
    }

    public void stop() {
        if (timer != null) {
            timer.stop();
            timer = null;
        }
        if (rightDragging) {
            rightDragging = false;
            session.setDragSlowMotion(false);
        }
    }

    public void togglePause() {
        session.getLoop().setPaused(!session.getLoop().isPaused());
    }

    public void togglePerformanceHud() {
        hud.toggle();
    }

    public FixedStepLoop getLoop() {
        return session.getLoop();
    }

    public BattleSession getSession() {
        return session;
    }

    public StressBenchmarkRunner getStressRunner() {
        return stressRunner;
    }

    public double getLastMouseX() {
        return lastMouseX;
    }

    public double getLastMouseY() {
        return lastMouseY;
    }

    public double getCachedScale() {
        return cachedScale;
    }

    private void renderFrame() {
        GraphicsContext g = canvas.getGraphicsContext2D();
        BattleWorld world = session.getWorld();

        // Layer 0: 多层视差背景与飘尘粒子
        parallaxRenderer.render(g, world, elapsedSeconds);

        // Layer 1: 前哨信标、拓荒者 07 高台剪影、下层先锋与敌人剪影/贴图
        spriteRenderer.renderBeaconTower(g, BEACON_X, BEACON_Y,
                world.beaconHp(), world.beaconMaxHp(), world.isBeaconInvincible(), elapsedSeconds);
        spriteRenderer.renderUpperCaptain(g, CAPTAIN_X, CAPTAIN_Y, elapsedSeconds);
        spriteRenderer.renderLowerVanguard(g, world.lower(), elapsedSeconds);
        for (EnemyView enemy : world.enemies()) {
            spriteRenderer.renderEnemy(g, enemy, false, elapsedSeconds);
        }

        // Layer 2: 各业务子系统叠加层（M2 HUD / M3 特效等）
        for (GameSystem system : session.getSystems()) {
            system.render(g, world);
        }

        // Layer 3: F4 压测实体群与脉冲粒子批绘制
        stressRunner.render(g);

        // Layer 4: 顶部战局状态栏、慢放边缘视觉框、瞄准环、回放进度条与 Toast 轻提示
        renderTopStatusBar(g, world);
        if (session.isDragSlowMotion()) {
            renderSlowMotionOverlay(g);
        }
        if (rightDragging) {
            renderAimReticle(g, lastMouseX, lastMouseY);
        }
        if (session.isReplaying()) {
            renderReplayProgressBar(g, world);
        }
        if (!world.getToastMessage().isEmpty()) {
            renderToastBanner(g, world.getToastMessage());
        }
        if (session.getLoop().isPaused()) {
            renderPausedBadge(g);
        }

        // Layer 5: F3 实时性能与压测监控面板
        PerformanceHud.HudMetrics metrics = new PerformanceHud.HudMetrics(
                world.enemies().size(),
                stressRunner.getEntityCount(),
                world.tick(),
                lastLogicMs,
                lastRenderMs,
                stressRunner.isSpatialHashEnabled(),
                stressRunner.getLastTickCandidatesChecked(),
                stressRunner.isObjectPoolEnabled(),
                stressRunner.getPoolReuseRate(),
                stressRunner.getPoolCreatedCount(),
                session.getLoop().getTimeScale(),
                session.isReplaying(),
                recordingMode,
                world.isBeaconInvincible(),
                world.getBossPhase(),
                assetManager.getLoadedAssetCount()
        );
        hud.render(g, metrics);
    }

    private void renderTopStatusBar(GraphicsContext g, BattleWorld world) {
        g.setFill(TOP_BAR_BG);
        g.fillRoundRect(16, 14, 1248, 46, 10, 10);
        g.setStroke(TOP_BAR_BORDER);
        g.strokeRoundRect(16, 14, 1248, 46, 10, 10);

        g.setFont(FONT_HUD_TITLE);
        g.setFill(TEXT_MAIN);
        g.fillText(world.getLevelName(), 36, 36);

        g.setFont(FONT_HUD_SMALL);
        g.setFill(TEXT_MUTED);
        String modeLabel = session.isReplaying() ? "回放 REPLAY" : world.mode().name();
        g.fillText(String.format("波次 %d/%d  |  %s", world.currentWave(), world.totalWaves(), modeLabel), 36, 52);

        // 蓝尘
        g.setFont(FONT_HUD_BODY);
        g.setFill(ACCENT_DUST);
        g.fillText("蓝尘: " + world.blueDust(), 320, 42);

        // 前哨信标 HP
        g.setFill(world.isBeaconInvincible() ? ACCENT_GOLD : ACCENT_HP);
        String beaconText = world.isBeaconInvincible()
                ? String.format("信标: %d/%d [无敌]", world.beaconHp(), world.beaconMaxHp())
                : String.format("信标: %d/%d", world.beaconHp(), world.beaconMaxHp());
        g.fillText(beaconText, 445, 42);

        // 灰纹值双生态能量条（0-100）
        int ash = world.ashMark();
        g.setFont(FONT_HUD_SMALL);
        g.setFill(ash < 30 ? ACCENT_PURIFY : (ash > 70 ? ACCENT_SYMBIOSIS : TEXT_MAIN));
        g.fillText("灰纹 " + ash + "/100", 650, 32);

        double barX = 650;
        double barY = 39;
        double barW = 240;
        double barH = 10;
        g.setFill(ASH_BAR_TRACK);
        g.fillRoundRect(barX, barY, barW, barH, 5, 5);
        g.setFill(ash < 30 ? ACCENT_PURIFY : (ash > 70 ? ACCENT_SYMBIOSIS : ACCENT_DUST));
        g.fillRoundRect(barX, barY, barW * (clamp(ash, 0, 100) / 100.0), barH, 5, 5);

        // 得分与提示
        g.setFont(FONT_HUD_BODY);
        g.setFill(TEXT_MAIN);
        g.fillText("得分: " + world.getScore(), 940, 42);
        g.setFont(FONT_HUD_SMALL);
        g.setFill(TEXT_MUTED);
        g.fillText("[F3]性能面板 · 右键拖牌=0.2x慢放", 1048, 42);
    }

    private void renderSlowMotionOverlay(GraphicsContext g) {
        g.setStroke(SLOW_MO_FRAME);
        g.setLineWidth(4.0);
        g.strokeRect(2.0, 2.0, LOGICAL_WIDTH - 4.0, LOGICAL_HEIGHT - 4.0);
        g.setLineWidth(1.0);

        g.setFill(TOP_BAR_BG);
        g.fillRoundRect(540, 72, 200, 28, 8, 8);
        g.setFont(FONT_BADGE);
        g.setFill(ACCENT_SYMBIOSIS);
        g.fillText(String.format(Locale.ROOT, "SLOW MOTION  %.1fx", session.getLoop().getTimeScale()), 566, 91);
    }

    private void renderAimReticle(GraphicsContext g, double x, double y) {
        double r = 56.0;
        g.setFill(AIM_RING_FILL);
        g.fillOval(x - r, y - r, r * 2, r * 2);
        g.setStroke(AIM_RING_STROKE);
        g.setLineWidth(2.0);
        g.strokeOval(x - r, y - r, r * 2, r * 2);
        g.strokeLine(x - 10, y, x + 10, y);
        g.strokeLine(x, y - 10, x, y + 10);
        g.setLineWidth(1.0);
        g.setFont(FONT_HUD_SMALL);
        g.setFill(ACCENT_SYMBIOSIS);
        g.fillText("松开右键释放战术牌", x - 52, y - r - 8);
    }

    private void renderReplayProgressBar(GraphicsContext g, BattleWorld world) {
        if (!(session.getCommandSource() instanceof ReplayCommandSource replaySrc)) {
            return;
        }
        double progress = replaySrc.getProgress(world.tick());
        boolean done = replaySrc.isFinished(world.tick());
        double x = 580;
        double y = 66;
        double w = 684;
        double h = 18;
        g.setFill(REPLAY_BAR_BG);
        g.fillRoundRect(x, y, w, h, 6, 6);
        g.setFill(done ? ACCENT_HP : ACCENT_PURIFY);
        g.fillRoundRect(x + 2, y + 2, (w - 4) * clamp(progress, 0.0, 1.0), h - 4, 4, 4);

        g.setFont(FONT_HUD_SMALL);
        g.setFill(TEXT_MAIN);
        long expectedHash = replaySrc.getReplayLog().getExpectedStateHash();
        long currentHash = world.computeDeterministicHash();
        String status = done
                ? (expectedHash != 0L && currentHash == expectedHash
                ? "回放完成 · 哈希校验一致 ✓"
                : String.format(Locale.ROOT, "回放完成 · 哈希 0x%08X", currentHash & 0xFFFFFFFFL))
                : String.format(Locale.ROOT, "回放中 %.0f%%  (Tick %d / %d)",
                progress * 100.0, world.tick(), replaySrc.getReplayLog().getFinalTick());
        g.fillText(status, x + 12, y + 13);
    }

    private void renderToastBanner(GraphicsContext g, String message) {
        double w = Math.max(280, Math.min(720, message.length() * 14.0 + 48.0));
        double x = (LOGICAL_WIDTH - w) / 2.0;
        double y = 112.0;
        g.setFill(TOAST_BG);
        g.fillRoundRect(x, y, w, 34, 8, 8);
        g.setStroke(ACCENT_GOLD);
        g.strokeRoundRect(x, y, w, 34, 8, 8);
        g.setFont(FONT_HUD_BODY);
        g.setFill(ACCENT_GOLD);
        g.fillText(message, x + 22, y + 22);
    }

    private void renderPausedBadge(GraphicsContext g) {
        g.setFill(TOAST_BG);
        g.fillRoundRect(570, 320, 140, 44, 10, 10);
        g.setStroke(ACCENT_DANGER);
        g.strokeRoundRect(570, 320, 140, 44, 10, 10);
        g.setFont(FONT_HUD_TITLE);
        g.setFill(TEXT_MAIN);
        g.fillText("已暂停 [Space]", 590, 347);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
