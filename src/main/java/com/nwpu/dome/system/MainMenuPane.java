package com.nwpu.dome.system;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * 主菜单（v0.5 独立游戏典籍风）：裸露 2K 封面 + 左下无框衬线大标题 + 竖排细金线文字菜单。
 * 移除厚重顶部栏，严格保留全部 RBAC 显隐与禁用逻辑。
 */
public final class MainMenuPane extends BorderPane {

    private final CoverBackdropCanvas backdrop;

    public MainMenuPane(UserSession session,
                        Runnable onStart,
                        Runnable onStats,
                        Runnable onAdmin,
                        Runnable onLogout) {
        this(session, onStart, null, onStats, onAdmin, onLogout);
    }

    public MainMenuPane(UserSession session,
                        Runnable onStart,
                        Runnable onCodex,
                        Runnable onStats,
                        Runnable onAdmin,
                        Runnable onLogout) {
        getStyleClass().add("m4-root");

        this.backdrop = new CoverBackdropCanvas(CoverBackdropCanvas.ScrimMode.COVER_EXPOSED);
        this.backdrop.setManaged(false);
        getChildren().add(0, backdrop);

        // 右上角轻盈透明身份铭牌（替代厚重 topBar，让 2K 封面 100% 呼吸）
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label identity = new Label(session.username() + "  ·  " + session.roleName());
        identity.getStyleClass().add("m4-muted");
        Button logout = new Button("退出登录");
        logout.getStyleClass().add("m4-ghost-link");
        logout.setOnAction(event -> {
            if (onLogout != null) {
                onLogout.run();
            }
        });
        HBox cornerBar = new HBox(12, spacer, identity, logout);
        cornerBar.setAlignment(Pos.CENTER_RIGHT);
        cornerBar.setPadding(new Insets(22, 32, 0, 32));
        setTop(cornerBar);

        // 左下角无框衬线标题 + 细金线 + 无框竖排典籍文字菜单
        Label kicker = new Label("CHAPTER I  ·  THE ASHEN PLAIN");
        kicker.getStyleClass().add("m4-serif-subtitle");

        Label title = new Label("地 穹 之 上");
        title.getStyleClass().add("m4-hero-display");

        Region goldRule = new Region();
        goldRule.getStyleClass().add("m4-gold-rule");
        goldRule.setMaxWidth(260);

        Button start = new Button("▸  踏 入 落 灰 原");
        start.getStyleClass().add("m4-menu-link");
        start.setPrefWidth(260);
        start.setDisable(!session.canPlay());
        start.setOnAction(event -> {
            if (onStart != null) {
                onStart.run();
            }
        });

        Button codex = new Button("落 灰 原 博 物 志");
        codex.getStyleClass().add("m4-menu-link");
        codex.setPrefWidth(260);
        codex.setVisible(onCodex != null);
        codex.setManaged(onCodex != null);
        codex.setOnAction(event -> {
            if (onCodex != null) {
                onCodex.run();
            }
        });

        Button stats = new Button("战 绩 编 年 史");
        stats.getStyleClass().add("m4-menu-link");
        stats.setPrefWidth(260);
        stats.setDisable(!session.hasPermission(Permission.STATS_SELF) && !session.hasPermission(Permission.STATS_ALL));
        stats.setOnAction(event -> {
            if (onStats != null) {
                onStats.run();
            }
        });

        Button admin = new Button("档 案 调 校 台");
        admin.getStyleClass().add("m4-menu-link");
        admin.setPrefWidth(260);
        admin.setVisible(session.hasPermission(Permission.CONFIG_MANAGE));
        admin.setManaged(admin.isVisible());
        admin.setOnAction(event -> {
            if (onAdmin != null) {
                onAdmin.run();
            }
        });

        VBox menuStack = new VBox(6, start, codex, stats, admin);
        menuStack.setAlignment(Pos.CENTER_LEFT);
        menuStack.setPadding(new Insets(8, 0, 4, 0));

        Label footnote = UiSupport.muted("信标链路在线 · 按角色权限自动裁切可见模块");

        VBox bottomLeft = new VBox(10, kicker, title, goldRule, menuStack, footnote);
        bottomLeft.setAlignment(Pos.BOTTOM_LEFT);
        bottomLeft.setPadding(new Insets(0, 0, 56, 68));
        setLeft(bottomLeft);
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        backdrop.resizeRelocate(0, 0, getWidth(), getHeight());
    }
}
