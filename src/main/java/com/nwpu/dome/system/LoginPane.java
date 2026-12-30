package com.nwpu.dome.system;

import com.nwpu.dome.engine.AssetManager;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.function.Consumer;

/**
 * 登录页（v0.5 独立游戏典籍风）：裸露 2K 封面 + 左下无框衬线大标题 + 右侧 360px 蚀刻曜石档案卡。
 * 保留原有 PBKDF2 账密校验与答辩快捷演示入口逻辑不变。
 */
public final class LoginPane extends StackPane {

    public LoginPane(AuthService authService,
                     Consumer<UserSession> onSuccess,
                     Runnable onRegister) {
        getStyleClass().add("m4-root");
        setAlignment(Pos.CENTER);

        CoverBackdropCanvas backdrop = new CoverBackdropCanvas(CoverBackdropCanvas.ScrimMode.COVER_EXPOSED);
        getChildren().add(backdrop);

        // 左侧无框衬线主视觉区（直接悬浮于 2K 封面原画之上，优先展示新版动态晶体标题徽记）
        Label chapterKicker = new Label("CHAPTER I  ·  落 灰 原");
        chapterKicker.getStyleClass().add("m4-serif-subtitle");

        Image logoImg = UiSupport.tryLoadUiImage(AssetManager.UI_TITLE_LOGO);
        Node titleNode;
        if (logoImg != null) {
            titleNode = new FloatingTitleEmblem(logoImg, 430.0);
        } else {
            Label heroTitle = new Label("地 穹 之 上");
            heroTitle.getStyleClass().add("m4-serif-title");
            titleNode = heroTitle;
        }

        Region goldRule = new Region();
        goldRule.getStyleClass().add("m4-gold-rule");
        goldRule.setMaxWidth(280);

        Label heroEn = new Label("ABOVE  THE  DOME");
        heroEn.getStyleClass().add("m4-serif-subtitle");

        Label heroLead = new Label("灰纹在落灰原缓慢攀升，旧日信标等待最后一次校准。\n上层执策控局，下层阿锈斩破潮汐，裁决白垩与苔庭的终局。");
        heroLead.getStyleClass().add("m4-hero-lead");
        heroLead.setWrapText(true);
        heroLead.setMaxWidth(440);

        Region topPush = new Region();
        VBox.setVgrow(topPush, Priority.ALWAYS);
        VBox heroColumn = new VBox(12, topPush, chapterKicker, titleNode, goldRule, heroEn, heroLead);
        heroColumn.setAlignment(Pos.BOTTOM_LEFT);
        heroColumn.setPadding(new Insets(0, 0, 28, 0));
        HBox.setHgrow(heroColumn, Priority.ALWAYS);

        // 右侧精致 360px 蚀刻曜石档案登录卡
        Label cardKicker = new Label("拓 荒 档 案 核 验");
        cardKicker.getStyleClass().add("m4-serif-subtitle");
        Label title = new Label("登入前哨终端");
        title.getStyleClass().add("m4-page-title");
        Label subtitle = UiSupport.muted("验证身份后进入远征、战绩编年史与档案调校台。");
        Label error = UiSupport.errorLabel();

        TextField username = new TextField();
        username.setPromptText("拓荒者用户名");
        PasswordField password = new PasswordField();
        password.setPromptText("登录口令");
        username.setMaxWidth(Double.MAX_VALUE);
        password.setMaxWidth(Double.MAX_VALUE);

        Button login = UiSupport.primaryButton("启 动 信 标  ▸");
        login.setMaxWidth(Double.MAX_VALUE);
        login.setPrefHeight(38);
        login.setDefaultButton(true);

        Button register = UiSupport.secondaryButton("登记新拓荒者");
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

        // 紧凑暗铜金一键演示入口
        Region innerRule = new Region();
        innerRule.getStyleClass().add("m4-gold-rule");
        Label demoHint = UiSupport.muted("快捷演示（亦可在上方验证 PBKDF2 哈希登录）");

        Button demoPlayer = UiSupport.secondaryButton("pioneer07");
        demoPlayer.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(demoPlayer, Priority.ALWAYS);
        demoPlayer.setOnAction(event -> handleDemoLogin(authService, "pioneer07", error, onSuccess));

        Button demoAdmin = UiSupport.secondaryButton("admin");
        demoAdmin.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(demoAdmin, Priority.ALWAYS);
        demoAdmin.setOnAction(event -> handleDemoLogin(authService, "admin", error, onSuccess));

        HBox demoRow = new HBox(8, demoPlayer, demoAdmin);
        demoRow.setMaxWidth(Double.MAX_VALUE);

        VBox card = new VBox(10,
                cardKicker, title, subtitle,
                fieldLabel("代号"), username,
                fieldLabel("口令"), password,
                error,
                login,
                register,
                innerRule,
                demoHint,
                demoRow);
        card.getStyleClass().add("m4-archive-card");
        card.setMinWidth(350);
        card.setPrefWidth(360);
        card.setMaxWidth(360);
        card.setMaxHeight(Region.USE_PREF_SIZE);

        HBox layout = new HBox(48, heroColumn, card);
        layout.setAlignment(Pos.CENTER);
        layout.setPadding(new Insets(42, 62, 42, 62));
        layout.setMaxWidth(1240);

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

    private static Label fieldLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("m4-muted");
        return label;
    }
}
