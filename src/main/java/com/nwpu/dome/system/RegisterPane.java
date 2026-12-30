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
 * 注册页：与登录页无缝衔接的废土科幻动态背景与玻璃拟态卡片。
 * 普通注册固定授予 PLAYER 角色，成功后直接进入主菜单。
 */
public final class RegisterPane extends StackPane {

    public RegisterPane(AuthService authService,
                        Consumer<UserSession> onSuccess,
                        Runnable onBackToLogin) {
        getStyleClass().add("m4-root");
        setAlignment(Pos.CENTER);

        CoverBackdropCanvas backdrop = new CoverBackdropCanvas(false);
        getChildren().add(backdrop);

        // 左侧简报栏
        Label chapterKicker = new Label("PIONEER ENLISTMENT");
        chapterKicker.getStyleClass().add("m4-kicker");
        Label heroTitle = new Label("加入落灰原远征");
        heroTitle.getStyleClass().add("m4-hero-title");
        Label heroEn = new Label("ABOVE THE DOME  //  NEW CALLSIGN");
        heroEn.getStyleClass().add("m4-hero-en");
        Label heroLead = new Label("新登记账户默认授予拓荒者玩家（PLAYER）身份。\n可参与全部关卡远征、保存回放并查阅个人战绩与统计图表。");
        heroLead.getStyleClass().add("m4-hero-lead");
        heroLead.setWrapText(true);
        heroLead.setMaxWidth(450);

        VBox rulesBox = new VBox(6,
                ruleItem("· 用户名长度 4～20 位，支持字母、数字与下划线"),
                ruleItem("· 口令至少 8 位，需同时包含字母与数字"),
                ruleItem("· 系统采用 PBKDF2 加盐哈希安全存储口令"));
        rulesBox.getStyleClass().add("m4-identity-bar");
        rulesBox.setMaxWidth(430);

        VBox heroColumn = new VBox(14, chapterKicker, heroTitle, heroEn, heroLead, rulesBox);
        heroColumn.setAlignment(Pos.CENTER_LEFT);
        heroColumn.setMaxWidth(500);
        HBox.setHgrow(heroColumn, Priority.ALWAYS);

        // 右侧玻璃拟态注册表单
        Label kicker = new Label("NEW PIONEER");
        kicker.getStyleClass().add("m4-kicker-amber");
        Label title = new Label("登记为拓荒者");
        title.getStyleClass().add("m4-page-title");
        Label subtitle = UiSupport.muted("创建账户后将自动签发拓荒者会话并跳转至总控台。");
        Label error = UiSupport.errorLabel();

        TextField username = new TextField();
        username.setPromptText("例如：scout_09");
        PasswordField password = new PasswordField();
        password.setPromptText("至少 8 位且包含字母与数字");
        PasswordField confirm = new PasswordField();
        confirm.setPromptText("再次输入口令");
        username.setMaxWidth(Double.MAX_VALUE);
        password.setMaxWidth(Double.MAX_VALUE);
        confirm.setMaxWidth(Double.MAX_VALUE);

        Button submit = UiSupport.primaryButton("注册并进入总控台");
        submit.setDefaultButton(true);
        submit.setMaxWidth(Double.MAX_VALUE);
        Button back = UiSupport.secondaryButton("返回登录页");
        back.setMaxWidth(Double.MAX_VALUE);
        back.setOnAction(event -> {
            if (onBackToLogin != null) {
                onBackToLogin.run();
            }
        });

        submit.setOnAction(event -> {
            error.setText("");
            try {
                UserSession session = authService.register(username.getText(), password.getText(), confirm.getText());
                if (onSuccess != null) {
                    onSuccess.accept(session);
                }
            } catch (AuthException ex) {
                error.setText(ex.getMessage());
                password.clear();
                confirm.clear();
                password.requestFocus();
            }
        });

        VBox form = new VBox(9,
                fieldLabel("用户名"), username,
                fieldLabel("口令"), password,
                fieldLabel("确认口令"), confirm,
                error, submit, back);
        form.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(10, kicker, title, subtitle, form);
        card.getStyleClass().add("m4-glass-card-strong");
        card.setMinWidth(385);
        card.setPrefWidth(425);
        card.setMaxWidth(435);
        card.setMaxHeight(Region.USE_PREF_SIZE);

        HBox layout = new HBox(48, heroColumn, card);
        layout.setAlignment(Pos.CENTER);
        layout.setPadding(new Insets(36, 54, 36, 54));
        layout.setMaxWidth(1180);

        getChildren().add(layout);
    }

    private static Label ruleItem(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("m4-muted");
        return label;
    }

    private static Label fieldLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("m4-muted");
        return label;
    }
}
