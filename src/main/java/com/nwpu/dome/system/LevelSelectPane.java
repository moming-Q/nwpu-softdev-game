package com.nwpu.dome.system;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.engine.AssetManager;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Polyline;
import javafx.scene.shape.Rectangle;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 选关与模式页（v0.7.3 哥特金属铭牌统合风）：
 * 全屏实时切换 1-1 / 1-2 / 1-3 2K 关卡实景图 + 顶部暗铁青铭牌按钮 +
 * 右侧哥特切角双层暗金卷宗 + 底部 9-Slice 铭牌关卡节点与双轨暗金菱形连接线。
 * 严格保留 4 参、5 参与 6 参构造方法签名以兼容所有现有测试与调用方。
 */
public final class LevelSelectPane extends BorderPane {

    private static final String[] ROMAN = {"I", "II", "III", "IV", "V", "VI"};
    private static final Color GOLD_HEX = Color.web("#C6A468");
    private static final Color GOLD_SOFT = Color.rgb(198, 164, 104, 0.44);
    private static final Color CYAN_DIAMOND = Color.web("#5EEAD4");
    private static final Color BOSS_CRIMSON = Color.web("#E5324B");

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
        this(configRepository, session, onLaunch, onBack, bestScoresByLevel, onTutorial, EndlessRecordStore.EndlessRecord.EMPTY);
    }

    public LevelSelectPane(ConfigRepository configRepository,
                           UserSession session,
                           Consumer<BattleRequest> onLaunch,
                           Runnable onBack,
                           Map<Integer, Integer> bestScoresByLevel,
                           Runnable onTutorial,
                           EndlessRecordStore.EndlessRecord endlessRecord) {
        getStyleClass().add("m4-root");
        setMinSize(0, 0);
        Map<Integer, Integer> safeBestScores = bestScoresByLevel == null ? Map.of() : bestScoresByLevel;
        EndlessRecordStore.EndlessRecord safeEndless = endlessRecord == null
                ? EndlessRecordStore.EndlessRecord.EMPTY : endlessRecord;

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

        // 顶部返回按钮与 0-0 演练按钮统一绑定 btn_secondary_plate.png 哥特铭牌
        Button backBtn = new Button("◂  返回主菜单");
        backBtn.getStyleClass().add("m4-secondary");
        UiSupport.applySecondaryPlate(backBtn, 20.0, 6.0);
        UiSupport.appendInlineStyle(backBtn, "-fx-font-size: 13px; -fx-padding: 3px 10px;");
        backBtn.setPrefHeight(36);
        UiSupport.enhanceInteractiveButton(backBtn, false);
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
        tutorialBtn.getStyleClass().add("m4-secondary");
        UiSupport.applySecondaryPlate(tutorialBtn, 22.0, 6.0);
        UiSupport.appendInlineStyle(tutorialBtn, "-fx-font-size: 12.5px; -fx-text-fill: #f5dfb0; -fx-padding: 3px 12px;");
        tutorialBtn.setPrefHeight(36);
        tutorialBtn.setMinWidth(Region.USE_PREF_SIZE);
        UiSupport.enhanceInteractiveButton(tutorialBtn, false);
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
        HBox topStrip = new HBox(16, backBtn, chapterStamp, topSpacer, tutorialBtn, identity);
        topStrip.setAlignment(Pos.CENTER_LEFT);
        topStrip.setPadding(new Insets(14, 34, 6, 34));
        topStrip.setMinHeight(Region.USE_PREF_SIZE);
        topStrip.setMaxHeight(Region.USE_PREF_SIZE);
        setTop(topStrip);

        // 右侧哥特切角双层暗金战术卷宗（380px，内嵌 ornate_divider.png + 四角折角金饰）
        Label dossierKicker = new Label("EXPEDITION DOSSIER");
        dossierKicker.getStyleClass().add("m4-serif-subtitle");
        Label dossierTitle = new Label("尚未选择关卡");
        dossierTitle.getStyleClass().add("m4-page-title");
        dossierTitle.setWrapText(true);
        Label dossierMeta = UiSupport.muted("");
        Label dossierScore = new Label("");
        dossierScore.getStyleClass().add("m4-kicker-amber");
        FlowPane dossierTags = new FlowPane(6, 6);

        Image dividerImg = UiSupport.tryLoadUiImage(AssetManager.UI_ORNATE_DIVIDER);
        Node dossierRuleNode;
        if (dividerImg != null) {
            ImageView dv = new ImageView(dividerImg);
            dv.setPreserveRatio(true);
            dv.setFitWidth(312);
            dv.setFitHeight(36);
            dv.setSmooth(true);
            dossierRuleNode = dv;
        } else {
            Region fallbackRule = new Region();
            fallbackRule.getStyleClass().add("m4-gold-rule");
            dossierRuleNode = fallbackRule;
        }

        Label modeHeading = new Label("作战分工模式");
        modeHeading.getStyleClass().add("m4-section-title");
        ToggleGroup modeGroup = new ToggleGroup();
        ToggleButton dualSync = buildModePill(modeGroup, "双层同控",
                "核心玩法 · 推荐", true,
                "左手阿锈近战弹反，右手 07 卡牌控场（本作核心体验）", true);
        ToggleButton upperOnly = buildModePill(modeGroup, "纯策略模式",
                "独立挑战", false,
                "回费×1.75 · 4.2s 抽牌 · 牌伤×1.45 · 信标×1.35（阿锈不出战）", false);
        modeGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null && oldToggle != null) {
                oldToggle.setSelected(true);
            }
        });

        // 角落次级辅助开关：AI 托管（默认关闭，仅双层同控下启用）
        CheckBox aiAssistToggle = new CheckBox("AI 托管阿锈（休闲辅助）");
        aiAssistToggle.getStyleClass().add("m4-muted");
        aiAssistToggle.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #9BB0C1;");
        aiAssistToggle.setSelected(false);
        aiAssistToggle.disableProperty().bind(dualSync.selectedProperty().not());
        upperOnly.selectedProperty().addListener((obs, o, selected) -> {
            if (selected) {
                aiAssistToggle.setSelected(false);
            }
        });
        HBox aiAssistRow = new HBox(aiAssistToggle);
        aiAssistRow.setAlignment(Pos.CENTER_RIGHT);
        aiAssistRow.setPadding(new Insets(2, 2, 0, 2));

        Label startError = UiSupport.errorLabel();
        Button launchBtn = UiSupport.primaryButton("踏 入 落 灰 原  ▸");
        launchBtn.setMaxWidth(Double.MAX_VALUE);
        launchBtn.setPrefHeight(46);
        launchBtn.setDisable(levels.isEmpty());

        VBox dossierPanel = new VBox(7,
                dossierKicker, dossierTitle, dossierMeta, dossierScore, dossierTags,
                dossierRuleNode,
                modeHeading, dualSync, upperOnly, aiAssistRow,
                startError, launchBtn);
        dossierPanel.getStyleClass().addAll("m4-dossier-panel", "m4-dossier-gothic");
        dossierPanel.setPrefWidth(378);
        dossierPanel.setMaxWidth(378);
        dossierPanel.setMaxHeight(Region.USE_PREF_SIZE);

        StackPane dossierFrame = wrapWithGothicCorners(dossierPanel);
        VBox rightWrap = new VBox(dossierFrame);
        rightWrap.setAlignment(Pos.CENTER_RIGHT);
        rightWrap.setMinHeight(0);
        rightWrap.setPadding(new Insets(4, 34, 6, 12));
        setRight(rightWrap);

        // 底部水平哥特铭牌关卡节点 + 双轨暗金连接线（中央菱形节点）
        ToggleGroup levelGroup = new ToggleGroup();
        HBox routeRow = new HBox(0);
        routeRow.setAlignment(Pos.CENTER);
        routeRow.setFillHeight(false);
        routeRow.setMinHeight(Region.USE_PREF_SIZE);
        routeRow.setMaxHeight(Region.USE_PREF_SIZE);
        routeRow.setPadding(new Insets(6, 40, 20, 40));

        for (int i = 0; i < levels.size(); i++) {
            ConfigRepository.LevelDef level = levels.get(i);
            boolean hasBoss = hasBossEnemy(level, bossEnemyIds);
            Integer bestScore = safeBestScores.get(level.id());

            StackPane nodeWrapper = buildRouteNode(i, level, hasBoss, bestScore, levelGroup,
                    () -> applyLevelSelection(level, hasBoss, bestScore, dossierTitle, dossierMeta, dossierScore, dossierTags));
            routeRow.getChildren().add(nodeWrapper);

            if (i < levels.size() - 1) {
                routeRow.getChildren().add(buildDoubleRailConnector());
            }
        }
        // 第 4 张入口卡片：无尽深渊（Endless Abyss）
        routeRow.getChildren().add(buildDoubleRailConnector());
        StackPane endlessNode = buildEndlessRouteNode(safeEndless, levelGroup, () -> {
            backdrop.setBackgroundResource("/assets/bg/level_3_tide_abyss.png");
            dossierTitle.setText("无尽深渊  [ENDLESS]");
            dossierMeta.setText("无限波次 · 三关背景轮换 · 每 5 波强袭 Boss");
            dossierScore.setText(safeEndless.bestWave() > 0
                    ? ("最高存活 · 第 " + safeEndless.bestWave() + " 波  /  " + safeEndless.bestScore() + " 分")
                    : "尚未挑战 · 等你刷新纪录");
            dossierTags.getChildren().clear();
            for (String tag : List.of("每波增幅三选一", "每2波信标+15%", "每5波潮喉 Boss")) {
                Label chip = new Label(tag);
                chip.getStyleClass().add("m4-mechanic-tag");
                dossierTags.getChildren().add(chip);
            }
        });
        routeRow.getChildren().add(endlessNode);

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

        launchBtn.setOnAction(event -> {
            startError.setText("");
            ToggleButton selectedLevel = (ToggleButton) levelGroup.getSelectedToggle();
            if (selectedLevel == null) {
                startError.setText("请先在底部路线中选择目标关卡");
                return;
            }
            GameMode mode = upperOnly.isSelected() ? GameMode.UPPER_ONLY
                    : (aiAssistToggle.isSelected() ? GameMode.AI_ASSIST_LOWER : GameMode.DUAL_SYNC);
            int targetId = (Integer) selectedLevel.getUserData();
            boolean endless = targetId == -1;
            if (onLaunch != null) {
                onLaunch.accept(new BattleRequest(endless ? 3 : targetId, mode, endless));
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

    private static StackPane wrapWithGothicCorners(Region innerPanel) {
        StackPane wrapper = new StackPane(innerPanel);
        wrapper.setMaxWidth(Region.USE_PREF_SIZE);
        wrapper.setMaxHeight(Region.USE_PREF_SIZE);

        // 内层细暗金线 + 四角 L 型折角装饰（全量鼠标穿透，零 setEffect）
        Region innerTrim = new Region();
        innerTrim.setMouseTransparent(true);
        innerTrim.setStyle("-fx-border-color: rgba(198, 164, 104, 0.42); -fx-border-width: 1px; -fx-background-color: transparent;");
        StackPane.setMargin(innerTrim, new Insets(6));
        wrapper.getChildren().add(innerTrim);

        wrapper.getChildren().addAll(
                cornerBracket(Pos.TOP_LEFT, 0, 0, 18, 0, 0, 18),
                cornerBracket(Pos.TOP_RIGHT, 0, 0, -18, 0, 0, 18),
                cornerBracket(Pos.BOTTOM_LEFT, 0, 0, 18, 0, 0, -18),
                cornerBracket(Pos.BOTTOM_RIGHT, 0, 0, -18, 0, 0, -18)
        );
        return wrapper;
    }

    private static Polyline cornerBracket(Pos pos, double x1, double y1, double x2, double y2, double x3, double y3) {
        Polyline pl = new Polyline(x2, y2, x1, y1, x3, y3);
        pl.setStroke(GOLD_HEX);
        pl.setStrokeWidth(2.2);
        pl.setMouseTransparent(true);
        StackPane.setAlignment(pl, pos);
        StackPane.setMargin(pl, new Insets(2));
        return pl;
    }

    private static StackPane buildDoubleRailConnector() {
        Region topRail = new Region();
        topRail.getStyleClass().add("m4-route-connector");
        topRail.setPrefHeight(2);
        topRail.setMaxHeight(2);
        topRail.setMinWidth(28);
        topRail.setPrefWidth(64);

        Region bottomRail = new Region();
        bottomRail.setStyle("-fx-background-color: rgba(198, 164, 104, 0.48); -fx-min-height: 1px; -fx-max-height: 1px;");
        bottomRail.setMinWidth(28);
        bottomRail.setPrefWidth(64);

        VBox rails = new VBox(5, topRail, bottomRail);
        rails.setAlignment(Pos.CENTER);

        Polygon centerDiamond = new Polygon(0.0, -5.0, 5.0, 0.0, 0.0, 5.0, -5.0, 0.0);
        centerDiamond.setFill(Color.web("#0E2029"));
        centerDiamond.setStroke(GOLD_HEX);
        centerDiamond.setStrokeWidth(1.5);
        centerDiamond.setMouseTransparent(true);

        StackPane connector = new StackPane(rails, centerDiamond);
        connector.setMinWidth(24);
        connector.setPrefWidth(44);
        connector.setAlignment(Pos.CENTER);
        HBox.setHgrow(connector, Priority.SOMETIMES);
        return connector;
    }

    private static StackPane buildEndlessRouteNode(EndlessRecordStore.EndlessRecord record,
                                                   ToggleGroup group,
                                                   Runnable onSelected) {
        Label mainLabel = new Label("∞ · 无尽深渊");
        mainLabel.getStyleClass().add("m4-section-title");
        mainLabel.setStyle("-fx-font-size: 14px; -fx-text-fill: #F5DFB0;");
        mainLabel.setWrapText(false);
        String subText = (record != null && record.bestWave() > 0)
                ? ("最高第 " + record.bestWave() + " 波 · " + record.bestScore() + " 分")
                : "无限递增 · 挑战极限";
        Label subLabel = UiSupport.muted(subText);
        subLabel.setWrapText(false);

        VBox graphic = new VBox(1, mainLabel, subLabel);
        graphic.setAlignment(Pos.CENTER);

        ToggleButton node = new ToggleButton();
        node.setGraphic(graphic);
        node.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        node.setMinWidth(206);
        node.setPrefWidth(216);
        node.setMinHeight(64);
        node.setPrefHeight(66);
        node.setMaxHeight(70);
        node.getStyleClass().add("m4-route-node");
        UiSupport.applySecondaryPlate(node, 22.0, 6.0);
        UiSupport.enhanceInteractiveButton(node, false);
        node.setToggleGroup(group);
        node.setUserData(-1);

        Region underGlow = buildSelectionUnderGlow();
        StackPane topPointer = buildSelectionCrystalPointer();

        StackPane wrap = new StackPane(node, underGlow, topPointer);
        wrap.setMaxWidth(Region.USE_PREF_SIZE);
        wrap.setMaxHeight(Region.USE_PREF_SIZE);

        applyRouteNodeVisualState(node, wrap, mainLabel, subLabel, underGlow, topPointer, false, true, false);
        node.selectedProperty().addListener((obs, oldVal, selected) -> {
            applyRouteNodeVisualState(node, wrap, mainLabel, subLabel, underGlow, topPointer, selected, true, true);
            if (selected && onSelected != null) {
                onSelected.run();
            }
        });

        Label badge = new Label("无尽");
        badge.setMouseTransparent(true);
        badge.setStyle("-fx-background-color: #1A3A47; -fx-text-fill: #5EEAD4; -fx-border-color: #C6A468;"
                + " -fx-border-width: 1px; -fx-font-size: 9.5px; -fx-font-weight: bold; -fx-padding: 1px 5px;");
        StackPane.setAlignment(badge, Pos.TOP_RIGHT);
        StackPane.setMargin(badge, new Insets(-8, -6, 0, 0));
        wrap.getChildren().add(badge);
        return wrap;
    }

    private static StackPane buildRouteNode(int index,
                                            ConfigRepository.LevelDef level,
                                            boolean hasBoss,
                                            Integer bestScore,
                                            ToggleGroup group,
                                            Runnable onSelected) {
        String roman = index < ROMAN.length ? ROMAN[index] : String.valueOf(index + 1);
        String shortName = stripLevelNumber(level.name());
        Label mainLabel = new Label(roman + " · " + shortName + (hasBoss ? " [BOSS]" : ""));
        mainLabel.getStyleClass().add("m4-section-title");
        mainLabel.setStyle("-fx-font-size: 14.5px;");
        mainLabel.setWrapText(false);
        Label subLabel = UiSupport.muted(hasBoss ? "终局巨兽 · 声波强打断"
                : ((bestScore != null && bestScore > 0) ? ("已通关 · " + bestScore) : (level.waves().size() + " 波守备")));
        subLabel.setWrapText(false);

        VBox graphic = new VBox(1, mainLabel, subLabel);
        graphic.setAlignment(Pos.CENTER);

        ToggleButton node = new ToggleButton();
        node.setGraphic(graphic);
        node.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        node.setMinWidth(206);
        node.setPrefWidth(216);
        node.setMinHeight(64);
        node.setPrefHeight(66);
        node.setMaxHeight(70);
        node.getStyleClass().add("m4-route-node");
        UiSupport.applySecondaryPlate(node, 22.0, 6.0);
        UiSupport.enhanceInteractiveButton(node, false);
        node.setToggleGroup(group);
        node.setUserData(level.id());

        // 高质感选中态：切换锻金主铭牌 + 深墨高对比字色 + 底部渐隐冷青能量光轨 + 双层晶钻顶标（彻底移除廉价黄方框）
        Region underGlow = buildSelectionUnderGlow();
        StackPane topPointer = buildSelectionCrystalPointer();

        StackPane wrap = new StackPane(node, underGlow, topPointer);
        wrap.setMaxWidth(Region.USE_PREF_SIZE);
        wrap.setMaxHeight(Region.USE_PREF_SIZE);

        applyRouteNodeVisualState(node, wrap, mainLabel, subLabel, underGlow, topPointer, index == 0, false, false);
        node.selectedProperty().addListener((obs, oldVal, selected) -> {
            applyRouteNodeVisualState(node, wrap, mainLabel, subLabel, underGlow, topPointer, selected, false, true);
            if (selected && onSelected != null) {
                onSelected.run();
            }
        });
        if (index == 0) {
            node.setSelected(true);
        }

        // 潮喉沙渊 [BOSS] 关叠加猩红 #E5324B 危险角标
        if (hasBoss) {
            Label bossBadge = new Label("BOSS");
            bossBadge.getStyleClass().add("m4-boss-corner-badge");
            bossBadge.setMouseTransparent(true);
            StackPane.setAlignment(bossBadge, Pos.TOP_RIGHT);
            StackPane.setMargin(bossBadge, new Insets(-8, -6, 0, 0));
            wrap.getChildren().add(bossBadge);
        }
        return wrap;
    }

    private static Region buildSelectionUnderGlow() {
        Region bar = new Region();
        bar.setMouseTransparent(true);
        bar.setMinWidth(148);
        bar.setPrefWidth(148);
        bar.setMaxWidth(148);
        bar.setMinHeight(2.5);
        bar.setMaxHeight(2.5);
        bar.setStyle("-fx-background-color: linear-gradient(to right, transparent, #5EEAD4, #FFF3D1, #5EEAD4, transparent);");
        StackPane.setAlignment(bar, Pos.BOTTOM_CENTER);
        StackPane.setMargin(bar, new Insets(0, 0, -6, 0));
        bar.setVisible(false);
        return bar;
    }

    private static StackPane buildSelectionCrystalPointer() {
        Polygon outer = new Polygon(0.0, -8.5, 8.5, 0.0, 0.0, 8.5, -8.5, 0.0);
        outer.setFill(Color.web("#0E2029"));
        outer.setStroke(GOLD_HEX);
        outer.setStrokeWidth(1.6);

        Polygon inner = new Polygon(0.0, -4.8, 4.8, 0.0, 0.0, 4.8, -4.8, 0.0);
        inner.setFill(CYAN_DIAMOND);
        inner.setStroke(Color.web("#E8FFF9"));
        inner.setStrokeWidth(0.9);

        StackPane pointer = new StackPane(outer, inner);
        pointer.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        pointer.setMouseTransparent(true);
        StackPane.setAlignment(pointer, Pos.TOP_CENTER);
        StackPane.setMargin(pointer, new Insets(-9, 0, 0, 0));
        pointer.setVisible(false);
        return pointer;
    }

    private static void applyRouteNodeVisualState(ToggleButton node,
                                                  StackPane wrap,
                                                  Label mainLabel,
                                                  Label subLabel,
                                                  Region underGlow,
                                                  Node topPointer,
                                                  boolean selected,
                                                  boolean endless,
                                                  boolean animate) {
        if (selected) {
            UiSupport.applyPrimaryPlate(node, 22.0, 6.0);
            node.setOpacity(1.0);
            mainLabel.setStyle(endless
                    ? "-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #141A1F;"
                    : "-fx-font-size: 14.5px; -fx-font-weight: bold; -fx-text-fill: #141A1F;");
            subLabel.setStyle("-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-text-fill: #2E261A;");
        } else {
            UiSupport.applySecondaryPlate(node, 22.0, 6.0);
            node.setOpacity(0.86);
            mainLabel.setStyle(endless
                    ? "-fx-font-size: 14px; -fx-text-fill: #F5DFB0;"
                    : "-fx-font-size: 14.5px; -fx-text-fill: #ECE6D8;");
            subLabel.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #9BB0C1;");
        }
        underGlow.setVisible(selected);
        topPointer.setVisible(selected);
        if (animate) {
            javafx.animation.TranslateTransition tt = new javafx.animation.TranslateTransition(javafx.util.Duration.millis(120), wrap);
            tt.setToY(selected ? -5.0 : 0.0);
            tt.setInterpolator(javafx.animation.Interpolator.EASE_OUT);
            javafx.animation.ScaleTransition st = new javafx.animation.ScaleTransition(javafx.util.Duration.millis(120), wrap);
            st.setToX(selected ? 1.03 : 1.0);
            st.setToY(selected ? 1.03 : 1.0);
            st.setInterpolator(javafx.animation.Interpolator.EASE_OUT);
            try {
                tt.play();
                st.play();
            } catch (Throwable ignored) {
                wrap.setTranslateY(selected ? -5.0 : 0.0);
                wrap.setScaleX(selected ? 1.03 : 1.0);
                wrap.setScaleY(selected ? 1.03 : 1.0);
            }
        } else {
            wrap.setTranslateY(selected ? -5.0 : 0.0);
            wrap.setScaleX(selected ? 1.03 : 1.0);
            wrap.setScaleY(selected ? 1.03 : 1.0);
        }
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
                                              String badgeText,
                                              boolean featuredGold,
                                              String description,
                                              boolean selected) {
        Polygon diamond = new Polygon(0.0, -5.5, 5.5, 0.0, 0.0, 5.5, -5.5, 0.0);
        diamond.setFill(selected ? (featuredGold ? GOLD_HEX : CYAN_DIAMOND) : Color.TRANSPARENT);
        diamond.setStroke(selected ? GOLD_HEX : GOLD_SOFT);
        diamond.setStrokeWidth(1.5);

        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("m4-section-title");
        titleLabel.setStyle(featuredGold
                ? "-fx-font-size: 16px; -fx-text-fill: #F5DFB0;"
                : "-fx-font-size: 14px;");
        titleLabel.setWrapText(false);

        Label badge = new Label(badgeText);
        badge.setStyle(featuredGold
                ? "-fx-background-color: rgba(198,164,104,0.22); -fx-text-fill: #F5DFB0;"
                + " -fx-border-color: #C6A468; -fx-border-width: 1px; -fx-font-size: 9.5px; -fx-font-weight: bold; -fx-padding: 1px 6px;"
                : "-fx-background-color: rgba(94,234,212,0.12); -fx-text-fill: #5EEAD4;"
                + " -fx-border-color: rgba(94,234,212,0.5); -fx-border-width: 1px; -fx-font-size: 9.5px; -fx-font-weight: bold; -fx-padding: 1px 6px;");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox titleRow = new HBox(8, diamond, titleLabel, spacer, badge);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        Label descLabel = UiSupport.muted(description);
        descLabel.setWrapText(true);
        descLabel.setPrefWidth(292);
        descLabel.setMaxWidth(292);
        VBox graphic = new VBox(3, titleRow, descLabel);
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
        if (featuredGold) {
            pill.setStyle("-fx-padding: 10px 12px;");
        }
        UiSupport.enhanceInteractiveButton(pill, false);

        pill.selectedProperty().addListener((obs, oldVal, isSel) -> {
            diamond.setFill(isSel ? (featuredGold ? GOLD_HEX : CYAN_DIAMOND) : Color.TRANSPARENT);
            diamond.setStroke(isSel ? GOLD_HEX : GOLD_SOFT);
        });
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
