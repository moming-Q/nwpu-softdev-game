package com.nwpu.dome;

import com.nwpu.dome.api.*;
import com.nwpu.dome.combat.CombatArenaStub;
import com.nwpu.dome.engine.*;
import com.nwpu.dome.replay.ReplayCommandSource;
import com.nwpu.dome.replay.ReplayLog;
import com.nwpu.dome.replay.ReplayRecorder;
import com.nwpu.dome.strategy.UpperStrategyStub;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * 《地穹之上》JavaFX 主应用程序入口（请始终通过 {@link Launcher#main(String[])} 启动）。
 *
 * <p><b>职责：</b>
 * 管理主菜单（3 关切换、单上层/双层入口、最近录像回放、一键压测导出）、
 * 组装完整 M1 战斗会话（{@link BattleSession} + {@link BattleWorld} + {@link ReplayRecorder}
 * + {@link AudioEngine} + {@link StressBenchmarkRunner}），并统一绑定演示/压测/回放热键。</p>
 *
 * <p><b>防冲突原则：</b>M2/M3 目前仅以既有占位 Stub 挂载，待组员模块就绪后在此装配层替换实现即可。</p>
 */
public final class DomeApplication extends Application {

    private static final long DEFAULT_RANDOM_SEED = 20261222L;
    private static final Path BENCHMARK_CSV_PATH = Path.of("target", "benchmarks", "stress-benchmark.csv");

    private final AssetManager assetManager = new AssetManager();
    private final AudioEngine audioEngine = new AudioEngine();
    private final ConfigRepository configRepository = new InMemoryConfigRepository();

    private Stage primaryStage;
    private BattleCanvasView activeBattleView;
    private ReplayRecorder activeRecorder;
    private ReplayLog lastReplayLog;
    private int selectedLevelId = 1;

    @Override
    public void start(Stage stage) {
        this.primaryStage = stage;
        stage.setTitle("地穹之上 (Above the Dome) - M1 核心引擎 v0.2");
        stage.setMinWidth(960);
        stage.setMinHeight(540);
        stage.iconifiedProperty().addListener((obs, oldVal, minimized) -> {
            if (activeBattleView != null) {
                activeBattleView.getLoop().setPaused(minimized);
            }
        });

        assetManager.preloadAllKnownSprites();
        showMainMenu();
        stage.show();
    }

    private void showMainMenu() {
        stopBattleAndPersistReplay();
        audioEngine.setBossIntensity(false);
        audioEngine.playBgm(AssetKeys.BGM_UNDERGROUND_MENU);

        Label title = new Label("地穹之上 · ABOVE THE DOME");
        title.getStyleClass().add("dome-title");

        Label subtitle = new Label("双层非对称动作策略游戏 | M1 核心引擎深化版（60Hz / 确定性回放 / 压测）");
        subtitle.getStyleClass().add("dome-subtitle");

        // 关卡选择器
        Label levelHint = new Label("选择第一章《落灰原》关卡：");
        levelHint.getStyleClass().add("dome-subtitle");

        HBox levelRow = new HBox(10);
        levelRow.setAlignment(Pos.CENTER);
        for (ConfigRepository.LevelDef level : configRepository.loadLevels()) {
            Button btn = new Button(level.name());
            btn.getStyleClass().add(level.id() == selectedLevelId ? "dome-badge-symbiosis" : "dome-btn-secondary");
            btn.setOnAction(e -> {
                selectedLevelId = level.id();
                showMainMenu();
            });
            levelRow.getChildren().add(btn);
        }

        // 主入口按钮
        Button startUpperBtn = new Button("进入单上层模式（保底优先）");
        startUpperBtn.getStyleClass().add("dome-btn-primary");
        startUpperBtn.setOnAction(e -> showBattle(selectedLevelId, GameMode.UPPER_ONLY, DEFAULT_RANDOM_SEED, null));

        Button startDualBtn = new Button("进入双层同控模式（完整体验）");
        startDualBtn.getStyleClass().add("dome-btn-secondary");
        startDualBtn.setOnAction(e -> showBattle(selectedLevelId, GameMode.DUAL_SYNC, DEFAULT_RANDOM_SEED, null));

        HBox actions = new HBox(14, startUpperBtn, startDualBtn);
        actions.setAlignment(Pos.CENTER);

        // 回放与压测工具行
        Button replayBtn = new Button(lastReplayLog == null
                ? "回放最近录像（暂无录像）"
                : String.format(Locale.ROOT, "回放最近录像（%d tick / %d 条指令）",
                lastReplayLog.getFinalTick(), lastReplayLog.getTotalCommandCount()));
        replayBtn.getStyleClass().add("dome-btn-secondary");
        replayBtn.setDisable(lastReplayLog == null);
        replayBtn.setOnAction(e -> {
            if (lastReplayLog != null) {
                showBattle(lastReplayLog.getLevelId(), lastReplayLog.getMode(),
                        lastReplayLog.getRandomSeed(), lastReplayLog);
            }
        });

        Label statusLabel = new Label(String.format(Locale.ROOT,
                "已载入正式贴图: %d 张（缺失自动回退矢量剪影） | 战斗热键: F2回放 F3面板 F4压测 F5-F8演示 F9-F11基准CSV",
                assetManager.getLoadedAssetCount()));
        statusLabel.getStyleClass().add("dome-subtitle");

        Button exportCsvBtn = new Button("后台跑全矩阵压测并导出 CSV");
        exportCsvBtn.getStyleClass().add("dome-btn-secondary");
        exportCsvBtn.setOnAction(e -> {
            exportCsvBtn.setDisable(true);
            statusLabel.setText("正在执行 500/1000/2000 × Hash(ON/OFF) × Pool(ON/OFF) 12 组基准压测...");
            Thread worker = new Thread(() -> {
                try {
                    StressBenchmarkRunner runner = new StressBenchmarkRunner();
                    var rows = runner.runFullBenchmarkMatrix();
                    Path out = runner.exportBenchmarkCsv(BENCHMARK_CSV_PATH, rows);
                    Platform.runLater(() -> {
                        exportCsvBtn.setDisable(false);
                        statusLabel.setText("压测 CSV 已导出：" + out.toAbsolutePath());
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> {
                        exportCsvBtn.setDisable(false);
                        statusLabel.setText("压测导出失败：" + ex.getMessage());
                    });
                }
            }, "dome-benchmark-worker");
            worker.setDaemon(true);
            worker.start();
        });

        HBox toolRow = new HBox(12, replayBtn, exportCsvBtn);
        toolRow.setAlignment(Pos.CENTER);

        VBox card = new VBox(16, title, subtitle, levelHint, levelRow, actions, toolRow, statusLabel);
        card.setAlignment(Pos.CENTER);
        card.getStyleClass().add("dome-card");
        card.setMaxWidth(820);

        StackPane root = new StackPane(card);
        Scene scene = new Scene(root, 1280, 720);
        applyTheme(scene);
        primaryStage.setScene(scene);
    }

    private void showBattle(int levelId, GameMode gameplayMode, long seed, ReplayLog replayLog) {
        stopBattleAndPersistReplay();

        boolean isReplaying = replayLog != null;
        EventBus eventBus = new SimpleEventBus();
        audioEngine.setBossIntensity(false);
        audioEngine.bindToEventBus(eventBus);
        audioEngine.playBgm(AssetKeys.BGM_ASH_PLAIN_BATTLE);

        CombatArenaStub combatStub = new CombatArenaStub(eventBus, configRepository);
        UpperStrategyStub strategyStub = new UpperStrategyStub(eventBus, configRepository);

        BattleWorld world = new BattleWorld(configRepository, eventBus, levelId, gameplayMode);
        world.bindEnemies(combatStub::snapshotEnemies);
        world.bindLowerPlayer(() -> combatStub.snapshotLowerPlayer(gameplayMode));
        world.bindHandCards(strategyStub::snapshotHandCards);

        LocalInputCommandSource localInput = null;
        CommandSource commandSource;
        if (isReplaying) {
            activeRecorder = null;
            commandSource = new ReplayCommandSource(replayLog);
        } else {
            localInput = new LocalInputCommandSource();
            activeRecorder = new ReplayRecorder(localInput, levelId, seed, gameplayMode);
            commandSource = activeRecorder;
        }

        BattleSession session = new BattleSession(
                levelId,
                seed,
                gameplayMode,
                isReplaying,
                configRepository,
                eventBus,
                world,
                List.of(combatStub, strategyStub),
                commandSource
        );

        StressBenchmarkRunner stressRunner = new StressBenchmarkRunner();
        activeBattleView = new BattleCanvasView(session, localInput, assetManager, stressRunner);

        Scene scene = new Scene(activeBattleView, 1280, 720);
        applyTheme(scene);
        bindBattleInput(scene, session, localInput, stressRunner);

        primaryStage.setScene(scene);
        activeBattleView.start();
    }

    private void bindBattleInput(Scene scene,
                                 BattleSession session,
                                 LocalInputCommandSource localInput,
                                 StressBenchmarkRunner stressRunner) {
        scene.setOnKeyPressed(e -> {
            KeyCode code = e.getCode();
            // 全局/演示/压测热键
            switch (code) {
                case F2 -> {
                    if (!session.isReplaying() && activeRecorder != null) {
                        ReplayLog log = activeRecorder.finish(
                                session.getWorld().tick(),
                                session.computeDeterministicHash());
                        lastReplayLog = log;
                        activeRecorder = null;
                        showBattle(log.getLevelId(), log.getMode(), log.getRandomSeed(), log);
                    }
                    return;
                }
                case F3 -> {
                    activeBattleView.togglePerformanceHud();
                    return;
                }
                case F4 -> {
                    int tier = stressRunner.cycleEntityTier();
                    session.getWorld().showToast("F4 压测实体档位: " + tier, 2.0);
                    return;
                }
                case F5 -> {
                    session.triggerMaxBlueDust();
                    return;
                }
                case F6 -> {
                    session.triggerJumpToBoss();
                    return;
                }
                case F7 -> {
                    session.toggleBeaconInvincible();
                    return;
                }
                case F8 -> {
                    boolean slow = !session.isDragSlowMotion();
                    session.setDragSlowMotion(slow);
                    session.getWorld().showToast(slow ? "F8 战术慢放: 0.2x" : "F8 恢复原速: 1.0x", 1.8);
                    return;
                }
                case F9 -> {
                    stressRunner.toggleSpatialHash();
                    boolean on = stressRunner.isSpatialHashEnabled();
                    session.getWorld().showToast("F9 SpatialHashGrid: " + (on ? "ON" : "OFF"), 1.8);
                    return;
                }
                case F10 -> {
                    stressRunner.toggleObjectPool();
                    boolean on = stressRunner.isObjectPoolEnabled();
                    session.getWorld().showToast("F10 ObjectPool: " + (on ? "ON" : "OFF"), 1.8);
                    return;
                }
                case F11 -> {
                    triggerAsyncBenchmarkCsvExport(session.getWorld());
                    return;
                }
                case SPACE -> {
                    activeBattleView.togglePause();
                    return;
                }
                case ESCAPE -> {
                    showMainMenu();
                    return;
                }
                default -> {
                    // 继续分发给本地键鼠指令源
                }
            }

            if (localInput == null || session.isReplaying()) {
                return;
            }
            switch (code) {
                case A, LEFT -> localInput.setMoveLeft(true);
                case D, RIGHT -> localInput.setMoveRight(true);
                case W, UP -> localInput.enqueue(new Command.Jump());
                case K, SHIFT -> localInput.enqueue(new Command.Dash());
                case J -> localInput.enqueue(new Command.Attack());
                case Q -> localInput.enqueue(new Command.DrawCard());
                case E -> localInput.enqueue(new Command.UseSuppressor());
                case R -> localInput.enqueue(new Command.CastUltimate());
                case DIGIT1 -> enqueueQuickCast(localInput, 0);
                case DIGIT2 -> enqueueQuickCast(localInput, 1);
                case DIGIT3 -> enqueueQuickCast(localInput, 2);
                case DIGIT4 -> enqueueQuickCast(localInput, 3);
                case DIGIT5 -> enqueueQuickCast(localInput, 4);
                case DIGIT6 -> enqueueQuickCast(localInput, 5);
                default -> {
                    // 忽略未绑定键
                }
            }
        });

        scene.setOnKeyReleased(e -> {
            if (localInput == null) {
                return;
            }
            switch (e.getCode()) {
                case A, LEFT -> localInput.setMoveLeft(false);
                case D, RIGHT -> localInput.setMoveRight(false);
                default -> {
                    // 忽略
                }
            }
        });
    }

    private void enqueueQuickCast(LocalInputCommandSource localInput, int slotIndex) {
        double targetX = activeBattleView != null ? activeBattleView.getLastMouseX() : 640.0;
        double targetY = activeBattleView != null ? activeBattleView.getLastMouseY() : 480.0;
        localInput.enqueue(new Command.CastCard(slotIndex, targetX, targetY, false));
    }

    private void triggerAsyncBenchmarkCsvExport(BattleWorld world) {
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

    private void applyTheme(Scene scene) {
        var cssUrl = getClass().getResource("/css/theme.css");
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }
    }

    private void stopBattleAndPersistReplay() {
        if (activeBattleView != null) {
            if (activeRecorder != null && activeRecorder.isRecording()) {
                BattleSession session = activeBattleView.getSession();
                lastReplayLog = activeRecorder.finish(
                        session.getWorld().tick(),
                        session.computeDeterministicHash());
            }
            activeBattleView.stop();
            activeBattleView = null;
        }
        activeRecorder = null;
    }

    @Override
    public void stop() {
        stopBattleAndPersistReplay();
        audioEngine.dispose();
    }
}
