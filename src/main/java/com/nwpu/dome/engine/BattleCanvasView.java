package com.nwpu.dome.engine;

import com.nwpu.dome.api.*;
import com.nwpu.dome.replay.ReplayCommandSource;
import com.nwpu.dome.strategy.UpperStrategySystem;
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
 *     <li>严格按 8 层顺序合批绘制：静态阵地背景 → 贴图/剪影实体 → 子系统叠加层 → 左右战术操作栏/拖牌预览/3级分支弹窗 → 压测实体 → 灰纹40/80/100边缘警示/慢放边框/顶栏/回放条/Toast → F3 监控面板 → 静态剧情框；</li>
 *     <li>全面接通鼠标交互：点击抽卡、抑制剂、共鸣大招、Boss 固定 12s 冷却声波打断、左键拖牌放牌/同名合成（自动触发 0.2x 慢放）、点击 3 级二选一分支卡片与点击关闭静态剧情框。</li>
 * </ul>
 * </p>
 *
 * <p><b>性能铁律：</b>严禁在每帧调用 {@code GraphicsContext.setEffect(...)}；所有 {@link Color}、{@link Font} 均预缓存为静态常量。
 * 同时拆解记录 {@code logicMs} 与 {@code renderMs}，便于在 F3 面板与答辩演示中定位瓶颈。</p>
 */
public final class BattleCanvasView extends Pane {

    public static final double LOGICAL_WIDTH = 1280.0;
    public static final double LOGICAL_HEIGHT = 720.0;

    private static final double BEACON_X = 78.0;
    private static final double BEACON_Y = 410.0;
    private static final double CAPTAIN_X = 212.0;
    private static final double CAPTAIN_Y = 410.0;

    // ===== 与 UpperStrategySystem 严格对齐的手牌槽与分支弹窗坐标 =====
    private static final int MAX_HAND_SLOTS = 6;
    private static final double CARD_START_X = 344.0;
    private static final double CARD_Y = 584.0;
    private static final double CARD_WIDTH = 88.0;
    private static final double CARD_HEIGHT = 112.0;
    private static final double CARD_GAP = 10.0;
    private static final double BATTLEFIELD_DROP_MAX_Y = 548.0;

    // 3 级二选一分支可点击弹窗坐标（覆盖 UpperStrategySystem 分支提示框）
    private static final double BRANCH_MODAL_X = 380.0;
    private static final double BRANCH_MODAL_Y = 280.0;
    private static final double BRANCH_MODAL_W = 520.0;
    private static final double BRANCH_MODAL_H = 190.0;
    private static final double BRANCH_OPT_X = 396.0;
    private static final double BRANCH_OPT_W = 488.0;
    private static final double BRANCH_OPT_H = 50.0;
    private static final double BRANCH_OPT0_Y = 344.0;
    private static final double BRANCH_OPT1_Y = 404.0;

    // 左下战术操作栏按钮坐标
    private static final double DRAW_BTN_X = 18.0;
    private static final double DRAW_BTN_Y = 556.0;
    private static final double DRAW_BTN_W = 140.0;
    private static final double DRAW_BTN_H = 72.0;

    private static final double SUPP_BTN_X = 168.0;
    private static final double SUPP_BTN_Y = 556.0;
    private static final double SUPP_BTN_W = 140.0;
    private static final double SUPP_BTN_H = 72.0;

    private static final double ULT_BTN_X = 18.0;
    private static final double ULT_BTN_Y = 636.0;
    private static final double ULT_BTN_W = 290.0;
    private static final double ULT_BTN_H = 68.0;

    // 右下 Boss 固定声波与灰纹态势卡坐标
    private static final double SONIC_BTN_X = 968.0;
    private static final double SONIC_BTN_Y = 556.0;
    private static final double SONIC_BTN_W = 288.0;
    private static final double SONIC_BTN_H = 72.0;

    private static final double ASH_CARD_X = 968.0;
    private static final double ASH_CARD_Y = 636.0;
    private static final double ASH_CARD_W = 288.0;
    private static final double ASH_CARD_H = 68.0;

    // 预缓存全部颜色与字体常量（零每帧分配）
    private static final Color TOP_BAR_BG = Color.rgb(10, 16, 22, 0.78);
    private static final Color TOP_BAR_BORDER = Color.rgb(94, 234, 212, 0.30);
    private static final Color PANEL_BG = Color.rgb(12, 20, 28, 0.90);
    private static final Color PANEL_BG_HOVER = Color.rgb(24, 38, 52, 0.95);
    private static final Color PANEL_BG_DISABLED = Color.rgb(16, 22, 28, 0.72);
    private static final Color MODAL_BG = Color.rgb(9, 16, 22, 0.97);
    private static final Color TEXT_MAIN = Color.web("#EDF2F4");
    private static final Color TEXT_MUTED = Color.web("#9BB0C1");
    private static final Color TEXT_DIM = Color.rgb(155, 176, 193, 0.55);
    private static final Color ACCENT_PURIFY = Color.web("#f2a65a");
    private static final Color ACCENT_SYMBIOSIS = Color.web("#5eead4");
    private static final Color ACCENT_SONIC = Color.web("#7dd3fc");
    private static final Color ACCENT_HP = Color.web("#2ee59d");
    private static final Color ACCENT_DANGER = Color.web("#ef6461");
    private static final Color ACCENT_GOLD = Color.web("#ffd166");
    private static final Color ASH_BAR_TRACK = Color.rgb(255, 255, 255, 0.14);
    private static final Color SLOW_MO_FRAME = Color.rgb(94, 234, 212, 0.55);
    private static final Color AIM_RING_FILL = Color.rgb(94, 234, 212, 0.16);
    private static final Color AIM_RING_STROKE = Color.rgb(94, 234, 212, 0.85);
    private static final Color HEAT_FILL = Color.rgb(242, 166, 90, 0.16);
    private static final Color SPORE_FILL = Color.rgb(94, 234, 212, 0.16);
    private static final Color SONIC_FILL = Color.rgb(125, 211, 252, 0.16);
    private static final Color GALE_FILL = Color.rgb(255, 209, 102, 0.16);
    private static final Color MERGE_OK_FILL = Color.rgb(255, 209, 102, 0.24);
    private static final Color MERGE_BAD_FILL = Color.rgb(239, 100, 97, 0.22);
    private static final Color TOAST_BG = Color.rgb(12, 20, 28, 0.88);
    private static final Color REPLAY_BAR_BG = Color.rgb(12, 20, 28, 0.82);
    private static final Color WARN_TEAL_BORDER = Color.rgb(94, 234, 212, 0.42);
    private static final Color WARN_AMBER_BORDER = Color.rgb(245, 158, 11, 0.72);
    private static final Color WARN_RED_BORDER = Color.rgb(239, 68, 68, 0.88);
    private static final Color WARN_RED_FILL = Color.rgb(127, 29, 29, 0.26);
    private static final Color DRAG_CARD_GHOST = Color.rgb(15, 25, 36, 0.86);
    private static final Color COOLDOWN_MASK = Color.rgb(6, 10, 14, 0.58);
    private static final Color BORDER_SUBTLE = Color.rgb(155, 176, 193, 0.30);

    private static final Font FONT_HUD_TITLE = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 14);
    private static final Font FONT_HUD_BODY = Font.font("Microsoft YaHei UI", 13);
    private static final Font FONT_HUD_SMALL = Font.font("Microsoft YaHei UI", 11);
    private static final Font FONT_BTN_TITLE = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 14);
    private static final Font FONT_BADGE = Font.font("Consolas", FontWeight.BOLD, 12);

    private final Canvas canvas = new Canvas(LOGICAL_WIDTH, LOGICAL_HEIGHT);
    private final PerformanceHud hud = new PerformanceHud();
    private final BattleSession session;
    private final LocalInputCommandSource localInput;
    private final AssetManager assetManager;
    private final StressBenchmarkRunner stressRunner;
    private final ParallaxBackgroundRenderer parallaxRenderer;
    private final SpriteRenderer spriteRenderer;
    private final UpperStrategySystem strategySystem;
    private final FixedSonicSkill fixedSonicSkill;
    private final StoryOverlay storyOverlay;
    private final SandboxTargetBridge targetBridge;
    private final AudioEngine audioEngine;
    private final P5CutInOverlay cutInOverlay;
    private final GameJuiceManager juiceManager;

    private final int ashResonanceThreshold;
    private final int ashCriticalThreshold;
    private final double ashOverloadLockSeconds;
    private final int ultimatePointsRequired;
    private final int ultimateDustCost;

    private final boolean recordingMode;
    private AnimationTimer timer;
    private long lastNs = 0L;
    private double elapsedSeconds = 0.0;
    private double lastLogicMs = 0.0;
    private double lastRenderMs = 0.0;
    private double overloadVisualRemaining = 0.0;

    private double lastMouseX = 640.0;
    private double lastMouseY = 480.0;
    private boolean leftDraggingCard = false;
    private int draggingSlotIndex = -1;
    private CardView draggingCardView = null;
    private boolean rightDragging = false;
    private double cachedScale = 1.0;

    /**
     * 兼容旧版 2 参构造方法。
     */
    public BattleCanvasView(List<GameSystem> systems, WorldView worldView) {
        this(buildDefaultSession(systems, worldView),
                null,
                new AssetManager(),
                new StressBenchmarkRunner(),
                null,
                null,
                null,
                null);
    }

    /**
     * 兼容既有 4 参构造方法。
     */
    public BattleCanvasView(BattleSession session,
                            LocalInputCommandSource localInput,
                            AssetManager assetManager,
                            StressBenchmarkRunner stressRunner) {
        this(session, localInput, assetManager, stressRunner, null, null, null, null);
    }

    /**
     * 完整 M1 × M2 联调构造方法：注入真实上层策略系统、Boss 固定冷却声波技能、静态剧情框与音频引擎。
     */
    public BattleCanvasView(BattleSession session,
                            LocalInputCommandSource localInput,
                            AssetManager assetManager,
                            StressBenchmarkRunner stressRunner,
                            UpperStrategySystem strategySystem,
                            FixedSonicSkill fixedSonicSkill,
                            StoryOverlay storyOverlay,
                            AudioEngine audioEngine) {
        this.session = session;
        this.localInput = localInput;
        this.assetManager = assetManager != null ? assetManager : new AssetManager();
        this.stressRunner = stressRunner != null ? stressRunner : new StressBenchmarkRunner();
        this.parallaxRenderer = new ParallaxBackgroundRenderer(this.assetManager, session.getVisualRandom());
        this.spriteRenderer = new SpriteRenderer(this.assetManager);
        this.strategySystem = strategySystem;
        this.fixedSonicSkill = fixedSonicSkill;
        this.storyOverlay = storyOverlay;
        this.audioEngine = audioEngine;
        this.targetBridge = findTargetBridge(session.getSystems());
        this.cutInOverlay = new P5CutInOverlay(this.assetManager);
        this.juiceManager = new GameJuiceManager(session.getVisualRandom());
        if (session.getEventBus() != null) {
            this.juiceManager.bindToEventBus(session.getEventBus());
            session.getEventBus().subscribe(GameEvent.AreaEffectRequest.class, e -> {
                if (e.radius() >= 1500.0 && Math.abs(e.centerY() - 360.0) < 1.0) {
                    cutInOverlay.trigger(session.getWorld().ashMark(), () -> {
                        juiceManager.addTrauma(0.85);
                        juiceManager.spawnShockwave(LOGICAL_WIDTH * 0.5, LOGICAL_HEIGHT * 0.5, 920.0, ACCENT_SYMBIOSIS);
                        juiceManager.spawnShockwave(LOGICAL_WIDTH * 0.5, LOGICAL_HEIGHT * 0.5, 680.0, ACCENT_GOLD);
                    });
                    if (this.audioEngine != null) {
                        this.audioEngine.playUltimateCutInSfx();
                    }
                }
            });
        }

        ConfigRepository cfg = session.getConfig();
        this.ashResonanceThreshold = parseIntCfg(cfg, "ash_mark.resonance_threshold", 40);
        this.ashCriticalThreshold = parseIntCfg(cfg, "ash_mark.critical_threshold", 80);
        this.ashOverloadLockSeconds = parseDoubleCfg(cfg, "ash_mark.overload_lock_seconds", 5.0);
        this.ultimatePointsRequired = Math.max(1, parseIntCfg(cfg, "ultimate.points_required", 5));
        this.ultimateDustCost = Math.max(0, parseIntCfg(cfg, "ultimate.dust_cost", 30));

        this.recordingMode = !session.isReplaying()
                && session.getCommandSource() instanceof com.nwpu.dome.replay.ReplayRecorder;

        // 监听结算事件，自动展示 1-3 通关剧情结语
        if (this.storyOverlay != null && session.getEventBus() != null) {
            session.getEventBus().subscribe(GameEvent.MatchEnded.class, e -> {
                if (e.result() != null && e.result().victory()) {
                    StoryOverlay.forLevelOutro(session.getLevelId(), e.result().endingBranch())
                            .ifPresent(this.storyOverlay::show);
                }
            });
        }

        getChildren().add(canvas);
        setStyle("-fx-background-color: #0e161d;");

        widthProperty().addListener((obs, o, n) -> layoutCanvas());
        heightProperty().addListener((obs, o, n) -> layoutCanvas());
        installMouseHandlers();
    }

    private static SandboxTargetBridge findTargetBridge(List<GameSystem> systems) {
        if (systems == null) {
            return null;
        }
        for (GameSystem system : systems) {
            if (system instanceof SandboxTargetBridge bridge) {
                return bridge;
            }
        }
        return null;
    }

    private static int parseIntCfg(ConfigRepository config, String key, int def) {
        if (config == null) {
            return def;
        }
        try {
            return Integer.parseInt(config.getConfigValue(key, String.valueOf(def)).trim());
        } catch (Exception ignored) {
            return def;
        }
    }

    private static double parseDoubleCfg(ConfigRepository config, String key, double def) {
        if (config == null) {
            return def;
        }
        try {
            double v = Double.parseDouble(config.getConfigValue(key, String.valueOf(def)).trim());
            return Double.isFinite(v) && v > 0.0 ? v : def;
        } catch (Exception ignored) {
            return def;
        }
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

            // 最优先：点击任意位置关闭静态剧情框
            if (storyOverlay != null && storyOverlay.isVisible()) {
                storyOverlay.dismiss();
                return;
            }
            if (session.isReplaying() || localInput == null) {
                return;
            }

            if (e.getButton() == MouseButton.PRIMARY) {
                handleLeftPress(lastMouseX, lastMouseY);
            } else if (e.getButton() == MouseButton.SECONDARY) {
                rightDragging = true;
                localInput.beginCardDrag(0, lastMouseX, lastMouseY);
                session.setDragSlowMotion(true);
            }
        });

        canvas.setOnMouseDragged(e -> {
            lastMouseX = clamp(e.getX(), 0.0, LOGICAL_WIDTH);
            lastMouseY = clamp(e.getY(), 0.0, LOGICAL_HEIGHT);
            if (leftDraggingCard && localInput != null) {
                localInput.updateCardDrag(lastMouseX, lastMouseY);
            } else if (rightDragging && localInput != null) {
                localInput.updateCardDrag(lastMouseX, lastMouseY);
            }
        });

        canvas.setOnMouseReleased(e -> {
            lastMouseX = clamp(e.getX(), 0.0, LOGICAL_WIDTH);
            lastMouseY = clamp(e.getY(), 0.0, LOGICAL_HEIGHT);

            if (e.getButton() == MouseButton.PRIMARY && leftDraggingCard) {
                finishLeftCardDrag(lastMouseX, lastMouseY);
            } else if (e.getButton() == MouseButton.SECONDARY && rightDragging) {
                rightDragging = false;
                if (localInput != null) {
                    localInput.updateCardDrag(lastMouseX, lastMouseY);
                    boolean enchantLower = isEnchantingLower(lastMouseX, lastMouseY);
                    localInput.endCardDrag(true, enchantLower);
                }
                session.setDragSlowMotion(false);
            }
        });
    }

    private void handleLeftPress(double mx, double my) {
        BattleWorld world = session.getWorld();

        // 1. 若存在 3 级二选一分支弹窗，优先处理分支点击
        CardView pending = findPendingBranchCard(world);
        if (pending != null) {
            if (hitRect(mx, my, BRANCH_OPT_X, BRANCH_OPT0_Y, BRANCH_OPT_W, BRANCH_OPT_H)) {
                localInput.enqueue(new Command.SelectBranch(pending.slotIndex(), 0));
            } else if (hitRect(mx, my, BRANCH_OPT_X, BRANCH_OPT1_Y, BRANCH_OPT_W, BRANCH_OPT_H)) {
                localInput.enqueue(new Command.SelectBranch(pending.slotIndex(), 1));
            }
            return;
        }

        // 2. 左下战术按钮：抽卡 / 抑制剂 / 共鸣大招
        if (hitRect(mx, my, DRAW_BTN_X, DRAW_BTN_Y, DRAW_BTN_W, DRAW_BTN_H)) {
            localInput.enqueue(new Command.DrawCard());
            return;
        }
        if (hitRect(mx, my, SUPP_BTN_X, SUPP_BTN_Y, SUPP_BTN_W, SUPP_BTN_H)) {
            localInput.enqueue(new Command.UseSuppressor());
            return;
        }
        if (hitRect(mx, my, ULT_BTN_X, ULT_BTN_Y, ULT_BTN_W, ULT_BTN_H)) {
            localInput.enqueue(new Command.CastUltimate());
            return;
        }

        // 3. 右下 Boss 固定 12s 声波打断按钮
        if (hitRect(mx, my, SONIC_BTN_X, SONIC_BTN_Y, SONIC_BTN_W, SONIC_BTN_H)) {
            triggerFixedSonicSkill();
            return;
        }

        // 4. 手牌槽位左键拖拽（放牌 / 同名合成，拖牌期触发 0.2x 慢放）
        int slot = findHandSlotAt(mx, my);
        if (slot >= 0) {
            CardView card = findCardBySlot(world, slot);
            if (card != null && !card.awaitingBranchChoice()) {
                leftDraggingCard = true;
                draggingSlotIndex = slot;
                draggingCardView = card;
                localInput.beginCardDrag(slot, mx, my);
                session.setDragSlowMotion(true);
            }
        }
    }

    private void finishLeftCardDrag(double mx, double my) {
        int fromSlot = draggingSlotIndex;
        leftDraggingCard = false;
        draggingSlotIndex = -1;
        draggingCardView = null;
        session.setDragSlowMotion(false);

        if (localInput == null || fromSlot < 0) {
            return;
        }
        int targetSlot = findHandSlotAt(mx, my);
        if (targetSlot >= 0 && targetSlot != fromSlot) {
            // 拖到另一手牌槽 -> 取消施法拖拽，改发合成指令
            localInput.endCardDrag(false, false);
            localInput.enqueue(new Command.MergeCard(fromSlot, targetSlot));
        } else if (my < BATTLEFIELD_DROP_MAX_Y) {
            localInput.updateCardDrag(mx, my);
            localInput.endCardDrag(true, isEnchantingLower(mx, my));
        } else {
            localInput.endCardDrag(false, false);
        }
    }

    /** 供画布按钮与键盘 [T] 共用的 Boss 固定冷却声波打断触发入口。 */
    public boolean triggerFixedSonicSkill() {
        if (fixedSonicSkill == null || session.isReplaying()) {
            return false;
        }
        BattleWorld world = session.getWorld();
        if (!fixedSonicSkill.isAvailableForBattle(session.getLevelId(), world)) {
            world.showToast("声波打断技能将在 1-3 Boss 关或 Boss 现身后解锁", 1.8);
            return false;
        }
        boolean fired = fixedSonicSkill.trigger(session.getEventBus(), world);
        if (fired && audioEngine != null) {
            audioEngine.playSfx(AssetKeys.SFX_SONIC_INTERRUPT);
        } else if (!fired) {
            world.showToast(String.format(Locale.ROOT, "声波打断冷却中（剩余 %.1fs）",
                    fixedSonicSkill.getCooldownRemaining()), 1.4);
        }
        return fired;
    }

    /** 获取当前等待选择 3 级分支的手牌槽位（无则返回 -1）。 */
    public int getPendingBranchSlot() {
        CardView pending = findPendingBranchCard(session.getWorld());
        return pending == null ? -1 : pending.slotIndex();
    }

    public StoryOverlay getStoryOverlay() {
        return storyOverlay;
    }

    public FixedSonicSkill getFixedSonicSkill() {
        return fixedSonicSkill;
    }

    private boolean isEnchantingLower(double mx, double my) {
        PlayerView lower = session.getWorld().lower();
        return lower.active() && my >= 455.0 && Math.abs(mx - lower.x()) <= 65.0;
    }

    private static int findHandSlotAt(double mx, double my) {
        if (my < CARD_Y || my > CARD_Y + CARD_HEIGHT) {
            return -1;
        }
        for (int slot = 0; slot < MAX_HAND_SLOTS; slot++) {
            double x = CARD_START_X + slot * (CARD_WIDTH + CARD_GAP);
            if (mx >= x && mx <= x + CARD_WIDTH) {
                return slot;
            }
        }
        return -1;
    }

    private static CardView findCardBySlot(WorldView world, int slot) {
        for (CardView card : world.handCards()) {
            if (card.slotIndex() == slot) {
                return card;
            }
        }
        return null;
    }

    private static CardView findPendingBranchCard(WorldView world) {
        for (CardView card : world.handCards()) {
            if (card.awaitingBranchChoice()) {
                return card;
            }
        }
        return null;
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

                boolean storyBlocking = storyOverlay != null && storyOverlay.isVisible();
                long logicStart = System.nanoTime();
                if (!session.getLoop().isPaused() && !storyBlocking) {
                    cutInOverlay.update(clampedDt);
                    juiceManager.update(clampedDt);
                    juiceManager.updateHandHover(findHandSlotAt(lastMouseX, lastMouseY), clampedDt);

                    boolean freezeWorld = cutInOverlay.isWorldFrozen() || juiceManager.isHitstopActive();
                    if (!freezeWorld) {
                        double scaledDt = clampedDt * session.getLoop().getTimeScale();
                        elapsedSeconds += scaledDt;
                        parallaxRenderer.update(scaledDt, 0.0);
                        stressRunner.update(scaledDt);
                        if (fixedSonicSkill != null) {
                            fixedSonicSkill.update(scaledDt);
                        }
                        updateAshOverloadWarning(scaledDt);
                        session.advance(rawDt);
                    }
                }
                lastLogicMs = (System.nanoTime() - logicStart) / 1_000_000.0;

                long renderStart = System.nanoTime();
                renderFrame();
                lastRenderMs = (System.nanoTime() - renderStart) / 1_000_000.0;

                hud.recordFrame(nowNs, lastLogicMs + lastRenderMs);
            }
        };
        timer.start();
    }

    private void updateAshOverloadWarning(double dt) {
        int ash = session.getWorld().ashMark();
        if (ash >= 100) {
            if (overloadVisualRemaining <= 0.0) {
                overloadVisualRemaining = ashOverloadLockSeconds;
                session.getWorld().showToast("灰纹暴走过载！请立即用抑制剂 [E] 或白垩牌降温", 3.0);
            }
        } else if (overloadVisualRemaining > 0.0) {
            overloadVisualRemaining = Math.max(0.0, overloadVisualRemaining - dt);
        }
    }

    public void stop() {
        if (timer != null) {
            timer.stop();
            timer = null;
        }
        if (rightDragging || leftDraggingCard) {
            rightDragging = false;
            leftDraggingCard = false;
            draggingSlotIndex = -1;
            draggingCardView = null;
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

    public P5CutInOverlay getCutInOverlay() {
        return cutInOverlay;
    }

    public GameJuiceManager getJuiceManager() {
        return juiceManager;
    }

    private void renderFrame() {
        GraphicsContext g = canvas.getGraphicsContext2D();
        BattleWorld world = session.getWorld();

        // 世界层：统一应用 Trauma² 相机震屏偏移
        g.save();
        g.translate(juiceManager.getShakeOffsetX(), juiceManager.getShakeOffsetY());

        // Layer 0: 固定单屏前哨阵地背景与柔和飘尘
        parallaxRenderer.render(g, world, elapsedSeconds);

        // Layer 1: 前哨信标、拓荒者 07 高台剪影、阿锈与敌人剪影/贴图（受击闪白 + 弹性挤压拉伸）
        spriteRenderer.renderBeaconTower(g, BEACON_X, BEACON_Y,
                world.beaconHp(), world.beaconMaxHp(), world.isBeaconInvincible(), elapsedSeconds);
        spriteRenderer.renderUpperCaptain(g, CAPTAIN_X, CAPTAIN_Y, elapsedSeconds);
        spriteRenderer.renderLowerVanguard(g, world.lower(), elapsedSeconds);
        boolean enemyFlash = targetBridge != null && targetBridge.getLastHitFlashRemaining() > 0.0;
        for (EnemyView enemy : world.enemies()) {
            boolean flash = enemyFlash || juiceManager.isEnemyHitFlashing(enemy.id());
            double sx = juiceManager.getEnemyScaleX(enemy.id());
            double sy = juiceManager.getEnemyScaleY(enemy.id());
            spriteRenderer.renderEnemy(g, enemy, flash, sx, sy, elapsedSeconds);
        }

        // Layer 2: 各业务子系统叠加层（M3 靶场特效 -> M2 底部手牌托盘）
        for (GameSystem system : session.getSystems()) {
            system.render(g, world);
        }

        // Layer 2.5: 世界空间 Game Juice（刀光、残影、冲击波、抛物线飘字、「破！」印章）
        juiceManager.renderWorldEffects(g);

        // Layer 3: 左右战术操作按钮、悬停发光框、左键拖牌贝塞尔弧线/合成高亮、可点击 3 级分支弹窗
        renderLeftActionDock(g, world);
        renderRightStatusDock(g, world);
        renderHandHoverAccent(g, world);
        if (leftDraggingCard && draggingCardView != null) {
            renderLeftCardDragFeedback(g, world, draggingCardView, lastMouseX, lastMouseY);
        } else if (rightDragging) {
            renderAimReticle(g, lastMouseX, lastMouseY);
        }
        CardView pendingBranch = findPendingBranchCard(world);
        if (pendingBranch != null) {
            renderInteractiveBranchModal(g, pendingBranch);
        }

        // Layer 4: F4 压测实体群与脉冲粒子批绘制
        stressRunner.render(g);

        g.restore();

        // Layer 4.5: 屏幕空间磁吸贝塞尔蓝尘光球（不受相机震屏影响）
        juiceManager.renderScreenEffects(g);

        // Layer 5: 灰纹 40/80/100 屏幕边缘警示、慢放框、顶栏、回放条、Toast 与暂停标
        renderAshEdgeWarning(g, world.ashMark());
        renderTopStatusBar(g, world);
        if (session.isDragSlowMotion()) {
            renderSlowMotionOverlay(g);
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

        // Layer 6: F3 实时性能与压测监控面板（默认隐藏，位于顶栏下方 y=69）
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

        // Layer 7: P5 式大招特写 Cut-in（最顶层演出，低于静态剧情框）
        cutInOverlay.render(g);

        // Layer 8: 静态剧情弹窗（最顶层）
        if (storyOverlay != null) {
            storyOverlay.render(g);
        }
    }

    private void renderHandHoverAccent(GraphicsContext g, BattleWorld world) {
        if (leftDraggingCard || session.isReplaying()) {
            return;
        }
        for (CardView card : world.handCards()) {
            int slot = card.slotIndex();
            double lift = juiceManager.getHandSlotLift(slot);
            double scale = juiceManager.getHandSlotScale(slot);
            if (Math.abs(lift) <= 0.3 && Math.abs(scale - 1.0) <= 0.005) {
                continue;
            }
            double cx = CARD_START_X + slot * (CARD_WIDTH + CARD_GAP) + CARD_WIDTH * 0.5;
            double cy = CARD_Y + CARD_HEIGHT * 0.5 + lift;
            double w = CARD_WIDTH * scale;
            double h = CARD_HEIGHT * scale;
            g.setStroke(ACCENT_SYMBIOSIS);
            g.setLineWidth(2.2);
            g.strokeRoundRect(cx - w * 0.5, cy - h * 0.5, w, h, 10, 10);
            g.setLineWidth(1.0);
        }
    }

    private void renderLeftActionDock(GraphicsContext g, BattleWorld world) {
        int dust = world.blueDust();
        int drawCost = world.nextDrawCost();
        boolean handFull = world.handCards().size() >= MAX_HAND_SLOTS;
        boolean canDraw = !handFull && dust >= drawCost && !session.isReplaying();

        // 抽卡按钮
        boolean drawHover = hitRect(lastMouseX, lastMouseY, DRAW_BTN_X, DRAW_BTN_Y, DRAW_BTN_W, DRAW_BTN_H);
        g.setFill(canDraw ? (drawHover ? PANEL_BG_HOVER : PANEL_BG) : PANEL_BG_DISABLED);
        g.fillRoundRect(DRAW_BTN_X, DRAW_BTN_Y, DRAW_BTN_W, DRAW_BTN_H, 10, 10);
        g.setStroke(canDraw ? ACCENT_SONIC : BORDER_SUBTLE);
        g.setLineWidth(canDraw && drawHover ? 2.0 : 1.2);
        g.strokeRoundRect(DRAW_BTN_X, DRAW_BTN_Y, DRAW_BTN_W, DRAW_BTN_H, 10, 10);
        g.setLineWidth(1.0);
        g.setFont(FONT_BTN_TITLE);
        g.setFill(canDraw ? TEXT_MAIN : TEXT_DIM);
        g.fillText("抽卡 [Q]", DRAW_BTN_X + 16, DRAW_BTN_Y + 30);
        g.setFont(FONT_HUD_SMALL);
        g.setFill(canDraw ? ACCENT_SONIC : ACCENT_DANGER);
        g.fillText(handFull ? "手牌已满" : ("消耗 " + drawCost + " 蓝尘"), DRAW_BTN_X + 16, DRAW_BTN_Y + 52);

        // 抑制剂按钮
        int suppCount = world.suppressorCount();
        boolean canSupp = suppCount > 0 && !session.isReplaying();
        boolean suppHover = hitRect(lastMouseX, lastMouseY, SUPP_BTN_X, SUPP_BTN_Y, SUPP_BTN_W, SUPP_BTN_H);
        g.setFill(canSupp ? (suppHover ? PANEL_BG_HOVER : PANEL_BG) : PANEL_BG_DISABLED);
        g.fillRoundRect(SUPP_BTN_X, SUPP_BTN_Y, SUPP_BTN_W, SUPP_BTN_H, 10, 10);
        g.setStroke(canSupp ? ACCENT_SYMBIOSIS : BORDER_SUBTLE);
        g.setLineWidth(canSupp && suppHover ? 2.0 : 1.2);
        g.strokeRoundRect(SUPP_BTN_X, SUPP_BTN_Y, SUPP_BTN_W, SUPP_BTN_H, 10, 10);
        g.setLineWidth(1.0);
        g.setFont(FONT_BTN_TITLE);
        g.setFill(canSupp ? TEXT_MAIN : TEXT_DIM);
        g.fillText("抑制剂 [E]", SUPP_BTN_X + 16, SUPP_BTN_Y + 30);
        g.setFont(FONT_HUD_SMALL);
        g.setFill(canSupp ? ACCENT_SYMBIOSIS : TEXT_DIM);
        g.fillText("剩余 " + suppCount + " · 降温", SUPP_BTN_X + 16, SUPP_BTN_Y + 52);

        // 共鸣大招按钮
        int pts = world.ultimatePoints();
        boolean canUlt = pts >= ultimatePointsRequired && dust >= ultimateDustCost && !session.isReplaying();
        boolean ultHover = hitRect(lastMouseX, lastMouseY, ULT_BTN_X, ULT_BTN_Y, ULT_BTN_W, ULT_BTN_H);
        g.setFill(canUlt ? (ultHover ? PANEL_BG_HOVER : PANEL_BG) : PANEL_BG_DISABLED);
        g.fillRoundRect(ULT_BTN_X, ULT_BTN_Y, ULT_BTN_W, ULT_BTN_H, 10, 10);
        g.setStroke(canUlt ? ACCENT_GOLD : BORDER_SUBTLE);
        g.setLineWidth(canUlt ? 2.2 : 1.2);
        g.strokeRoundRect(ULT_BTN_X, ULT_BTN_Y, ULT_BTN_W, ULT_BTN_H, 10, 10);
        g.setLineWidth(1.0);
        g.setFont(FONT_BTN_TITLE);
        g.setFill(canUlt ? ACCENT_GOLD : TEXT_DIM);
        g.fillText("灰纹共鸣爆发 [R]", ULT_BTN_X + 16, ULT_BTN_Y + 28);
        g.setFont(FONT_HUD_SMALL);
        g.setFill(canUlt ? TEXT_MAIN : TEXT_MUTED);
        g.fillText(String.format("共鸣点数 %d/%d · 需 %d 蓝尘", pts, ultimatePointsRequired, ultimateDustCost),
                ULT_BTN_X + 16, ULT_BTN_Y + 50);
    }

    private void renderRightStatusDock(GraphicsContext g, BattleWorld world) {
        // Boss 固定 12s 冷却声波打断按钮
        boolean available = fixedSonicSkill != null && fixedSonicSkill.isAvailableForBattle(session.getLevelId(), world);
        boolean ready = available && fixedSonicSkill.isReady();
        boolean hover = hitRect(lastMouseX, lastMouseY, SONIC_BTN_X, SONIC_BTN_Y, SONIC_BTN_W, SONIC_BTN_H);

        g.setFill(ready ? (hover ? PANEL_BG_HOVER : PANEL_BG) : PANEL_BG_DISABLED);
        g.fillRoundRect(SONIC_BTN_X, SONIC_BTN_Y, SONIC_BTN_W, SONIC_BTN_H, 10, 10);
        if (available && !ready) {
            double ratio = fixedSonicSkill.getCooldownRatio();
            g.setFill(COOLDOWN_MASK);
            g.fillRoundRect(SONIC_BTN_X, SONIC_BTN_Y, SONIC_BTN_W * ratio, SONIC_BTN_H, 10, 10);
        }
        g.setStroke(ready ? ACCENT_SONIC : (available ? ACCENT_PURIFY : BORDER_SUBTLE));
        g.setLineWidth(ready ? 2.0 : 1.2);
        g.strokeRoundRect(SONIC_BTN_X, SONIC_BTN_Y, SONIC_BTN_W, SONIC_BTN_H, 10, 10);
        g.setLineWidth(1.0);

        g.setFont(FONT_BTN_TITLE);
        g.setFill(ready ? ACCENT_SONIC : (available ? TEXT_MAIN : TEXT_DIM));
        g.fillText("声波打断 [T] (12s 固定)", SONIC_BTN_X + 16, SONIC_BTN_Y + 30);
        g.setFont(FONT_HUD_SMALL);
        if (!available) {
            g.setFill(TEXT_DIM);
            g.fillText("1-3 Boss 关或按 F6 跳 Boss 解锁", SONIC_BTN_X + 16, SONIC_BTN_Y + 52);
        } else if (ready) {
            g.setFill(ACCENT_HP);
            g.fillText("已就绪 · 点击或按 T 强打断蓄力", SONIC_BTN_X + 16, SONIC_BTN_Y + 52);
        } else {
            g.setFill(ACCENT_PURIFY);
            g.fillText(String.format(Locale.ROOT, "冷却中 · 剩余 %.1f 秒",
                    fixedSonicSkill.getCooldownRemaining()), SONIC_BTN_X + 16, SONIC_BTN_Y + 52);
        }

        // 灰纹四段态势卡
        int ash = world.ashMark();
        Color ashColor = ash >= 100 ? ACCENT_DANGER
                : (ash >= ashCriticalThreshold ? ACCENT_PURIFY
                : (ash >= ashResonanceThreshold ? ACCENT_SYMBIOSIS : ACCENT_HP));
        String ashLabel;
        String ashDesc;
        if (ash >= 100) {
            ashLabel = "灰纹 100 · 暴走过载";
            ashDesc = "快用抑制剂 [E] 或白垩牌降温";
        } else if (ash >= ashCriticalThreshold) {
            ashLabel = "灰纹 " + ash + " · 临界态";
            ashDesc = "高收益高风险 · 警惕暴走";
        } else if (ash >= ashResonanceThreshold) {
            ashLabel = "灰纹 " + ash + " · 共鸣态";
            ashDesc = "苔庭牌增幅 · 听兽预警激活";
        } else {
            ashLabel = "灰纹 " + ash + " · 稳定态";
            ashDesc = "左键拖牌施放 / 叠放同名合成";
        }

        g.setFill(PANEL_BG);
        g.fillRoundRect(ASH_CARD_X, ASH_CARD_Y, ASH_CARD_W, ASH_CARD_H, 10, 10);
        g.setStroke(ashColor);
        g.strokeRoundRect(ASH_CARD_X, ASH_CARD_Y, ASH_CARD_W, ASH_CARD_H, 10, 10);
        g.setFont(FONT_BTN_TITLE);
        g.setFill(ashColor);
        g.fillText(ashLabel, ASH_CARD_X + 16, ASH_CARD_Y + 28);
        g.setFont(FONT_HUD_SMALL);
        g.setFill(TEXT_MUTED);
        g.fillText(ashDesc, ASH_CARD_X + 16, ASH_CARD_Y + 50);
    }

    private void renderLeftCardDragFeedback(GraphicsContext g,
                                            BattleWorld world,
                                            CardView card,
                                            double mx,
                                            double my) {
        int hoverSlot = findHandSlotAt(mx, my);
        if (hoverSlot >= 0 && hoverSlot != card.slotIndex()) {
            CardView target = findCardBySlot(world, hoverSlot);
            double tx = CARD_START_X + hoverSlot * (CARD_WIDTH + CARD_GAP);
            boolean canMerge = target != null
                    && !target.awaitingBranchChoice()
                    && target.cardDefId() == card.cardDefId()
                    && target.level() < 3;
            g.setFill(canMerge ? MERGE_OK_FILL : MERGE_BAD_FILL);
            g.fillRoundRect(tx, CARD_Y, CARD_WIDTH, CARD_HEIGHT, 9, 9);
            g.setStroke(canMerge ? ACCENT_GOLD : ACCENT_DANGER);
            g.setLineWidth(2.4);
            g.strokeRoundRect(tx, CARD_Y, CARD_WIDTH, CARD_HEIGHT, 9, 9);
            g.setLineWidth(1.0);
            g.setFont(FONT_HUD_SMALL);
            g.setFill(canMerge ? ACCENT_GOLD : ACCENT_DANGER);
            g.fillText(canMerge ? ("松手合成→L" + (card.level() + 1)) : "不可合成", tx + 6, CARD_Y - 8);
        } else if (my < BATTLEFIELD_DROP_MAX_Y) {
            double r = switch (card.element()) {
                case PURIFY_HEAT -> 150.0;
                case SPORE_SLOW -> 180.0;
                case SONIC_STUN -> 130.0;
                case GALE_KNOCKBACK -> 230.0;
            } + Math.max(0, card.level() - 1) * 15.0;
            double startX = CARD_START_X + card.slotIndex() * (CARD_WIDTH + CARD_GAP) + CARD_WIDTH * 0.5;
            double startY = CARD_Y + CARD_HEIGHT * 0.5;
            juiceManager.renderCardDragAimArc(g, startX, startY, mx, my, r, card.element(), world.enemies(), elapsedSeconds);
            if (isEnchantingLower(mx, my)) {
                g.setFont(FONT_HUD_SMALL);
                g.setFill(ACCENT_GOLD);
                g.fillText("松手施放 + 附魔阿锈钻刃", mx - 68, my - 34);
            }
        }

        // 跟随光标的卡牌迷你缩影
        g.setFill(DRAG_CARD_GHOST);
        g.fillRoundRect(mx - 42, my - 26, 84, 48, 8, 8);
        g.setStroke(ACCENT_SYMBIOSIS);
        g.strokeRoundRect(mx - 42, my - 26, 84, 48, 8, 8);
        g.setFont(FONT_HUD_SMALL);
        g.setFill(TEXT_MAIN);
        String name = card.name();
        String shortText = name.length() <= 5 ? name : name.substring(0, 5) + "…";
        g.fillText("L" + card.level() + " " + shortText, mx - 35, my + 2);
    }

    private void renderInteractiveBranchModal(GraphicsContext g, CardView pending) {
        g.setFill(MODAL_BG);
        g.fillRoundRect(BRANCH_MODAL_X, BRANCH_MODAL_Y, BRANCH_MODAL_W, BRANCH_MODAL_H, 14, 14);
        g.setStroke(ACCENT_GOLD);
        g.setLineWidth(2.0);
        g.strokeRoundRect(BRANCH_MODAL_X, BRANCH_MODAL_Y, BRANCH_MODAL_W, BRANCH_MODAL_H, 14, 14);
        g.setLineWidth(1.0);

        g.setFont(FONT_HUD_TITLE);
        g.setFill(ACCENT_GOLD);
        g.fillText("三级合成 · 二选一分支（点击或按 [1] / [2] 确认）", BRANCH_MODAL_X + 18, BRANCH_MODAL_Y + 30);
        g.setFont(FONT_HUD_SMALL);
        g.setFill(TEXT_MUTED);
        g.fillText("当前槽位 #" + (pending.slotIndex() + 1) + " · 选择最终强化方向", BRANCH_MODAL_X + 18, BRANCH_MODAL_Y + 50);

        List<ConfigRepository.CardDef> options = strategySystem != null
                ? strategySystem.branchOptions(pending.slotIndex())
                : List.of();
        for (int i = 0; i < Math.min(2, options.size()); i++) {
            ConfigRepository.CardDef opt = options.get(i);
            double oy = i == 0 ? BRANCH_OPT0_Y : BRANCH_OPT1_Y;
            boolean hovered = hitRect(lastMouseX, lastMouseY, BRANCH_OPT_X, oy, BRANCH_OPT_W, BRANCH_OPT_H);
            Color accent = i == 0 ? ACCENT_PURIFY : ACCENT_SYMBIOSIS;
            g.setFill(hovered ? PANEL_BG_HOVER : PANEL_BG);
            g.fillRoundRect(BRANCH_OPT_X, oy, BRANCH_OPT_W, BRANCH_OPT_H, 8, 8);
            g.setStroke(accent);
            g.setLineWidth(hovered ? 2.2 : 1.3);
            g.strokeRoundRect(BRANCH_OPT_X, oy, BRANCH_OPT_W, BRANCH_OPT_H, 8, 8);
            g.setLineWidth(1.0);

            g.setFont(FONT_BTN_TITLE);
            g.setFill(accent);
            g.fillText("[" + (i + 1) + "] " + opt.name(), BRANCH_OPT_X + 16, oy + 22);
            g.setFont(FONT_HUD_SMALL);
            g.setFill(TEXT_MUTED);
            String factionLabel = opt.faction() == EcologyFaction.CHALK_PURIFY
                    ? "白垩净化" : (opt.faction() == EcologyFaction.MOSS_SYMBIOSIS ? "苔庭共生" : "通用工业");
            g.fillText(String.format("%s · 威力 %.0f · 灰纹 %+d",
                    factionLabel, opt.powerValue(), opt.ashMarkDelta()),
                    BRANCH_OPT_X + 16, oy + 40);
        }
    }

    private void renderAshEdgeWarning(GraphicsContext g, int ashMark) {
        double pulse = 0.55 + 0.45 * Math.sin(elapsedSeconds * 5.0);
        if (ashMark >= 100 || overloadVisualRemaining > 0.0) {
            g.setFill(WARN_RED_FILL);
            g.fillRect(0, 0, LOGICAL_WIDTH, 18);
            g.fillRect(0, LOGICAL_HEIGHT - 18, LOGICAL_WIDTH, 18);
            g.setStroke(WARN_RED_BORDER);
            g.setLineWidth(6.0 + pulse * 3.0);
            g.strokeRect(3, 3, LOGICAL_WIDTH - 6, LOGICAL_HEIGHT - 6);
            g.setLineWidth(1.0);
        } else if (ashMark >= ashCriticalThreshold) {
            g.setStroke(WARN_AMBER_BORDER);
            g.setLineWidth(4.0 + pulse * 2.0);
            g.strokeRect(2, 2, LOGICAL_WIDTH - 4, LOGICAL_HEIGHT - 4);
            // 四角闪烁警戒括号
            g.setStroke(WARN_RED_BORDER);
            g.setLineWidth(3.0);
            g.strokeLine(10, 68, 42, 68);
            g.strokeLine(10, 68, 10, 100);
            g.strokeLine(LOGICAL_WIDTH - 10, 68, LOGICAL_WIDTH - 42, 68);
            g.strokeLine(LOGICAL_WIDTH - 10, 68, LOGICAL_WIDTH - 10, 100);
            g.setLineWidth(1.0);
        } else if (ashMark >= ashResonanceThreshold) {
            g.setStroke(WARN_TEAL_BORDER);
            g.setLineWidth(2.5 + pulse * 1.2);
            g.strokeRect(1.5, 1.5, LOGICAL_WIDTH - 3, LOGICAL_HEIGHT - 3);
            g.setLineWidth(1.0);
        }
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

        double dustScale = juiceManager.getBlueDustHudScale();
        g.save();
        g.translate(355.0, 38.0);
        g.scale(dustScale, dustScale);
        g.translate(-355.0, -38.0);
        g.setFont(FONT_HUD_BODY);
        g.setFill(dustScale > 1.04 ? ACCENT_GOLD : ACCENT_SONIC);
        g.fillText("蓝尘: " + world.blueDust(), 320, 42);
        g.restore();

        g.setFill(world.isBeaconInvincible() ? ACCENT_GOLD : ACCENT_HP);
        String beaconText = world.isBeaconInvincible()
                ? String.format("信标: %d/%d [无敌]", world.beaconHp(), world.beaconMaxHp())
                : String.format("信标: %d/%d", world.beaconHp(), world.beaconMaxHp());
        g.fillText(beaconText, 445, 42);

        int ash = world.ashMark();
        g.setFont(FONT_HUD_SMALL);
        g.setFill(ash >= ashCriticalThreshold ? ACCENT_DANGER
                : (ash >= ashResonanceThreshold ? ACCENT_SYMBIOSIS : ACCENT_PURIFY));
        String ashTag = ash >= 100 ? "暴走" : (ash >= ashCriticalThreshold ? "临界" : (ash >= ashResonanceThreshold ? "共鸣" : "稳定"));
        g.fillText("灰纹 " + ash + "/100 [" + ashTag + "]", 645, 32);

        double barX = 645;
        double barY = 39;
        double barW = 240;
        double barH = 10;
        g.setFill(ASH_BAR_TRACK);
        g.fillRoundRect(barX, barY, barW, barH, 5, 5);
        g.setFill(ash >= ashCriticalThreshold ? ACCENT_DANGER
                : (ash >= ashResonanceThreshold ? ACCENT_SYMBIOSIS : ACCENT_PURIFY));
        g.fillRoundRect(barX, barY, barW * (clamp(ash, 0, 100) / 100.0), barH, 5, 5);
        // 40 / 80 阈值刻度线
        g.setStroke(TEXT_MAIN);
        g.strokeLine(barX + barW * 0.4, barY - 1, barX + barW * 0.4, barY + barH + 1);
        g.strokeLine(barX + barW * 0.8, barY - 1, barX + barW * 0.8, barY + barH + 1);

        g.setFont(FONT_HUD_BODY);
        g.setFill(TEXT_MAIN);
        g.fillText("得分: " + world.getScore(), 925, 42);
        g.setFont(FONT_HUD_SMALL);
        g.setFill(TEXT_MUTED);
        g.fillText("[F3]性能面板 · 左键拖牌=0.2x慢放 · [T]声波", 1020, 42);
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

    private static boolean hitRect(double mx, double my, double x, double y, double w, double h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
