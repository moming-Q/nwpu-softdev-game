package com.nwpu.dome;

import com.nwpu.dome.api.*;
import com.nwpu.dome.combat.CombatArenaStub;
import com.nwpu.dome.engine.BattleCanvasView;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.strategy.UpperStrategyStub;
import javafx.application.Application;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.util.List;

/**
 * 《地穹之上》JavaFX 主应用程序入口（请始终通过 Launcher.main 启动）。
 * 当前为工程骨架验证版：包含纯 Java + theme.css 主菜单与 60FPS 战斗画布空壳。
 */
public final class DomeApplication extends Application {

    private Stage primaryStage;
    private BattleCanvasView activeBattleView;

    @Override
    public void start(Stage stage) {
        this.primaryStage = stage;
        stage.setTitle("地穹之上 (Above the Dome) - 工程骨架 v0.1");
        stage.setMinWidth(960);
        stage.setMinHeight(540);
        stage.iconifiedProperty().addListener((obs, oldVal, minimized) -> {
            if (activeBattleView != null) {
                activeBattleView.getLoop().setPaused(minimized);
            }
        });

        showMainMenu();
        stage.show();
    }

    private void showMainMenu() {
        stopBattleIfRunning();

        Label title = new Label("地穹之上 · ABOVE THE DOME");
        title.getStyleClass().add("dome-title");

        Label subtitle = new Label("双层非对称动作策略游戏 | 西北工业大学软工基础实验 4 人工程骨架");
        subtitle.getStyleClass().add("dome-subtitle");

        Button startUpperBtn = new Button("进入单上层战斗预览（保底模式）");
        startUpperBtn.getStyleClass().add("dome-btn-primary");
        startUpperBtn.setOnAction(e -> showBattleSandbox(GameMode.UPPER_ONLY));

        Button startDualBtn = new Button("进入双层同控预览（完整模式占位）");
        startDualBtn.getStyleClass().add("dome-btn-secondary");
        startDualBtn.setOnAction(e -> showBattleSandbox(GameMode.DUAL_SYNC));

        HBox actions = new HBox(14, startUpperBtn, startDualBtn);
        actions.setAlignment(Pos.CENTER);

        VBox card = new VBox(18, title, subtitle, actions);
        card.setAlignment(Pos.CENTER);
        card.getStyleClass().add("dome-card");
        card.setMaxWidth(680);

        StackPane root = new StackPane(card);
        Scene scene = new Scene(root, 1280, 720);
        applyTheme(scene);
        primaryStage.setScene(scene);
    }

    private void showBattleSandbox(GameMode mode) {
        stopBattleIfRunning();

        EventBus eventBus = new SimpleEventBus();
        ConfigRepository config = new InMemoryConfigRepository();
        CombatArenaStub combatStub = new CombatArenaStub(eventBus, config);
        UpperStrategyStub strategyStub = new UpperStrategyStub(eventBus, config);

        WorldView snapshotView = new WorldView() {
            @Override public List<EnemyView> enemies() { return combatStub.snapshotEnemies(); }
            @Override public PlayerView lower() { return combatStub.snapshotLowerPlayer(mode); }
            @Override public List<CardView> handCards() { return strategyStub.snapshotHandCards(); }
            @Override public GameMode mode() { return mode; }
            @Override public int blueDust() { return 36; }
            @Override public int nextDrawCost() { return 10; }
            @Override public int beaconHp() { return 100; }
            @Override public int beaconMaxHp() { return 100; }
            @Override public int ashMark() { return 35; }
            @Override public int ultimatePoints() { return 0; }
            @Override public int suppressorCount() { return 2; }
            @Override public int currentWave() { return 1; }
            @Override public int totalWaves() { return 3; }
            @Override public long tick() { return activeBattleView == null ? 0L : activeBattleView.getLoop().getTickCount(); }
        };

        activeBattleView = new BattleCanvasView(List.of(combatStub, strategyStub), snapshotView);
        Scene scene = new Scene(activeBattleView, 1280, 720);
        applyTheme(scene);

        scene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.F3) {
                activeBattleView.togglePerformanceHud();
            } else if (e.getCode() == KeyCode.SPACE) {
                activeBattleView.togglePause();
            } else if (e.getCode() == KeyCode.ESCAPE) {
                showMainMenu();
            }
        });

        primaryStage.setScene(scene);
        activeBattleView.start();
    }

    private void applyTheme(Scene scene) {
        var cssUrl = getClass().getResource("/css/theme.css");
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }
    }

    private void stopBattleIfRunning() {
        if (activeBattleView != null) {
            activeBattleView.stop();
            activeBattleView = null;
        }
    }

    @Override
    public void stop() {
        stopBattleIfRunning();
    }
}
