package com.nwpu.dome.system;

import com.nwpu.dome.engine.AssetManager;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * 主菜单（v0.7.3 哥特金属铭牌典籍风）：
 * 裸露 2K 封面 + Flow 艺术字标题 + ornate_divider 华丽分隔线 + 等宽 320px 9-Slice 哥特金属铭牌按钮。
 * 右下角仅保留唯一一处版本号 v0.7.0，严格保留全部 RBAC 显隐、禁用逻辑与精确主按钮文案。
 */
public final class MainMenuPane extends BorderPane {

    private static final double MENU_PLATE_WIDTH = 320.0;

    private final CoverBackdropCanvas backdrop;

    public MainMenuPane(UserSession session,
                        Runnable onStart,
                        Runnable onStats,
                        Runnable onAdmin,
                        Runnable onLogout) {
        this(session, onStart, null, null, onStats, onAdmin, onLogout);
    }

    public MainMenuPane(UserSession session,
                        Runnable onStart,
                        Runnable onCodex,
                        Runnable onStats,
                        Runnable onAdmin,
                        Runnable onLogout) {
        this(session, onStart, null, onCodex, onStats, onAdmin, onLogout);
    }

    public MainMenuPane(UserSession session,
                        Runnable onStart,
                        Runnable onTutorial,
                        Runnable onCodex,
                        Runnable onStats,
                        Runnable onAdmin,
                        Runnable onLogout) {
        getStyleClass().add("m4-root");

        this.backdrop = new CoverBackdropCanvas(CoverBackdropCanvas.ScrimMode.COVER_EXPOSED);
        this.backdrop.setManaged(false);
        getChildren().add(0, backdrop);

        boolean playtest = PlaytestMode.isEnabled();

        // 仅非试玩完整版在右上角显示账号与退出登录（避免试玩态右上角重复出现版本号）
        if (!playtest && session != null) {
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            Label identity = new Label(session.username() + "  ·  " + session.roleName());
            identity.getStyleClass().add("m4-muted");
            Button logout = new Button("退出登录");
            logout.getStyleClass().add("m4-ghost-link");
            UiSupport.enhanceInteractiveButton(logout, false);
            logout.setOnAction(event -> {
                if (onLogout != null) {
                    onLogout.run();
                }
            });
            HBox cornerBar = new HBox(12, spacer, identity, logout);
            cornerBar.setAlignment(Pos.CENTER_RIGHT);
            cornerBar.setPadding(new Insets(22, 32, 0, 32));
            setTop(cornerBar);
        }

        // 左下角优先加载 Flow 艺术字标题（title_logo_above_the_dome.png），缺失平滑回落衬线文字
        Label kicker = new Label("CHAPTER I  ·  THE ASHEN PLAIN");
        kicker.getStyleClass().add("m4-serif-subtitle");

        Image logoImg = UiSupport.tryLoadUiImage(AssetManager.UI_TITLE_LOGO);
        Node titleNode;
        if (logoImg != null) {
            ImageView logoView = new ImageView(logoImg);
            logoView.setPreserveRatio(true);
            logoView.setFitWidth(380);
            logoView.setSmooth(true);
            titleNode = logoView;
        } else {
            Label title = new Label("地穹之上");
            title.getStyleClass().add("m4-hero-display");
            titleNode = title;
        }

        // 标题下方采用 ornate_divider.png 暗金雕花分隔线（缺图回落 CSS 金线）
        Image dividerImg = UiSupport.tryLoadUiImage(AssetManager.UI_ORNATE_DIVIDER);
        Node dividerNode;
        if (dividerImg != null) {
            ImageView dv = new ImageView(dividerImg);
            dv.setPreserveRatio(true);
            dv.setFitWidth(MENU_PLATE_WIDTH);
            dv.setFitHeight(42);
            dv.setSmooth(true);
            dividerNode = dv;
        } else {
            Region goldRule = new Region();
            goldRule.getStyleClass().add("m4-gold-rule");
            goldRule.setMaxWidth(MENU_PLATE_WIDTH);
            dividerNode = goldRule;
        }

        Button start = buildPlateMenuButton("▸  踏 入 落 灰 原", true, 48.0, 18.0);
        start.setDisable(session != null && !session.canPlay());
        start.setOnAction(event -> {
            if (onStart != null) {
                onStart.run();
            }
        });

        Button tutorial = buildPlateMenuButton("0-0 新手战术演练（推荐首玩 · 60s）", false, 42.0, 12.5);
        tutorial.setDisable(session != null && !session.canPlay());
        boolean showTutorial = onTutorial != null;
        tutorial.setVisible(showTutorial);
        tutorial.setManaged(showTutorial);
        tutorial.setOnAction(event -> {
            if (onTutorial != null) {
                onTutorial.run();
            }
        });

        Button codex = buildPlateMenuButton("落 灰 原 博 物 志", false, 42.0, 15.5);
        boolean showCodex = playtest || onCodex != null;
        codex.setVisible(showCodex);
        codex.setManaged(showCodex);
        codex.setOnAction(event -> {
            if (onCodex != null) {
                onCodex.run();
            }
        });

        VBox menuStack;
        if (playtest) {
            Button exitGame = buildPlateMenuButton("退 出 游 戏", false, 42.0, 15.5);
            exitGame.setOnAction(event -> {
                if (onLogout != null) {
                    onLogout.run();
                }
            });
            menuStack = new VBox(8, start, tutorial, codex, exitGame);
        } else {
            Button stats = buildPlateMenuButton("战 绩 编 年 史", false, 42.0, 15.5);
            stats.setDisable(session == null
                    || (!session.hasPermission(Permission.STATS_SELF) && !session.hasPermission(Permission.STATS_ALL)));
            stats.setOnAction(event -> {
                if (onStats != null) {
                    onStats.run();
                }
            });

            Button admin = buildPlateMenuButton("档 案 调 校 台", false, 42.0, 15.5);
            admin.setVisible(session != null && session.hasPermission(Permission.CONFIG_MANAGE));
            admin.setManaged(admin.isVisible());
            admin.setOnAction(event -> {
                if (onAdmin != null) {
                    onAdmin.run();
                }
            });
            menuStack = new VBox(8, start, tutorial, codex, stats, admin);
        }
        menuStack.setAlignment(Pos.CENTER_LEFT);
        menuStack.setPadding(new Insets(4, 0, 4, 0));

        Label footnote = UiSupport.muted("战斗内按 [H] 随时呼出键位与机制指南");

        VBox bottomLeft = new VBox(8, kicker, titleNode, dividerNode, menuStack, footnote);
        bottomLeft.setAlignment(Pos.BOTTOM_LEFT);
        bottomLeft.setPadding(new Insets(0, 0, 50, 66));
        setLeft(bottomLeft);

        // 全主菜单唯一一处版本号小字（右下角）
        Label versionTag = new Label("v0.7.0");
        versionTag.getStyleClass().add("m4-version-tag");
        HBox bottomBar = new HBox(versionTag);
        bottomBar.setAlignment(Pos.BOTTOM_RIGHT);
        bottomBar.setPadding(new Insets(0, 28, 18, 0));
        bottomBar.setMouseTransparent(true);
        setBottom(bottomBar);
    }

    private static Button buildPlateMenuButton(String text, boolean primary, double height, double fontSizePx) {
        Button button = new Button(text);
        button.getStyleClass().add(primary ? "m4-primary" : "m4-secondary");
        if (primary) {
            UiSupport.applyPrimaryPlate(button, 30.0, 7.0);
        } else {
            UiSupport.applySecondaryPlate(button, 24.0, 6.0);
        }
        UiSupport.appendInlineStyle(button, String.format(java.util.Locale.ROOT,
                "-fx-font-size: %.1fpx; -fx-alignment: CENTER; -fx-padding: 2px 10px;", fontSizePx));
        button.setPrefWidth(MENU_PLATE_WIDTH);
        button.setMinWidth(MENU_PLATE_WIDTH);
        button.setMaxWidth(MENU_PLATE_WIDTH);
        button.setPrefHeight(height);
        button.setMinHeight(height);
        button.setMaxHeight(height);
        UiSupport.enhanceInteractiveButton(button, true);
        return button;
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        backdrop.resizeRelocate(0, 0, getWidth(), getHeight());
    }
}
