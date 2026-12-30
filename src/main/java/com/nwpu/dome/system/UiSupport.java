package com.nwpu.dome.system;

import com.nwpu.dome.api.MatchResult;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.AudioEngine;
import javafx.animation.Interpolator;
import javafx.animation.ScaleTransition;
import javafx.animation.TranslateTransition;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.image.Image;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.Window;
import javafx.util.Duration;

import java.io.InputStream;
import java.net.URL;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * M4 界面公共小工具：统一弹窗、表格列、顶部导航、格式化与 CSS 装载。
 */
final class UiSupport {

    private static final Logger LOGGER = Logger.getLogger(UiSupport.class.getName());
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final Map<String, Image> UI_IMAGE_CACHE = java.util.Collections.synchronizedMap(new HashMap<>());
    private static volatile AudioEngine sharedUiAudio;

    private UiSupport() {
    }

    /** 绑定全局共享音频引擎以驱动全界面按钮悬停与点击微音效。 */
    static void bindUiAudio(AudioEngine audioEngine) {
        sharedUiAudio = audioEngine;
    }

    /** 供后台守护预加载线程提前缓存 Flow UI 与星盘贴图（纯 Image IO，不触碰 UI 节点）。 */
    static void preloadFlowUiImages() {
        for (String key : AssetManager.KNOWN_FLOW_UI_KEYS) {
            tryLoadUiImage(key);
        }
        tryLoadUiImage(AssetManager.UI_SPLASH_ASTROLABE_INNER);
        tryLoadUiImage(AssetManager.UI_SPLASH_ASTROLABE_OUTER);
    }

    /** 安全加载 Flow UI 热插拔贴图（有图缓存返回，无图或无头环境静默返回 null）。 */
    static Image tryLoadUiImage(String assetKey) {
        if (assetKey == null || assetKey.isBlank()) {
            return null;
        }
        if (UI_IMAGE_CACHE.containsKey(assetKey)) {
            return UI_IMAGE_CACHE.get(assetKey);
        }
        try (InputStream in = UiSupport.class.getResourceAsStream("/assets/" + assetKey)) {
            if (in == null) {
                UI_IMAGE_CACHE.put(assetKey, null);
                return null;
            }
            Image img = new Image(in);
            UI_IMAGE_CACHE.put(assetKey, img.isError() ? null : img);
            return UI_IMAGE_CACHE.get(assetKey);
        } catch (Throwable ex) {
            LOGGER.log(Level.FINE, "加载 UI 热插拔贴图失败，自动回落 CSS/矢量样式: " + assetKey, ex);
            UI_IMAGE_CACHE.put(assetKey, null);
            return null;
        }
    }

    /**
     * 为任意按钮/切换卡注入纯 {@link ScaleTransition}/{@link TranslateTransition} 三态物理微动效
     * （严禁 {@code setEffect}）：悬停轻浮 -2px（主菜单平滑右移 +6px），按下微缩 0.97 + 下沉 +1.5px。
     */
    static void enhanceInteractiveButton(ButtonBase button, boolean menuSlideRight) {
        if (button == null || Boolean.TRUE.equals(button.getProperties().get("dome.fx.bound"))) {
            return;
        }
        button.getProperties().put("dome.fx.bound", Boolean.TRUE);
        button.setOnMouseEntered(e -> {
            if (button.isDisabled()) {
                return;
            }
            if (sharedUiAudio != null) {
                sharedUiAudio.playUiHoverSfx();
            }
            TranslateTransition tt = new TranslateTransition(Duration.millis(110), button);
            if (menuSlideRight) {
                tt.setToX(6.0);
                tt.setToY(0.0);
            } else {
                tt.setToX(0.0);
                tt.setToY(-2.0);
            }
            tt.setInterpolator(Interpolator.EASE_OUT);
            playSafe(tt);
        });
        button.setOnMouseExited(e -> {
            TranslateTransition tt = new TranslateTransition(Duration.millis(110), button);
            tt.setToX(0.0);
            tt.setToY(0.0);
            tt.setInterpolator(Interpolator.EASE_OUT);
            playSafe(tt);
            ScaleTransition st = new ScaleTransition(Duration.millis(100), button);
            st.setToX(1.0);
            st.setToY(1.0);
            playSafe(st);
        });
        button.setOnMousePressed(e -> {
            if (button.isDisabled()) {
                return;
            }
            if (sharedUiAudio != null) {
                sharedUiAudio.playUiClickSfx();
            }
            ScaleTransition st = new ScaleTransition(Duration.millis(80), button);
            st.setToX(0.97);
            st.setToY(0.97);
            playSafe(st);
            TranslateTransition tt = new TranslateTransition(Duration.millis(80), button);
            tt.setToY(1.5);
            playSafe(tt);
        });
        button.setOnMouseReleased(e -> {
            ScaleTransition st = new ScaleTransition(Duration.millis(100), button);
            st.setToX(1.0);
            st.setToY(1.0);
            st.setInterpolator(Interpolator.EASE_OUT);
            playSafe(st);
            TranslateTransition tt = new TranslateTransition(Duration.millis(100), button);
            if (button.isHover()) {
                tt.setToX(menuSlideRight ? 6.0 : 0.0);
                tt.setToY(menuSlideRight ? 0.0 : -2.0);
            } else {
                tt.setToX(0.0);
                tt.setToY(0.0);
            }
            playSafe(tt);
        });
    }

    private static void playSafe(javafx.animation.Transition transition) {
        try {
            transition.play();
        } catch (Throwable ex) {
            LOGGER.log(Level.FINE, "无头环境下跳过按钮微动效动画", ex);
        }
    }

    /**
     * 为任意按钮或 {@code ToggleButton} 挂载 9-Slice CSS {@code -fx-border-image-*} 金属铭牌贴图
     * （INLINE 优先级高于 AUTHOR CSS，避免被 {@code system.css} 覆盖，同时含 {@code fill} 完整绘制中心底面）；
     * 无图时静默保持双层 CSS 回落。
     */
    private static void applyPlateBorder(ButtonBase button,
                                         String assetKey,
                                         double sliceFracX,
                                         double sliceFracY,
                                         double sideWidthPx,
                                         double railHeightPx) {
        if (button == null || tryLoadUiImage(assetKey) == null) {
            return;
        }
        URL url = UiSupport.class.getResource("/assets/" + assetKey);
        if (url == null) {
            return;
        }
        if (!button.getStyleClass().contains("m4-plate")) {
            button.getStyleClass().add("m4-plate");
        }
        button.setMinWidth(Region.USE_PREF_SIZE);

        double sxPct = sliceFracX * 100.0;
        double syPct = sliceFracY * 100.0;
        String inlineStyle = String.format(Locale.ROOT,
                "-fx-background-color: transparent; "
                        + "-fx-border-color: transparent; "
                        + "-fx-border-image-source: url(\"%s\"); "
                        + "-fx-border-image-slice: %.2f%% %.2f%% %.2f%% %.2f%% fill; "
                        + "-fx-border-image-width: %.1fpx %.1fpx %.1fpx %.1fpx; "
                        + "-fx-border-image-insets: 0; "
                        + "-fx-border-image-repeat: stretch;",
                url.toExternalForm(),
                syPct, sxPct, syPct, sxPct,
                railHeightPx, sideWidthPx, railHeightPx, sideWidthPx);
        button.setStyle(inlineStyle);
    }

    static void applyPrimaryPlate(ButtonBase button, double sideWidthPx, double railHeightPx) {
        applyPlateBorder(button, AssetManager.UI_BTN_PRIMARY_PLATE, 0.22, 0.18, sideWidthPx, railHeightPx);
    }

    static void applySecondaryPlate(ButtonBase button, double sideWidthPx, double railHeightPx) {
        applyPlateBorder(button, AssetManager.UI_BTN_SECONDARY_PLATE, 0.145, 0.15, sideWidthPx, railHeightPx);
    }

    /** 在保留既有内联 9-Slice 边框贴图的前提下安全追加内联样式片段。 */
    static void appendInlineStyle(Region node, String extraStyle) {
        if (node == null || extraStyle == null || extraStyle.isBlank()) {
            return;
        }
        String base = node.getStyle();
        if (base == null || base.isBlank()) {
            node.setStyle(extraStyle);
        } else {
            String trimmed = base.trim();
            node.setStyle(trimmed + (trimmed.endsWith(";") ? " " : "; ") + extraStyle);
        }
    }

    static Button primaryButton(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("m4-primary");
        applyPrimaryPlate(button, 30.0, 7.0);
        enhanceInteractiveButton(button, false);
        return button;
    }

    static Button secondaryButton(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("m4-secondary");
        applySecondaryPlate(button, 22.0, 6.0);
        enhanceInteractiveButton(button, false);
        return button;
    }

    static Button dangerButton(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("m4-danger");
        enhanceInteractiveButton(button, false);
        return button;
    }

    static Label title(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("m4-page-title");
        return label;
    }

    static Label sectionTitle(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("m4-section-title");
        return label;
    }

    static Label muted(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("m4-muted");
        label.setWrapText(true);
        return label;
    }

    static Label errorLabel() {
        Label label = new Label();
        label.getStyleClass().add("m4-error");
        label.setWrapText(true);
        return label;
    }

    static String formatIdentity(UserSession session) {
        if (PlaytestMode.isEnabled()) {
            return PlaytestMode.BADGE_TEXT;
        }
        return session == null ? "" : session.username() + " · " + session.roleName();
    }

    static HBox topBar(String pageTitle, UserSession session, String backText, Runnable onBack) {
        Label brand = new Label("地穹之上");
        brand.getStyleClass().add("m4-brand");
        Label separator = muted("·");
        Label title = new Label(pageTitle);
        title.getStyleClass().addAll("m4-section-title", "m4-topbar-title");
        HBox left = new HBox(9, brand, separator, title);
        left.setAlignment(Pos.CENTER_LEFT);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label user = muted(formatIdentity(session));
        HBox right = new HBox(8, user);
        right.setAlignment(Pos.CENTER_RIGHT);
        if (onBack != null) {
            Button back = secondaryButton(backText == null ? "返回" : backText);
            back.setOnAction(event -> onBack.run());
            right.getChildren().add(back);
        }
        HBox bar = new HBox(12, left, spacer, right);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("m4-topbar");
        return bar;
    }

    static <T> TableColumn<T, String> textColumn(String title, Function<T, String> value, double width) {
        TableColumn<T, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new javafx.beans.property.ReadOnlyStringWrapper(value.apply(cell.getValue())));
        column.setPrefWidth(width);
        return column;
    }

    static void configureTable(TableView<?> table) {
        table.getStyleClass().add("m4-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("暂无数据"));
    }

    static void applyDialogStyle(Dialog<?> dialog) {
        DialogPane pane = dialog.getDialogPane();
        pane.getStyleClass().add("m4-dialog");
        String css = UiSupport.class.getResource("/com/nwpu/dome/system/system.css") == null
                ? null : UiSupport.class.getResource("/com/nwpu/dome/system/system.css").toExternalForm();
        if (css != null && !pane.getStylesheets().contains(css)) {
            pane.getStylesheets().add(css);
        }
        String theme = UiSupport.class.getResource("/css/theme.css") == null
                ? null : UiSupport.class.getResource("/css/theme.css").toExternalForm();
        if (theme != null && !pane.getStylesheets().contains(theme)) {
            pane.getStylesheets().add(theme);
        }
    }

    static void error(Window owner, String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message == null || message.isBlank() ? "操作失败" : friendlyError(message));
        styleAlert(alert);
        alert.showAndWait();
    }

    static void info(Window owner, String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        styleAlert(alert);
        alert.showAndWait();
    }

    static boolean confirm(Window owner, String title, String message) {
        ButtonType confirm = new ButtonType("确认", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, confirm, cancel);
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.setTitle(title);
        alert.setHeaderText(null);
        styleAlert(alert);
        Optional<ButtonType> result = alert.showAndWait();
        return result.isPresent() && result.get() == confirm;
    }

    private static void styleAlert(Alert alert) {
        alert.getDialogPane().getStyleClass().add("m4-dialog");
        String css = UiSupport.class.getResource("/com/nwpu/dome/system/system.css") == null
                ? null : UiSupport.class.getResource("/com/nwpu/dome/system/system.css").toExternalForm();
        if (css != null) {
            alert.getDialogPane().getStylesheets().add(css);
        }
    }

    private static String friendlyError(String message) {
        if (message.contains("UNIQUE constraint failed")) {
            return "名称已存在，请修改后重试";
        }
        if (message.contains("FOREIGN KEY constraint failed")) {
            return "该记录被其他数据引用，无法删除或修改";
        }
        return message;
    }

    static String formatDuration(double seconds) {
        int total = (int) Math.round(Math.max(0, seconds));
        return String.format(Locale.ROOT, "%02d:%02d", total / 60, total % 60);
    }

    static String formatPercent(double ratio) {
        return String.format(Locale.ROOT, "%.1f%%", Math.max(0, ratio) * 100.0);
    }

    static String endingName(String branch) {
        if (branch == null) {
            return "未达成结局";
        }
        return switch (branch) {
            case "PURIFY_DAWN" -> "白垩黎明";
            case "SYMBIOSIS_GATE" -> "苔庭开门";
            case "BALANCED_RETURN" -> "归穹平衡";
            case "DEFEAT" -> "落灰失守";
            default -> branch;
        };
    }

    static String endingName(MatchResult.EndingBranch branch) {
        return branch == null ? "未达成结局" : endingName(branch.name());
    }

    static String endingDescription(MatchResult.EndingBranch branch) {
        if (branch == null) {
            return "这一局没有留下可识别的结局记录。";
        }
        return switch (branch) {
            case PURIFY_DAWN -> "净化矩阵低鸣着越过阈值，灰雾在晨光中褪成白色。地穹的灯仍亮着，但地表失去了它原本的邻居。";
            case SYMBIOSIS_GATE -> "菌丝替城门让出一条路。地穹重新呼吸，代价是旧秩序在绿潮里缓慢溶解。";
            case BALANCED_RETURN -> "白垩与苔庭同时停火。你既没有夺回地表，也没有把它交还给任何一方，而是让人类第一次成为邻居。";
            case DEFEAT -> "信标熄灭，归途被迫延后。记录已经保存，下一次选择仍可改变落灰原的风向。";
        };
    }

    static String timestamp(String raw) {
        if (raw == null || raw.isBlank()) {
            return "—";
        }
        try {
            LocalDateTime time = LocalDateTime.parse(raw.trim().replace(' ', 'T'));
            return TIME_FORMAT.format(time);
        } catch (RuntimeException ex) {
            return raw;
        }
    }

}
