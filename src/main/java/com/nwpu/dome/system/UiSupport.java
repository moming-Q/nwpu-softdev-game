package com.nwpu.dome.system;

import com.nwpu.dome.api.MatchResult;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.Window;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

/**
 * M4 界面公共小工具：统一弹窗、表格列、顶部导航、格式化与 CSS 装载。
 */
final class UiSupport {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private UiSupport() {
    }

    static Button primaryButton(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("m4-primary");
        return button;
    }

    static Button secondaryButton(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("m4-secondary");
        return button;
    }

    static Button dangerButton(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("m4-danger");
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
