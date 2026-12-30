package com.nwpu.dome.system;

import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 16:9 逻辑画布（1280×720）等比居中缩放容器与真全屏热键管理器（F11 / Alt+Enter）。
 *
 * <p>外层使用深墨黑边 {@code #090C11}，内层固定 {@code 1280×720} 逻辑尺寸并通过 {@code Scale}
 * 等比居中缩放，确保在 16:10 / 16:9 / 带鱼屏上零变形且鼠标拖牌、按钮点击与图鉴拖拽坐标 100% 精准。</p>
 */
public final class ViewportScaler {

    private static final Logger LOGGER = Logger.getLogger(ViewportScaler.class.getName());
    public static final double LOGICAL_WIDTH = 1280.0;
    public static final double LOGICAL_HEIGHT = 720.0;
    private static final String LETTERBOX_BG = "#090C11";
    private static final String INSTALLED_KEY = "dome.fullscreen.hotkeys";

    private ViewportScaler() {
    }

    /**
     * 计算严格保持 16:9 宽高比的居中缩放系数。
     */
    public static double computeScale(double outerW, double outerH) {
        if (!Double.isFinite(outerW) || !Double.isFinite(outerH) || outerW <= 1.0 || outerH <= 1.0) {
            return 1.0;
        }
        return Math.min(outerW / LOGICAL_WIDTH, outerH / LOGICAL_HEIGHT);
    }

    /**
     * 将固定逻辑 {@code 1280×720} 基线的内容容器包裹进自适应全铺满缩放容器（16:10 / 21:9 零顶部/两侧黑条）。
     */
    public static StackPane wrap(Region logicalContent) {
        logicalContent.setMinSize(LOGICAL_WIDTH, LOGICAL_HEIGHT);
        logicalContent.setPrefSize(LOGICAL_WIDTH, LOGICAL_HEIGHT);
        logicalContent.setMaxSize(LOGICAL_WIDTH, LOGICAL_HEIGHT);

        StackPane outer = new StackPane(logicalContent);
        outer.setStyle("-fx-background-color: " + LETTERBOX_BG + ";");
        outer.setMinSize(0, 0);

        Runnable applyScale = () -> {
            double ow = outer.getWidth();
            double oh = outer.getHeight();
            double s = computeScale(ow, oh);
            if (Double.isFinite(ow) && Double.isFinite(oh) && ow > 1.0 && oh > 1.0 && s > 1e-6) {
                double virtW = Math.max(LOGICAL_WIDTH, ow / s);
                double virtH = Math.max(LOGICAL_HEIGHT, oh / s);
                logicalContent.setMinSize(virtW, virtH);
                logicalContent.setPrefSize(virtW, virtH);
                logicalContent.setMaxSize(virtW, virtH);
            }
            logicalContent.setScaleX(s);
            logicalContent.setScaleY(s);
        };
        outer.widthProperty().addListener((obs, o, n) -> applyScale.run());
        outer.heightProperty().addListener((obs, o, n) -> applyScale.run());
        return outer;
    }

    /**
     * 配置舞台真全屏参数：清空退出白字提示、禁用默认 ESC 退全屏（保护暂停操作）。
     */
    public static void configureStageForFullscreen(Stage stage, boolean enterFullscreen) {
        if (stage == null) {
            return;
        }
        try {
            stage.setFullScreenExitHint("");
            stage.setFullScreenExitKeyCombination(javafx.scene.input.KeyCombination.NO_MATCH);
            if (enterFullscreen) {
                stage.setFullScreen(true);
            }
        } catch (Throwable ex) {
            LOGGER.log(Level.FINE, "当前环境跳过真全屏参数设置", ex);
        }
    }

    /**
     * 切换全屏 / 1280×720 居中窗口模式。
     */
    public static void toggleFullscreen(Stage stage) {
        if (stage == null) {
            return;
        }
        boolean next = !stage.isFullScreen();
        stage.setFullScreen(next);
        if (!next) {
            double h = stage.getStyle() == StageStyle.UNDECORATED
                    ? (LOGICAL_HEIGHT + DarkWindowChrome.TITLE_BAR_HEIGHT)
                    : LOGICAL_HEIGHT;
            stage.setWidth(LOGICAL_WIDTH);
            stage.setHeight(h);
            stage.centerOnScreen();
        }
    }

    /**
     * 在 Scene 上幂等安装全局 {@code F11} / {@code Alt+Enter} 全屏切换热键。
     */
    public static void installFullscreenHotkeys(Scene scene, Stage stage) {
        if (scene == null || stage == null || Boolean.TRUE.equals(scene.getProperties().get(INSTALLED_KEY))) {
            return;
        }
        scene.getProperties().put(INSTALLED_KEY, Boolean.TRUE);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            KeyCode code = event.getCode();
            if (code == KeyCode.F11 || (code == KeyCode.ENTER && event.isAltDown())) {
                event.consume();
                toggleFullscreen(stage);
            }
        });
    }
}
