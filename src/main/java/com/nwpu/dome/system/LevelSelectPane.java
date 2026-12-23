package com.nwpu.dome.system;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.GameMode;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 关卡与模式选择页。三种预设覆盖 UPPER_ONLY、DUAL_SYNC 与 AI_ASSIST_UPPER。
 */
public final class LevelSelectPane extends BorderPane {

    public LevelSelectPane(ConfigRepository configRepository,
                           UserSession session,
                           Consumer<BattleRequest> onLaunch,
                           Runnable onBack) {
        getStyleClass().add("m4-root");
        setTop(UiSupport.topBar("关卡与模式选择", session, "返回主菜单", onBack));

        List<ConfigRepository.LevelDef> levels = configRepository.loadLevels();
        Set<Integer> bossEnemyIds = new HashSet<>();
        for (ConfigRepository.EnemyDef enemy : configRepository.loadEnemies()) {
            if (enemy.boss()) {
                bossEnemyIds.add(enemy.id());
            }
        }

        ToggleGroup levelGroup = new ToggleGroup();
        HBox levelRow = new HBox(14);
        levelRow.setAlignment(Pos.CENTER_LEFT);
        Label detail = UiSupport.muted("");
        for (int i = 0; i < levels.size(); i++) {
            ConfigRepository.LevelDef level = levels.get(i);
            ToggleButton card = new ToggleButton(levelCardText(level, bossEnemyIds));
            card.setToggleGroup(levelGroup);
            card.setUserData(level.id());
            card.getStyleClass().add("m4-secondary");
            card.setAlignment(Pos.TOP_LEFT);
            card.setPrefWidth(260);
            card.setPrefHeight(150);
            card.setWrapText(true);
            card.setPadding(new Insets(16));
            if (i == 0) {
                card.setSelected(true);
            }
            card.selectedProperty().addListener((obs, old, selected) -> {
                if (selected) {
                    detail.setText(levelDetail(level));
                }
            });
            levelRow.getChildren().add(card);
        }
        if (!levels.isEmpty()) {
            detail.setText(levelDetail(levels.getFirst()));
        } else {
            detail.setText("当前没有可用关卡，请先在管理后台新增关卡。");
        }

        ToggleGroup modeGroup = new ToggleGroup();
        RadioButton upperOnly = modeOption(modeGroup, "单上层保底", "UPPER_ONLY · 只用抽卡/合成/灰纹闭环通关", true);
        RadioButton dualSync = modeOption(modeGroup, "双层同控", "DUAL_SYNC · 上层策略 + 下层近战同时操作", false);
        RadioButton aiAssist = modeOption(modeGroup, "AI 托管", "AI_ASSIST_UPPER · 规则 AI 托管上层，玩家专注下层", false);
        VBox modeColumn = new VBox(12, upperOnly, dualSync, aiAssist);
        modeColumn.getStyleClass().add("m4-card");
        modeColumn.setPrefWidth(400);

        Label modeTitle = UiSupport.sectionTitle("选择运行模式");
        Label startHint = UiSupport.muted("点击开始后进入战斗；结算时 M4 会单事务写入战绩、统计与回放文件。");
        Label startError = UiSupport.errorLabel();
        javafx.scene.control.Button start = UiSupport.primaryButton("开始这一局");
        start.setMaxWidth(220);
        start.setDisable(levels.isEmpty());
        start.setOnAction(event -> {
            startError.setText("");
            ToggleButton selectedLevel = (ToggleButton) levelGroup.getSelectedToggle();
            if (selectedLevel == null) {
                startError.setText("请先选择关卡");
                return;
            }
            GameMode mode = aiAssist.isSelected() ? GameMode.AI_ASSIST_UPPER
                    : dualSync.isSelected() ? GameMode.DUAL_SYNC : GameMode.UPPER_ONLY;
            if (onLaunch != null) {
                onLaunch.accept(new BattleRequest((Integer) selectedLevel.getUserData(), mode));
            }
        });
        javafx.scene.control.Button back = UiSupport.secondaryButton("取消并返回");
        back.setOnAction(event -> {
            if (onBack != null) {
                onBack.run();
            }
        });
        HBox actions = new HBox(12, start, back);
        actions.setAlignment(Pos.CENTER_LEFT);

        VBox left = new VBox(16,
                UiSupport.sectionTitle("第一章 · 落灰原"),
                UiSupport.muted("选择关卡，再决定这一局让谁掌控上层与下层。"),
                levelRow,
                detail,
                modeTitle,
                modeColumn,
                startError,
                actions);
        VBox wrapper = new VBox(left);
        wrapper.setPadding(new Insets(28, 32, 28, 32));
        setCenter(wrapper);
    }

    private static RadioButton modeOption(ToggleGroup group, String title, String description, boolean selected) {
        RadioButton option = new RadioButton(title + "  —  " + description);
        option.setToggleGroup(group);
        option.setSelected(selected);
        option.setWrapText(true);
        option.setMaxWidth(Double.MAX_VALUE);
        return option;
    }

    private static String levelCardText(ConfigRepository.LevelDef level, Set<Integer> bossEnemyIds) {
        boolean boss = level.waves().stream()
                .flatMap(wave -> wave.enemies().stream())
                .anyMatch(enemy -> bossEnemyIds.contains(enemy.enemyId()));
        String bossTag = boss ? "  \nBOSS · 潮喉" : "";
        return level.name() + "\n" + level.chapterName()
                + "\n信标 " + level.beaconHp() + " · 蓝尘 " + level.initialBlueDust()
                + "\n" + level.waves().size() + " 波" + bossTag;
    }

    private static String levelDetail(ConfigRepository.LevelDef level) {
        int enemies = level.waves().stream().mapToInt(wave -> wave.enemies().size()).sum();
        return "已选：" + level.name() + " · " + level.chapterName() + " · "
                + level.waves().size() + " 个波次 · " + enemies + " 组敌人配置";
    }
}
