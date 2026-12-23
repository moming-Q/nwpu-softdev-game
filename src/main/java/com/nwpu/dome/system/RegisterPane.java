package com.nwpu.dome.system;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.function.Consumer;

/**
 * 注册页。普通注册固定授予 PLAYER 角色，成功后直接进入主菜单。
 */
public final class RegisterPane extends StackPane {

    public RegisterPane(AuthService authService,
                        Consumer<UserSession> onSuccess,
                        Runnable onBackToLogin) {
        getStyleClass().add("m4-page");
        setAlignment(Pos.CENTER);

        Label kicker = new Label("NEW PIONEER");
        kicker.getStyleClass().add("m4-chip");
        Label title = new Label("登记为拓荒者");
        title.getStyleClass().add("m4-page-title");
        Label subtitle = UiSupport.muted("用户名 4～20 位字母/数字/下划线；口令至少 8 位并包含字母和数字。");
        Label error = UiSupport.errorLabel();

        TextField username = new TextField();
        username.setPromptText("用户名");
        PasswordField password = new PasswordField();
        password.setPromptText("口令");
        PasswordField confirm = new PasswordField();
        confirm.setPromptText("确认口令");
        username.setMaxWidth(Double.MAX_VALUE);
        password.setMaxWidth(Double.MAX_VALUE);
        confirm.setMaxWidth(Double.MAX_VALUE);

        Button submit = UiSupport.primaryButton("注册并进入");
        submit.setDefaultButton(true);
        submit.setMaxWidth(Double.MAX_VALUE);
        Button back = UiSupport.secondaryButton("返回登录");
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
                label("用户名"), username,
                label("口令"), password,
                label("确认口令"), confirm,
                error, submit, back);
        form.setAlignment(Pos.CENTER_LEFT);
        VBox card = new VBox(8, kicker, title, subtitle, form);
        card.getStyleClass().add("m4-card");
        card.setMaxWidth(420);
        card.setPrefWidth(420);
        card.setMaxHeight(Region.USE_PREF_SIZE);
        getChildren().add(card);
    }

    private static Label label(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("m4-muted");
        return label;
    }
}
