package com.nwpu.dome.system;

import com.nwpu.dome.api.*;
import com.nwpu.dome.combat.CombatArenaSystem;
import com.nwpu.dome.engine.*;
import com.nwpu.dome.replay.ReplayCommandSource;
import com.nwpu.dome.replay.ReplayLog;
import com.nwpu.dome.replay.ReplayRecorder;
import com.nwpu.dome.strategy.RuleBasedAiCommandSource;
import com.nwpu.dome.strategy.UpperStrategySystem;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * M1 × M2 × M4 统一实战装配器（实现 {@link BattleStarter} 与 {@link AutoCloseable}）。
 *
 * <p><b>职责：</b>
 * <ul>
 *     <li>直接消费 M4 {@link SQLiteConfigRepository} 实时快照，管理员后台改数值后下一局开战立即生效；</li>
 *     <li>完整装配 M1 引擎（60Hz {@link BattleSession} + {@link BattleCanvasView} + {@link FixedSonicSkill}
 *         + {@link StoryOverlay} + {@link AudioEngine} + {@link ReplayRecorder} + {@link StressBenchmarkRunner}
 *         + {@link MatchStatsCollector}）与 M2 {@link UpperStrategySystem}（及 {@code AI_ASSIST_UPPER} 托管 AI）
 *         和 M1 热插拔靶场 {@link SandboxTargetBridge}；</li>
 *     <li>在 {@link GameEvent.MatchEnded} 触发（或答辩热键 {@code F12} 一键结算）时自动封存 {@link ReplayLog}
 *         并回调 M4 {@link AppShellNavigator} 完成单事务落库与 {@link ResultPane} 展示；</li>
 *     <li>支持 {@code F2} 局内确定性回放切换与 {@code F3–F12} 全套压测/演示热键。</li>
 * </ul>
 * </p>
 *
 * <p><b>答辩怎么讲：</b>“EngineBattleStarter 是 M4 外壳与 M1/M2 战斗内核之间的唯一‘插座’。
 * 以后王雨柔 M3 合入时，只需在这里把 {@code SandboxTargetBridge} 一行换成 {@code CombatArenaSystem}，
 * 登录、配置热更新、单事务写库、统计看板和回放全部自动贯通。”</p>
 */
public final class EngineBattleStarter implements BattleStarter, AutoCloseable {

    private static final long DEFAULT_SEED = 20261223L;
    private static final Path BENCHMARK_CSV_PATH = Path.of("target", "benchmarks", "stress-benchmark.csv");

    private final ConfigRepository configRepository;
    private final AssetManager assetManager = new AssetManager();
    private final AudioEngine audioEngine = new AudioEngine();

    private BattleCanvasView activeBattleView;
    private ReplayRecorder activeRecorder;
    private javafx.beans.value.ChangeListener<Boolean> iconifiedListener;
    private javafx.beans.value.ChangeListener<Boolean> focusedListener;
    private Stage boundStage;

    public EngineBattleStarter(ConfigRepository configRepository) {
        this(configRepository, false);
    }

    /**
     * 可选延迟预加载构造器：供异步 {@link com.nwpu.dome.system.SplashLoadingPane} 启动流
     * 在后台守护线程分阶段调用 {@link #preloadResourcesStaged(java.util.function.BiConsumer)}。
     */
    public EngineBattleStarter(ConfigRepository configRepository, boolean deferPreload) {
        this.configRepository = Objects.requireNonNull(configRepository, "configRepository");
        if (!deferPreload) {
            this.assetManager.preloadAllKnownSprites();
            this.audioEngine.preloadKnownSfx();
        }
    }

    /**
     * 分阶段预加载全部贴图与音效（可在后台守护线程安全调用，绝不触碰 JavaFX UI 节点）。
     */
    public void preloadResourcesStaged(java.util.function.BiConsumer<Double, String> progressCallback) {
        this.assetManager.preloadAllKnownSpritesWithProgress((p, label) -> {
            if (progressCallback != null) {
                progressCallback.accept(p * 0.85, label);
            }
        });
        if (progressCallback != null) {
            progressCallback.accept(0.88, "共鸣灰纹音频频段");
        }
        this.audioEngine.preloadKnownSfx();
        if (progressCallback != null) {
            progressCallback.accept(1.0, "地穹已就绪 · 接入前哨总控");
        }
    }

    /** 供外壳（如《落灰原博物志》图鉴页）复用已预加载的全套超清贴图与序列帧缓存。 */
    public AssetManager getAssetManager() {
        return assetManager;
    }

    /** 供外壳或单元测试只读查询当前共享音频引擎状态。 */
    public AudioEngine getAudioEngine() {
        return audioEngine;
    }

    /**
     * 按关卡 ID 精准解析对应战斗配乐逻辑键：
     * 1-1 灰井出口 → Ashfall Skirmish；1-2 玻璃化公路 → Vitrified Run；1-3 潮喉沙渊 → Subterranean Leviathan。
     */
    public static String resolveLevelBgmKey(int levelId) {
        return switch (levelId) {
            case 2 -> AudioEngine.BGM_GLASS_HIGHWAY;
            case 3 -> AssetKeys.BGM_BOSS_TIDE_THROAT;
            default -> AssetKeys.BGM_ASH_PLAIN_BATTLE;
        };
    }

    /** 返回 0-0 前哨战术演练配乐键（沿用主菜单/选关曲 Echoes of the Deep）。 */
    public static String resolveTutorialBgmKey() {
        return AssetKeys.BGM_UNDERGROUND_MENU;
    }

    /** 返回 0-0 前哨战术演练采用的玩法模式（DUAL_SYNC，确保玩家亲手操作阿锈与 07）。 */
    public static GameMode resolveTutorialGameplayMode() {
        return GameMode.DUAL_SYNC;
    }

    /** 返回演练通关后「立即进入 1-1 灰井出口」的默认推荐模式（指挥官模式）。 */
    public static GameMode resolvePostTutorialRecommendedMode() {
        return GameMode.AI_ASSIST_LOWER;
    }

    /** 切换回主菜单/选关/博物志通用背景音乐（Echoes of the Deep，同曲不重启）。 */
    public void playMenuBgm() {
        audioEngine.restoreBgmVolume();
        audioEngine.setBossIntensity(false);
        audioEngine.playBgm(AssetKeys.BGM_UNDERGROUND_MENU);
    }

    /** 切换至战斗胜利/三结局结语专属配乐（Dawn Over Ruins）。 */
    public void playVictoryBgm() {
        audioEngine.restoreBgmVolume();
        audioEngine.setBossIntensity(false);
        audioEngine.playBgm(AudioEngine.BGM_VICTORY_ENDING);
    }

    /** 切换至战败结语专属低沉循环配乐（平滑 Crossfade）。 */
    public void playDefeatBgm() {
        audioEngine.restoreBgmVolume();
        audioEngine.setBossIntensity(false);
        audioEngine.playBgm(AudioEngine.BGM_DEFEAT_ENDING);
    }

    /** 统一键码回退解析（兼容 Windows 中文输入法产生 {@link KeyCode#UNDEFINED} 的场景）。 */
    public static KeyCode resolveEffectiveKeyCode(KeyEvent e) {
        return BattleCanvasView.resolveEffectiveKeyCode(e);
    }

    /** 纯值版键码回退解析入口（便于无头单元测试直接验证）。 */
    public static KeyCode resolveEffectiveKeyCode(KeyCode rawCode, String text) {
        return BattleCanvasView.resolveEffectiveKeyCode(rawCode, text);
    }

    /** 停止当前活跃战斗画布并解绑最小化监听。 */
    public void stopActiveBattle() {
        if (boundStage != null) {
            if (iconifiedListener != null) {
                boundStage.iconifiedProperty().removeListener(iconifiedListener);
                iconifiedListener = null;
            }
            if (focusedListener != null) {
                boundStage.focusedProperty().removeListener(focusedListener);
                focusedListener = null;
            }
            boundStage = null;
        }
        if (activeBattleView != null) {
            activeBattleView.stop();
            activeBattleView = null;
        }
        audioEngine.restoreBgmVolume();
        activeRecorder = null;
    }

    /**
     * 按关卡解析开局种子：1-1 保持固定种子（兼容开局合成教学），1-2 / 1-3 每局生成新随机种子并记入回放。
     */
    public static long resolveBattleSeed(int levelId) {
        if (levelId == 1) {
            return DEFAULT_SEED;
        }
        long s = java.util.concurrent.ThreadLocalRandom.current().nextLong();
        return s == 0L ? (DEFAULT_SEED ^ 1L) : s;
    }

    @Override
    public void startBattle(Stage stage,
                            BattleRequest request,
                            Runnable onCancelled,
                            Consumer<BattleOutcome> onFinished) {
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(onFinished, "onFinished");
        launchBattleSession(stage, request, resolveBattleSeed(request.levelId()), null, onCancelled, onFinished);
    }

    /** 以显式种子启动实战（供回归测试与确定性演示复用）。 */
    public void startBattleWithSeed(Stage stage,
                                    BattleRequest request,
                                    long seed,
                                    Runnable onCancelled,
                                    Consumer<BattleOutcome> onFinished) {
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(onFinished, "onFinished");
        launchBattleSession(stage, request, seed, null, onCancelled, onFinished);
    }

    /**
     * 启动 0-0 前哨战术演练（约 60 秒 6 步实操打卡教学）：
     * 复用 1-1 灰井出口场景与 {@link GameMode#DUAL_SYNC} 双层手操，使用 {@link AssetKeys#BGM_UNDERGROUND_MENU} 配乐，
     * 信标永久无敌、阿锈锁血保底，绝不写入 {@code match_record} 数据库表。
     */
    public void startTutorial(Stage stage,
                              Runnable onStartLevel1,
                              Runnable onBackToLevelSelect) {
        Objects.requireNonNull(stage, "stage");
        stopActiveBattle();

        final int levelId = 1;
        final GameMode gameplayMode = resolveTutorialGameplayMode();
        final long seed = DEFAULT_SEED;

        EventBus eventBus = new SimpleEventBus();
        audioEngine.setBossIntensity(false);
        audioEngine.bindToEventBus(eventBus);
        audioEngine.playBgm(resolveTutorialBgmKey());

        UpperStrategySystem strategySystem = new UpperStrategySystem(eventBus, configRepository, seed, levelId);
        strategySystem.setAutoSortEnabled(true);
        strategySystem.setEnhancedPacingEnabled(true);
        strategySystem.setEnhancedCombatMode(true);
        strategySystem.setAutoSupplyEnabled(false);
        strategySystem.grantStarterCards(2);

        CombatArenaSystem combatSystem = new CombatArenaSystem(
                eventBus, configRepository, levelId, gameplayMode, seed);
        combatSystem.setAssetManager(assetManager);
        combatSystem.setAutoAssistEnabled(false);
        combatSystem.enableEnhancedCombatMode();
        combatSystem.setTutorialMode(true);
        combatSystem.setBlueDustGrantHandler(strategySystem::grantBonusBlueDust);
        combatSystem.setUltimatePointGrantHandler(strategySystem::grantUltimatePoints);

        BattleWorld world = new BattleWorld(configRepository, eventBus, levelId, gameplayMode);
        world.bindEnemies(combatSystem::snapshotEnemies);
        world.bindLowerPlayer(combatSystem::snapshotLowerPlayer);
        world.bindBeaconHp(combatSystem::getBeaconHp);
        world.bindCurrentWave(combatSystem::getCurrentWave);
        world.bindHandCards(strategySystem::snapshotHandCards);
        world.bindBlueDust(strategySystem::blueDust);
        world.bindNextDrawCost(strategySystem::nextDrawCost);
        world.bindAshMark(strategySystem::ashMark);
        world.bindUltimatePoints(strategySystem::ultimatePoints);
        world.bindSuppressorCount(strategySystem::suppressorCount);
        if (!world.isBeaconInvincible()) {
            world.toggleBeaconInvincible();
            world.showToast("", 0.0);
        }

        LocalInputCommandSource localInput = new LocalInputCommandSource();
        CommandSource effectiveInput = (w, tick) -> {
            if (activeBattleView != null && activeBattleView.getSession().isAnyTacticalFreezeActive()) {
                return localInput.pollTacticalPauseCommands();
            }
            return localInput.poll(w, tick);
        };

        TutorialStageController tutorialController = new TutorialStageController(
                eventBus, combatSystem, strategySystem);
        tutorialController.setOnStepClearSfx(() -> audioEngine.playSfx(AssetKeys.SFX_CARD_MERGE));

        // tutorialController 排在 strategySystem 之前，确保在手牌消耗前准确识别放牌与合成动作
        BattleSession session = new BattleSession(
                levelId,
                seed,
                gameplayMode,
                false,
                configRepository,
                eventBus,
                world,
                List.of(tutorialController, combatSystem, strategySystem),
                effectiveInput
        );
        tutorialController.setTacticalFreezeControl(
                session::isTacticalPaused,
                () -> session.setTacticalPaused(false));
        tutorialController.start();

        FixedSonicSkill fixedSonicSkill = new FixedSonicSkill(configRepository);
        StoryOverlay storyOverlay = new StoryOverlay();
        StressBenchmarkRunner stressRunner = new StressBenchmarkRunner();
        final boolean playtest = PlaytestMode.isEnabled();

        BattleCanvasView view = new BattleCanvasView(
                session,
                localInput,
                assetManager,
                stressRunner,
                strategySystem,
                fixedSonicSkill,
                storyOverlay,
                audioEngine
        );
        this.activeBattleView = view;
        view.setPlaytestMode(playtest);
        view.syncUltimateRequirements(strategySystem.ultimatePointsRequired(), strategySystem.ultimateDustCost());
        view.setTutorialController(tutorialController);

        AtomicBoolean exited = new AtomicBoolean(false);
        Runnable safeStartLevel1 = () -> {
            if (exited.compareAndSet(false, true)) {
                stopActiveBattle();
                if (onStartLevel1 != null) {
                    onStartLevel1.run();
                }
            }
        };
        Runnable safeBackToSelect = () -> {
            if (exited.compareAndSet(false, true)) {
                stopActiveBattle();
                if (onBackToLevelSelect != null) {
                    onBackToLevelSelect.run();
                }
            }
        };
        view.setTutorialCallbacks(safeBackToSelect, safeStartLevel1, safeBackToSelect);

        this.boundStage = stage;
        this.iconifiedListener = (obs, oldVal, minimized) -> view.getLoop().setPaused(
                minimized || session.isUserPaused() || session.isAnyTacticalFreezeActive());
        stage.iconifiedProperty().addListener(iconifiedListener);
        this.focusedListener = (obs, oldVal, focused) -> {
            if (!focused) {
                session.setTacticalSlowMotion(false);
                localInput.releaseHeldKeys();
            } else {
                view.requestCanvasFocus();
            }
        };
        stage.focusedProperty().addListener(focusedListener);

        Parent scaledTutorial = ViewportScaler.wrap(view);
        Parent tutorialRoot = DarkWindowChrome.wrap(stage, scaledTutorial);
        javafx.scene.layout.StackPane tutorialOverlayRoot = new javafx.scene.layout.StackPane(tutorialRoot);
        double tutH = stage.getStyle() == javafx.stage.StageStyle.UNDECORATED
                ? (720.0 + DarkWindowChrome.TITLE_BAR_HEIGHT) : 720.0;
        Scene scene = new Scene(tutorialOverlayRoot, 1280, tutH);
        SystemStyles.apply(scene);
        TacticalCursorFactory.applyToScene(scene);
        ViewportScaler.installFullscreenHotkeys(scene, stage);

        bindTutorialKeys(scene, session, localInput, tutorialController, view, safeBackToSelect);

        stage.setTitle(playtest
                ? "地穹之上 · 0-0 前哨战术演练（试玩版）"
                : "地穹之上 · 0-0 前哨战术演练");
        boolean wasFullScreen = stage.isFullScreen();
        stage.setScene(scene);
        if (wasFullScreen) {
            ViewportScaler.configureStageForFullscreen(stage, true);
        }
        view.start();
        view.requestCanvasFocus();
        Platform.runLater(view::requestCanvasFocus);
    }

    private void bindTutorialKeys(Scene scene,
                                  BattleSession session,
                                  LocalInputCommandSource localInput,
                                  TutorialStageController tutorialController,
                                  BattleCanvasView view,
                                  Runnable safeBackToSelect) {
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            KeyCode code = resolveEffectiveKeyCode(e);
            boolean isGuideKey = code == KeyCode.H;
            if (code == KeyCode.TAB || code == KeyCode.SPACE) {
                e.consume();
            }

            if (view.getGuideOverlay().isVisible()) {
                switch (code) {
                    case DIGIT1 -> view.getGuideOverlay().setActiveTab(0);
                    case DIGIT2 -> view.getGuideOverlay().setActiveTab(1);
                    case DIGIT3 -> view.getGuideOverlay().setActiveTab(2);
                    case H, ESCAPE, SPACE, ENTER -> {
                        e.consume();
                        view.getGuideOverlay().dismiss();
                        view.requestCanvasFocus();
                    }
                    default -> {
                        if (isGuideKey) {
                            e.consume();
                            view.getGuideOverlay().dismiss();
                            view.requestCanvasFocus();
                        }
                    }
                }
                return;
            }

            if (isGuideKey) {
                e.consume();
                localInput.releaseHeldKeys();
                view.toggleGuideOverlay();
                view.requestCanvasFocus();
                return;
            }

            if (tutorialController.isCompletionModalVisible()) {
                if (code == KeyCode.ESCAPE) {
                    safeBackToSelect.run();
                }
                return;
            }

            switch (code) {
                case F1 -> {
                    view.toggleImpactFrameEnabled();
                    return;
                }
                case P -> {
                    view.togglePause();
                    return;
                }
                case TAB -> {
                    boolean frozen = session.toggleTacticalPaused();
                    tutorialController.notifyTacticalFreezeTriggered();
                    if (frozen) {
                        localInput.releaseHeldKeys();
                    }
                    return;
                }
                case ESCAPE -> {
                    if (session.isTacticalPaused()) {
                        session.setTacticalPaused(false);
                    } else {
                        tutorialController.skip();
                        safeBackToSelect.run();
                    }
                    return;
                }
                default -> {
                    // 继续分发演练键位
                }
            }

            int pendingSlot = view.getPendingBranchSlot();
            if (pendingSlot >= 0) {
                if (code == KeyCode.DIGIT1) {
                    localInput.enqueue(new Command.SelectBranch(pendingSlot, 0));
                    view.requestCanvasFocus();
                    return;
                } else if (code == KeyCode.DIGIT2) {
                    localInput.enqueue(new Command.SelectBranch(pendingSlot, 1));
                    view.requestCanvasFocus();
                    return;
                }
            }

            switch (code) {
                case A, LEFT -> localInput.setMoveLeft(true);
                case D, RIGHT -> localInput.setMoveRight(true);
                case W, UP -> localInput.enqueue(new Command.Jump());
                case SPACE -> localInput.setAttackHeld(true);
                case K, SHIFT -> localInput.enqueue(new Command.Dash());
                case J -> localInput.enqueue(new Command.Attack());
                case E, U -> view.triggerLowerArcWaveForward();
                case C, I -> view.triggerLowerParry();
                case Q -> {
                    localInput.enqueue(new Command.DrawCard());
                    audioEngine.playSfx(AssetKeys.SFX_CARD_DRAW);
                }
                case F -> view.triggerSmartMerge();
                case X -> localInput.enqueue(new Command.UseSuppressor());
                case R -> localInput.enqueue(new Command.CastUltimate());
                case DIGIT1 -> localInput.setSelectedCardSlot(0);
                case DIGIT2 -> localInput.setSelectedCardSlot(1);
                case DIGIT3 -> localInput.setSelectedCardSlot(2);
                case DIGIT4 -> localInput.setSelectedCardSlot(3);
                case DIGIT5 -> localInput.setSelectedCardSlot(4);
                case DIGIT6 -> localInput.setSelectedCardSlot(5);
                default -> {
                    // 忽略未绑定键
                }
            }
        });

        scene.addEventFilter(KeyEvent.KEY_RELEASED, e -> {
            KeyCode code = resolveEffectiveKeyCode(e);
            if (code == KeyCode.TAB || code == KeyCode.SPACE) {
                e.consume();
            }
            switch (code) {
                case A, LEFT -> localInput.setMoveLeft(false);
                case D, RIGHT -> localInput.setMoveRight(false);
                case SPACE -> localInput.setAttackHeld(false);
                default -> {
                    // 忽略
                }
            }
        });
    }

    private void launchBattleSession(Stage stage,
                                     BattleRequest request,
                                     long seed,
                                     ReplayLog replayLog,
                                     Runnable onCancelled,
                                     Consumer<BattleOutcome> onFinished) {
        stopActiveBattle();

        final int levelId = request.endless() ? 3 : request.levelId();
        final boolean endlessMode = request.endless();
        final GameMode requestedMode = request.mode();
        final boolean isReplaying = replayLog != null;
        final GameMode gameplayMode = requestedMode == GameMode.REPLAY ? GameMode.UPPER_ONLY : requestedMode;

        EventBus eventBus = new SimpleEventBus();
        audioEngine.setBossIntensity(levelId == 3 && !endlessMode);
        audioEngine.bindToEventBus(eventBus);
        audioEngine.playBgm(resolveLevelBgmKey(endlessMode ? 1 : levelId));

        // 实时配置源（SQLiteConfigRepository）直接注入 M2 与 M3 正式战斗总控，并启用 v0.6 三阶数值质变与 2 张免费起手牌
        UpperStrategySystem strategySystem = new UpperStrategySystem(eventBus, configRepository, seed, levelId);
        strategySystem.setAutoSortEnabled(true);
        strategySystem.setEnhancedPacingEnabled(true);
        strategySystem.setEnhancedCombatMode(true);
        strategySystem.setAutoSupplyEnabled(true);
        if (gameplayMode == GameMode.UPPER_ONLY) {
            strategySystem.setPureStrategyBuffEnabled(true);
        }
        strategySystem.grantStarterCards(2);
        CombatArenaSystem combatSystem = new CombatArenaSystem(
                eventBus, configRepository, levelId, gameplayMode, seed);
        combatSystem.setAssetManager(assetManager);
        combatSystem.setAutoAssistEnabled(false);
        combatSystem.enableEnhancedCombatMode();
        if (endlessMode) {
            combatSystem.enableEndlessMode();
        }
        if (gameplayMode == GameMode.UPPER_ONLY) {
            combatSystem.applyPureStrategyBeaconBuff();
        }
        combatSystem.setBlueDustGrantHandler(strategySystem::grantBonusBlueDust);
        combatSystem.setUltimatePointGrantHandler(strategySystem::grantUltimatePoints);
        combatSystem.setEliteCardDropHandler(strategySystem::grantEliteDropCard);
        strategySystem.setAutoSupplyPausePredicate(combatSystem::hasPendingAugmentChoice);
        MatchStatsCollector statsCollector = new MatchStatsCollector(eventBus);

        BattleWorld world = new BattleWorld(configRepository, eventBus, levelId, gameplayMode);
        world.setEndlessMode(endlessMode);
        world.bindEnemies(combatSystem::snapshotEnemies);
        world.bindLowerPlayer(combatSystem::snapshotLowerPlayer);
        world.bindBeaconHp(combatSystem::getBeaconHp);
        world.bindBeaconMaxHp(combatSystem::getBeaconMaxHp);
        world.bindCurrentWave(combatSystem::getCurrentWave);
        world.bindHandCards(strategySystem::snapshotHandCards);
        world.bindBlueDust(strategySystem::blueDust);
        world.bindNextDrawCost(strategySystem::nextDrawCost);
        world.bindAshMark(strategySystem::ashMark);
        world.bindUltimatePoints(strategySystem::ultimatePoints);
        world.bindSuppressorCount(strategySystem::suppressorCount);

        combatSystem.setMatchResultFactory(
                victory -> statsCollector.buildMatchResult(world, configRepository, seed, victory));

        LocalInputCommandSource localInput = null;
        LowerAutoAssistCommandSource lowerAutoAi = null;
        final boolean upperAiActive = gameplayMode == GameMode.AI_ASSIST_UPPER;
        CommandSource commandSource;
        if (isReplaying) {
            activeRecorder = null;
            commandSource = new ReplayCommandSource(replayLog);
        } else {
            localInput = new LocalInputCommandSource();
            lowerAutoAi = new LowerAutoAssistCommandSource(gameplayMode == GameMode.AI_ASSIST_LOWER);
            lowerAutoAi.setProjectileThreatSupplier(() -> {
                var raw = combatSystem.snapshotHostileProjectileThreats();
                if (raw.isEmpty()) {
                    return List.of();
                }
                List<LowerAutoAssistCommandSource.ProjectileThreat> mapped = new ArrayList<>(raw.size());
                for (int i = 0; i < raw.size(); i++) {
                    var t = raw.get(i);
                    mapped.add(new LowerAutoAssistCommandSource.ProjectileThreat(
                            t.x(), t.y(), t.parryable(), t.groundWave()));
                }
                return mapped;
            });
            final LocalInputCommandSource playerInput = localInput;
            final LowerAutoAssistCommandSource lowerAi = lowerAutoAi;
            final RuleBasedAiCommandSource upperAi = upperAiActive
                    ? new RuleBasedAiCommandSource(configRepository, true, false)
                    : null;
            if (upperAi != null) {
                upperAi.setBossChargingSupplier(combatSystem::isBossCharging);
            }
            CommandSource effectiveInput = (w, tick) -> {
                if (activeBattleView != null && activeBattleView.getSession().isAnyTacticalFreezeActive()) {
                    return playerInput.pollTacticalPauseCommands();
                }
                List<Command> pCmds = playerInput.poll(w, tick);
                List<Command> lCmds = List.of();
                if (gameplayMode != GameMode.UPPER_ONLY) {
                    boolean playerControlsLower = playerInput.hasManualLowerInput()
                            || hasLowerCommand(pCmds);
                    if (!playerControlsLower) {
                        lCmds = lowerAi.poll(w, tick);
                    }
                }
                List<Command> uCmds = upperAi != null ? upperAi.poll(w, tick) : List.of();
                return combineCommands(combineCommands(pCmds, lCmds), uCmds);
            };
            activeRecorder = new ReplayRecorder(effectiveInput, levelId, seed, gameplayMode);
            commandSource = activeRecorder;
        }

        // statsCollector 放在 strategySystem 与 combatSystem 之前，确保在手牌变动前采集出牌与合成记录
        BattleSession session = new BattleSession(
                levelId,
                seed,
                gameplayMode,
                isReplaying,
                configRepository,
                eventBus,
                world,
                List.of(statsCollector, combatSystem, strategySystem),
                commandSource
        );

        FixedSonicSkill fixedSonicSkill = new FixedSonicSkill(configRepository);
        StoryOverlay storyOverlay = new StoryOverlay();
        if (!isReplaying) {
            // v0.6 魂系无框大字进关横幅（1.8s 自动淡入淡出，零弹窗打断节奏）
            storyOverlay.showLevelIntroBanner(levelId);
        }

        final boolean playtest = PlaytestMode.isEnabled();
        StressBenchmarkRunner stressRunner = new StressBenchmarkRunner();
        BattleCanvasView view = new BattleCanvasView(
                session,
                localInput,
                assetManager,
                stressRunner,
                strategySystem,
                fixedSonicSkill,
                storyOverlay,
                audioEngine
        );
        this.activeBattleView = view;
        view.setPlaytestMode(playtest);
        view.syncUltimateRequirements(strategySystem.ultimatePointsRequired(), strategySystem.ultimateDustCost());
        if (lowerAutoAi != null) {
            final LowerAutoAssistCommandSource lowerAiRef = lowerAutoAi;
            view.setLowerAutoAssistSupplier(lowerAiRef::isEnabled);
        }

        this.boundStage = stage;
        final LocalInputCommandSource inputRefForFocus = localInput;
        this.iconifiedListener = (obs, oldVal, minimized) -> view.getLoop().setPaused(
                minimized || session.isUserPaused() || session.isAnyTacticalFreezeActive());
        stage.iconifiedProperty().addListener(iconifiedListener);
        this.focusedListener = (obs, oldVal, focused) -> {
            if (!focused) {
                session.setTacticalSlowMotion(false);
                if (inputRefForFocus != null) {
                    inputRefForFocus.releaseHeldKeys();
                }
            } else {
                view.requestCanvasFocus();
            }
        };
        stage.focusedProperty().addListener(focusedListener);

        Parent scaledBattle = ViewportScaler.wrap(view);
        Parent battleRoot = DarkWindowChrome.wrap(stage, scaledBattle);
        javafx.scene.layout.StackPane battleOverlayRoot = new javafx.scene.layout.StackPane(battleRoot);
        double battleH = stage.getStyle() == javafx.stage.StageStyle.UNDECORATED
                ? (720.0 + DarkWindowChrome.TITLE_BAR_HEIGHT) : 720.0;
        Scene scene = new Scene(battleOverlayRoot, 1280, battleH);
        SystemStyles.apply(scene);
        TacticalCursorFactory.applyToScene(scene);
        ViewportScaler.installFullscreenHotkeys(scene, stage);

        AtomicBoolean resolved = new AtomicBoolean(false);
        AtomicBoolean settlementDispatched = new AtomicBoolean(false);
        eventBus.subscribe(GameEvent.MatchEnded.class, event -> {
            if (isReplaying || !resolved.compareAndSet(false, true)) {
                return;
            }
            ReplayLog finishedReplay = activeRecorder != null && activeRecorder.isRecording()
                    ? activeRecorder.finish(world.tick(), session.computeDeterministicHash())
                    : new ReplayLog(levelId, seed, gameplayMode);
            if (!finishedReplay.isCompleted()) {
                finishedReplay.markCompleted(world.tick(), session.computeDeterministicHash());
            }
            BattleOutcome outcome = new BattleOutcome(
                    event.result(),
                    finishedReplay,
                    endlessMode,
                    endlessMode ? combatSystem.getEndlessWaveReached() : 0);
            Runnable finishOnce = () -> {
                if (!settlementDispatched.compareAndSet(false, true)) {
                    return;
                }
                Platform.runLater(() -> {
                    audioEngine.restoreBgmVolume();
                    stopActiveBattle();
                    onFinished.accept(outcome);
                });
            };
            ImpactFrameOverlay impact = view.getImpactFrameOverlay();
            DefeatCinematicOverlay defeatOverlay = view.getDefeatCinematicOverlay();
            boolean isDefeat = event.result() != null && !event.result().victory();
            if (isDefeat && defeatOverlay != null) {
                defeatOverlay.setOnComplete(finishOnce);
                view.playDefeatCinematic();
                if (!defeatOverlay.isActive()) {
                    finishOnce.run();
                }
            } else if (impact != null && impact.isEnabled() && impact.isBossExecutionActive()) {
                impact.setOnBossExecutionComplete(finishOnce);
            } else {
                finishOnce.run();
            }
        });

        bindBattleKeys(scene, stage, request, seed, session, localInput, lowerAutoAi, upperAiActive,
                stressRunner, strategySystem, statsCollector, storyOverlay, view, resolved, onCancelled, onFinished);

        stage.setTitle(playtest
                ? "地穹之上 · " + world.getLevelName() + "（试玩版）"
                : (isReplaying
                ? "地穹之上 · 确定性回放 REPLAY"
                : "地穹之上 · " + world.getLevelName() + " (" + gameplayMode.name() + ")"));
        boolean wasFullScreen = stage.isFullScreen();
        stage.setScene(scene);
        if (wasFullScreen) {
            ViewportScaler.configureStageForFullscreen(stage, true);
        }
        view.start();
        view.requestCanvasFocus();
        Platform.runLater(view::requestCanvasFocus);
    }

    private void bindBattleKeys(Scene scene,
                                Stage stage,
                                BattleRequest request,
                                long seed,
                                BattleSession session,
                                LocalInputCommandSource localInput,
                                LowerAutoAssistCommandSource lowerAutoAi,
                                boolean upperAiActive,
                                StressBenchmarkRunner stressRunner,
                                UpperStrategySystem strategySystem,
                                MatchStatsCollector statsCollector,
                                StoryOverlay storyOverlay,
                                BattleCanvasView view,
                                AtomicBoolean resolved,
                                Runnable onCancelled,
                                Consumer<BattleOutcome> onFinished) {
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            KeyCode code = resolveEffectiveKeyCode(e);
            boolean isGuideKey = code == KeyCode.H;
            if (code == KeyCode.TAB || code == KeyCode.SPACE) {
                // 吞掉 TAB 与 SPACE，防止 JavaFX 焦点漂移到按钮
                e.consume();
            }

            // 最高优先：战败崩毁撤离演出 / Boss 终结处决期间冻结全部战斗键位，0.85s 后仅允许 ESC 跳过
            DefeatCinematicOverlay defeatOverlay = view.getDefeatCinematicOverlay();
            if (defeatOverlay != null && defeatOverlay.isActive()) {
                if (code == KeyCode.ESCAPE && defeatOverlay.canUserSkip()) {
                    e.consume();
                    defeatOverlay.skip();
                } else if (code == KeyCode.SPACE || code == KeyCode.ENTER || code == KeyCode.ESCAPE) {
                    e.consume();
                }
                return;
            }
            ImpactFrameOverlay impactOverlay = view.getImpactFrameOverlay();
            if (impactOverlay != null && impactOverlay.isBossExecutionActive()) {
                if (code == KeyCode.ESCAPE && impactOverlay.canUserSkip()) {
                    e.consume();
                    impactOverlay.skipExecution();
                } else if (code == KeyCode.SPACE || code == KeyCode.ENTER || code == KeyCode.ESCAPE) {
                    e.consume();
                }
                return;
            }

            if (storyOverlay.isVisible()) {
                if (code == KeyCode.SPACE || code == KeyCode.ENTER) {
                    storyOverlay.dismiss();
                    view.requestCanvasFocus();
                    return;
                }
                if (isGuideKey) {
                    e.consume();
                    storyOverlay.dismiss();
                    if (localInput != null) {
                        localInput.releaseHeldKeys();
                    }
                    view.toggleGuideOverlay();
                    return;
                }
                if (code == KeyCode.ESCAPE) {
                    cancelToMenu(resolved, onCancelled);
                    return;
                }
                return;
            }

            if (view.getGuideOverlay().isVisible()) {
                switch (code) {
                    case DIGIT1 -> view.getGuideOverlay().setActiveTab(0);
                    case DIGIT2 -> view.getGuideOverlay().setActiveTab(1);
                    case DIGIT3 -> view.getGuideOverlay().setActiveTab(2);
                    case H, ESCAPE, SPACE, ENTER -> {
                        e.consume();
                        view.getGuideOverlay().dismiss();
                        view.requestCanvasFocus();
                    }
                    default -> {
                        if (isGuideKey) {
                            e.consume();
                            view.getGuideOverlay().dismiss();
                            view.requestCanvasFocus();
                        }
                    }
                }
                return;
            }

            if (resolved.get()) {
                return;
            }

            if (isGuideKey) {
                e.consume();
                if (localInput != null) {
                    localInput.releaseHeldKeys();
                }
                view.toggleGuideOverlay();
                view.requestCanvasFocus();
                return;
            }

            switch (code) {
                case F1 -> {
                    view.toggleImpactFrameEnabled();
                    return;
                }
                case F2 -> {
                    if (view.isPlaytestMode()) {
                        return;
                    }
                    if (!session.isReplaying() && activeRecorder != null && activeRecorder.isRecording()) {
                        ReplayLog log = activeRecorder.finish(
                                session.getWorld().tick(),
                                session.computeDeterministicHash());
                        activeRecorder = null;
                        launchBattleSession(stage,
                                new BattleRequest(log.getLevelId(), log.getMode()),
                                log.getRandomSeed(),
                                log,
                                onCancelled,
                                onFinished);
                    }
                    return;
                }
                case F3 -> {
                    if (view.isPlaytestMode()) {
                        return;
                    }
                    view.togglePerformanceHud();
                    return;
                }
                case F4 -> {
                    if (view.isPlaytestMode()) {
                        return;
                    }
                    int tier = stressRunner.cycleEntityTier();
                    session.getWorld().showToast("F4 压测实体档位: " + tier, 2.0);
                    return;
                }
                case F5 -> {
                    if (view.isPlaytestMode()) {
                        return;
                    }
                    session.triggerMaxBlueDust();
                    int missing = 999 - strategySystem.blueDust();
                    if (missing > 0) {
                        session.getEventBus().publish(
                                new GameEvent.EnemyKilled(-1, 0, -100.0, -100.0, missing, 0, false));
                    }
                    return;
                }
                case F6 -> {
                    if (view.isPlaytestMode()) {
                        return;
                    }
                    session.triggerJumpToBoss();
                    return;
                }
                case F7 -> {
                    if (view.isPlaytestMode()) {
                        return;
                    }
                    session.toggleBeaconInvincible();
                    return;
                }
                case F8 -> {
                    if (view.isPlaytestMode()) {
                        return;
                    }
                    boolean slow = !session.isDragSlowMotion();
                    session.setDragSlowMotion(slow);
                    session.getWorld().showToast(slow ? "F8 战术慢放: 0.2x" : "F8 恢复原速: 1.0x", 1.8);
                    return;
                }
                case F9 -> {
                    if (view.isPlaytestMode()) {
                        return;
                    }
                    stressRunner.toggleSpatialHash();
                    session.getWorld().showToast(
                            "F9 SpatialHashGrid: " + (stressRunner.isSpatialHashEnabled() ? "ON" : "OFF"), 1.8);
                    return;
                }
                case F10 -> {
                    if (view.isPlaytestMode()) {
                        return;
                    }
                    stressRunner.toggleObjectPool();
                    session.getWorld().showToast(
                            "F10 ObjectPool: " + (stressRunner.isObjectPoolEnabled() ? "ON" : "OFF"), 1.8);
                    return;
                }
                case F11 -> {
                    if (view.isPlaytestMode()) {
                        return;
                    }
                    triggerAsyncBenchmarkCsvExport(session.getWorld());
                    return;
                }
                case F12 -> {
                    if (view.isPlaytestMode()) {
                        return;
                    }
                    if (!session.isReplaying()) {
                        MatchResult demoResult = statsCollector.buildMatchResult(
                                session.getWorld(), configRepository, seed, true);
                        session.getEventBus().publish(new GameEvent.MatchEnded(demoResult));
                    }
                    return;
                }
                case T -> {
                    view.triggerFixedSonicSkill();
                    return;
                }
                case P -> {
                    view.togglePause();
                    return;
                }
                case TAB -> {
                    if (!session.isReplaying()) {
                        boolean frozen = session.toggleTacticalPaused();
                        if (localInput != null && frozen) {
                            localInput.releaseHeldKeys();
                        }
                    }
                    return;
                }
                case ESCAPE -> {
                    if (session.isReplaying()) {
                        launchBattleSession(stage, request, seed, null, onCancelled, onFinished);
                    } else if (session.isTacticalPaused()) {
                        session.setTacticalPaused(false);
                    } else {
                        cancelToMenu(resolved, onCancelled);
                    }
                    return;
                }
                default -> {
                    // 继续分发给本地键鼠指令源
                }
            }

            if (localInput == null || session.isReplaying()) {
                return;
            }

            if (view.hasPendingWaveAugment()) {
                if (!view.isAugmentHotkeyReady()) {
                    return;
                }
                if (code == KeyCode.DIGIT1) {
                    view.selectWaveAugment(0);
                    view.requestCanvasFocus();
                    return;
                } else if (code == KeyCode.DIGIT2) {
                    view.selectWaveAugment(1);
                    view.requestCanvasFocus();
                    return;
                } else if (code == KeyCode.DIGIT3) {
                    view.selectWaveAugment(2);
                    view.requestCanvasFocus();
                    return;
                }
            }

            int pendingSlot = view.getPendingBranchSlot();
            if (pendingSlot >= 0) {
                if (code == KeyCode.DIGIT1) {
                    localInput.enqueue(new Command.SelectBranch(pendingSlot, 0));
                    view.requestCanvasFocus();
                    return;
                } else if (code == KeyCode.DIGIT2) {
                    localInput.enqueue(new Command.SelectBranch(pendingSlot, 1));
                    view.requestCanvasFocus();
                    return;
                }
            }

            // 黄金左右手分权键位：左手键盘全控下层阿锈，右手鼠标全控上层 07
            switch (code) {
                case A, LEFT -> localInput.setMoveLeft(true);
                case D, RIGHT -> localInput.setMoveRight(true);
                case W, UP -> localInput.enqueue(new Command.Jump());
                case SPACE -> localInput.setAttackHeld(true);
                case K, SHIFT -> localInput.enqueue(new Command.Dash());
                case J -> localInput.enqueue(new Command.Attack());
                case E, U -> view.triggerLowerArcWaveForward();
                case C, I -> view.triggerLowerParry();
                case G -> view.triggerEmergencyRevive();
                case Q -> {
                    localInput.enqueue(new Command.DrawCard());
                    audioEngine.playSfx(AssetKeys.SFX_CARD_DRAW);
                }
                case F -> view.triggerSmartMerge();
                case V -> {
                    if (session.getGameplayMode() == GameMode.UPPER_ONLY) {
                        session.getWorld().showToast("单上层模式无下层阿锈，请切换指挥官/双层模式体验自动弹反 AI", 2.0);
                    } else if (lowerAutoAi != null) {
                        // 统一由 LowerAutoAssistCommandSource 驱动并进入 ReplayRecorder，避免与 combatSystem 内部 AI 双控打架
                        boolean enabled = lowerAutoAi.toggle();
                        session.getWorld().showToast(
                                enabled ? "阿锈自动弹反走砍辅助: 已开启 [V]" : "阿锈自动弹反走砍辅助: 已关闭 [V]", 1.6);
                    }
                }
                case X -> localInput.enqueue(new Command.UseSuppressor());
                case R -> localInput.enqueue(new Command.CastUltimate());
                case DIGIT1 -> localInput.setSelectedCardSlot(0);
                case DIGIT2 -> localInput.setSelectedCardSlot(1);
                case DIGIT3 -> localInput.setSelectedCardSlot(2);
                case DIGIT4 -> localInput.setSelectedCardSlot(3);
                case DIGIT5 -> localInput.setSelectedCardSlot(4);
                case DIGIT6 -> localInput.setSelectedCardSlot(5);
                default -> {
                    // 忽略未绑定键
                }
            }
        });

        scene.addEventFilter(KeyEvent.KEY_RELEASED, e -> {
            KeyCode code = resolveEffectiveKeyCode(e);
            if (code == KeyCode.TAB || code == KeyCode.SPACE) {
                e.consume();
            }
            if (localInput == null) {
                return;
            }
            switch (code) {
                case A, LEFT -> localInput.setMoveLeft(false);
                case D, RIGHT -> localInput.setMoveRight(false);
                case SPACE -> localInput.setAttackHeld(false);
                default -> {
                    // 忽略
                }
            }
        });
    }

    private void cancelToMenu(AtomicBoolean resolved, Runnable onCancelled) {
        if (resolved.compareAndSet(false, true)) {
            stopActiveBattle();
            if (onCancelled != null) {
                onCancelled.run();
            }
        }
    }

    private static boolean hasLowerCommand(List<Command> cmds) {
        if (cmds == null || cmds.isEmpty()) {
            return false;
        }
        for (Command cmd : cmds) {
            if (cmd instanceof Command.Move
                    || cmd instanceof Command.Jump
                    || cmd instanceof Command.Dash
                    || cmd instanceof Command.Attack
                    || (cmd instanceof Command.CastCard c && c.slotIndex() <= -100)) {
                return true;
            }
        }
        return false;
    }

    private static List<Command> combineCommands(List<Command> playerCmds, List<Command> aiCmds) {
        boolean pEmpty = playerCmds == null || playerCmds.isEmpty();
        boolean aEmpty = aiCmds == null || aiCmds.isEmpty();
        if (pEmpty && aEmpty) {
            return List.of();
        }
        if (pEmpty) {
            return aiCmds;
        }
        if (aEmpty) {
            return playerCmds;
        }
        List<Command> merged = new ArrayList<>(playerCmds.size() + aiCmds.size());
        merged.addAll(playerCmds);
        merged.addAll(aiCmds);
        return List.copyOf(merged);
    }

    private static void enqueueQuickCast(LocalInputCommandSource localInput, BattleCanvasView view, int slotIndex) {
        localInput.enqueue(new Command.CastCard(slotIndex, view.getLastMouseX(), view.getLastMouseY(), false));
    }

    private static void triggerAsyncBenchmarkCsvExport(BattleWorld world) {
        world.showToast("正在后台跑 12 组全矩阵压测并导出 CSV...", 2.5);
        Thread worker = new Thread(() -> {
            try {
                StressBenchmarkRunner runner = new StressBenchmarkRunner();
                var rows = runner.runFullBenchmarkMatrix();
                Path out = runner.exportBenchmarkCsv(BENCHMARK_CSV_PATH, rows);
                Platform.runLater(() -> world.showToast("CSV 导出完成: " + out.getFileName(), 3.2));
            } catch (Exception ex) {
                Platform.runLater(() -> world.showToast("CSV 导出失败: " + ex.getMessage(), 3.2));
            }
        }, "dome-csv-export");
        worker.setDaemon(true);
        worker.start();
    }

    @Override
    public void close() {
        stopActiveBattle();
        audioEngine.dispose();
    }
}
