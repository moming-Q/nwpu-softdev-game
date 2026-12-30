package com.nwpu.dome.system;

import com.nwpu.dome.engine.AssetManager;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.PauseTransition;
import javafx.animation.RotateTransition;
import javafx.animation.ScaleTransition;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Polygon;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 轻量战斗场景转场帷幕（总时长约 {@code 0.38s}，纯 Opacity / Rotate / Scale 驱动，零 {@code setEffect}）。
 *
 * <p>仅在「进入战斗/演练」与「战斗/结算返回主菜单」时触发，主菜单/选关/图鉴/设置之间保持瞬时直切。
 * 内置防重入锁与无头安全回落，确保快速连点绝不叠加两层帷幕且单测直接完成中点切换。</p>
 */
public final class SceneCurtainTransition {

    private static final Logger LOGGER = Logger.getLogger(SceneCurtainTransition.class.getName());
    public static final double FADE_IN_SECONDS = 0.15;
    public static final double HOLD_SECONDS = 0.06;
    public static final double FADE_OUT_SECONDS = 0.17;
    public static final double TOTAL_SECONDS = FADE_IN_SECONDS + HOLD_SECONDS + FADE_OUT_SECONDS;

    private static final AtomicBoolean IN_FLIGHT = new AtomicBoolean(false);

    private SceneCurtainTransition() {
    }

    /** 当前是否正在播放场景转场帷幕。 */
    public static boolean isInFlight() {
        return IN_FLIGHT.get();
    }

    /**
     * 在当前 {@link Stage} 上播放 {@code 0.38s} 深青星盘帷幕并在中点执行 {@code onMidpointSwap}。
     * 无头或未显示窗口环境下自动立即执行一次 {@code onMidpointSwap}。
     */
    public static void play(Stage stage, String subtitle, Runnable onMidpointSwap) {
        if (onMidpointSwap == null) {
            return;
        }
        if (stage == null || !stage.isShowing() || stage.getScene() == null) {
            onMidpointSwap.run();
            return;
        }
        if (!IN_FLIGHT.compareAndSet(false, true)) {
            return;
        }
        Pane host = findOverlayHost(stage.getScene().getRoot());
        if (host == null) {
            try {
                onMidpointSwap.run();
            } finally {
                IN_FLIGHT.set(false);
            }
            return;
        }

        StackPane curtain = buildCurtainOverlay(subtitle, true);
        attachOverlay(host, curtain);

        FadeTransition fadeIn = new FadeTransition(Duration.seconds(FADE_IN_SECONDS), curtain);
        fadeIn.setFromValue(0.0);
        fadeIn.setToValue(1.0);
        fadeIn.setInterpolator(Interpolator.EASE_OUT);

        Node emblem = curtain.lookup("#curtain-emblem");
        if (emblem != null) {
            ScaleTransition scaleIn = new ScaleTransition(Duration.seconds(FADE_IN_SECONDS), emblem);
            scaleIn.setFromX(0.86);
            scaleIn.setFromY(0.86);
            scaleIn.setToX(1.02);
            scaleIn.setToY(1.02);
            scaleIn.setInterpolator(Interpolator.EASE_OUT);
            RotateTransition spinIn = new RotateTransition(Duration.seconds(TOTAL_SECONDS), emblem);
            spinIn.setByAngle(-48.0);
            spinIn.setInterpolator(Interpolator.LINEAR);
            try {
                scaleIn.play();
                spinIn.play();
            } catch (Throwable ex) {
                LOGGER.log(Level.FINE, "跳过转场徽记缩放旋转动画", ex);
            }
        }

        fadeIn.setOnFinished(e -> {
            detachOverlay(host, curtain);
            try {
                onMidpointSwap.run();
            } catch (RuntimeException ex) {
                IN_FLIGHT.set(false);
                throw ex;
            }
            Scene nextScene = stage.getScene();
            Pane nextHost = nextScene != null ? findOverlayHost(nextScene.getRoot()) : null;
            if (nextHost == null) {
                IN_FLIGHT.set(false);
                return;
            }
            StackPane exitCurtain = buildCurtainOverlay(subtitle, false);
            exitCurtain.setOpacity(1.0);
            attachOverlay(nextHost, exitCurtain);

            PauseTransition hold = new PauseTransition(Duration.seconds(HOLD_SECONDS));
            hold.setOnFinished(he -> {
                Node exitEmblem = exitCurtain.lookup("#curtain-emblem");
                if (exitEmblem != null) {
                    ScaleTransition scaleOut = new ScaleTransition(Duration.seconds(FADE_OUT_SECONDS), exitEmblem);
                    scaleOut.setFromX(1.02);
                    scaleOut.setFromY(1.02);
                    scaleOut.setToX(0.84);
                    scaleOut.setToY(0.84);
                    scaleOut.setInterpolator(Interpolator.EASE_IN);
                    try {
                        scaleOut.play();
                    } catch (Throwable ex) {
                        LOGGER.log(Level.FINE, "跳过退出转场徽记缩放", ex);
                    }
                }
                FadeTransition fadeOut = new FadeTransition(Duration.seconds(FADE_OUT_SECONDS), exitCurtain);
                fadeOut.setFromValue(1.0);
                fadeOut.setToValue(0.0);
                fadeOut.setInterpolator(Interpolator.EASE_IN);
                fadeOut.setOnFinished(oe -> {
                    detachOverlay(nextHost, exitCurtain);
                    IN_FLIGHT.set(false);
                });
                try {
                    fadeOut.play();
                } catch (Throwable ex) {
                    detachOverlay(nextHost, exitCurtain);
                    IN_FLIGHT.set(false);
                }
            });
            try {
                hold.play();
            } catch (Throwable ex) {
                detachOverlay(nextHost, exitCurtain);
                IN_FLIGHT.set(false);
            }
        });
        try {
            fadeIn.play();
        } catch (Throwable ex) {
            LOGGER.log(Level.FINE, "无头环境下直接执行场景转场中点切换", ex);
            detachOverlay(host, curtain);
            try {
                onMidpointSwap.run();
            } finally {
                IN_FLIGHT.set(false);
            }
        }
    }

    private static StackPane buildCurtainOverlay(String subtitle, boolean startTransparent) {
        StackPane overlay = new StackPane();
        overlay.setStyle("-fx-background-color: #0E2029;");
        overlay.setOpacity(startTransparent ? 0.0 : 1.0);
        overlay.setMouseTransparent(false);
        overlay.setPickOnBounds(true);

        Region topRule = new Region();
        topRule.setMaxWidth(360);
        topRule.setMinHeight(1.5);
        topRule.setMaxHeight(1.5);
        topRule.setStyle("-fx-background-color: linear-gradient(to right, transparent, #C6A468, transparent);");

        Node emblem = buildEmblemNode();
        emblem.setId("curtain-emblem");

        Label caption = new Label(subtitle == null || subtitle.isBlank() ? "地 穹 之 上" : subtitle);
        caption.setStyle("-fx-font-family: \"STSong\", \"SimSun\", serif; -fx-font-size: 20px; "
                + "-fx-font-weight: bold; -fx-text-fill: #E2C285;");

        Region bottomRule = new Region();
        bottomRule.setMaxWidth(260);
        bottomRule.setMinHeight(1.0);
        bottomRule.setMaxHeight(1.0);
        bottomRule.setStyle("-fx-background-color: linear-gradient(to right, transparent, #52D6B8, transparent);");

        VBox center = new VBox(14, topRule, emblem, caption, bottomRule);
        center.setAlignment(Pos.CENTER);
        center.setMouseTransparent(true);
        overlay.getChildren().add(center);
        return overlay;
    }

    private static Node buildEmblemNode() {
        Image inner = UiSupport.tryLoadUiImage(AssetManager.UI_SPLASH_ASTROLABE_INNER);
        if (inner != null) {
            ImageView iv = new ImageView(inner);
            iv.setPreserveRatio(true);
            iv.setFitWidth(128);
            iv.setFitHeight(128);
            iv.setSmooth(true);
            return iv;
        }
        Polygon diamond = new Polygon(0.0, -34.0, 22.0, 0.0, 0.0, 34.0, -22.0, 0.0);
        diamond.setFill(Color.rgb(82, 214, 184, 0.28));
        diamond.setStroke(Color.web("#E2C285"));
        diamond.setStrokeWidth(2.0);
        return diamond;
    }

    private static Pane findOverlayHost(Parent root) {
        if (root instanceof StackPane sp) {
            return sp;
        }
        if (root instanceof Pane p) {
            return p;
        }
        return null;
    }

    private static void attachOverlay(Pane host, StackPane overlay) {
        if (host instanceof StackPane) {
            overlay.setManaged(true);
            overlay.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
            host.getChildren().add(overlay);
        } else {
            overlay.setManaged(false);
            overlay.resizeRelocate(0, 0, Math.max(1280.0, host.getWidth()), Math.max(720.0, host.getHeight()));
            host.getChildren().add(overlay);
        }
    }

    private static void detachOverlay(Pane host, StackPane overlay) {
        if (host != null && overlay != null) {
            host.getChildren().remove(overlay);
        }
    }
}
