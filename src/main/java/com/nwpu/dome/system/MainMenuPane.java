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

        // 右上角轻盈透明身份铭牌（替代厚重 topBar，让 2K 封面 100% 呼吸）
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label identity = new Label(playtest
                ? PlaytestMode.BADGE_TEXT
                : (session.username() + "  ·  " + session.roleName()));
        identity.getStyleClass().add("m4-muted");
        HBox cornerBar;
        if (playtest) {
            cornerBar = new HBox(12, spacer, identity);
        } else {
            Button logout = new Button("退出登录");
            logout.getStyleClass().add("m4-ghost-link");
            logout.setOnAction(event -> {
                if (onLogout != null) {
                    onLogout.run();
                }
            });
            cornerBar = new HBox(12, spacer, identity, logout);
        }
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
        goldRule.setMaxWidth(280);

        Button start = new Button("▸  踏 入 落 灰 原");
        start.getStyleClass().add("m4-menu-link");
        start.setPrefWidth(280);
        start.setDisable(session != null && !session.canPlay());
        start.setOnAction(event -> {
            if (onStart != null) {
                onStart.run();
            }
        });

        Button tutorial = new Button("0-0 新手战术演练（推荐首玩 · 60s）");
        tutorial.getStyleClass().add("m4-menu-link-tutorial");
        tutorial.setMinWidth(Region.USE_PREF_SIZE);
        tutorial.setPrefWidth(380);
        tutorial.setDisable(session != null && !session.canPlay());
        boolean showTutorial = onTutorial != null;
        tutorial.setVisible(showTutorial);
        tutorial.setManaged(showTutorial);
        tutorial.setOnAction(event -> {
            if (onTutorial != null) {
                onTutorial.run();
            }
        });

        Button codex = new Button("落 灰 原 博 物 志");
        codex.getStyleClass().add("m4-menu-link");
        codex.setPrefWidth(280);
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
            Button exitGame = new Button("退 出 游 戏");
            exitGame.getStyleClass().add("m4-menu-link");
            exitGame.setPrefWidth(280);
            exitGame.setOnAction(event -> {
                if (onLogout != null) {
                    onLogout.run();
                }
            });
            menuStack = new VBox(6, start, tutorial, codex, exitGame);
        } else {
            Button stats = new Button("战 绩 编 年 史");
            stats.getStyleClass().add("m4-menu-link");
            stats.setPrefWidth(280);
            stats.setDisable(!session.hasPermission(Permission.STATS_SELF) && !session.hasPermission(Permission.STATS_ALL));
            stats.setOnAction(event -> {
                if (onStats != null) {
                    onStats.run();
                }
            });

            Button admin = new Button("档 案 调 校 台");
            admin.getStyleClass().add("m4-menu-link");
            admin.setPrefWidth(280);
            admin.setVisible(session.hasPermission(Permission.CONFIG_MANAGE));
            admin.setManaged(admin.isVisible());
            admin.setOnAction(event -> {
                if (onAdmin != null) {
                    onAdmin.run();
                }
            });
            menuStack = new VBox(6, start, tutorial, codex, stats, admin);
        }
        menuStack.setAlignment(Pos.CENTER_LEFT);
        menuStack.setPadding(new Insets(8, 0, 4, 0));

        Label footnote = UiSupport.muted(playtest
                ? "外部试玩测试版 v0.7.0 · 战斗内按 [H] 随时呼出键位与机制指南"
                : "信标链路在线 · 按角色权限自动裁切可见模块");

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
