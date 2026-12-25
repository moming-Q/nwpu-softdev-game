package com.nwpu.dome.system;

import com.nwpu.dome.api.MatchResult;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * 战后结算与结局展示：动态背景 + 胜负仪式感顶部横幅 + 玻璃拟态 KPI 网格。
 * 文字由 MatchResult.endingBranch 决定，不重新计算灰纹阈值。
 */
public final class ResultPane extends BorderPane {

    private final CoverBackdropCanvas backdrop;

    public ResultPane(MatchResult result,
                      UserSession session,
                      boolean saved,
                      String saveError,
                      Runnable onRetry,
                      Runnable onAgain,
                      Runnable onMenu) {
        getStyleClass().add("m4-root");

        this.backdrop = new CoverBackdropCanvas(true);
        this.backdrop.setManaged(false);
        getChildren().add(0, backdrop);

        setTop(UiSupport.topBar("战后结算", session, "返回主菜单", onMenu));

        boolean win = result.victory();

        // 顶部胜/负仪式感状态横幅
        Label kicker = new Label(win ? "SIGNAL RESTORED" : "SIGNAL LOST");
        kicker.getStyleClass().add(win ? "m4-kicker" : "m4-hazard-boss");
        Label resultTitle = new Label(win ? "归途记录完成" : "信标熄灭");
        resultTitle.getStyleClass().add("m4-page-title");

        Label endingBadge = new Label(win
                ? UiSupport.endingName(result.endingBranch())
                : "落灰失守");
        endingBadge.getStyleClass().addAll("m4-ending-title",
                win ? "m4-ending-win" : "m4-ending-loss");

        Region bannerSpacer = new Region();
        HBox.setHgrow(bannerSpacer, Priority.ALWAYS);
        HBox bannerTop = new HBox(12, kicker, bannerSpacer, endingBadge);
        bannerTop.setAlignment(Pos.CENTER_LEFT);

        Label endingText = new Label(UiSupport.endingDescription(result.endingBranch()));
        endingText.getStyleClass().add("m4-hero-lead");
        endingText.setWrapText(true);
        endingText.setMaxWidth(780);

        VBox banner = new VBox(8, bannerTop, resultTitle, endingText);
        banner.getStyleClass().add(win ? "m4-result-banner-win" : "m4-result-banner-loss");

        // 玻璃拟态 KPI 数据网格
        GridPane stats = new GridPane();
        stats.setHgap(14);
        stats.setVgap(14);
        for (int i = 0; i < 3; i++) {
            ColumnConstraints col = new ColumnConstraints();
            col.setPercentWidth(33.33);
            stats.getColumnConstraints().add(col);
        }
        stats.add(stat("最终得分", Integer.toString(result.finalScore())), 0, 0);
        stats.add(stat("战斗时长", UiSupport.formatDuration(result.durationSeconds())), 1, 0);
        stats.add(stat("剩余信标", Integer.toString(result.remainingBeaconHp())), 2, 0);
        stats.add(stat("最终灰纹", result.finalAshMark() + " / 100"), 0, 1);
        stats.add(stat("卡牌记录", (result.cardStats() == null ? 0 : result.cardStats().size()) + " 种"), 1, 1);
        stats.add(stat("敌人记录", (result.enemyStats() == null ? 0 : result.enemyStats().size()) + " 种"), 2, 1);

        // 保存状态提示条
        Label saveState = new Label(saved
                ? "战绩、卡牌/敌人明细、回放已单事务写入 SQLite，回放文件已保存至本机。"
                : "战绩保存失败，本局尚未计入数据库，可点击下方按钮重试。");
        saveState.getStyleClass().add(saved ? "m4-muted" : "m4-error");
        saveState.setWrapText(true);
        VBox saveStrip = new VBox(4, saveState);
        saveStrip.getStyleClass().add("m4-identity-bar");
        if (saveError != null && !saveError.isBlank()) {
            Label error = UiSupport.errorLabel();
            error.setText(saveError);
            saveStrip.getChildren().add(error);
        }

        Button again = UiSupport.primaryButton("再战一局  ▸");
        again.setPrefHeight(42);
        again.setOnAction(event -> {
            if (onAgain != null) {
                onAgain.run();
            }
        });
        Button retry = UiSupport.secondaryButton("重试保存本局");
        retry.setPrefHeight(42);
        retry.setVisible(!saved);
        retry.setManaged(!saved);
        retry.setOnAction(event -> {
            if (onRetry != null) {
                onRetry.run();
            }
        });
        Button menu = UiSupport.secondaryButton("返回主菜单");
        menu.setPrefHeight(42);
        menu.setOnAction(event -> {
            if (onMenu != null) {
                onMenu.run();
            }
        });
        HBox actions = new HBox(12, again, retry, menu);
        actions.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(18, banner, stats, saveStrip, actions);
        card.getStyleClass().add("m4-glass-card-strong");
        card.setMaxWidth(860);
        card.setPadding(new Insets(26));

        VBox wrapper = new VBox(card);
        wrapper.setAlignment(Pos.CENTER);
        wrapper.setPadding(new Insets(28, 40, 32, 40));
        setCenter(wrapper);
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        backdrop.resizeRelocate(0, 0, getWidth(), getHeight());
    }

    private static VBox stat(String label, String value) {
        Label caption = new Label(label);
        caption.getStyleClass().add("m4-kpi-label");
        Label number = new Label(value);
        number.getStyleClass().add("m4-kpi-value");
        VBox box = new VBox(4, caption, number);
        box.getStyleClass().add("m4-kpi-card");
        box.setMaxWidth(Double.MAX_VALUE);
        return box;
    }
}
