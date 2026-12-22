package com.nwpu.dome.engine;

import com.nwpu.dome.api.*;
import javafx.animation.AnimationTimer;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.List;

/**
 * 逻辑分辨率固定 1280×720、整体等比缩放适配高分屏与教室投影仪的战斗画布（M1 核心视图）。
 */
public final class BattleCanvasView extends Pane {

    public static final double LOGICAL_WIDTH = 1280.0;
    public static final double LOGICAL_HEIGHT = 720.0;

    private final Canvas canvas = new Canvas(LOGICAL_WIDTH, LOGICAL_HEIGHT);
    private final FixedStepLoop loop = new FixedStepLoop();
    private final PerformanceHud hud = new PerformanceHud();
    private final SpatialHashGrid<EnemyView> spatialGrid = new SpatialHashGrid<>(96.0);
    private final List<GameSystem> systems;
    private final WorldView worldView;

    private AnimationTimer timer;
    private long lastNs = 0L;

    public BattleCanvasView(List<GameSystem> systems, WorldView worldView) {
        this.systems = systems;
        this.worldView = worldView;
        getChildren().add(canvas);
        setStyle("-fx-background-color: #0e161d;");

        widthProperty().addListener((obs, o, n) -> layoutCanvas());
        heightProperty().addListener((obs, o, n) -> layoutCanvas());
    }

    private void layoutCanvas() {
        double w = getWidth();
        double h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        double scale = Math.min(w / LOGICAL_WIDTH, h / LOGICAL_HEIGHT);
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

                long workStart = System.nanoTime();
                loop.advance(rawDt, dt -> {
                    for (GameSystem system : systems) {
                        system.update(dt, worldView);
                    }
                });
                renderFrame();
                double workMs = (System.nanoTime() - workStart) / 1_000_000.0;
                hud.recordFrame(nowNs, workMs);
            }
        };
        timer.start();
    }

    public void stop() {
        if (timer != null) {
            timer.stop();
            timer = null;
        }
    }

    public void togglePause() {
        loop.setPaused(!loop.isPaused());
    }

    public void togglePerformanceHud() {
        hud.toggle();
    }

    public FixedStepLoop getLoop() {
        return loop;
    }

    private void renderFrame() {
        GraphicsContext g = canvas.getGraphicsContext2D();
        // 1. 占位分层场景（颜色暂不锁死，后续由正式美术与色板替换）
        g.setFill(Color.web("#18242e"));
        g.fillRect(0, 0, LOGICAL_WIDTH, LOGICAL_HEIGHT);

        // 上层拓荒高台区域
        g.setFill(Color.web("#233443"));
        g.fillRect(0, 410, 300, 120);
        g.setFill(Color.web("#9BB0C1"));
        g.setFont(Font.font("Microsoft YaHei UI", 14));
        g.fillText("上层高台 · 拓荒者 07（M2 策略卡牌区）", 24, 442);

        // 下层横版战道
        g.setFill(Color.web("#111920"));
        g.fillRect(0, 530, LOGICAL_WIDTH, 190);
        g.setStroke(Color.web("#5eead4", 0.35));
        g.strokeLine(0, 530, LOGICAL_WIDTH, 530);

        // 右侧/左侧前哨信标占位
        g.setFill(Color.web("#f2a65a", 0.85));
        g.fillRoundRect(56, 350, 44, 60, 8, 8);
        g.setFill(Color.web("#EDF2F4"));
        g.fillText("前哨信标", 48, 340);

        // 2. 子系统依次渲染（M3 敌人/下层/特效 -> M2 卡牌/HUD）
        for (GameSystem system : systems) {
            system.render(g, worldView);
        }

        // 3. F3 性能压测监控面板
        hud.render(g, worldView.enemies().size(), loop.getTickCount(),
                spatialGrid.isEnabled(), true, loop.getTimeScale());
    }
}
