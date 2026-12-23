package com.nwpu.dome.system;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/**
 * 主菜单：按当前会话权限展示远征、看板与管理后台入口。
 */
public final class MainMenuPane extends BorderPane {

    public MainMenuPane(UserSession session,
                        Runnable onStart,
                        Runnable onStats,
                        Runnable onAdmin,
                        Runnable onLogout) {
        getStyleClass().add("m4-root");
        setTop(UiSupport.topBar("总控台", session, "退出登录", onLogout));

        Label kicker = new Label("CHAPTER 01  /  THE ASHEN PLAIN");
        kicker.getStyleClass().add("m4-chip");
        Label title = new Label("地穹之上");
        title.getStyleClass().add("m4-hero-title");
        Label subtitle = UiSupport.muted("双层非对称动作策略卡牌 · 先保上层，再叠下层。灰纹正在上升，信标仍在等待。");
        subtitle.setMaxWidth(660);

        Label welcome = new Label("欢迎，拓荒者 " + session.username());
        welcome.getStyleClass().add("m4-section-title");

        Button start = UiSupport.primaryButton("开始远征");
        start.setPrefWidth(250);
        start.setDisable(!session.canPlay());
        start.setOnAction(event -> {
            if (onStart != null) {
                onStart.run();
            }
        });

        Button stats = UiSupport.secondaryButton("战绩与统计看板");
        stats.setPrefWidth(250);
        stats.setDisable(!session.hasPermission(Permission.STATS_SELF) && !session.hasPermission(Permission.STATS_ALL));
        stats.setOnAction(event -> {
            if (onStats != null) {
                onStats.run();
            }
        });

        Button admin = UiSupport.secondaryButton("数值配置与操作日志");
        admin.setPrefWidth(250);
        admin.setVisible(session.hasPermission(Permission.CONFIG_MANAGE));
        admin.setManaged(admin.isVisible());
        admin.setOnAction(event -> {
            if (onAdmin != null) {
                onAdmin.run();
            }
        });

        VBox actions = new VBox(10, start, stats, admin);
        actions.setAlignment(Pos.CENTER_LEFT);

        Label role = new Label("当前身份：" + session.roleName());
        role.getStyleClass().add("m4-muted");

        VBox card = new VBox(12, kicker, title, subtitle, new HBox(20, welcome), role, actions);
        card.getStyleClass().add("m4-card");
        card.setMaxWidth(760);
        card.setPadding(new Insets(28));
        VBox wrapper = new VBox(card);
        wrapper.setAlignment(Pos.CENTER);
        wrapper.setPadding(new Insets(46, 32, 32, 32));
        setCenter(wrapper);
    }
}
