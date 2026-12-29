package com.nwpu.dome.system;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 统一深色自定义窗口标题栏（消除 Windows 原生白色标题栏穿帮，纯 CSS/布局，零 Effect）。
 */
public final class DarkWindowChrome {

    private static final Logger LOGGER = Logger.getLogger(DarkWindowChrome.class.getName());
    public static final double TITLE_BAR_HEIGHT = 30.0;

    private DarkWindowChrome() {
    }

    /**
     * 安全将尚未显示的默认 Stage 切换为无边框模式（失败仅记录 FINE 日志，不影响无头测试）。
     */
    public static boolean tryApplyUndecorated(Stage stage) {
        if (stage == null || stage.isShowing() || stage.getStyle() != StageStyle.DECORATED) {
            return stage != null && stage.getStyle() == StageStyle.UNDECORATED;
        }
        try {
            stage.initStyle(StageStyle.UNDECORATED);
            return true;
        } catch (Throwable ex) {
            LOGGER.log(Level.FINE, "当前环境跳过无边框标题栏初始化", ex);
            return false;
        }
    }

    /**
     * 使用 30px 深墨自定义标题栏（支持拖拽移动、双击最大化、最小化/最大化/关闭）包裹页面内容。
     * 若 Stage 不是无边框样式，则直接原样返回 {@code content} 避免出现双标题栏。
     */
    public static Parent wrap(Stage stage, Parent content) {
        if (stage == null || content == null || stage.getStyle() != StageStyle.UNDECORATED) {
            return content;
        }
        Region diamond = new Region();
        diamond.getStyleClass().add("m4-chrome-diamond");
        diamond.setMinSize(8, 8);
        diamond.setPrefSize(8, 8);
        diamond.setMaxSize(8, 8);

        Label titleLabel = new Label();
        titleLabel.textProperty().bind(stage.titleProperty());
        titleLabel.getStyleClass().add("m4-chrome-title");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button minBtn = new Button("—");
        minBtn.getStyleClass().add("m4-chrome-btn");
        minBtn.setFocusTraversable(false);
        minBtn.setOnAction(e -> stage.setIconified(true));

        Button maxBtn = new Button("□");
        maxBtn.getStyleClass().add("m4-chrome-btn");
        maxBtn.setFocusTraversable(false);
        maxBtn.setOnAction(e -> stage.setMaximized(!stage.isMaximized()));

        Button closeBtn = new Button("×");
        closeBtn.getStyleClass().addAll("m4-chrome-btn", "m4-chrome-btn-close");
        closeBtn.setFocusTraversable(false);
        closeBtn.setOnAction(e -> {
            stage.close();
            Platform.exit();
        });

        HBox bar = new HBox(10, diamond, titleLabel, spacer, minBtn, maxBtn, closeBtn);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(0, 0, 0, 12));
        bar.setMinHeight(TITLE_BAR_HEIGHT);
        bar.setPrefHeight(TITLE_BAR_HEIGHT);
        bar.setMaxHeight(TITLE_BAR_HEIGHT);
        bar.getStyleClass().add("m4-chrome-bar");

        final double[] dragOffset = new double[2];
        bar.setOnMousePressed(e -> {
            dragOffset[0] = e.getScreenX() - stage.getX();
            dragOffset[1] = e.getScreenY() - stage.getY();
        });
        bar.setOnMouseDragged(e -> {
            if (!stage.isMaximized()) {
                stage.setX(e.getScreenX() - dragOffset[0]);
                stage.setY(e.getScreenY() - dragOffset[1]);
            }
        });
        bar.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                stage.setMaximized(!stage.isMaximized());
            }
        });

        BorderPane frame = new BorderPane(content);
        frame.setTop(bar);
        frame.getStyleClass().add("m4-chrome-frame");

        // 全屏态自动隐藏 30px 自定义标题栏让画面 100% 铺满，切回窗口态自动恢复
        Runnable syncBarVisibility = () -> {
            boolean fs = stage.isFullScreen();
            bar.setVisible(!fs);
            bar.setManaged(!fs);
            frame.setStyle(fs ? "-fx-border-width: 0; -fx-background-color: #090C11;" : "");
        };
        stage.fullScreenProperty().addListener((obs, o, n) -> syncBarVisibility.run());
        syncBarVisibility.run();
        return frame;
    }
}
