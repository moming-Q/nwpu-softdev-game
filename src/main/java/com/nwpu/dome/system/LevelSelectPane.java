package com.nwpu.dome.system;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.GameMode;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 选关与模式页（v0.5 独立游戏典籍风）：
 * 全屏实时切换 1-1 / 1-2 / 1-3 2K 关卡实景图 + 底部水平蚀刻远征路线节点 + 右侧紧凑暗黑战术卷宗。
 * 严格保留 4 参和 5 参构造方法签名以兼容所有现有测试与调用方。
 */
public final class LevelSelectPane extends BorderPane {

    private static final String[] ROMAN = {"I", "II", "III", "IV", "V", "VI"};

    private final CoverBackdropCanvas backdrop;

    public LevelSelectPane(ConfigRepository configRepository,
                           UserSession session,
                           Consumer<BattleRequest> onLaunch,
                           Runnable onBack) {
        this(configRepository, session, onLaunch, onBack, Map.of(), null);
    }

    public LevelSelectPane(ConfigRepository configRepository,
                           UserSession session,
                           Consumer<BattleRequest> onLaunch,
                           Runnable onBack,
                           Map<Integer, Integer> bestScoresByLevel) {
        this(configRepository, session, onLaunch, onBack, bestScoresByLevel, null);
    }

    public LevelSelectPane(ConfigRepository configRepository,
                           UserSession session,
                           Consumer<BattleRequest> onLaunch,
                           Runnable onBack,
                           Map<Integer, Integer> bestScoresByLevel,
                           Runnable onTutorial) {
        getStyleClass().add("m4-root");
        setMinSize(0, 0);
        Map<Integer, Integer> safeBestScores = bestScoresByLevel == null ? Map.of() : bestScoresByLevel;

        this.backdrop = new CoverBackdropCanvas(CoverBackdropCanvas.ScrimMode.LEVEL_SHOWCASE);
        this.backdrop.setManaged(false);
        getChildren().add(0, backdrop);
        this.backdrop.toBack();

        List<ConfigRepository.LevelDef> levels = configRepository.loadLevels();
        Set<Integer> bossEnemyIds = new HashSet<>();
        for (ConfigRepository.EnemyDef enemy : configRepository.loadEnemies()) {
            if (enemy.boss()) {
                bossEnemyIds.add(enemy.id());
            }
        }

        // 顶部轻盈返回条（无厚重 SaaS topBar；右侧保留醒目 0-0 演练按钮，不挤占底部三关节点）
        Button backBtn = new Button("◂  返回主菜单");
        backBtn.getStyleClass().add("m4-ghost-link");
        backBtn.setOnAction(event -> {
            if (onBack != null) {
                onBack.run();
            }
        });
        Label chapterStamp = new Label("第一章 · 落 灰 原");
        chapterStamp.getStyleClass().add("m4-page-title");
        Region topSpacer = new Region();
        HBox.setHgrow(topSpacer, Priority.ALWAYS);

        Button tutorialBtn = new Button("0-0 新手战术演练（60s）");
        tutorialBtn.getStyleClass().add("m4-tutorial-pill");
        tutorialBtn.setMinWidth(Region.USE_PREF_SIZE);
        boolean showTutorial = onTutorial != null;
        tutorialBtn.setVisible(showTutorial);
        tutorialBtn.setManaged(showTutorial);
        tutorialBtn.setOnAction(event -> {
            if (onTutorial != null) {
                onTutorial.run();
            }
        });

        Label identity = new Label(UiSupport.formatIdentity(session));
        identity.getStyleClass().add("m4-muted");
        HBox topStrip = new HBox(18, backBtn, chapterStamp, topSpacer, tutorialBtn, identity);
        topStrip.setAlignment(Pos.CENTER_LEFT);
        topStrip.setPadding(new Insets(14, 34, 6, 34));
        topStrip.setMinHeight(Region.USE_PREF_SIZE);
        topStrip.setMaxHeight(Region.USE_PREF_SIZE);
        setTop(topStrip);

        // 右侧紧凑暗黑战术卷宗（380px）
        Label dossierKicker = new Label("EXPEDITION DOSSIER");
        dossierKicker.getStyleClass().add("m4-serif-subtitle");
        Label dossierTitle = new Label("尚未选择关卡");
        dossierTitle.getStyleClass().add("m4-page-title");
        dossierTitle.setWrapText(true);
        Label dossierMeta = UiSupport.muted("");
        Label dossierScore = new Label("");
        dossierScore.getStyleClass().add("m4-kicker-amber");
        FlowPane dossierTags = new FlowPane(6, 6);
        Region dossierRule = new Region();
        dossierRule.getStyleClass().add("m4-gold-rule");

        Label modeHeading = new Label("作战分工模式");
        modeHeading.getStyleClass().add("m4-section-title");
        ToggleGroup modeGroup = new ToggleGroup();
        ToggleButton commander = buildModePill(modeGroup, "指挥官模式（推荐）",
                "右手控 07 策略 + 确定性 AI 控阿锈（令牌=2）", true);
        ToggleButton dualSync = buildModePill(modeGroup, "双层同控 / 同机双人",
                "左手键盘控阿锈 + 右手鼠标控 07（令牌=3）", false);
        ToggleButton upperOnly = buildModePill(modeGroup, "纯上层保底",
                "仅靠抽卡、合成与灰纹闭环守关（令牌=2）", false);
        modeGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null && oldToggle != null) {
                oldToggle.setSelected(true);
            }
        });

        Label startError = UiSupport.errorLabel();
        Button launchBtn = UiSupport.primaryButton("踏 入 落 灰 原  ▸");
        launchBtn.setMaxWidth(Double.MAX_VALUE);
        launchBtn.setPrefHeight(44);
        launchBtn.setDisable(levels.isEmpty());

        VBox dossierPanel = new VBox(8,
                dossierKicker, dossierTitle, dossierMeta, dossierScore, dossierTags,
                dossierRule,
                modeHeading, commander, dualSync, upperOnly,
                startError, launchBtn);
        dossierPanel.getStyleClass().add("m4-dossier-panel");
        dossierPanel.setPrefWidth(372);
        dossierPanel.setMaxWidth(372);
        dossierPanel.setMaxHeight(Region.USE_PREF_SIZE);

        VBox rightWrap = new VBox(dossierPanel);
        rightWrap.setAlignment(Pos.CENTER_RIGHT);
        rightWrap.setMinHeight(0);
        rightWrap.setPadding(new Insets(6, 34, 8, 12));
        setRight(rightWrap);

        // 底部水平蚀刻暗铜金远征路线节点（I · 灰井出口 ━━ II · 玻璃化公路 ━━ III · 潮喉沙渊 [BOSS]）
        ToggleGroup levelGroup = new ToggleGroup();
        HBox routeRow = new HBox(0);
        routeRow.setAlignment(Pos.CENTER);
        routeRow.setFillHeight(false);
        routeRow.setMinHeight(Region.USE_PREF_SIZE);
        routeRow.setMaxHeight(Region.USE_PREF_SIZE);
        routeRow.setPadding(new Insets(8, 42, 22, 42));

        Runnable[] updateDossierRef = new Runnable[1];
        for (int i = 0; i < levels.size(); i++) {
            ConfigRepository.LevelDef level = levels.get(i);
            boolean hasBoss = hasBossEnemy(level, bossEnemyIds);
            Integer bestScore = safeBestScores.get(level.id());

            ToggleButton nodeBtn = buildRouteNode(i, level, hasBoss, bestScore);
            nodeBtn.setToggleGroup(levelGroup);
            nodeBtn.setUserData(level.id());
            if (i == 0) {
                nodeBtn.setSelected(true);
            }
            nodeBtn.selectedProperty().addListener((obs, oldVal, selected) -> {
                if (selected) {
                    applyLevelSelection(level, hasBoss, bestScore, dossierTitle, dossierMeta, dossierScore, dossierTags);
                }
            });
            routeRow.getChildren().add(nodeBtn);

            if (i < levels.size() - 1) {
                Region connector = new Region();
                connector.getStyleClass().add("m4-route-connector");
                connector.setPrefWidth(56);
                connector.setMinWidth(28);
                HBox.setHgrow(connector, Priority.SOMETIMES);
                routeRow.getChildren().add(connector);
            }
        }
        levelGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null && oldToggle != null) {
                oldToggle.setSelected(true);
            }
        });
        setBottom(routeRow);

        if (!levels.isEmpty()) {
            ConfigRepository.LevelDef first = levels.getFirst();
            applyLevelSelection(first, hasBossEnemy(first, bossEnemyIds), safeBestScores.get(first.id()),
                    dossierTitle, dossierMeta, dossierScore, dossierTags);
        }
        updateDossierRef[0] = () -> {
        };

        launchBtn.setOnAction(event -> {
            startError.setText("");
            ToggleButton selectedLevel = (ToggleButton) levelGroup.getSelectedToggle();
            if (selectedLevel == null) {
                startError.setText("请先在底部路线中选择目标关卡");
                return;
            }
            GameMode mode = upperOnly.isSelected() ? GameMode.UPPER_ONLY
                    : dualSync.isSelected() ? GameMode.DUAL_SYNC : GameMode.AI_ASSIST_LOWER;
            if (onLaunch != null) {
                onLaunch.accept(new BattleRequest((Integer) selectedLevel.getUserData(), mode));
            }
        });
    }

    private void applyLevelSelection(ConfigRepository.LevelDef level,
                                     boolean hasBoss,
                                     Integer bestScore,
                                     Label titleLabel,
                                     Label metaLabel,
                                     Label scoreLabel,
                                     FlowPane tagsPane) {
        String bgPath = switch (level.id()) {
            case 1 -> "/assets/bg/level_1_ash_well.png";
            case 2 -> "/assets/bg/level_2_glass_highway.png";
            case 3 -> "/assets/bg/level_3_tide_abyss.png";
            default -> "/assets/bg/level_1_ash_well.png";
        };
        backdrop.setBackgroundResource(bgPath);

        titleLabel.setText(level.name() + (hasBoss ? "  [BOSS]" : ""));
        metaLabel.setText(level.waves().size() + " 波 · 信标 " + level.beaconHp()
                + " · 初始蓝尘 " + level.initialBlueDust());
        scoreLabel.setText((bestScore != null && bestScore > 0) ? ("历史最高 · " + bestScore) : "尚未通关");
        tagsPane.getChildren().clear();
        for (String tag : resolveMechanicTags(level, hasBoss)) {
            Label chip = new Label(tag);
            chip.getStyleClass().add("m4-mechanic-tag");
            tagsPane.getChildren().add(chip);
        }
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        backdrop.resizeRelocate(0, 0, getWidth(), getHeight());
    }

    private static ToggleButton buildRouteNode(int index,
                                               ConfigRepository.LevelDef level,
                                               boolean hasBoss,
                                               Integer bestScore) {
        String roman = index < ROMAN.length ? ROMAN[index] : String.valueOf(index + 1);
        String shortName = stripLevelNumber(level.name());
        Label mainLabel = new Label(roman + " · " + shortName + (hasBoss ? "  [BOSS]" : ""));
        mainLabel.getStyleClass().add("m4-section-title");
        mainLabel.setWrapText(false);
        Label subLabel = UiSupport.muted(hasBoss ? "终局巨兽 · 声波强打断"
                : ((bestScore != null && bestScore > 0) ? ("已通关 · " + bestScore) : (level.waves().size() + " 波守备")));
        subLabel.setWrapText(false);

        VBox graphic = new VBox(2, mainLabel, subLabel);
        graphic.setAlignment(Pos.CENTER);

        ToggleButton node = new ToggleButton();
        node.setGraphic(graphic);
        node.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        node.setMinWidth(210);
        node.setMinHeight(62);
        node.setPrefHeight(66);
        node.setMaxHeight(70);
        node.getStyleClass().add("m4-route-node");
        return node;
    }

    private static String stripLevelNumber(String name) {
        if (name == null) {
            return "";
        }
        int space = name.indexOf(' ');
        return space > 0 && space < name.length() - 1 ? name.substring(space + 1).trim() : name;
    }

    private static ToggleButton buildModePill(ToggleGroup group,
                                              String title,
                                              String description,
                                              boolean selected) {
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("m4-section-title");
        titleLabel.setWrapText(false);
        Label descLabel = UiSupport.muted(description);
        descLabel.setWrapText(true);
        descLabel.setPrefWidth(298);
        descLabel.setMaxWidth(298);
        VBox graphic = new VBox(2, titleLabel, descLabel);
        graphic.setAlignment(Pos.CENTER_LEFT);
        graphic.setMaxWidth(Double.MAX_VALUE);

        ToggleButton pill = new ToggleButton();
        pill.setToggleGroup(group);
        pill.setSelected(selected);
        pill.setGraphic(graphic);
        pill.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        pill.setMaxWidth(Double.MAX_VALUE);
        pill.setAlignment(Pos.CENTER_LEFT);
        pill.getStyleClass().add("m4-mode-pill");
        return pill;
    }

    private static boolean hasBossEnemy(ConfigRepository.LevelDef level, Set<Integer> bossEnemyIds) {
        return level.waves().stream()
                .flatMap(wave -> wave.enemies().stream())
                .anyMatch(enemy -> bossEnemyIds.contains(enemy.enemyId()));
    }

    private static List<String> resolveMechanicTags(ConfigRepository.LevelDef level, boolean hasBoss) {
        String name = level.name() == null ? "" : level.name();
        if (name.contains("1-1") || name.contains("灰井")) {
            return List.of("上升气流区", "合成教学", "裂甲母螨");
        }
        if (name.contains("1-2") || name.contains("玻璃化")) {
            return List.of("玻璃滑面", "熔核重锈犬", "灰纹控温");
        }
        if (name.contains("1-3") || name.contains("潮喉") || hasBoss) {
            return List.of("14s 沙潮波", "潮喉三阶段", "[T] 声波强打断");
        }
        return List.of(level.waves().size() + " 波连续压迫", "自由战术配牌");
    }
}
