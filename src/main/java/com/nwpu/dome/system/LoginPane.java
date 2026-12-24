package com.nwpu.dome.system;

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
 * 登录页：只收集用户名与口令，成功后把不可变 UserSession 交给导航器。
 */
public final class LoginPane extends StackPane {

    public LoginPane(AuthService authService,
                     Consumer<UserSession> onSuccess,
                     Runnable onRegister) {
        getStyleClass().add("m4-page");
        setAlignment(Pos.CENTER);

        Label kicker = new Label("ABOVE THE DOME");
        kicker.getStyleClass().add("m4-chip");
        Label title = new Label("回到地穹之上");
        title.getStyleClass().add("m4-page-title");
        Label subtitle = UiSupport.muted("登录后才能进入远征、管理后台与统计看板。");
        Label error = UiSupport.errorLabel();

        TextField username = new TextField();
        username.setPromptText("用户名");
        PasswordField password = new PasswordField();
        password.setPromptText("口令");
        username.setMaxWidth(Double.MAX_VALUE);
        password.setMaxWidth(Double.MAX_VALUE);

        Button login = UiSupport.primaryButton("登录");
        login.setMaxWidth(Double.MAX_VALUE);
        login.setDefaultButton(true);
        Button register = UiSupport.secondaryButton("还没有账号？注册普通玩家");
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

        Button demoPlayer = UiSupport.secondaryButton("快捷演示：玩家 (pioneer07)");
        demoPlayer.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(demoPlayer, Priority.ALWAYS);
        demoPlayer.setOnAction(event -> handleDemoLogin(authService, "pioneer07", error, onSuccess));

        Button demoAdmin = UiSupport.secondaryButton("快捷演示：管理员 (admin)");
        demoAdmin.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(demoAdmin, Priority.ALWAYS);
        demoAdmin.setOnAction(event -> handleDemoLogin(authService, "admin", error, onSuccess));

        HBox demoRow = new HBox(8, demoPlayer, demoAdmin);
        demoRow.setMaxWidth(Double.MAX_VALUE);
        Label demoHint = UiSupport.muted("演示可直接点下方 1 秒进场，亦可在上方手工输入账密验证 PBKDF2 登录。");
        demoHint.setWrapText(true);

        VBox form = new VBox(9, label("用户名"), username, label("口令"), password, error, login, register, demoHint, demoRow);
        form.setAlignment(Pos.CENTER_LEFT);
        VBox card = new VBox(8, kicker, title, subtitle, form);
        card.getStyleClass().add("m4-card");
        card.setMaxWidth(460);
        card.setPrefWidth(460);
        card.setMaxHeight(Region.USE_PREF_SIZE);
        getChildren().add(card);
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

    private static Label label(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("m4-muted");
        return label;
    }
}
