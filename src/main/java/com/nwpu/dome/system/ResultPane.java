package com.nwpu.dome.system;

import com.nwpu.dome.api.MatchResult;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * 战后结算与结局展示。文字由 MatchResult.endingBranch 决定，不重新计算灰纹阈值。
 */
public final class ResultPane extends BorderPane {

    public ResultPane(MatchResult result,
                      UserSession session,
                      boolean saved,
                      String saveError,
                      Runnable onRetry,
                      Runnable onAgain,
                      Runnable onMenu) {
        getStyleClass().add("m4-root");
        setTop(UiSupport.topBar("战后结算", session, "返回主菜单", onMenu));

        Label kicker = new Label(result.victory() ? "SIGNAL RESTORED" : "SIGNAL LOST");
        kicker.getStyleClass().add("m4-chip");
        Label resultTitle = new Label(result.victory() ? "归途记录完成" : "信标熄灭");
        resultTitle.getStyleClass().add("m4-page-title");

        Label endingTitle = new Label(result.victory()
                ? UiSupport.endingName(result.endingBranch())
                : "落灰失守");
        endingTitle.getStyleClass().addAll("m4-ending-title",
                result.victory() ? "m4-ending-win" : "m4-ending-loss");
        Label endingText = UiSupport.muted(UiSupport.endingDescription(result.endingBranch()));
        endingText.setMaxWidth(720);
        endingText.setWrapText(true);

        GridPane stats = new GridPane();
        stats.setHgap(18);
        stats.setVgap(12);
        stats.add(stat("得分", Integer.toString(result.finalScore())), 0, 0);
        stats.add(stat("时长", UiSupport.formatDuration(result.durationSeconds())), 1, 0);
        stats.add(stat("剩余信标", Integer.toString(result.remainingBeaconHp())), 2, 0);
        stats.add(stat("最终灰纹", result.finalAshMark() + " / 100"), 3, 0);
        stats.add(stat("卡牌统计", String.valueOf(result.cardStats() == null ? 0 : result.cardStats().size()) + " 种"), 0, 1);
        stats.add(stat("敌人统计", String.valueOf(result.enemyStats() == null ? 0 : result.enemyStats().size()) + " 种"), 1, 1);

        Label saveState = new Label(saved
                ? "战绩、卡牌/敌人明细、回放已单事务写入 SQLite。"
                : "战绩保存失败，本局尚未计入数据库。");
        saveState.getStyleClass().add(saved ? "m4-muted" : "m4-error");
        saveState.setWrapText(true);
        if (saved) {
            saveState.setText(saveState.getText() + " 回放文件已保存到本机，可在后续版本中回放。");
        }

        Button again = UiSupport.primaryButton("再战一局");
        again.setOnAction(event -> {
            if (onAgain != null) {
                onAgain.run();
            }
        });
        Button menu = UiSupport.secondaryButton("返回主菜单");
        menu.setOnAction(event -> {
            if (onMenu != null) {
                onMenu.run();
            }
        });
        Button retry = UiSupport.secondaryButton("重试保存本局");
        retry.setVisible(!saved);
        retry.setManaged(!saved);
        retry.setOnAction(event -> {
            if (onRetry != null) {
                onRetry.run();
            }
        });
        HBox actions = new HBox(12, again, retry, menu);
        actions.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(10, kicker, resultTitle, endingTitle, endingText, stats, saveState);
        card.getStyleClass().add("m4-card");
        card.setPadding(new Insets(26));
        card.setMaxWidth(820);
        VBox.setVgrow(card, Priority.NEVER);

        VBox wrapper = new VBox(18, card, actions);
        wrapper.setAlignment(Pos.CENTER_LEFT);
        wrapper.setPadding(new Insets(36, 44, 36, 44));
        setCenter(wrapper);

        if (saveError != null && !saveError.isBlank()) {
            Label error = UiSupport.errorLabel();
            error.setText(saveError);
            card.getChildren().add(error);
        }
    }

    private static VBox stat(String label, String value) {
        Label caption = new Label(label);
        caption.getStyleClass().add("m4-kpi-label");
        Label number = new Label(value);
        number.getStyleClass().add("m4-kpi-value");
        VBox box = new VBox(2, caption, number);
        box.getStyleClass().add("m4-kpi-card");
        box.setMinWidth(155);
        return box;
    }
}
