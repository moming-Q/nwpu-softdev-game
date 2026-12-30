package com.nwpu.dome.system;

import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.util.List;
import java.util.Objects;

/**
 * 数值配置管理后台：敌人、卡牌、关卡/波次、全局参数 CRUD 与只读操作日志。
 *
 * <p>所有修改由 {@link ConfigAdminService} 校验并在事务中同时写 operation_log；
 * 服务成功后刷新 SQLiteConfigRepository 快照，下一局自动生效。</p>
 */
public final class AdminConfigPane extends BorderPane {

    private final UserSession session;
    private final ConfigAdminService service;
    private final OperationLogDao logDao;

    private final TableView<ConfigAdminService.EnemyRow> enemyTable = new TableView<>();
    private final TableView<ConfigAdminService.CardRow> cardTable = new TableView<>();
    private final TableView<ConfigAdminService.WaveRow> waveTable = new TableView<>();
    private final TableView<ConfigAdminService.WaveEnemyRow> waveEnemyTable = new TableView<>();
    private final TableView<ConfigAdminService.GlobalConfigRow> globalTable = new TableView<>();
    private final TableView<ConfigAdminService.WeaponRow> weaponTable = new TableView<>();
    private final TableView<ConfigAdminService.RecipeRow> recipeTable = new TableView<>();
    private final TableView<OperationLogDao.OperationLogRow> logTable = new TableView<>();

    private final ComboBox<ConfigAdminService.LevelRow> levelCombo = new ComboBox<>();
    private final ComboBox<String> logTableFilter = new ComboBox<>();
    private final Label statusLabel = UiSupport.muted(
            "保存配置与操作日志同事务；提交后刷新内存快照，下一局立即生效。");

    public AdminConfigPane(UserSession session,
                           ConfigAdminService service,
                           OperationLogDao logDao,
                           Runnable onBack) {
        this.session = Objects.requireNonNull(session, "session");
        this.service = Objects.requireNonNull(service, "service");
        this.logDao = Objects.requireNonNull(logDao, "logDao");
        getStyleClass().add("m4-root");
        setTop(UiSupport.topBar("数值配置与操作日志", session, "返回主菜单", onBack));

        TabPane tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getTabs().addAll(
                new Tab("敌人", buildEnemyTab()),
                new Tab("卡牌", buildCardTab()),
                new Tab("关卡与波次", buildWaveTab()),
                new Tab("武器与配方", buildSecondaryTab()),
                new Tab("全局参数", buildGlobalTab()),
                new Tab("操作日志", buildLogTab()));
        VBox body = new VBox(10, tabs, statusLabel);
        VBox.setVgrow(tabs, Priority.ALWAYS);
        body.setPadding(new Insets(20, 28, 18, 28));
        setCenter(body);

        refreshEnemies();
        refreshCards();
        reloadLevels(null);
        refreshWeapons();
        refreshRecipes();
        refreshGlobal();
        refreshLogs();
    }

    // ------------------------------------------------------------------ enemies

    private Node buildEnemyTab() {
        UiSupport.configureTable(enemyTable);
        enemyTable.getColumns().setAll(List.of(
                UiSupport.textColumn("ID", row -> Integer.toString(row.id()), 55),
                UiSupport.textColumn("名称", ConfigAdminService.EnemyRow::name, 130),
                UiSupport.textColumn("生命", row -> Integer.toString(row.hp()), 75),
                UiSupport.textColumn("速度", row -> String.format(java.util.Locale.ROOT, "%.1f", row.speed()), 75),
                UiSupport.textColumn("伤害", row -> Integer.toString(row.damage()), 70),
                UiSupport.textColumn("蓝尘", row -> Integer.toString(row.blueDustReward()), 65),
                UiSupport.textColumn("行为", ConfigAdminService.EnemyRow::behavior, 150),
                UiSupport.textColumn("飞行", row -> row.airborne() ? "是" : "否", 55),
                UiSupport.textColumn("护盾", row -> row.shielded() ? "是" : "否", 55),
                UiSupport.textColumn("Boss", row -> row.boss() ? "是" : "否", 55)
        ));
        Button add = UiSupport.primaryButton("新增");
        Button edit = UiSupport.secondaryButton("编辑");
        Button delete = UiSupport.dangerButton("删除");
        edit.disableProperty().bind(enemyTable.getSelectionModel().selectedItemProperty().isNull());
        delete.disableProperty().bind(enemyTable.getSelectionModel().selectedItemProperty().isNull());
        add.setOnAction(event -> editEnemy(null));
        edit.setOnAction(event -> editEnemy(enemyTable.getSelectionModel().getSelectedItem()));
        delete.setOnAction(event -> deleteEnemy());
        HBox toolbar = toolbar(add, edit, delete);
        VBox.setVgrow(enemyTable, Priority.ALWAYS);
        return new VBox(10, toolbar, enemyTable);
    }

    private void editEnemy(ConfigAdminService.EnemyRow existing) {
        GridPane form = formGrid();
        TextField name = textField(existing == null ? "" : existing.name());
        TextField hp = textField(existing == null ? "60" : Integer.toString(existing.hp()));
        TextField speed = textField(existing == null ? "68" : Double.toString(existing.speed()));
        TextField damage = textField(existing == null ? "6" : Integer.toString(existing.damage()));
        TextField dust = textField(existing == null ? "4" : Integer.toString(existing.blueDustReward()));
        TextField score = textField(existing == null ? "100" : Integer.toString(existing.scoreReward()));
        TextField behavior = textField(existing == null ? "SWARM_DUST" : existing.behavior());
        CheckBox airborne = new CheckBox("飞行");
        CheckBox shielded = new CheckBox("护盾");
        CheckBox boss = new CheckBox("Boss");
        airborne.setSelected(existing != null && existing.airborne());
        shielded.setSelected(existing != null && existing.shielded());
        boss.setSelected(existing != null && existing.boss());
        addField(form, 0, "名称", name);
        addField(form, 1, "最大生命", hp);
        addField(form, 2, "移动速度", speed);
        addField(form, 3, "攻击伤害", damage);
        addField(form, 4, "蓝尘奖励", dust);
        addField(form, 5, "得分奖励", score);
        addField(form, 6, "行为类型", behavior);
        addField(form, 7, "特性", new HBox(14, airborne, shielded, boss));

        boolean saved = showForm(existing == null ? "新增敌人" : "编辑敌人 #" + existing.id(), form, () -> {
            ConfigAdminService.EnemyRow row = new ConfigAdminService.EnemyRow(
                    existing == null ? 0 : existing.id(),
                    name.getText().trim(), parseInt(hp, "最大生命"), parseDouble(speed, "移动速度"),
                    parseInt(damage, "攻击伤害"), parseInt(dust, "蓝尘奖励"), parseInt(score, "得分奖励"),
                    behavior.getText().trim(), airborne.isSelected(), shielded.isSelected(), boss.isSelected());
            service.saveEnemy(session, row);
        });
        if (saved) {
            refreshEnemies();
            statusLabel.setText("敌人配置已保存，下一局读取新快照。");
        }
    }

    private void deleteEnemy() {
        ConfigAdminService.EnemyRow selected = enemyTable.getSelectionModel().getSelectedItem();
        if (selected == null || !UiSupport.confirm(owner(), "删除敌人", "确定删除“" + selected.name() + "”吗？被引用时会被拒绝。")) {
            return;
        }
        try {
            service.deleteEnemy(session, selected.id());
            refreshEnemies();
            statusLabel.setText("敌人配置已删除，下一局读取新快照。");
        } catch (Exception ex) {
            UiSupport.error(owner(), "删除失败", ex.getMessage());
        }
    }

    private void refreshEnemies() {
        try {
            enemyTable.getItems().setAll(service.listEnemies(session));
        } catch (Exception ex) {
            UiSupport.error(owner(), "读取敌人失败", ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ cards

    private Node buildCardTab() {
        UiSupport.configureTable(cardTable);
        cardTable.getColumns().setAll(List.of(
                UiSupport.textColumn("ID", row -> Integer.toString(row.id()), 55),
                UiSupport.textColumn("名称", ConfigAdminService.CardRow::name, 170),
                UiSupport.textColumn("元素", row -> row.element().name(), 125),
                UiSupport.textColumn("阵营", row -> row.faction().name(), 135),
                UiSupport.textColumn("稀有度", row -> Integer.toString(row.rarity()), 60),
                UiSupport.textColumn("等级", row -> Integer.toString(row.level()), 55),
                UiSupport.textColumn("权重", row -> Integer.toString(row.weight()), 60),
                UiSupport.textColumn("效果", ConfigAdminService.CardRow::effectType, 140),
                UiSupport.textColumn("威力", row -> String.format(java.util.Locale.ROOT, "%.1f", row.powerValue()), 70),
                UiSupport.textColumn("持续时间", row -> String.format(java.util.Locale.ROOT, "%.1f", row.durationSeconds()), 80),
                UiSupport.textColumn("灰纹变化", row -> Integer.toString(row.ashMarkDelta()), 80)
        ));
        Button add = UiSupport.primaryButton("新增");
        Button edit = UiSupport.secondaryButton("编辑");
        Button delete = UiSupport.dangerButton("删除");
        edit.disableProperty().bind(cardTable.getSelectionModel().selectedItemProperty().isNull());
        delete.disableProperty().bind(cardTable.getSelectionModel().selectedItemProperty().isNull());
        add.setOnAction(event -> editCard(null));
        edit.setOnAction(event -> editCard(cardTable.getSelectionModel().getSelectedItem()));
        delete.setOnAction(event -> deleteCard());
        VBox.setVgrow(cardTable, Priority.ALWAYS);
        return new VBox(10, toolbar(add, edit, delete), cardTable);
    }

    private void editCard(ConfigAdminService.CardRow existing) {
        GridPane form = formGrid();
        TextField name = textField(existing == null ? "" : existing.name());
        ComboBox<Element> element = new ComboBox<>();
        element.getItems().setAll(Element.values());
        element.setValue(existing == null ? Element.PURIFY_HEAT : existing.element());
        ComboBox<EcologyFaction> faction = new ComboBox<>();
        faction.getItems().setAll(EcologyFaction.values());
        faction.setValue(existing == null ? EcologyFaction.CHALK_PURIFY : existing.faction());
        TextField rarity = textField(existing == null ? "1" : Integer.toString(existing.rarity()));
        TextField level = textField(existing == null ? "1" : Integer.toString(existing.level()));
        TextField weight = textField(existing == null ? "30" : Integer.toString(existing.weight()));
        TextField effect = textField(existing == null ? "AOE_STUN" : existing.effectType());
        TextField power = textField(existing == null ? "10" : Double.toString(existing.powerValue()));
        TextField duration = textField(existing == null ? "1" : Double.toString(existing.durationSeconds()));
        TextField ash = textField(existing == null ? "0" : Integer.toString(existing.ashMarkDelta()));
        addField(form, 0, "名称", name);
        addField(form, 1, "元素", element);
        addField(form, 2, "阵营", faction);
        addField(form, 3, "稀有度（1-3）", rarity);
        addField(form, 4, "等级（1-3）", level);
        addField(form, 5, "抽卡权重", weight);
        addField(form, 6, "效果类型", effect);
        addField(form, 7, "威力", power);
        addField(form, 8, "持续时间（秒）", duration);
        addField(form, 9, "灰纹值变化", ash);

        boolean saved = showForm(existing == null ? "新增卡牌" : "编辑卡牌 #" + existing.id(), form, () -> {
            if (element.getValue() == null || faction.getValue() == null) {
                throw new ConfigValidationException("请选择元素和阵营");
            }
            ConfigAdminService.CardRow row = new ConfigAdminService.CardRow(
                    existing == null ? 0 : existing.id(), name.getText().trim(),
                    element.getValue(), faction.getValue(), parseInt(rarity, "稀有度"),
                    parseInt(level, "等级"), parseInt(weight, "抽卡权重"), effect.getText().trim(),
                    parseDouble(power, "威力"), parseDouble(duration, "持续时间"),
                    parseInt(ash, "灰纹值变化"));
            service.saveCard(session, row);
        });
        if (saved) {
            refreshCards();
            statusLabel.setText("卡牌配置已保存，下一局读取新快照。");
        }
    }

    private void deleteCard() {
        ConfigAdminService.CardRow selected = cardTable.getSelectionModel().getSelectedItem();
        if (selected == null || !UiSupport.confirm(owner(), "删除卡牌", "确定删除“" + selected.name() + "”吗？")) {
            return;
        }
        try {
            service.deleteCard(session, selected.id());
            refreshCards();
            statusLabel.setText("卡牌配置已删除，下一局读取新快照。");
        } catch (Exception ex) {
            UiSupport.error(owner(), "删除失败", ex.getMessage());
        }
    }

    private void refreshCards() {
        try {
            cardTable.getItems().setAll(service.listCards(session));
        } catch (Exception ex) {
            UiSupport.error(owner(), "读取卡牌失败", ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ levels & waves

    private Node buildWaveTab() {
        levelCombo.setPrefWidth(270);
        levelCombo.setConverter(new StringConverter<>() {
            @Override
            public String toString(ConfigAdminService.LevelRow level) {
                return level == null ? "" : level.id() + " · " + level.name();
            }

            @Override
            public ConfigAdminService.LevelRow fromString(String string) {
                return null;
            }
        });
        Button addLevel = UiSupport.primaryButton("新增关卡");
        Button editLevel = UiSupport.secondaryButton("编辑关卡");
        Button deleteLevel = UiSupport.dangerButton("删除关卡");
        editLevel.disableProperty().bind(levelCombo.getSelectionModel().selectedItemProperty().isNull());
        deleteLevel.disableProperty().bind(levelCombo.getSelectionModel().selectedItemProperty().isNull());
        addLevel.setOnAction(event -> editLevel(null));
        editLevel.setOnAction(event -> editLevel(levelCombo.getValue()));
        deleteLevel.setOnAction(event -> deleteLevel());
        HBox levelBar = toolbar(UiSupport.muted("关卡"), levelCombo, addLevel, editLevel, deleteLevel);

        UiSupport.configureTable(waveTable);
        waveTable.getColumns().setAll(List.of(
                UiSupport.textColumn("ID", row -> Integer.toString(row.id()), 60),
                UiSupport.textColumn("序号", row -> Integer.toString(row.seq()), 60),
                UiSupport.textColumn("开始时间", row -> String.format(java.util.Locale.ROOT, "%.1f", row.startTimeSeconds()), 100)
        ));
        Button addWave = UiSupport.primaryButton("新增波次");
        Button editWave = UiSupport.secondaryButton("编辑波次");
        Button deleteWave = UiSupport.dangerButton("删除波次");
        editWave.disableProperty().bind(waveTable.getSelectionModel().selectedItemProperty().isNull());
        deleteWave.disableProperty().bind(waveTable.getSelectionModel().selectedItemProperty().isNull());
        addWave.disableProperty().bind(levelCombo.getSelectionModel().selectedItemProperty().isNull());
        addWave.setOnAction(event -> editWave(null));
        editWave.setOnAction(event -> editWave(waveTable.getSelectionModel().getSelectedItem()));
        deleteWave.setOnAction(event -> deleteWave());
        VBox waveBox = new VBox(10, toolbar(addWave, editWave, deleteWave), waveTable);
        VBox.setVgrow(waveTable, Priority.ALWAYS);

        UiSupport.configureTable(waveEnemyTable);
        waveEnemyTable.getColumns().setAll(List.of(
                UiSupport.textColumn("ID", row -> Integer.toString(row.id()), 55),
                UiSupport.textColumn("敌人ID", row -> Integer.toString(row.enemyId()), 70),
                UiSupport.textColumn("数量", row -> Integer.toString(row.quantity()), 65),
                UiSupport.textColumn("生成间隔", row -> String.format(java.util.Locale.ROOT, "%.1f", row.spawnIntervalSeconds()), 85)
        ));
        Button addWaveEnemy = UiSupport.primaryButton("新增敌人");
        Button editWaveEnemy = UiSupport.secondaryButton("编辑敌人");
        Button deleteWaveEnemy = UiSupport.dangerButton("删除敌人");
        editWaveEnemy.disableProperty().bind(waveEnemyTable.getSelectionModel().selectedItemProperty().isNull());
        deleteWaveEnemy.disableProperty().bind(waveEnemyTable.getSelectionModel().selectedItemProperty().isNull());
        addWaveEnemy.disableProperty().bind(waveTable.getSelectionModel().selectedItemProperty().isNull());
        addWaveEnemy.setOnAction(event -> editWaveEnemy(null));
        editWaveEnemy.setOnAction(event -> editWaveEnemy(waveEnemyTable.getSelectionModel().getSelectedItem()));
        deleteWaveEnemy.setOnAction(event -> deleteWaveEnemy());
        VBox enemyBox = new VBox(10, toolbar(addWaveEnemy, editWaveEnemy, deleteWaveEnemy), waveEnemyTable);
        VBox.setVgrow(waveEnemyTable, Priority.ALWAYS);

        HBox editors = new HBox(14, waveBox, enemyBox);
        HBox.setHgrow(waveBox, Priority.ALWAYS);
        HBox.setHgrow(enemyBox, Priority.ALWAYS);

        levelCombo.getSelectionModel().selectedItemProperty().addListener((obs, old, level) -> refreshWaves());
        waveTable.getSelectionModel().selectedItemProperty().addListener((obs, old, wave) -> refreshWaveEnemies());

        VBox root = new VBox(12, levelBar, editors);
        VBox.setVgrow(editors, Priority.ALWAYS);
        return root;
    }

    private void reloadLevels(Integer preferredId) {
        try {
            List<ConfigAdminService.LevelRow> levels = service.listLevels(session);
            levelCombo.getItems().setAll(levels);
            if (levels.isEmpty()) {
                waveTable.getItems().clear();
                waveEnemyTable.getItems().clear();
                return;
            }
            ConfigAdminService.LevelRow target = levels.stream()
                    .filter(level -> preferredId != null && level.id() == preferredId)
                    .findFirst().orElse(levels.getFirst());
            levelCombo.getSelectionModel().select(target);
            refreshWaves();
        } catch (Exception ex) {
            UiSupport.error(owner(), "读取关卡失败", ex.getMessage());
        }
    }

    private void refreshWaves() {
        ConfigAdminService.LevelRow level = levelCombo.getValue();
        if (level == null) {
            waveTable.getItems().clear();
            return;
        }
        try {
            waveTable.getItems().setAll(service.listWaves(session, level.id()));
            waveEnemyTable.getItems().clear();
        } catch (Exception ex) {
            UiSupport.error(owner(), "读取波次失败", ex.getMessage());
        }
    }

    private void refreshWaveEnemies() {
        ConfigAdminService.WaveRow wave = waveTable.getSelectionModel().getSelectedItem();
        if (wave == null) {
            waveEnemyTable.getItems().clear();
            return;
        }
        try {
            waveEnemyTable.getItems().setAll(service.listWaveEnemies(session, wave.id()));
        } catch (Exception ex) {
            UiSupport.error(owner(), "读取波次敌人失败", ex.getMessage());
        }
    }

    private void editLevel(ConfigAdminService.LevelRow existing) {
        GridPane form = formGrid();
        TextField name = textField(existing == null ? "" : existing.name());
        TextField chapter = textField(existing == null ? "第一章：落灰原" : existing.chapterName());
        TextField hp = textField(existing == null ? "100" : Integer.toString(existing.beaconHp()));
        TextField dust = textField(existing == null ? "36" : Integer.toString(existing.initialBlueDust()));
        addField(form, 0, "关卡名称", name);
        addField(form, 1, "章节名称", chapter);
        addField(form, 2, "信标生命", hp);
        addField(form, 3, "初始蓝尘", dust);

        boolean saved = showForm(existing == null ? "新增关卡" : "编辑关卡 #" + existing.id(), form, () -> {
            service.saveLevel(session, new ConfigAdminService.LevelRow(
                    existing == null ? 0 : existing.id(), name.getText().trim(), chapter.getText().trim(),
                    parseInt(hp, "信标生命"), parseInt(dust, "初始蓝尘")));
        });
        if (saved) {
            reloadLevels(existing == null ? null : existing.id());
            statusLabel.setText("关卡配置已保存，下一局读取新快照。");
        }
    }

    private void deleteLevel() {
        ConfigAdminService.LevelRow level = levelCombo.getValue();
        if (level == null || !UiSupport.confirm(owner(), "删除关卡", "确定删除“" + level.name() + "”？其波次将级联删除。")) {
            return;
        }
        try {
            service.deleteLevel(session, level.id());
            reloadLevels(null);
            statusLabel.setText("关卡配置已删除。");
        } catch (Exception ex) {
            UiSupport.error(owner(), "删除失败", ex.getMessage());
        }
    }

    private void editWave(ConfigAdminService.WaveRow existing) {
        ConfigAdminService.LevelRow level = levelCombo.getValue();
        if (level == null) {
            UiSupport.error(owner(), "无法保存", "请先选择关卡");
            return;
        }
        GridPane form = formGrid();
        TextField seq = textField(existing == null ? "1" : Integer.toString(existing.seq()));
        TextField start = textField(existing == null ? "2.0" : Double.toString(existing.startTimeSeconds()));
        addField(form, 0, "波次序号", seq);
        addField(form, 1, "开始时间（秒）", start);
        boolean saved = showForm(existing == null ? "新增波次" : "编辑波次 #" + existing.id(), form, () -> {
            service.saveWave(session, new ConfigAdminService.WaveRow(
                    existing == null ? 0 : existing.id(), level.id(),
                    parseInt(seq, "波次序号"), parseDouble(start, "开始时间")));
        });
        if (saved) {
            refreshWaves();
            statusLabel.setText("波次配置已保存。");
        }
    }

    private void deleteWave() {
        ConfigAdminService.WaveRow wave = waveTable.getSelectionModel().getSelectedItem();
        if (wave == null || !UiSupport.confirm(owner(), "删除波次", "确定删除波次 " + wave.seq() + " 吗？")) {
            return;
        }
        try {
            service.deleteWave(session, wave.id());
            refreshWaves();
            statusLabel.setText("波次已删除。");
        } catch (Exception ex) {
            UiSupport.error(owner(), "删除失败", ex.getMessage());
        }
    }

    private void editWaveEnemy(ConfigAdminService.WaveEnemyRow existing) {
        ConfigAdminService.WaveRow wave = waveTable.getSelectionModel().getSelectedItem();
        if (wave == null) {
            UiSupport.error(owner(), "无法保存", "请先选择一个波次");
            return;
        }
        List<ConfigAdminService.EnemyRow> enemies;
        try {
            enemies = service.listEnemies(session);
        } catch (Exception ex) {
            UiSupport.error(owner(), "读取敌人失败", ex.getMessage());
            return;
        }
        ComboBox<ConfigAdminService.EnemyRow> enemyCombo = new ComboBox<>();
        enemyCombo.getItems().setAll(enemies);
        enemyCombo.setConverter(new StringConverter<>() {
            @Override
            public String toString(ConfigAdminService.EnemyRow enemy) {
                return enemy == null ? "" : enemy.id() + " · " + enemy.name();
            }

            @Override
            public ConfigAdminService.EnemyRow fromString(String string) {
                return null;
            }
        });
        if (existing == null) {
            enemyCombo.getSelectionModel().selectFirst();
        } else {
            enemies.stream().filter(enemy -> enemy.id() == existing.enemyId()).findFirst()
                    .ifPresent(enemyCombo::setValue);
        }
        GridPane form = formGrid();
        TextField quantity = textField(existing == null ? "1" : Integer.toString(existing.quantity()));
        TextField interval = textField(existing == null ? "0.0" : Double.toString(existing.spawnIntervalSeconds()));
        addField(form, 0, "敌人", enemyCombo);
        addField(form, 1, "数量", quantity);
        addField(form, 2, "生成间隔（秒）", interval);
        boolean saved = showForm(existing == null ? "新增波次敌人" : "编辑波次敌人 #" + existing.id(), form, () -> {
            if (enemyCombo.getValue() == null) {
                throw new ConfigValidationException("请选择敌人");
            }
            service.saveWaveEnemy(session, new ConfigAdminService.WaveEnemyRow(
                    existing == null ? 0 : existing.id(), wave.id(), enemyCombo.getValue().id(),
                    parseInt(quantity, "数量"), parseDouble(interval, "生成间隔")));
        });
        if (saved) {
            refreshWaveEnemies();
            statusLabel.setText("波次敌人配置已保存。");
        }
    }

    private void deleteWaveEnemy() {
        ConfigAdminService.WaveEnemyRow selected = waveEnemyTable.getSelectionModel().getSelectedItem();
        if (selected == null || !UiSupport.confirm(owner(), "删除波次敌人", "确定删除这条敌人配置吗？")) {
            return;
        }
        try {
            service.deleteWaveEnemy(session, selected.id());
            refreshWaveEnemies();
            statusLabel.setText("波次敌人已删除。");
        } catch (Exception ex) {
            UiSupport.error(owner(), "删除失败", ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ weapons and recipes

    private Node buildSecondaryTab() {
        UiSupport.configureTable(weaponTable);
        weaponTable.getColumns().setAll(List.of(
                UiSupport.textColumn("ID", row -> Integer.toString(row.id()), 50),
                UiSupport.textColumn("名称", ConfigAdminService.WeaponRow::name, 150),
                UiSupport.textColumn("伤害", row -> Integer.toString(row.damage()), 65),
                UiSupport.textColumn("射程", row -> String.format(java.util.Locale.ROOT, "%.0f", row.attackRange()), 70),
                UiSupport.textColumn("角度", row -> String.format(java.util.Locale.ROOT, "%.0f", row.arcDegrees()), 65),
                UiSupport.textColumn("冷却", row -> String.format(java.util.Locale.ROOT, "%.2f", row.cooldownSeconds()), 65),
                UiSupport.textColumn("击退", row -> String.format(java.util.Locale.ROOT, "%.0f", row.knockbackForce()), 65)
        ));
        Button addWeapon = UiSupport.primaryButton("新增武器");
        Button editWeapon = UiSupport.secondaryButton("编辑武器");
        Button deleteWeapon = UiSupport.dangerButton("删除武器");
        editWeapon.disableProperty().bind(weaponTable.getSelectionModel().selectedItemProperty().isNull());
        deleteWeapon.disableProperty().bind(weaponTable.getSelectionModel().selectedItemProperty().isNull());
        addWeapon.setOnAction(event -> editWeapon(null));
        editWeapon.setOnAction(event -> editWeapon(weaponTable.getSelectionModel().getSelectedItem()));
        deleteWeapon.setOnAction(event -> deleteWeapon());
        VBox weaponBox = new VBox(10, toolbar(addWeapon, editWeapon, deleteWeapon), weaponTable);
        VBox.setVgrow(weaponTable, Priority.ALWAYS);

        UiSupport.configureTable(recipeTable);
        recipeTable.getColumns().setAll(List.of(
                UiSupport.textColumn("ID", row -> Integer.toString(row.id()), 50),
                UiSupport.textColumn("卡牌 A", row -> Integer.toString(row.cardAId()), 80),
                UiSupport.textColumn("卡牌 B", row -> Integer.toString(row.cardBId()), 80),
                UiSupport.textColumn("结果", row -> Integer.toString(row.resultCardId()), 80),
                UiSupport.textColumn("分支序号", row -> Integer.toString(row.branchOptionIndex()), 80)
        ));
        Button addRecipe = UiSupport.primaryButton("新增配方");
        Button editRecipe = UiSupport.secondaryButton("编辑配方");
        Button deleteRecipe = UiSupport.dangerButton("删除配方");
        editRecipe.disableProperty().bind(recipeTable.getSelectionModel().selectedItemProperty().isNull());
        deleteRecipe.disableProperty().bind(recipeTable.getSelectionModel().selectedItemProperty().isNull());
        addRecipe.setOnAction(event -> editRecipe(null));
        editRecipe.setOnAction(event -> editRecipe(recipeTable.getSelectionModel().getSelectedItem()));
        deleteRecipe.setOnAction(event -> deleteRecipe());
        VBox recipeBox = new VBox(10, toolbar(addRecipe, editRecipe, deleteRecipe), recipeTable);
        VBox.setVgrow(recipeTable, Priority.ALWAYS);

        HBox row = new HBox(14, weaponBox, recipeBox);
        HBox.setHgrow(weaponBox, Priority.ALWAYS);
        HBox.setHgrow(recipeBox, Priority.ALWAYS);
        return row;
    }

    private void editWeapon(ConfigAdminService.WeaponRow existing) {
        GridPane form = formGrid();
        TextField name = textField(existing == null ? "" : existing.name());
        TextField damage = textField(existing == null ? "20" : Integer.toString(existing.damage()));
        TextField range = textField(existing == null ? "100" : Double.toString(existing.attackRange()));
        TextField arc = textField(existing == null ? "120" : Double.toString(existing.arcDegrees()));
        TextField cooldown = textField(existing == null ? "1.0" : Double.toString(existing.cooldownSeconds()));
        TextField knockback = textField(existing == null ? "0" : Double.toString(existing.knockbackForce()));
        addField(form, 0, "名称", name);
        addField(form, 1, "伤害", damage);
        addField(form, 2, "攻击距离", range);
        addField(form, 3, "扇形角度", arc);
        addField(form, 4, "冷却时间", cooldown);
        addField(form, 5, "击退力", knockback);
        boolean saved = showForm(existing == null ? "新增武器" : "编辑武器 #" + existing.id(), form, () -> {
            service.saveWeapon(session, new ConfigAdminService.WeaponRow(
                    existing == null ? 0 : existing.id(), name.getText().trim(), parseInt(damage, "伤害"),
                    parseDouble(range, "攻击距离"), parseDouble(arc, "扇形角度"),
                    parseDouble(cooldown, "冷却时间"), parseDouble(knockback, "击退力")));
        });
        if (saved) {
            refreshWeapons();
            statusLabel.setText("武器配置已保存，下一局读取新快照。");
        }
    }

    private void deleteWeapon() {
        ConfigAdminService.WeaponRow selected = weaponTable.getSelectionModel().getSelectedItem();
        if (selected == null || !UiSupport.confirm(owner(), "删除武器", "确定删除“" + selected.name() + "”吗？")) {
            return;
        }
        try {
            service.deleteWeapon(session, selected.id());
            refreshWeapons();
            statusLabel.setText("武器配置已删除。");
        } catch (Exception ex) {
            UiSupport.error(owner(), "删除失败", ex.getMessage());
        }
    }

    private void refreshWeapons() {
        try {
            weaponTable.getItems().setAll(service.listWeapons(session));
        } catch (Exception ex) {
            UiSupport.error(owner(), "读取武器失败", ex.getMessage());
        }
    }

    private void editRecipe(ConfigAdminService.RecipeRow existing) {
        GridPane form = formGrid();
        TextField cardA = textField(existing == null ? "101" : Integer.toString(existing.cardAId()));
        TextField cardB = textField(existing == null ? "101" : Integer.toString(existing.cardBId()));
        TextField result = textField(existing == null ? "201" : Integer.toString(existing.resultCardId()));
        TextField branch = textField(existing == null ? "0" : Integer.toString(existing.branchOptionIndex()));
        addField(form, 0, "卡牌 A ID", cardA);
        addField(form, 1, "卡牌 B ID", cardB);
        addField(form, 2, "结果卡牌 ID", result);
        addField(form, 3, "分支序号", branch);
        boolean saved = showForm(existing == null ? "新增配方" : "编辑配方 #" + existing.id(), form, () -> {
            service.saveRecipe(session, new ConfigAdminService.RecipeRow(
                    existing == null ? 0 : existing.id(), parseInt(cardA, "卡牌 A ID"),
                    parseInt(cardB, "卡牌 B ID"), parseInt(result, "结果卡牌 ID"),
                    parseInt(branch, "分支序号")));
        });
        if (saved) {
            refreshRecipes();
            statusLabel.setText("配方配置已保存，下一局读取新快照。");
        }
    }

    private void deleteRecipe() {
        ConfigAdminService.RecipeRow selected = recipeTable.getSelectionModel().getSelectedItem();
        if (selected == null || !UiSupport.confirm(owner(), "删除配方", "确定删除配方 #" + selected.id() + " 吗？")) {
            return;
        }
        try {
            service.deleteRecipe(session, selected.id());
            refreshRecipes();
            statusLabel.setText("配方配置已删除。");
        } catch (Exception ex) {
            UiSupport.error(owner(), "删除失败", ex.getMessage());
        }
    }

    private void refreshRecipes() {
        try {
            recipeTable.getItems().setAll(service.listRecipes(session));
        } catch (Exception ex) {
            UiSupport.error(owner(), "读取配方失败", ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ global config

    private Node buildGlobalTab() {
        UiSupport.configureTable(globalTable);
        globalTable.getColumns().setAll(List.of(
                UiSupport.textColumn("参数键", ConfigAdminService.GlobalConfigRow::key, 240),
                UiSupport.textColumn("参数值", ConfigAdminService.GlobalConfigRow::value, 150),
                UiSupport.textColumn("备注", row -> row.remark() == null ? "" : row.remark(), 420)
        ));
        Button edit = UiSupport.secondaryButton("编辑参数");
        Button add = UiSupport.primaryButton("新增参数");
        edit.disableProperty().bind(globalTable.getSelectionModel().selectedItemProperty().isNull());
        add.setOnAction(event -> editGlobal(null));
        edit.setOnAction(event -> editGlobal(globalTable.getSelectionModel().getSelectedItem()));
        VBox.setVgrow(globalTable, Priority.ALWAYS);
        return new VBox(10, toolbar(add, edit), globalTable);
    }

    private void editGlobal(ConfigAdminService.GlobalConfigRow existing) {
        GridPane form = formGrid();
        TextField key = textField(existing == null ? "" : existing.key());
        key.setDisable(existing != null);
        TextField value = textField(existing == null ? "" : existing.value());
        TextField remark = textField(existing == null ? "" : existing.remark());
        addField(form, 0, "参数键", key);
        addField(form, 1, "参数值", value);
        addField(form, 2, "备注", remark);
        boolean saved = showForm(existing == null ? "新增全局参数" : "编辑全局参数 " + existing.key(), form, () -> {
            service.saveGlobalConfig(session, new ConfigAdminService.GlobalConfigRow(
                    key.getText().trim(), value.getText().trim(), remark.getText().trim()));
        });
        if (saved) {
            refreshGlobal();
            statusLabel.setText("全局参数已保存，下一局读取新快照。");
        }
    }

    private void refreshGlobal() {
        try {
            globalTable.getItems().setAll(service.listGlobalConfig(session));
        } catch (Exception ex) {
            UiSupport.error(owner(), "读取全局参数失败", ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ operation log

    private Node buildLogTab() {
        logTableFilter.getItems().setAll("全部", "enemy_def", "card_def", "weapon_def", "card_recipe",
                "level_def", "wave_def", "wave_enemy", "game_config");
        logTableFilter.getSelectionModel().selectFirst();
        logTableFilter.setPrefWidth(190);
        logTableFilter.setOnAction(event -> refreshLogs());
        Button refresh = UiSupport.secondaryButton("刷新日志");
        refresh.setOnAction(event -> refreshLogs());
        Button detail = UiSupport.secondaryButton("查看前后值");
        detail.disableProperty().bind(logTable.getSelectionModel().selectedItemProperty().isNull());
        detail.setOnAction(event -> showLogDetail());
        UiSupport.configureTable(logTable);
        logTable.getColumns().setAll(List.of(
                UiSupport.textColumn("时间", row -> UiSupport.timestamp(row.createdAt()), 140),
                UiSupport.textColumn("操作人", OperationLogDao.OperationLogRow::operatorUsername, 90),
                UiSupport.textColumn("动作", OperationLogDao.OperationLogRow::action, 75),
                UiSupport.textColumn("目标表", OperationLogDao.OperationLogRow::tableName, 120),
                UiSupport.textColumn("行键", OperationLogDao.OperationLogRow::rowId, 90)
        ));
        VBox.setVgrow(logTable, Priority.ALWAYS);
        return new VBox(10, toolbar(UiSupport.muted("按表筛选"), logTableFilter, refresh, detail), logTable);
    }

    private void refreshLogs() {
        try {
            String filter = logTableFilter.getValue();
            logTable.getItems().setAll(logDao.findRecent(session,
                    "全部".equals(filter) ? null : filter, 300));
        } catch (Exception ex) {
            UiSupport.error(owner(), "读取操作日志失败", ex.getMessage());
        }
    }

    private void showLogDetail() {
        OperationLogDao.OperationLogRow row = logTable.getSelectionModel().getSelectedItem();
        if (row == null) {
            return;
        }
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(owner());
        dialog.setTitle("操作日志 #" + row.id());
        UiSupport.applyDialogStyle(dialog);
        TextArea oldValue = new TextArea(row.oldValue() == null ? "（无旧值）" : row.oldValue());
        oldValue.setEditable(false);
        oldValue.setWrapText(true);
        oldValue.setPrefRowCount(8);
        TextArea newValue = new TextArea(row.newValue() == null ? "（无新值）" : row.newValue());
        newValue.setEditable(false);
        newValue.setWrapText(true);
        newValue.setPrefRowCount(8);
        VBox content = new VBox(10,
                UiSupport.muted("操作人：" + row.operatorUsername() + " · 动作：" + row.action()
                        + " · 表：" + row.tableName() + " · 行：" + row.rowId()),
                UiSupport.sectionTitle("修改前"),
                oldValue,
                UiSupport.sectionTitle("修改后"),
                newValue);
        content.setPadding(new Insets(16));
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.showAndWait();
    }

    // ------------------------------------------------------------------ common helpers

    private HBox toolbar(Node... nodes) {
        HBox bar = new HBox(10, nodes);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("m4-toolbar");
        return bar;
    }

    private static GridPane formGrid() {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(18, 20, 8, 20));
        return grid;
    }

    private static void addField(GridPane grid, int row, String label, Node field) {
        Label name = new Label(label);
        name.getStyleClass().add("m4-muted");
        GridPane.setConstraints(name, 0, row);
        GridPane.setConstraints(field, 1, row);
        grid.getChildren().addAll(name, field);
    }

    private static TextField textField(String value) {
        TextField field = new TextField(value == null ? "" : value);
        field.setPrefWidth(360);
        return field;
    }

    private static int parseInt(TextField field, String name) {
        try {
            return Integer.parseInt(field.getText().trim());
        } catch (NumberFormatException ex) {
            throw new ConfigValidationException(name + "必须是整数");
        }
    }

    private static double parseDouble(TextField field, String name) {
        try {
            double value = Double.parseDouble(field.getText().trim());
            if (!Double.isFinite(value)) {
                throw new ConfigValidationException(name + "必须是有限数字");
            }
            return value;
        } catch (NumberFormatException ex) {
            throw new ConfigValidationException(name + "必须是数字");
        }
    }

    private boolean showForm(String title, GridPane form, SaveAction action) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(owner());
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setTitle(title);
        UiSupport.applyDialogStyle(dialog);
        dialog.getDialogPane().setContent(form);
        ButtonType save = new ButtonType("保存", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(save, ButtonType.CANCEL);
        Node saveNode = dialog.getDialogPane().lookupButton(save);
        boolean[] saved = {false};
        saveNode.addEventFilter(ActionEvent.ACTION, event -> {
            try {
                action.save();
                saved[0] = true;
            } catch (Exception ex) {
                UiSupport.error(owner(), "保存失败", ex.getMessage());
                event.consume();
            }
        });
        dialog.showAndWait();
        return saved[0];
    }

    private Window owner() {
        return getScene() == null ? null : getScene().getWindow();
    }

    @FunctionalInterface
    private interface SaveAction {
        void save() throws Exception;
    }
}
