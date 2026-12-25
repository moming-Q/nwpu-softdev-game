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
 * 主菜单：全屏动态废土封面 + 左侧沉浸式主视觉排版 + 权限感知功能入口。
 * 严格保留原有 RBAC 显隐与禁用逻辑。
 */
public final class MainMenuPane extends BorderPane {

    private final CoverBackdropCanvas backdrop;

    public MainMenuPane(UserSession session,
                        Runnable onStart,
                        Runnable onStats,
                        Runnable onAdmin,
                        Runnable onLogout) {
        getStyleClass().add("m4-root");

        this.backdrop = new CoverBackdropCanvas(false);
        this.backdrop.setManaged(false);
        getChildren().add(0, backdrop);

        setTop(UiSupport.topBar("总控台", session, "退出登录", onLogout));

        Label kicker = new Label("CHAPTER 01  //  THE ASHEN PLAIN");
        kicker.getStyleClass().add("m4-kicker");

        Label title = new Label("地穹之上");
        title.getStyleClass().add("m4-hero-display");

        Label titleEn = new Label("ABOVE THE DOME");
        titleEn.getStyleClass().add("m4-hero-en");

        Label subtitle = new Label("双层非对称动作策略卡牌 · 先保上层，再叠下层。\n灰纹正在落灰原上升，旧日信标仍在等待最后一次校准。");
        subtitle.getStyleClass().add("m4-hero-lead");
        subtitle.setWrapText(true);
        subtitle.setMaxWidth(560);

        // 拓荒者身份状态卡
        Region dot = new Region();
        dot.getStyleClass().add("m4-status-dot");
        Label welcome = new Label("欢迎，拓荒者 " + session.username());
        welcome.getStyleClass().add("m4-section-title");
        Label roleChip = new Label(session.roleName());
        roleChip.getStyleClass().add("m4-kicker-amber");
        Label stateText = UiSupport.muted("信标链路在线 · 随时可部署");
        HBox identityRow = new HBox(10, dot, welcome, roleChip);
        identityRow.setAlignment(Pos.CENTER_LEFT);
        VBox identityCard = new VBox(5, identityRow, stateText);
        identityCard.getStyleClass().add("m4-identity-bar");
        identityCard.setMaxWidth(440);

        // 主/次功能入口按钮组（严格保留原有 RBAC 显隐与禁用逻辑）
        Button start = UiSupport.primaryButton("开始远征  ▸");
        start.setPrefWidth(290);
        start.setPrefHeight(44);
        start.setDisable(!session.canPlay());
        start.setOnAction(event -> {
            if (onStart != null) {
                onStart.run();
            }
        });

        Button stats = UiSupport.secondaryButton("战绩与统计看板");
        stats.setPrefWidth(290);
        stats.setPrefHeight(40);
        stats.setDisable(!session.hasPermission(Permission.STATS_SELF) && !session.hasPermission(Permission.STATS_ALL));
        stats.setOnAction(event -> {
            if (onStats != null) {
                onStats.run();
            }
        });

        Button admin = UiSupport.secondaryButton("数值配置与操作日志");
        admin.setPrefWidth(290);
        admin.setPrefHeight(40);
        admin.setVisible(session.hasPermission(Permission.CONFIG_MANAGE));
        admin.setManaged(admin.isVisible());
        admin.setOnAction(event -> {
            if (onAdmin != null) {
                onAdmin.run();
            }
        });

        VBox actions = new VBox(11, start, stats, admin);
        actions.setAlignment(Pos.CENTER_LEFT);

        Label roleNote = UiSupport.muted("当前身份：" + session.roleName() + " · 按角色权限自动裁切可见功能模块");

        VBox heroPanel = new VBox(14, kicker, title, titleEn, subtitle, identityCard, actions, roleNote);
        heroPanel.getStyleClass().add("m4-glass-card");
        heroPanel.setAlignment(Pos.CENTER_LEFT);
        heroPanel.setMaxWidth(620);
        heroPanel.setPadding(new Insets(30, 34, 28, 34));

        Region rightSpacer = new Region();
        HBox.setHgrow(rightSpacer, Priority.ALWAYS);

        HBox centerRow = new HBox(heroPanel, rightSpacer);
        centerRow.setAlignment(Pos.CENTER_LEFT);
        centerRow.setPadding(new Insets(36, 56, 40, 56));
        setCenter(centerRow);
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        backdrop.resizeRelocate(0, 0, getWidth(), getHeight());
    }
}
