package com.nwpu.dome.system;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.GameMode;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 关卡与模式选择页：高信息密度废土战术简报卡 + 横向三模式切换卡片。
 * 保留原 4 参构造，并新增 5 参重载接收各关卡历史最高分。
 */
public final class LevelSelectPane extends BorderPane {

    private final CoverBackdropCanvas backdrop;

    public LevelSelectPane(ConfigRepository configRepository,
                           UserSession session,
                           Consumer<BattleRequest> onLaunch,
                           Runnable onBack) {
        this(configRepository, session, onLaunch, onBack, Map.of());
    }

    public LevelSelectPane(ConfigRepository configRepository,
                           UserSession session,
                           Consumer<BattleRequest> onLaunch,
                           Runnable onBack,
                           Map<Integer, Integer> bestScoresByLevel) {
        getStyleClass().add("m4-root");
        Map<Integer, Integer> safeBestScores = bestScoresByLevel == null ? Map.of() : bestScoresByLevel;

        this.backdrop = new CoverBackdropCanvas(true);
        this.backdrop.setManaged(false);
        getChildren().add(0, backdrop);

        setTop(UiSupport.topBar("关卡与模式选择", session, "返回主菜单", onBack));

        List<ConfigRepository.LevelDef> levels = configRepository.loadLevels();
        Set<Integer> bossEnemyIds = new HashSet<>();
        for (ConfigRepository.EnemyDef enemy : configRepository.loadEnemies()) {
            if (enemy.boss()) {
                bossEnemyIds.add(enemy.id());
            }
        }

        // 章节标题区
        Label chapterBadge = new Label("CHAPTER 01  //  SECTOR BRIEFING");
        chapterBadge.getStyleClass().add("m4-kicker");
        Label sectionHeading = new Label("第一章 · 落灰原");
        sectionHeading.getStyleClass().add("m4-page-title");
        Label headingHint = UiSupport.muted("选择目标扇区查看机制简报，并决定由谁执掌上层策略与下层近战。");

        // 关卡战术简报卡容器
        ToggleGroup levelGroup = new ToggleGroup();
        Pane levelContainer;
        if (levels.size() <= 3) {
            HBox row = new HBox(14);
            row.setAlignment(Pos.CENTER_LEFT);
            levelContainer = row;
        } else {
            FlowPane flow = new FlowPane(14, 14);
            flow.setAlignment(Pos.CENTER_LEFT);
            levelContainer = flow;
        }

        Label detail = UiSupport.muted("");
        detail.setWrapText(true);

        for (int i = 0; i < levels.size(); i++) {
            ConfigRepository.LevelDef level = levels.get(i);
            boolean hasBoss = hasBossEnemy(level, bossEnemyIds);
            Integer bestScore = safeBestScores.get(level.id());

            ToggleButton card = buildLevelBriefingCard(i, level, hasBoss, bestScore);
            card.setToggleGroup(levelGroup);
            card.setUserData(level.id());
            if (levelContainer instanceof HBox) {
                HBox.setHgrow(card, Priority.ALWAYS);
                card.setMaxWidth(Double.MAX_VALUE);
            } else {
                card.setPrefWidth(320);
            }
            if (i == 0) {
                card.setSelected(true);
            }
            card.selectedProperty().addListener((obs, oldVal, selected) -> {
                if (selected) {
                    detail.setText(levelDetail(level, hasBoss, bestScore));
                }
            });
            levelContainer.getChildren().add(card);
        }

        // 确保始终有一个关卡被选中（防止再次点击已选卡片导致空选）
        levelGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null && oldToggle != null) {
                oldToggle.setSelected(true);
            }
        });

        if (!levels.isEmpty()) {
            ConfigRepository.LevelDef first = levels.getFirst();
            detail.setText(levelDetail(first, hasBossEnemy(first, bossEnemyIds), safeBestScores.get(first.id())));
        } else {
            detail.setText("当前没有可用关卡，请先在管理后台新增关卡。");
        }

        // 横向 3 张运行模式战术切换卡（默认选中推荐的指挥官模式）
        Label modeTitle = UiSupport.sectionTitle("选择运行模式");
        ToggleGroup modeGroup = new ToggleGroup();
        ToggleButton commander = buildModePill(modeGroup, "指挥官模式（推荐）", "AI_ASSIST_LOWER",
                "单人最顺手：右手控 07 策略 + 确定性 AI 控阿锈弹反跳避（攻击令牌=2）", true);
        ToggleButton dualSync = buildModePill(modeGroup, "双层同控 / 同机双人", "DUAL_SYNC",
                "左手键盘全控阿锈 + 右手鼠标全控 07，支持同机双人协作（攻击令牌=3）", false);
        ToggleButton upperOnly = buildModePill(modeGroup, "纯上层保底", "UPPER_ONLY",
                "仅通过抽卡 / 合成 / 灰纹闭环完成防守通关（攻击令牌=2）", false);

        modeGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null && oldToggle != null) {
                oldToggle.setSelected(true);
            }
        });

        HBox modeRow = new HBox(14, commander, dualSync, upperOnly);
        modeRow.setAlignment(Pos.CENTER_LEFT);
        for (javafx.scene.Node node : modeRow.getChildren()) {
            HBox.setHgrow(node, Priority.ALWAYS);
        }

        HBox detailStrip = new HBox(10, new Label("◈"), detail);
        detailStrip.setAlignment(Pos.CENTER_LEFT);
        detailStrip.getStyleClass().add("m4-identity-bar");
        if (detailStrip.getChildren().getFirst() instanceof Label icon) {
            icon.getStyleClass().add("m4-hero-en");
        }

        Label startError = UiSupport.errorLabel();
        Button start = UiSupport.primaryButton("开始这一局  ▸");
        start.setPrefWidth(220);
        start.setPrefHeight(42);
        start.setDisable(levels.isEmpty());
        start.setOnAction(event -> {
            startError.setText("");
            ToggleButton selectedLevel = (ToggleButton) levelGroup.getSelectedToggle();
            if (selectedLevel == null) {
                startError.setText("请先选择关卡");
                return;
            }
            GameMode mode = upperOnly.isSelected() ? GameMode.UPPER_ONLY
                    : dualSync.isSelected() ? GameMode.DUAL_SYNC : GameMode.AI_ASSIST_LOWER;
            if (onLaunch != null) {
                onLaunch.accept(new BattleRequest((Integer) selectedLevel.getUserData(), mode));
            }
        });

        Button back = UiSupport.secondaryButton("取消并返回");
        back.setPrefHeight(42);
        back.setOnAction(event -> {
            if (onBack != null) {
                onBack.run();
            }
        });

        Label startHint = UiSupport.muted("结算时系统将在单事务内写入战绩、卡牌/敌人明细与回放文件。");
        HBox actions = new HBox(14, start, back, startHint);
        actions.setAlignment(Pos.CENTER_LEFT);

        VBox content = new VBox(16,
                chapterBadge,
                sectionHeading,
                headingHint,
                levelContainer,
                detailStrip,
                modeTitle,
                modeRow,
                startError,
                actions);
        content.setPadding(new Insets(24, 34, 30, 34));
        content.setMaxWidth(1240);

        VBox alignWrap = new VBox(content);
        alignWrap.setAlignment(Pos.TOP_CENTER);
        alignWrap.getStyleClass().add("m4-backdrop-host");

        ScrollPane scroll = new ScrollPane(alignWrap);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("m4-scroll");
        setCenter(scroll);
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        backdrop.resizeRelocate(0, 0, getWidth(), getHeight());
    }

    private static ToggleButton buildLevelBriefingCard(int index,
                                                       ConfigRepository.LevelDef level,
                                                       boolean hasBoss,
                                                       Integer bestScore) {
        String sectorCode = String.format(Locale.ROOT, "SEC-%02d", Math.max(1, index + 1));
        Label sectorLabel = new Label(sectorCode);
        sectorLabel.getStyleClass().add("m4-sector-code");

        Label starsLabel = new Label(resolveHazardStars(index, level, hasBoss));
        starsLabel.getStyleClass().add("m4-hazard-stars");

        Region spacerTop = new Region();
        HBox.setHgrow(spacerTop, Priority.ALWAYS);
        HBox topRow = new HBox(8, sectorLabel, spacerTop, starsLabel);
        if (hasBoss) {
            Label bossBadge = new Label("BOSS");
            bossBadge.getStyleClass().add("m4-hazard-boss");
            topRow.getChildren().add(bossBadge);
        }
        topRow.setAlignment(Pos.CENTER_LEFT);

        Label nameLabel = new Label(level.name());
        nameLabel.getStyleClass().add("m4-level-title");
        nameLabel.setWrapText(true);

        Label chapterSub = UiSupport.muted(level.chapterName());

        // 核心机制标签胶囊
        FlowPane tagsPane = new FlowPane(6, 6);
        for (String tag : resolveMechanicTags(level, hasBoss)) {
            Label chip = new Label(tag);
            chip.getStyleClass().add("m4-mechanic-tag");
            tagsPane.getChildren().add(chip);
        }

        Region divider = new Region();
        divider.getStyleClass().add("m4-divider");

        Label statsText = UiSupport.muted("信标 " + level.beaconHp()
                + " · 蓝尘 " + level.initialBlueDust()
                + " · " + level.waves().size() + " 波");

        Label scoreBadge;
        if (bestScore != null && bestScore > 0) {
            scoreBadge = new Label("BEST " + bestScore);
            scoreBadge.getStyleClass().add("m4-score-badge");
        } else {
            scoreBadge = new Label("尚未通关");
            scoreBadge.getStyleClass().add("m4-score-badge-empty");
        }

        Region spacerBottom = new Region();
        HBox.setHgrow(spacerBottom, Priority.ALWAYS);
        HBox bottomRow = new HBox(8, statsText, spacerBottom, scoreBadge);
        bottomRow.setAlignment(Pos.CENTER_LEFT);

        VBox graphic = new VBox(10, topRow, nameLabel, chapterSub, tagsPane, divider, bottomRow);
        graphic.setAlignment(Pos.TOP_LEFT);
        graphic.setMaxWidth(Double.MAX_VALUE);

        ToggleButton button = new ToggleButton();
        button.setGraphic(graphic);
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        button.setAlignment(Pos.TOP_LEFT);
        button.setMinWidth(290);
        button.setPrefHeight(196);
        button.getStyleClass().add("m4-level-card");
        return button;
    }

    private static ToggleButton buildModePill(ToggleGroup group,
                                              String title,
                                              String code,
                                              String description,
                                              boolean selected) {
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("m4-section-title");
        Label codeLabel = new Label(code);
        codeLabel.getStyleClass().add("m4-sector-code");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(8, titleLabel, spacer, codeLabel);
        header.setAlignment(Pos.CENTER_LEFT);

        Label descLabel = UiSupport.muted(description);
        descLabel.setWrapText(true);

        VBox graphic = new VBox(6, header, descLabel);
        graphic.setAlignment(Pos.CENTER_LEFT);
        graphic.setMaxWidth(Double.MAX_VALUE);

        ToggleButton pill = new ToggleButton();
        pill.setToggleGroup(group);
        pill.setSelected(selected);
        pill.setGraphic(graphic);
        pill.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        pill.setMaxWidth(Double.MAX_VALUE);
        pill.setPrefHeight(86);
        pill.setAlignment(Pos.CENTER_LEFT);
        pill.getStyleClass().add("m4-mode-pill");
        return pill;
    }

    private static boolean hasBossEnemy(ConfigRepository.LevelDef level, Set<Integer> bossEnemyIds) {
        return level.waves().stream()
                .flatMap(wave -> wave.enemies().stream())
                .anyMatch(enemy -> bossEnemyIds.contains(enemy.enemyId()));
    }

    private static String resolveHazardStars(int index, ConfigRepository.LevelDef level, boolean hasBoss) {
        String name = level.name() == null ? "" : level.name();
        if (hasBoss || name.contains("1-3") || name.contains("潮喉")) {
            return "★★★";
        }
        if (name.contains("1-2") || name.contains("玻璃化") || index == 1 || level.waves().size() >= 4) {
            return "★★☆";
        }
        return "★☆☆";
    }

    private static List<String> resolveMechanicTags(ConfigRepository.LevelDef level, boolean hasBoss) {
        String name = level.name() == null ? "" : level.name();
        if (name.contains("1-1") || name.contains("灰井")) {
            return List.of("入门波次 · 信标防守", "合成教学");
        }
        if (name.contains("1-2") || name.contains("玻璃化")) {
            return List.of("高速冲锋 · 孢子控场", "灰纹管理");
        }
        if (name.contains("1-3") || name.contains("潮喉") || hasBoss) {
            return List.of("声波打断 Boss 蓄力", "潮喉三阶段");
        }
        if (hasBoss) {
            return List.of("Boss 攻坚 · 强打断", level.waves().size() + " 波连续压迫");
        }
        return List.of("波次守备 · " + level.waves().size() + " 波", "自由战术配牌");
    }

    private static String levelDetail(ConfigRepository.LevelDef level, boolean hasBoss, Integer bestScore) {
        int enemies = level.waves().stream().mapToInt(wave -> wave.enemies().size()).sum();
        String bossSuffix = hasBoss ? " · 含三阶段 Boss 遭遇" : "";
        String scoreSuffix = (bestScore != null && bestScore > 0)
                ? " · 历史最高 " + bestScore
                : " · 尚未达成通关记录";
        return "已选扇区：" + level.name() + " · " + level.chapterName()
                + " · " + level.waves().size() + " 个波次 · " + enemies + " 组敌人配置"
                + bossSuffix + scoreSuffix;
    }
}
