package com.nwpu.dome.system;

import com.nwpu.dome.api.MatchResult;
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
 * 战后结算（v0.5 独立游戏典籍风）：暗黑漆印结案卷轴 + 细暗铜金手账数据行。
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

        this.backdrop = new CoverBackdropCanvas(CoverBackdropCanvas.ScrimMode.CONTENT_DIM);
        this.backdrop.setManaged(false);
        getChildren().add(0, backdrop);

        boolean win = result.victory();

        Label kicker = new Label(win ? "CHRONICLE SEALED  ·  SIGNAL RESTORED" : "CHRONICLE SEALED  ·  SIGNAL LOST");
        kicker.getStyleClass().add("m4-serif-subtitle");

        Label sealBadge = new Label(win ? UiSupport.endingName(result.endingBranch()) : "落 灰 失 守");
        sealBadge.getStyleClass().add(win ? "m4-seal-win" : "m4-seal-loss");

        Label endingText = new Label(UiSupport.endingDescription(result.endingBranch()));
        endingText.getStyleClass().add("m4-hero-lead");
        endingText.setWrapText(true);
        endingText.setMaxWidth(620);
        endingText.setAlignment(Pos.CENTER);

        Region goldRuleTop = new Region();
        goldRuleTop.getStyleClass().add("m4-gold-rule");

        // 双列暗铜金细线手账数据（替代 6 格 SaaS KPI 看板）
        VBox leftLedger = new VBox(2,
                ledgerRow("最终得分", Integer.toString(result.finalScore())),
                ledgerRow("剩余信标", String.valueOf(result.remainingBeaconHp())),
                ledgerRow("卡牌记录", (result.cardStats() == null ? 0 : result.cardStats().size()) + " 种"));
        HBox.setHgrow(leftLedger, Priority.ALWAYS);

        VBox rightLedger = new VBox(2,
                ledgerRow("战斗时长", UiSupport.formatDuration(result.durationSeconds())),
                ledgerRow("最终灰纹", result.finalAshMark() + " / 100"),
                ledgerRow("敌人记录", (result.enemyStats() == null ? 0 : result.enemyStats().size()) + " 种"));
        HBox.setHgrow(rightLedger, Priority.ALWAYS);

        HBox ledger = new HBox(34, leftLedger, rightLedger);
        ledger.setMaxWidth(Double.MAX_VALUE);

        boolean playtest = PlaytestMode.isEnabled();
        Label saveState = new Label(playtest
                ? "本局最高分已保存在本地 · 欢迎把游玩手感与建议发给作者！"
                : (saved
                ? "战绩明细与确定性回放已单事务归档至 SQLite。"
                : "战绩保存失败，本局尚未计入数据库，可点击下方按钮重试。"));
        saveState.getStyleClass().add((playtest || saved) ? "m4-muted" : "m4-error");
        saveState.setWrapText(true);

        VBox saveBox = new VBox(4, saveState);
        saveBox.setAlignment(Pos.CENTER);
        if (!playtest && saveError != null && !saveError.isBlank()) {
            Label error = UiSupport.errorLabel();
            error.setText(saveError);
            saveBox.getChildren().add(error);
        }

        Button again = UiSupport.primaryButton("再 战 一 局  ▸");
        again.setPrefHeight(42);
        again.setPrefWidth(176);
        again.setOnAction(event -> {
            if (onAgain != null) {
                onAgain.run();
            }
        });
        Button retry = UiSupport.secondaryButton("重试保存本局");
        retry.setPrefHeight(42);
        retry.setVisible(!playtest && !saved);
        retry.setManaged(!playtest && !saved);
        retry.setOnAction(event -> {
            if (onRetry != null) {
                onRetry.run();
            }
        });
        Button menu = UiSupport.secondaryButton("返 回 营 地");
        menu.setPrefHeight(42);
        menu.setPrefWidth(148);
        menu.setOnAction(event -> {
            if (onMenu != null) {
                onMenu.run();
            }
        });
        HBox actions = playtest ? new HBox(14, again, menu) : new HBox(14, again, retry, menu);
        actions.setAlignment(Pos.CENTER);

        VBox scroll = new VBox(18, kicker, sealBadge, endingText, goldRuleTop, ledger, saveBox, actions);
        scroll.getStyleClass().add("m4-scroll-chronicle");
        scroll.setAlignment(Pos.CENTER);
        scroll.setMaxWidth(720);
        scroll.setMaxHeight(Region.USE_PREF_SIZE);

        VBox wrapper = new VBox(scroll);
        wrapper.setAlignment(Pos.CENTER);
        wrapper.setPadding(new Insets(36));
        setCenter(wrapper);
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        backdrop.resizeRelocate(0, 0, getWidth(), getHeight());
    }

    private static HBox ledgerRow(String caption, String value) {
        Label k = new Label(caption);
        k.getStyleClass().add("m4-muted");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label v = new Label(value);
        v.getStyleClass().add("m4-section-title");
        HBox row = new HBox(12, k, spacer, v);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("m4-ledger-row");
        return row;
    }
}
