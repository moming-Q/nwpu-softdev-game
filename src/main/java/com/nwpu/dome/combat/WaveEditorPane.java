package com.nwpu.dome.system;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.ConfigRepository.LevelDef;
import com.nwpu.dome.api.ConfigRepository.WaveDef;
import com.nwpu.dome.api.ConfigRepository.WaveEnemyDef;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * M3 波次编辑器。编辑结果保存在本界面的内存模型中，可校验并导出 CSV。
 * ConfigRepository 是冻结接口，因此本类不会伪装成数据库持久化编辑器。
 */
public final class WaveEditorPane extends BorderPane {
    private final ConfigRepository repository;
    private final List<Integer> enemyIds;
    private final ComboBox<LevelDef> levelBox = new ComboBox<>();
    private final TableView<WaveDef> waveTable = new TableView<>();
    private final ObservableList<WaveDef> waves = FXCollections.observableArrayList();
    private final Label status = new Label("编辑结果暂存在当前窗口；可导出 CSV。数据库保存需后续接入管理服务。");
    private List<LevelDef> levels;
    private final Map<Integer, List<WaveDef>> editedWavesByLevel = new HashMap<>();
    private int nextGeneratedWaveId;

    public WaveEditorPane(ConfigRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.enemyIds = repository.loadEnemies().stream().map(ConfigRepository.EnemyDef::id).toList();
        this.levels = new ArrayList<>(Objects.requireNonNull(repository.loadLevels(), "levels"));
        this.nextGeneratedWaveId = levels.stream().filter(Objects::nonNull)
                .flatMap(level -> level.waves() == null ? java.util.stream.Stream.empty() : level.waves().stream())
                .mapToInt(WaveDef::id).max().orElse(0) + 1;
        if (levels.isEmpty()) throw new IllegalArgumentException("关卡配置不能为空");
        buildUi();
        levelBox.setItems(FXCollections.observableArrayList(levels));
        levelBox.getSelectionModel().selectFirst();
        loadSelectedLevel();
    }

    private void buildUi() {
        setPadding(new Insets(16));
        Label heading = new Label("M3 波次配置编辑器");
        heading.setStyle("-fx-font-size: 20px; -fx-font-weight: bold;");
        HBox selector = new HBox(10, new Label("选择关卡："), levelBox);
        VBox header = new VBox(10, heading, selector);
        setTop(header);

        waveTable.setItems(waves);
        TableColumn<WaveDef, String> enemiesColumn = new TableColumn<>("敌人配置");
        enemiesColumn.setPrefWidth(420);
        enemiesColumn.setCellValueFactory(data ->
                new javafx.beans.property.SimpleStringProperty(formatEnemies(data.getValue().enemies())));
        waveTable.getColumns().setAll(
                column("波次序号", "seq", 90),
                column("开始时间（秒）", "startTimeSeconds", 140),
                enemiesColumn);
        VBox.setVgrow(waveTable, Priority.ALWAYS);
        setCenter(waveTable);

        Button add = new Button("新增波次");
        Button edit = new Button("编辑选中波次");
        Button remove = new Button("删除波次");
        Button export = new Button("导出 CSV");
        edit.disableProperty().bind(waveTable.getSelectionModel().selectedItemProperty().isNull());
        remove.disableProperty().bind(waveTable.getSelectionModel().selectedItemProperty().isNull());
        add.setOnAction(e -> editWave(null));
        edit.setOnAction(e -> editWave(waveTable.getSelectionModel().getSelectedItem()));
        remove.setOnAction(e -> removeSelectedWave());
        export.setOnAction(e -> exportWithChooser());
        HBox actions = new HBox(8, add, edit, remove, export);
        VBox footer = new VBox(8, actions, status);
        footer.setPadding(new Insets(12, 0, 0, 0));
        setBottom(footer);
        levelBox.setOnAction(e -> loadSelectedLevel());
    }

    private javafx.scene.control.TableColumn<WaveDef, String> column(String title, String property, double width) {
        javafx.scene.control.TableColumn<WaveDef, String> col = new javafx.scene.control.TableColumn<>(title);
        col.setPrefWidth(width);
        col.setCellValueFactory(data -> {
            WaveDef wave = data.getValue();
            return new javafx.beans.property.SimpleStringProperty(switch (property) {
                case "seq" -> Integer.toString(wave.seq());
                case "startTimeSeconds" -> String.format(Locale.ROOT, "%.2f", wave.startTimeSeconds());
                default -> "";
            });
        });
        return col;
    }

    private void loadSelectedLevel() {
        LevelDef selected = levelBox.getValue();
        if (selected == null) {
            waves.clear();
            return;
        }
        List<WaveDef> current = editedWavesByLevel.getOrDefault(selected.id(),
                selected.waves() == null ? List.of() : selected.waves());
        waves.setAll(current.stream().sorted(Comparator.comparingInt(WaveDef::seq)).toList());
    }

    private void editWave(WaveDef existing) {
        LevelDef level = levelBox.getValue();
        if (level == null) return;
        TextField seq = new TextField(Integer.toString(existing == null ? nextSequence() : existing.seq()));
        TextField start = new TextField(existing == null ? "0" : Double.toString(existing.startTimeSeconds()));
        TextArea groups = new TextArea(existing == null ? "1,5,1.5" : toGroupText(existing.enemies()));
        groups.setPromptText("每行一组：敌人ID,数量,生成间隔秒数，例如 1,6,1.5");
        groups.setPrefRowCount(7);
        GridPane form = new GridPane();
        form.setHgap(10); form.setVgap(10);
        form.addRow(0, new Label("波次序号"), seq);
        form.addRow(1, new Label("开始时间（秒）"), start);
        form.add(new Label("敌人组配置"), 0, 2); form.add(groups, 1, 2);
        Dialog<WaveDef> dialog = new Dialog<>();
        dialog.setTitle(existing == null ? "新增波次" : "编辑波次");
        Window owner = getScene() == null ? null : getScene().getWindow();
        if (owner != null) dialog.initOwner(owner);
        dialog.getDialogPane().setContent(form);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.setResultConverter(button -> {
            if (button != ButtonType.OK) return null;
            try {
                int waveSeq = Integer.parseInt(seq.getText().trim());
                double startSeconds = Double.parseDouble(start.getText().trim());
                List<WaveEnemyDef> enemyDefs = parseGroups(groups.getText());
                return new WaveDef(existing == null ? nextGeneratedWaveId++ : existing.id(), level.id(), waveSeq, startSeconds, enemyDefs);
            } catch (RuntimeException ex) {
                showError("波次配置无效", ex.getMessage());
                return null;
            }
        });
        dialog.showAndWait().ifPresent(candidate -> {
            List<WaveDef> proposed = new ArrayList<>(waves);
            if (existing != null) proposed.remove(existing);
            proposed.add(candidate);
            try {
                validateWaves(proposed, Set.copyOf(enemyIds));
                waves.setAll(proposed.stream().sorted(Comparator.comparingInt(WaveDef::seq)).toList());
                editedWavesByLevel.put(level.id(), List.copyOf(waves));
                status.setText("波次已更新到当前编辑会话，尚未写入数据库。");
            } catch (IllegalArgumentException ex) {
                showError("波次校验失败", ex.getMessage());
            }
        });
    }

    private void removeSelectedWave() {
        WaveDef selected = waveTable.getSelectionModel().getSelectedItem();
        if (selected == null) return;
        waves.remove(selected);
        LevelDef level = levelBox.getValue();
        if (level != null) editedWavesByLevel.put(level.id(), List.copyOf(waves));
        status.setText("已删除选中波次（仅当前编辑会话）。");
    }

    private void exportWithChooser() {
        LevelDef selected = levelBox.getValue();
        if (selected == null) return;
        try {
            validateWaves(waves, Set.copyOf(enemyIds));
            FileChooser chooser = new FileChooser();
            chooser.setTitle("导出波次配置 CSV");
            chooser.setInitialFileName("level-" + selected.id() + "-waves.csv");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV 文件", "*.csv"));
            Window owner = getScene() == null ? null : getScene().getWindow();
            java.io.File file = chooser.showSaveDialog(owner);
            if (file == null) return;
            writeCsv(selected, waves, file.toPath());
            status.setText("CSV 已导出：" + file.getAbsolutePath());
        } catch (Exception ex) {
            showError("导出失败", ex.getMessage());
        }
    }

    public static void validateWaves(List<WaveDef> waves, Set<Integer> knownEnemyIds) {
        Objects.requireNonNull(waves, "waves");
        Objects.requireNonNull(knownEnemyIds, "knownEnemyIds");
        if (waves.isEmpty()) throw new IllegalArgumentException("至少需要配置一个波次");
        Set<Integer> seqs = new HashSet<>();
        for (WaveDef wave : waves) {
            if (wave == null) throw new IllegalArgumentException("波次不能为空");
            if (wave.id() <= 0 || wave.levelId() <= 0) throw new IllegalArgumentException("波次ID和关卡ID必须为正数");
            if (wave.seq() <= 0 || !seqs.add(wave.seq())) throw new IllegalArgumentException("波次序号必须为正数且不能重复");
            if (!Double.isFinite(wave.startTimeSeconds()) || wave.startTimeSeconds() < 0) throw new IllegalArgumentException("波次开始时间必须是非负有限数");
            if (wave.enemies() == null || wave.enemies().isEmpty()) throw new IllegalArgumentException("每个波次至少需要一组敌人");
            for (WaveEnemyDef enemy : wave.enemies()) {
                if (enemy == null) throw new IllegalArgumentException("敌人组不能为空");
                if (!knownEnemyIds.contains(enemy.enemyId())) throw new IllegalArgumentException("未知敌人ID：" + enemy.enemyId());
                if (enemy.quantity() <= 0) throw new IllegalArgumentException("敌人数量必须大于0");
                if (!Double.isFinite(enemy.spawnIntervalSeconds()) || enemy.spawnIntervalSeconds() < 0) throw new IllegalArgumentException("生成间隔必须是非负有限数");
            }
        }
    }

    public static void writeCsv(LevelDef level, List<WaveDef> waves, Path output) throws IOException {
        Objects.requireNonNull(level, "level"); Objects.requireNonNull(output, "output");
        validateWaves(waves, waves.stream().flatMap(w -> w.enemies().stream())
                .map(WaveEnemyDef::enemyId).collect(Collectors.toSet()));
        StringBuilder csv = new StringBuilder("level_id,level_name,wave_id,seq,start_time_seconds,enemy_id,quantity,spawn_interval_seconds\n");
        for (WaveDef wave : waves.stream().sorted(Comparator.comparingInt(WaveDef::seq)).toList()) {
            for (WaveEnemyDef enemy : wave.enemies()) {
                csv.append(level.id()).append(',').append(csvCell(level.name())).append(',')
                        .append(wave.id()).append(',').append(wave.seq()).append(',')
                        .append(String.format(Locale.ROOT, "%.3f", wave.startTimeSeconds())).append(',')
                        .append(enemy.enemyId()).append(',').append(enemy.quantity()).append(',')
                        .append(String.format(Locale.ROOT, "%.3f", enemy.spawnIntervalSeconds())).append('\n');
            }
        }
        Files.writeString(output, csv, StandardCharsets.UTF_8);
    }

    private static String csvCell(String value) {
        String text = value == null ? "" : value;
        return '"' + text.replace("\"", "\"\"") + '"';
    }

    private List<WaveEnemyDef> parseGroups(String text) {
        List<WaveEnemyDef> result = new ArrayList<>();
        for (String line : text.split("\\R")) {
            if (line.isBlank()) continue;
            String[] parts = line.split(",");
            if (parts.length != 3) throw new IllegalArgumentException("敌人组格式错误，应为：敌人ID,数量,生成间隔");
            result.add(new WaveEnemyDef(Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim()), Double.parseDouble(parts[2].trim())));
        }
        return result;
    }

    private int nextSequence() { return waves.stream().mapToInt(WaveDef::seq).max().orElse(0) + 1; }
    private static String toGroupText(List<WaveEnemyDef> enemies) {
        return enemies.stream().map(e -> e.enemyId() + "," + e.quantity() + "," + e.spawnIntervalSeconds()).collect(Collectors.joining("\n"));
    }
    private static String formatEnemies(List<WaveEnemyDef> enemies) {
        if (enemies == null) return "";
        return enemies.stream().map(e -> "敌人" + e.enemyId() + " × " + e.quantity() + "（" + e.spawnIntervalSeconds() + "秒）").collect(Collectors.joining("；"));
    }
    private void showError(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title); alert.setHeaderText(null); alert.setContentText(message == null ? "未知错误" : message);
        Window owner = getScene() == null ? null : getScene().getWindow();
        if (owner != null) alert.initOwner(owner);
        alert.showAndWait();
    }
}
