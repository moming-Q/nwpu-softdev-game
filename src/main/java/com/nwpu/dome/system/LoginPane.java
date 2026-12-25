package com.nwpu.dome.system;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.function.Consumer;

/**
 * 登录页：废土科幻动态封面 + 左右不对称玻璃拟态布局。
 * 保留原有 PBKDF2 账密校验与答辩快捷演示入口逻辑不变。
 */
public final class LoginPane extends StackPane {

    public LoginPane(AuthService authService,
                     Consumer<UserSession> onSuccess,
                     Runnable onRegister) {
        getStyleClass().add("m4-root");
        setAlignment(Pos.CENTER);

        CoverBackdropCanvas backdrop = new CoverBackdropCanvas(false);
        getChildren().add(backdrop);

        // 左侧主视觉区
        Label chapterKicker = new Label("CHAPTER 01  //  THE ASHEN PLAIN");
        chapterKicker.getStyleClass().add("m4-kicker");

        Label heroTitle = new Label("地穹之上");
        heroTitle.getStyleClass().add("m4-hero-display");

        Label heroEn = new Label("ABOVE THE DOME");
        heroEn.getStyleClass().add("m4-hero-en");

        Label heroLead = new Label("灰纹在落灰原缓慢攀升，旧日信标等待重启。\n指挥上层战术卡牌，协同下层阿锈近战突击，决定白垩与苔庭的归宿。");
        heroLead.getStyleClass().add("m4-hero-lead");
        heroLead.setWrapText(true);
        heroLead.setMaxWidth(480);

        HBox highlightRow = new HBox(10,
                highlightPill("双层非对称作战"),
                highlightPill("四系合成与三分支"),
                highlightPill("全链路 SQLite 战绩"));
        highlightRow.setAlignment(Pos.CENTER_LEFT);

        Region leftRule = new Region();
        leftRule.getStyleClass().add("m4-divider");
        leftRule.setMaxWidth(360);

        Label buildNote = UiSupport.muted("NWPU 拓荒终端 · PBKDF2 安全鉴权 · RBAC 权限隔离");

        VBox heroColumn = new VBox(14, chapterKicker, heroTitle, heroEn, heroLead, highlightRow, leftRule, buildNote);
        heroColumn.setAlignment(Pos.CENTER_LEFT);
        heroColumn.setMaxWidth(540);
        HBox.setHgrow(heroColumn, Priority.ALWAYS);

        // 右侧玻璃拟态登录卡
        Label cardKicker = new Label("TERMINAL ACCESS");
        cardKicker.getStyleClass().add("m4-kicker-amber");
        Label title = new Label("回到地穹之上");
        title.getStyleClass().add("m4-page-title");
        Label subtitle = UiSupport.muted("验证拓荒者身份后，即可进入远征、统计看板与配置管理后台。");
        Label error = UiSupport.errorLabel();

        TextField username = new TextField();
        username.setPromptText("输入拓荒者用户名");
        PasswordField password = new PasswordField();
        password.setPromptText("输入登录口令");
        username.setMaxWidth(Double.MAX_VALUE);
        password.setMaxWidth(Double.MAX_VALUE);

        Button login = UiSupport.primaryButton("登入总控台");
        login.setMaxWidth(Double.MAX_VALUE);
        login.setDefaultButton(true);
        Button register = UiSupport.secondaryButton("还没有账号？登记为拓荒者");
        register.setMaxWidth(Double.MAX_VALUE);
        register.setOnAction(event -> {
            if (onRegister != null) {
                onRegister.run();
            }
        });
        login.setOnAction(event -> {
            error.setText("");
            try {
                UserSession session = authService.login(username.getText(), password.getText());
                if (onSuccess != null) {
                    onSuccess.accept(session);
                }
            } catch (AuthException ex) {
                error.setText(ex.getMessage());
                password.clear();
                password.requestFocus();
            }
        });

        // 答辩一键演示入口（醒目但克制）
        Label demoTitle = new Label("答辩一键演示入口");
        demoTitle.getStyleClass().add("m4-kicker");
        Label demoHint = UiSupport.muted("1 秒快速进场演示；亦可在上方手工输入账密校验 PBKDF2 哈希登录。");
        demoHint.setWrapText(true);

        Button demoPlayer = UiSupport.secondaryButton("玩家 · pioneer07");
        demoPlayer.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(demoPlayer, Priority.ALWAYS);
        demoPlayer.setOnAction(event -> handleDemoLogin(authService, "pioneer07", error, onSuccess));

        Button demoAdmin = UiSupport.secondaryButton("管理员 · admin");
        demoAdmin.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(demoAdmin, Priority.ALWAYS);
        demoAdmin.setOnAction(event -> handleDemoLogin(authService, "admin", error, onSuccess));

        HBox demoRow = new HBox(8, demoPlayer, demoAdmin);
        demoRow.setMaxWidth(Double.MAX_VALUE);

        VBox demoBox = new VBox(8, demoTitle, demoHint, demoRow);
        demoBox.getStyleClass().add("m4-demo-box");

        VBox form = new VBox(8,
                fieldLabel("用户名"), username,
                fieldLabel("口令"), password,
                error,
                login,
                register,
                demoBox);
        form.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(10, cardKicker, title, subtitle, form);
        card.getStyleClass().add("m4-glass-card-strong");
        card.setMinWidth(390);
        card.setPrefWidth(430);
        card.setMaxWidth(440);
        card.setMaxHeight(Region.USE_PREF_SIZE);

        HBox layout = new HBox(48, heroColumn, card);
        layout.setAlignment(Pos.CENTER);
        layout.setPadding(new Insets(36, 54, 36, 54));
        layout.setMaxWidth(1220);

        getChildren().add(layout);
    }

    private static void handleDemoLogin(AuthService authService,
                                        String demoUsername,
                                        Label error,
                                        Consumer<UserSession> onSuccess) {
        error.setText("");
        try {
            UserSession session = authService.loginDemoAccount(demoUsername);
            if (onSuccess != null) {
                onSuccess.accept(session);
            }
        } catch (AuthException ex) {
            error.setText(ex.getMessage());
        }
    }

    private static Label highlightPill(String text) {
        Label pill = new Label(text);
        pill.getStyleClass().add("m4-highlight-pill");
        return pill;
    }

    private static Label fieldLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("m4-muted");
        return label;
    }
}
