package com.nwpu.dome.system;

import com.nwpu.dome.api.MatchResult;
import com.nwpu.dome.engine.AssetManager;
import javafx.animation.AnimationTimer;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * 战后结算（暗黑漆印结案卷轴 + 细暗铜金手账数据行 + 结算防误触保护）。
 *
 * <p>防误触规则：彻底移除 {@code Space} 返回主菜单绑定；弹出后前 {@link #INPUT_LOCK_SECONDS}（1.35s）
 * 屏蔽全部键盘跳转快捷键（仅可鼠标点击），解锁后按 {@code Enter} 再战、按 {@code ESC} 返回营地。</p>
 */
public final class ResultPane extends BorderPane {

    /** 结算界面键盘防误触保护锁时长（1.35 秒）。 */
    public static final double INPUT_LOCK_SECONDS = 1.35;

    private final CoverBackdropCanvas backdrop;
    private final Runnable onAgain;
    private final Runnable onMenu;
    private final HBox actionsBox;
    private final Label lockHintLabel;
    private double inputLockRemaining = INPUT_LOCK_SECONDS;
    private AnimationTimer lockTimer;
    private long lastTimerNanos = 0L;
    private final EventHandler<KeyEvent> keyGuardFilter;

    public ResultPane(MatchResult result,
                      UserSession session,
                      boolean saved,
                      String saveError,
                      Runnable onRetry,
                      Runnable onAgain,
                      Runnable onMenu) {
        this(result, session, saved, saveError, 0, null, false, onRetry, onAgain, onMenu);
    }

    public ResultPane(MatchResult result,
                      UserSession session,
                      boolean saved,
                      String saveError,
                      int endlessWaveReached,
                      EndlessRecordStore.EndlessRecord endlessBest,
                      boolean newEndlessRecord,
                      Runnable onRetry,
                      Runnable onAgain,
                      Runnable onMenu) {
        this.onAgain = onAgain;
        this.onMenu = onMenu;
        getStyleClass().add("m4-root");

        this.backdrop = new CoverBackdropCanvas(CoverBackdropCanvas.ScrimMode.CONTENT_DIM);
        this.backdrop.setManaged(false);
        getChildren().add(0, backdrop);

        boolean win = result.victory();
        boolean endlessMode = endlessWaveReached > 0;

        Label kicker = new Label(endlessMode
                ? (newEndlessRecord ? "ENDLESS ABYSS  ·  NEW RECORD" : "ENDLESS ABYSS  ·  RUN ENDED")
                : (win ? "CHRONICLE SEALED  ·  SIGNAL RESTORED" : "CHRONICLE SEALED  ·  SIGNAL LOST"));
        kicker.getStyleClass().add("m4-serif-subtitle");

        // 优先加载 Flow 结算横幅（result_banner_win / result_banner_loss），缺失自动回落漆印标题
        String bannerKey = win ? AssetManager.UI_RESULT_BANNER_WIN : AssetManager.UI_RESULT_BANNER_LOSS;
        Image bannerImg = UiSupport.tryLoadUiImage(bannerKey);
        javafx.scene.Node bannerNode;
        if (bannerImg != null) {
            ImageView iv = new ImageView(bannerImg);
            iv.setPreserveRatio(true);
            iv.setFitWidth(380);
            iv.setFitHeight(140);
            iv.setSmooth(true);
            bannerNode = iv;
        } else {
            Label sealBadge = new Label(win ? UiSupport.endingName(result.endingBranch()) : "落 灰 失 守");
            sealBadge.getStyleClass().add(win ? "m4-seal-win" : "m4-seal-loss");
            bannerNode = sealBadge;
        }

        Label endingText = new Label(endlessMode
                ? ("无尽止步于第 " + endlessWaveReached + " 波"
                + (newEndlessRecord ? "  ·  ★ 刷新历史最高纪录！" : ""))
                : UiSupport.endingDescription(result.endingBranch()));
        endingText.getStyleClass().add("m4-hero-lead");
        endingText.setWrapText(true);
        endingText.setMaxWidth(620);
        endingText.setAlignment(Pos.CENTER);

        // 优先加载 Flow 华丽暗金分隔线（ornate_divider.png），缺失回落 CSS 金线
        Image dividerImg = UiSupport.tryLoadUiImage(AssetManager.UI_ORNATE_DIVIDER);
        javafx.scene.Node ruleNode;
        if (dividerImg != null) {
            ImageView dv = new ImageView(dividerImg);
            dv.setPreserveRatio(true);
            dv.setFitWidth(420);
            dv.setFitHeight(56);
            dv.setSmooth(true);
            ruleNode = dv;
        } else {
            Region goldRuleTop = new Region();
            goldRuleTop.getStyleClass().add("m4-gold-rule");
            ruleNode = goldRuleTop;
        }

        // 双列暗铜金细线手账数据
        EndlessRecordStore.EndlessRecord safeBest = endlessBest == null ? EndlessRecordStore.EndlessRecord.EMPTY : endlessBest;
        VBox leftLedger = endlessMode
                ? new VBox(2,
                ledgerRow("存活波次", "第 " + endlessWaveReached + " 波"),
                ledgerRow("历史最高波次", "第 " + Math.max(endlessWaveReached, safeBest.bestWave()) + " 波"),
                ledgerRow("战斗时长", UiSupport.formatDuration(result.durationSeconds())))
                : new VBox(2,
                ledgerRow("最终得分", Integer.toString(result.finalScore())),
                ledgerRow("剩余信标", String.valueOf(result.remainingBeaconHp())),
                ledgerRow("卡牌记录", (result.cardStats() == null ? 0 : result.cardStats().size()) + " 种"));
        HBox.setHgrow(leftLedger, Priority.ALWAYS);

        VBox rightLedger = endlessMode
                ? new VBox(2,
                ledgerRow("最终得分", Integer.toString(result.finalScore())),
                ledgerRow("历史最高分", Integer.toString(Math.max(result.finalScore(), safeBest.bestScore()))),
                ledgerRow("最终灰纹", result.finalAshMark() + " / 100"))
                : new VBox(2,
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
        again.setPrefWidth(212);
        again.setMinWidth(Region.USE_PREF_SIZE);
        again.setFocusTraversable(false);
        again.setOnAction(event -> {
            if (onAgain != null) {
                onAgain.run();
            }
        });
        Button retry = UiSupport.secondaryButton("重试保存本局");
        retry.setPrefHeight(42);
        retry.setMinWidth(Region.USE_PREF_SIZE);
        retry.setFocusTraversable(false);
        retry.setVisible(!playtest && !saved);
        retry.setManaged(!playtest && !saved);
        retry.setOnAction(event -> {
            if (onRetry != null) {
                onRetry.run();
            }
        });
        Button menu = UiSupport.secondaryButton("返 回 营 地");
        menu.setPrefHeight(42);
        menu.setPrefWidth(180);
        menu.setMinWidth(Region.USE_PREF_SIZE);
        menu.setFocusTraversable(false);
        menu.setOnAction(event -> {
            if (onMenu != null) {
                onMenu.run();
            }
        });
        this.actionsBox = playtest ? new HBox(14, again, menu) : new HBox(14, again, retry, menu);
        actionsBox.setAlignment(Pos.CENTER);
        actionsBox.setOpacity(0.60);

        this.lockHintLabel = new Label("按键防误触保护中 · 可直接鼠标点击");
        lockHintLabel.getStyleClass().add("m4-muted");

        VBox scroll = new VBox(11, kicker, bannerNode, endingText, ruleNode, ledger, saveBox, actionsBox, lockHintLabel);
        scroll.getStyleClass().add("m4-scroll-chronicle");
        scroll.setAlignment(Pos.CENTER);
        scroll.setMaxWidth(720);
        scroll.setMaxHeight(Region.USE_PREF_SIZE);

        VBox wrapper = new VBox(scroll);
        wrapper.setAlignment(Pos.CENTER);
        wrapper.setPadding(new Insets(18, 36, 18, 36));
        setCenter(wrapper);

        this.keyGuardFilter = event -> {
            KeyCode code = event.getCode();
            // 战斗收尾高频按 Space 易误触：结算页永久屏蔽 Space 触发任何跳转
            if (code == KeyCode.SPACE) {
                event.consume();
                return;
            }
            if (event.getEventType() == KeyEvent.KEY_PRESSED) {
                if (handleKeyPress(code)) {
                    event.consume();
                } else if (isInputLockActive() && (code == KeyCode.ENTER || code == KeyCode.ESCAPE)) {
                    event.consume();
                }
            } else if (isInputLockActive() && (code == KeyCode.ENTER || code == KeyCode.ESCAPE)) {
                event.consume();
            }
        };

        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (oldScene != null) {
                oldScene.removeEventFilter(KeyEvent.ANY, keyGuardFilter);
            }
            if (newScene != null) {
                newScene.addEventFilter(KeyEvent.ANY, keyGuardFilter);
                startLockTimer();
            } else {
                stopLockTimer();
            }
        });
    }

    /** 推进结算按键防误触保护倒计时（同时供 FX AnimationTimer 与无头单元测试驱动）。 */
    public void updateInputLock(double dt) {
        if (!Double.isFinite(dt) || dt <= 0.0 || inputLockRemaining <= 0.0) {
            return;
        }
        inputLockRemaining = Math.max(0.0, inputLockRemaining - dt);
        double progress = 1.0 - (inputLockRemaining / INPUT_LOCK_SECONDS);
        actionsBox.setOpacity(0.60 + 0.40 * progress);
        if (inputLockRemaining <= 0.0) {
            lockHintLabel.setText("[Enter] 再战一局  ·  [ESC] 返回营地");
        }
    }

    /**
     * 处理键盘按键请求（{@code Space} 永久屏蔽；锁定期内全部屏蔽；解锁后 {@code Enter} 再战、{@code ESC} 返回）。
     *
     * @return 若实际执行了跳转返回 {@code true}
     */
    public boolean handleKeyPress(KeyCode code) {
        if (code == null || code == KeyCode.SPACE || isInputLockActive()) {
            return false;
        }
        if (code == KeyCode.ENTER) {
            if (onAgain != null) {
                onAgain.run();
            }
            return true;
        }
        if (code == KeyCode.ESCAPE) {
            if (onMenu != null) {
                onMenu.run();
            }
            return true;
        }
        return false;
    }

    public boolean isInputLockActive() {
        return inputLockRemaining > 0.0;
    }

    public double getInputLockRemainingSeconds() {
        return inputLockRemaining;
    }

    private void startLockTimer() {
        stopLockTimer();
        lastTimerNanos = 0L;
        lockTimer = new AnimationTimer() {
            @Override
            public void handle(long now) {
                if (lastTimerNanos == 0L) {
                    lastTimerNanos = now;
                    return;
                }
                double dt = Math.min(0.10, Math.max(0.0, (now - lastTimerNanos) / 1_000_000_000.0));
                lastTimerNanos = now;
                updateInputLock(dt);
                if (!isInputLockActive()) {
                    stopLockTimer();
                }
            }
        };
        lockTimer.start();
    }

    private void stopLockTimer() {
        if (lockTimer != null) {
            lockTimer.stop();
            lockTimer = null;
        }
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
