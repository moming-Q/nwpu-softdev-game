package com.nwpu.dome.system;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.ConfigRepository.CardDef;
import com.nwpu.dome.api.ConfigRepository.EnemyDef;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.PlayerView;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.GameJuiceManager;
import com.nwpu.dome.engine.ImpactFrameOverlay;
import com.nwpu.dome.engine.P5CutInOverlay;
import com.nwpu.dome.engine.SpriteRenderer;
import com.nwpu.dome.engine.TacticalHudRenderer;
import com.nwpu.dome.engine.VfxFlipbookEngine;
import com.nwpu.dome.strategy.CardEffectDispatcher;
import javafx.animation.AnimationTimer;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.effect.BlendMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Random;

/**
 * 《落灰原博物志》交互式生物图鉴 + 技能演示沙盒 + 键位速查（v0.6.0 暗黑鎏金典籍双栏界面）。
 *
 * <p>严格遵守纯 {@link BlendMode#SRC_OVER} 与零 {@code setEffect} 红线，复用游戏真实
 * {@link SpriteRenderer}、{@link AssetManager}、{@link VfxFlipbookEngine}、{@link GameJuiceManager}
 * 与 {@link P5CutInOverlay}，确保图鉴内展示的生物动作、L1/L2/L3 阶跃特效及霸屏 P5 Cut-in 与实战 100% 一致。</p>
 */
public final class CodexPane extends BorderPane {

    public static final int TAB_CREATURES = 0;
    public static final int TAB_SKILLS = 1;
    public static final int TAB_CONTROLS = 2;

    private static final double STAGE_W = 928.0;
    private static final double STAGE_H = 266.0;
    private static final double SANDBOX_LOGICAL_W = 1280.0;
    private static final double SANDBOX_SCALE = STAGE_W / SANDBOX_LOGICAL_W;
    private static final double SANDBOX_CROP_Y = 178.0;

    // 预缓存暗黑鎏金画布配色与字体（零每帧分配）
    private static final LinearGradient STAGE_BG = new LinearGradient(
            0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(10, 15, 22, 0.96)),
            new Stop(0.68, Color.rgb(16, 23, 30, 0.96)),
            new Stop(1.0, Color.rgb(9, 12, 16, 0.98))
    );
    private static final Color STAGE_FLOOR = Color.rgb(20, 26, 32, 0.88);
    private static final Color STAGE_GRID = Color.rgb(200, 169, 110, 0.14);
    private static final Color GOLD_BRASS = Color.web("#C8A96E");
    private static final Color GOLD_BRIGHT = Color.web("#E2C285");
    private static final Color GOLD_DIM = Color.rgb(200, 169, 110, 0.34);
    private static final Color BONE_TEXT = Color.web("#ECE6D8");
    private static final Color MUTED_TEXT = Color.web("#9AA6B2");
    private static final Color CYAN_ACCENT = Color.web("#52D6B8");
    private static final Color DANGER_RED = Color.web("#FF3B57");
    private static final Color DANGER_FILL = Color.rgb(255, 59, 87, 0.20);
    private static final Color PARRY_GOLD_FILL = Color.rgb(255, 224, 102, 0.18);
    private static final Color PARRY_GOLD_STROKE = Color.web("#FFD166");
    private static final Color INK_DARK = Color.rgb(7, 10, 14, 0.92);
    private static final Color PLATFORM_FILL = Color.rgb(22, 30, 38, 0.92);

    private static final Font FONT_STAGE_META = Font.font("Consolas", FontWeight.BOLD, 11.5);
    private static final Font FONT_STAGE_TITLE = Font.font("STSong", FontWeight.BOLD, 16.0);
    private static final Font FONT_STAGE_TAG = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 12.0);

    /** 生物图鉴条目数据记录。 */
    public record CreatureEntry(int defId,
                                String name,
                                String subtitle,
                                String roleTag,
                                int baseHp,
                                int enhancedL1Hp,
                                boolean shielded,
                                boolean airborne,
                                boolean boss,
                                double speed,
                                int blueDustReward,
                                double visualSizePx,
                                String mechanicSummary,
                                String counterAdvice,
                                String loreQuote) {
    }

    /** 技能图鉴分类。 */
    public enum SkillKind {
        ELEMENTAL_CARD,
        VANGUARD_ACTIVE,
        ULTIMATE
    }

    /** 战术卡与主动技图鉴条目数据记录。 */
    public record SkillEntry(String id,
                             String name,
                             String badge,
                             SkillKind kind,
                             Element element,
                             String hotkey,
                             String tierStats,
                             String ashDelta,
                             String enchantMorph,
                             String combatUsage) {
    }

    private final CoverBackdropCanvas backdrop;
    private final ConfigRepository configRepository;
    private final AssetManager assetManager;
    private final SpriteRenderer spriteRenderer;
    private final Runnable onBack;

    private final List<CreatureEntry> creatureEntries;
    private final List<SkillEntry> skillEntries;

    // 独立 60FPS 活体舞台与可点击技能演示沙盒引擎
    private final GameJuiceManager stageJuice = new GameJuiceManager(new Random(20260601L));
    private final GameJuiceManager sandboxJuice = new GameJuiceManager(new Random(20260602L));
    private final P5CutInOverlay sandboxCutIn;
    private final ImpactFrameOverlay sandboxImpact;

    private final Canvas creatureStageCanvas = new Canvas(STAGE_W, STAGE_H);
    private final Canvas skillSandboxCanvas = new Canvas(STAGE_W, STAGE_H);

    // 页面切换与动态绑定控件
    private final StackPane tabContentHost = new StackPane();
    private final ToggleGroup topTabGroup = new ToggleGroup();
    private final ToggleButton[] topTabButtons = new ToggleButton[3];
    private final VBox creatureTabRoot;
    private final VBox skillTabRoot;
    private final HBox controlsTabRoot;

    // Tab 1 生物详情绑定标签
    private final Label creatureNameLabel = new Label();
    private final Label creatureSubtitleLabel = new Label();
    private final Label creatureHpPill = new Label();
    private final Label creatureShieldPill = new Label();
    private final Label creatureSpeedPill = new Label();
    private final Label creatureDustPill = new Label();
    private final Label creatureSizePill = new Label();
    private final Label creatureMechanicLabel = new Label();
    private final Label creatureCounterLabel = new Label();
    private final Label creatureLoreLabel = new Label();
    private final ToggleButton creatureChargeToggle = new ToggleButton("演示蓄力 / 攻击态");
    private final List<ToggleButton> creatureListButtons = new ArrayList<>();

    // Tab 2 技能详情绑定标签与演示按钮
    private final Label skillNameLabel = new Label();
    private final Label skillBadgeLabel = new Label();
    private final Label skillAshLabel = new Label();
    private final Label skillTierStatsLabel = new Label();
    private final Label skillMorphLabel = new Label();
    private final Label skillUsageLabel = new Label();
    private final HBox skillActionBar = new HBox(10);
    private final List<ToggleButton> skillListButtons = new ArrayList<>();

    private int activeTabIndex = TAB_CREATURES;
    private int selectedCreatureIndex = 0;
    private int selectedSkillIndex = 0;
    private boolean creatureChargeDemoActive = false;

    // 沙盒活体演武状态（标靶怪 + 阿锈 + 07 施法联动）
    private double simTimeSec = 0.0;
    private double sandboxCaptainCastRemaining = 0.0;
    private Element sandboxCaptainCastElement = Element.PURIFY_HEAT;
    private double sandboxVanguardAttackRemaining = 0.0;
    private double sandboxVanguardAttackElapsed = 0.0;
    private double sandboxParryRemaining = 0.0;
    private Element sandboxVanguardEnchant = null;
    private double sandboxVanguardEnchantRemaining = 0.0;
    private double sandboxVanguardX = 410.0;
    private double sandboxVanguardDashReturnTimer = 0.0;
    private int sandboxDummyHp = 480;
    private final int sandboxDummyMaxHp = 480;
    private double sandboxDummyStunRemaining = 0.0;
    private double sandboxDummySlowRemaining = 0.0;
    private double sandboxDummyResetRemaining = 0.0;

    private AnimationTimer timer;
    private long lastNanos = 0L;

    public CodexPane(ConfigRepository configRepository, Runnable onBack) {
        this(null, configRepository, null, onBack);
    }

    public CodexPane(UserSession session,
                     ConfigRepository configRepository,
                     AssetManager sharedAssetManager,
                     Runnable onBack) {
        this.configRepository = Objects.requireNonNull(configRepository, "configRepository");
        this.assetManager = sharedAssetManager != null ? sharedAssetManager : new AssetManager();
        this.assetManager.preloadAllKnownSprites();
        this.spriteRenderer = new SpriteRenderer(this.assetManager);
        this.onBack = onBack;

        this.stageJuice.setAssetManager(this.assetManager);
        this.sandboxJuice.setAssetManager(this.assetManager);
        this.sandboxCutIn = new P5CutInOverlay(this.assetManager);
        this.sandboxImpact = new ImpactFrameOverlay(this.assetManager, new Random(20260605L));
        this.sandboxImpact.setCallbacks(new ImpactFrameOverlay.EffectCallbacks() {
            @Override
            public void onSpawnFlipbook(String vfxKey, double x, double y, double size, double fps, double rotDeg) {
                VfxFlipbookEngine fb = sandboxJuice.getVfxFlipbookEngine();
                if (fb != null) {
                    fb.spawn(vfxKey, x, y, size, fps, rotDeg, BlendMode.SRC_OVER);
                }
            }

            @Override
            public void onAddTrauma(double trauma) {
                sandboxJuice.addTrauma(trauma);
            }

            @Override
            public void onTriggerHitstop(double seconds) {
                sandboxJuice.triggerHitstop(seconds);
            }

            @Override
            public void onSpawnShockwave(double x, double y, double maxRadius, Color color) {
                sandboxJuice.spawnShockwave(x, y, maxRadius, color);
            }

            @Override
            public void onSpawnBreakStamp(double x, double y, boolean cyanAccent) {
                sandboxJuice.spawnBreakStamp(x, y, cyanAccent);
            }
        });
        this.skillSandboxCanvas.setOnMousePressed(e -> {
            if (sandboxImpact.isBossExecutionActive()) {
                sandboxImpact.skipExecution();
            }
        });

        this.creatureEntries = buildCreatureEntries(this.configRepository);
        this.skillEntries = buildSkillEntries(this.configRepository);

        getStyleClass().add("m4-root");
        this.backdrop = new CoverBackdropCanvas(CoverBackdropCanvas.ScrimMode.CONTENT_DIM);
        this.backdrop.setManaged(false);
        getChildren().add(0, backdrop);

        // 顶部导航 + 3 页典籍页签条
        HBox topBar = UiSupport.topBar("落灰原博物志", session, "返回主菜单", this::handleBack);
        HBox tabStrip = buildTopTabStrip();
        VBox header = new VBox(0, topBar, tabStrip);
        setTop(header);

        this.creatureTabRoot = buildCreaturesTab();
        this.skillTabRoot = buildSkillsTab();
        this.controlsTabRoot = buildControlsTab();

        tabContentHost.setPadding(new Insets(14, 24, 18, 24));
        tabContentHost.getChildren().setAll(creatureTabRoot);
        setCenter(tabContentHost);

        selectCreature(0);
        selectSkill(0);
        selectTab(TAB_CREATURES);
        renderStageFrame();

        initAnimationTimer();
        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                startAnimation();
            } else {
                stopAnimation();
            }
        });
    }

    private HBox buildTopTabStrip() {
        String[] titles = {
                "Ⅰ · 落灰原生物图鉴 (5)",
                "Ⅱ · 战术卡与技能演示 (8)",
                "Ⅲ · 键位与机制速查"
        };
        HBox strip = new HBox(10);
        strip.setAlignment(Pos.CENTER_LEFT);
        strip.setPadding(new Insets(10, 26, 10, 26));
        strip.getStyleClass().add("m4-codex-tabstrip");

        for (int i = 0; i < titles.length; i++) {
            final int tabIdx = i;
            ToggleButton btn = new ToggleButton(titles[i]);
            btn.setToggleGroup(topTabGroup);
            btn.getStyleClass().add("m4-codex-tab");
            btn.setOnAction(e -> {
                btn.setSelected(true);
                selectTab(tabIdx);
            });
            topTabButtons[i] = btn;
            strip.getChildren().add(btn);
        }
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label badge = UiSupport.muted("60FPS 实时引擎渲染 · 支持点击试放 L1 / L2 / L3 满级演出与 P5 Cut-in");
        strip.getChildren().addAll(spacer, badge);
        return strip;
    }

    private VBox buildCreaturesTab() {
        // 左侧 5 种生物目录
        VBox listBox = new VBox(8);
        listBox.setPrefWidth(268);
        listBox.setMinWidth(250);
        listBox.getStyleClass().add("m4-dossier-panel");

        Label listHeader = new Label("落灰原生态档案  ·  05");
        listHeader.getStyleClass().add("m4-serif-subtitle");
        Region rule = new Region();
        rule.getStyleClass().add("m4-gold-rule");
        listBox.getChildren().addAll(listHeader, rule);

        ToggleGroup group = new ToggleGroup();
        for (int i = 0; i < creatureEntries.size(); i++) {
            final int idx = i;
            CreatureEntry entry = creatureEntries.get(i);
            ToggleButton item = new ToggleButton();
            item.setToggleGroup(group);
            item.setMaxWidth(Double.MAX_VALUE);
            item.getStyleClass().add("m4-codex-item");

            Label title = new Label(entry.name());
            title.getStyleClass().add("m4-codex-item-title");
            Label tag = new Label(entry.roleTag() + " · " + (int) entry.visualSizePx() + "px");
            tag.getStyleClass().add("m4-muted");
            VBox content = new VBox(2, title, tag);
            item.setGraphic(content);
            item.setOnAction(e -> {
                item.setSelected(true);
                selectCreature(idx);
            });
            creatureListButtons.add(item);
            listBox.getChildren().add(item);
        }

        // 右侧：顶部 60FPS 活体舞台 + 下方典籍卡片
        StackPane stageFrame = new StackPane(creatureStageCanvas);
        stageFrame.getStyleClass().add("m4-codex-stage");
        stageFrame.setMaxWidth(Double.MAX_VALUE);
        stageFrame.setPrefHeight(STAGE_H + 6);

        Button hitBtn = UiSupport.secondaryButton("模拟受击闪白");
        hitBtn.setOnAction(e -> triggerCreatureHitDemo());
        creatureChargeToggle.getStyleClass().add("m4-secondary");
        creatureChargeToggle.setOnAction(e -> {
            creatureChargeDemoActive = creatureChargeToggle.isSelected();
            renderStageFrame();
        });
        Region stageSpacer = new Region();
        HBox.setHgrow(stageSpacer, Priority.ALWAYS);
        creatureLoreLabel.getStyleClass().add("m4-muted");
        HBox stageControls = new HBox(10, hitBtn, creatureChargeToggle, stageSpacer, creatureLoreLabel);
        stageControls.setAlignment(Pos.CENTER_LEFT);

        // 下方典籍详情卡片
        VBox dossier = new VBox(10);
        dossier.getStyleClass().add("m4-dossier-panel");
        VBox.setVgrow(dossier, Priority.ALWAYS);

        creatureNameLabel.getStyleClass().add("m4-page-title");
        creatureSubtitleLabel.getStyleClass().add("m4-serif-subtitle");
        HBox titleRow = new HBox(12, creatureNameLabel, creatureSubtitleLabel);
        titleRow.setAlignment(Pos.BASELINE_LEFT);

        for (Label pill : List.of(creatureHpPill, creatureShieldPill, creatureSpeedPill, creatureDustPill, creatureSizePill)) {
            pill.getStyleClass().add("m4-codex-stat-pill");
        }
        HBox statsRow = new HBox(8, creatureHpPill, creatureShieldPill, creatureSpeedPill, creatureDustPill, creatureSizePill);
        statsRow.setAlignment(Pos.CENTER_LEFT);

        VBox mechBox = createDossierSubCard("核心攻击机制 · 弹幕与蓄力弱点", creatureMechanicLabel);
        VBox counterBox = createDossierSubCard("推荐克制卡牌与实战打法", creatureCounterLabel);
        HBox.setHgrow(mechBox, Priority.ALWAYS);
        HBox.setHgrow(counterBox, Priority.ALWAYS);
        HBox detailColumns = new HBox(12, mechBox, counterBox);

        dossier.getChildren().addAll(titleRow, statsRow, detailColumns);

        VBox rightCol = new VBox(10, stageFrame, stageControls, dossier);
        HBox.setHgrow(rightCol, Priority.ALWAYS);

        HBox split = new HBox(16, listBox, rightCol);
        VBox.setVgrow(split, Priority.ALWAYS);
        return new VBox(split);
    }

    private VBox buildSkillsTab() {
        // 左侧 8 项技能/卡牌目录（4 卡 + 阿锈 3 主动技 + 灰纹共鸣大招）
        VBox listContent = new VBox(7);
        listContent.setPadding(new Insets(2, 4, 2, 2));
        ToggleGroup group = new ToggleGroup();
        for (int i = 0; i < skillEntries.size(); i++) {
            final int idx = i;
            SkillEntry entry = skillEntries.get(i);
            ToggleButton item = new ToggleButton();
            item.setToggleGroup(group);
            item.setMaxWidth(Double.MAX_VALUE);
            item.getStyleClass().add("m4-codex-item");

            Label title = new Label(entry.name());
            title.getStyleClass().add("m4-codex-item-title");
            Label meta = new Label(entry.badge() + "  ·  " + entry.hotkey());
            meta.getStyleClass().add("m4-muted");
            item.setGraphic(new VBox(2, title, meta));
            item.setOnAction(e -> {
                item.setSelected(true);
                selectSkill(idx);
            });
            skillListButtons.add(item);
            listContent.getChildren().add(item);
        }

        ScrollPane listScroll = new ScrollPane(listContent);
        listScroll.setFitToWidth(true);
        listScroll.getStyleClass().add("m4-scroll");
        VBox.setVgrow(listScroll, Priority.ALWAYS);

        Label listHeader = new Label("战术卡与主动技  ·  08");
        listHeader.getStyleClass().add("m4-serif-subtitle");
        Region rule = new Region();
        rule.getStyleClass().add("m4-gold-rule");
        VBox leftRail = new VBox(8, listHeader, rule, listScroll);
        leftRail.setPrefWidth(276);
        leftRail.setMinWidth(260);
        leftRail.getStyleClass().add("m4-dossier-panel");

        // 右侧：顶部 60FPS 实时可点击演示沙盒 + 试放按钮条 + 数值详情卡
        StackPane sandboxFrame = new StackPane(skillSandboxCanvas);
        sandboxFrame.getStyleClass().add("m4-codex-stage");
        sandboxFrame.setMaxWidth(Double.MAX_VALUE);
        sandboxFrame.setPrefHeight(STAGE_H + 6);

        skillActionBar.setAlignment(Pos.CENTER_LEFT);

        VBox dossier = new VBox(8);
        dossier.getStyleClass().add("m4-dossier-panel");
        VBox.setVgrow(dossier, Priority.ALWAYS);

        skillNameLabel.getStyleClass().add("m4-page-title");
        skillBadgeLabel.getStyleClass().add("m4-codex-stat-pill");
        skillAshLabel.getStyleClass().add("m4-codex-stat-pill");
        HBox headerRow = new HBox(10, skillNameLabel, skillBadgeLabel, skillAshLabel);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        VBox statsBox = createDossierSubCard("L1 / L2 / L3 阶跃数值与机制参数", skillTierStatsLabel);
        statsBox.setPrefWidth(366);
        VBox morphBox = createDossierSubCard("右键附魔武器变身 & 实战用法", skillMorphLabel);
        morphBox.setPrefWidth(272);
        VBox usageBox = createDossierSubCard("连携战术建议", skillUsageLabel);
        usageBox.setPrefWidth(258);
        HBox.setHgrow(statsBox, Priority.ALWAYS);
        HBox.setHgrow(morphBox, Priority.ALWAYS);
        HBox.setHgrow(usageBox, Priority.ALWAYS);
        HBox cols = new HBox(10, statsBox, morphBox, usageBox);
        VBox.setVgrow(cols, Priority.ALWAYS);

        dossier.getChildren().addAll(headerRow, cols);

        VBox rightCol = new VBox(10, sandboxFrame, skillActionBar, dossier);
        HBox.setHgrow(rightCol, Priority.ALWAYS);

        HBox split = new HBox(16, leftRail, rightCol);
        VBox.setVgrow(split, Priority.ALWAYS);
        return new VBox(split);
    }

    private HBox buildControlsTab() {
        VBox col1 = createQuickRefColumn(
                "一 · 左右手黄金分权键位",
                "左手键盘 · 地面先锋【阿锈】",
                "• [A / D] 或 [← / →]：左右机动走位\n"
                        + "• [W / ↑]：跳跃 / 二段跳（躲贴地冲击波与沙潮）\n"
                        + "• [Space 按住] / [J]：三段高频连斩（1/2 段微击退）\n"
                        + "• [Shift / K]：冲刺 / 极限闪避（+10 尘 + 下击必破绽）\n"
                        + "• [E / U]：电弧剑气（3.5s CD，穿透并斩碎敌方圆弹）\n"
                        + "• [C / I]：铁壁弹反（115px，3× 反弹圆弹并晕近战）\n"
                        + "• [G]：阿锈复苏耗尽时耗 35 蓝尘紧急拉起\n"
                        + "• [V]：开关阿锈自动弹反走砍 AI（指挥官模式默认开）",
                "右手鼠标 · 高台指挥【拓荒者 07】",
                "• 滚轮 / [1–6]：切换选中手牌（120ms 防抖）\n"
                        + "• 左键拖拽塔罗牌：拎起卡面至战场施放，拖至同名卡合成\n"
                        + "• 左键按住战场：预览真实 L1/L2/L3 范围圈并锁定敌人\n"
                        + "• 右键单击战场：零拖拽直接将选中牌附魔给阿锈！\n"
                        + "• [Q] 抽牌 · [F / 中键] 一键合成 · [X] 抑制剂降温\n"
                        + "• [R] 灰纹共鸣大招 · [T] 12s 声波打断 · [Tab] 0.0x 战术冻结"
        );

        VBox col2 = createQuickRefColumn(
                "二 · 灰纹四段联动与三结局",
                "灰纹值（0 – 100）四段体感变化",
                "• 0 – 35【白垩净化 · 机动强化】：\n"
                        + "  阿锈移速 +8%、冲刺冷却 -15%、冷白结晶刀光。\n"
                        + "• 36 – 69【灰纹平衡 · 标准稳态】：\n"
                        + "  攻防均衡，无暴走风险。\n"
                        + "• 70 – 99【苔庭共生 · 预知强化】：\n"
                        + "  敌人前摇与红圈预警提前 +0.35s、受击无敌帧 +0.10s、荧绿菌丝刀光与四角生态暗角。\n"
                        + "• 100【暴走过载 · 危险惩罚】：\n"
                        + "  全场暴走爆发并锁牌 5s！请及时按 [X] 用抑制剂或白垩净化牌降温。",
                "1-3 通关三结局分支判定",
                "• 灰纹 ≤ 30：【白垩黎明】高热净化地表灰雾\n"
                        + "• 灰纹 31–69：【归穹平衡】地下与地表共存呼吸\n"
                        + "• 灰纹 ≥ 70：【苔庭开门】菌丝让路推开共生之门"
        );

        VBox col3 = createQuickRefColumn(
                "三 · 胜负法则与核心闭环",
                "圆弹 vs 尖弹 · 消弹爆蓝尘法则",
                "• 【圆弹】（收缩红圈落点）：可被铁壁弹反 [C]、电弧剑气 [E]、声波震碎、气浪 3× 反弹；每消除/反弹 1 颗原地爆 +3 蓝尘飞回 07！\n"
                        + "• 【尖弹】（闪蛾细红预瞄菱针）与【贴地沙潮/岩刺波】：不可弹反，必须靠跳跃 [W] 或冲刺极闪规避！\n"
                        + "• 信标自带 1 层每 10s 自动恢复的被动防流弹青盾。",
                "三阶合成质变 · 词条 · 胜负条件",
                "• L1 基准 → L2 伤害跃升 2.2× / 半径 +45px → L3 满级核爆 4.6× / 半径 +95px + 真名宣召特写！\n"
                        + "• 第 2 / 3 波自动弹出【战地增幅三选一】（0.0x 暂停），词条可叠加构筑流派。\n"
                        + "• 清空全部 3 波（含精英与潮喉 Boss）判胜；前哨信标血量归零判败。"
        );

        HBox.setHgrow(col1, Priority.ALWAYS);
        HBox.setHgrow(col2, Priority.ALWAYS);
        HBox.setHgrow(col3, Priority.ALWAYS);
        HBox grid = new HBox(14, col1, col2, col3);
        grid.setAlignment(Pos.TOP_CENTER);
        return grid;
    }

    private VBox createQuickRefColumn(String mainTitle,
                                      String sec1Title, String sec1Body,
                                      String sec2Title, String sec2Body) {
        VBox col = new VBox(12);
        col.getStyleClass().add("m4-dossier-panel");
        col.setMaxWidth(Double.MAX_VALUE);

        Label title = new Label(mainTitle);
        title.getStyleClass().add("m4-section-title");
        Region rule = new Region();
        rule.getStyleClass().add("m4-gold-rule");

        Label b1 = new Label(sec1Body);
        Label b2 = new Label(sec2Body);
        VBox box1 = createDossierSubCard(sec1Title, b1);
        VBox box2 = createDossierSubCard(sec2Title, b2);
        VBox.setVgrow(box1, Priority.ALWAYS);

        col.getChildren().addAll(title, rule, box1, box2);
        return col;
    }

    private VBox createDossierSubCard(String heading, Label bodyLabel) {
        Label h = new Label(heading);
        h.getStyleClass().add("m4-codex-card-heading");
        bodyLabel.getStyleClass().add("m4-codex-card-body");
        bodyLabel.setWrapText(true);
        VBox box = new VBox(6, h, bodyLabel);
        box.getStyleClass().add("m4-codex-subcard");
        return box;
    }

    // ==================== 交互控制 API（同时支持按钮点击与无头单测） ====================

    public void selectTab(int tabIndex) {
        int clamped = Math.max(0, Math.min(2, tabIndex));
        this.activeTabIndex = clamped;
        if (topTabButtons[clamped] != null) {
            topTabButtons[clamped].setSelected(true);
        }
        switch (clamped) {
            case TAB_CREATURES -> tabContentHost.getChildren().setAll(creatureTabRoot);
            case TAB_SKILLS -> tabContentHost.getChildren().setAll(skillTabRoot);
            default -> tabContentHost.getChildren().setAll(controlsTabRoot);
        }
        renderStageFrame();
    }

    public int getActiveTabIndex() {
        return activeTabIndex;
    }

    public void selectCreature(int index) {
        if (creatureEntries.isEmpty()) {
            return;
        }
        int clamped = Math.max(0, Math.min(creatureEntries.size() - 1, index));
        this.selectedCreatureIndex = clamped;
        if (clamped < creatureListButtons.size()) {
            creatureListButtons.get(clamped).setSelected(true);
        }
        CreatureEntry e = creatureEntries.get(clamped);
        creatureNameLabel.setText(e.name());
        creatureSubtitleLabel.setText(e.subtitle());
        creatureHpPill.setText("生命 " + e.baseHp() + "（实战 " + e.enhancedL1Hp() + "）");
        creatureShieldPill.setText(e.shielded() ? "护盾 重甲蓝盾" : (e.boss() ? "护盾 三阶深渊盾" : "护盾 无"));
        creatureSpeedPill.setText(String.format(Locale.ROOT, "移速 %.0f px/s", e.speed()));
        creatureDustPill.setText("蓝尘赏金 +" + e.blueDustReward());
        creatureSizePill.setText(String.format(Locale.ROOT, "体型 %.0fpx", e.visualSizePx()));
        creatureMechanicLabel.setText(e.mechanicSummary());
        creatureCounterLabel.setText(e.counterAdvice());
        creatureLoreLabel.setText("「" + e.loreQuote() + "」");
        stageJuice.clear();
        renderStageFrame();
    }

    public int getSelectedCreatureIndex() {
        return selectedCreatureIndex;
    }

    public void selectSkill(int index) {
        if (skillEntries.isEmpty()) {
            return;
        }
        int clamped = Math.max(0, Math.min(skillEntries.size() - 1, index));
        this.selectedSkillIndex = clamped;
        if (clamped < skillListButtons.size()) {
            skillListButtons.get(clamped).setSelected(true);
        }
        SkillEntry s = skillEntries.get(clamped);
        skillNameLabel.setText(s.name());
        skillBadgeLabel.setText(s.badge() + "  ·  " + s.hotkey());
        skillAshLabel.setText("灰纹影响：" + s.ashDelta());
        skillTierStatsLabel.setText(s.tierStats());
        skillMorphLabel.setText(s.enchantMorph());
        skillUsageLabel.setText(s.combatUsage());

        rebuildSkillActionButtons(s);
        sandboxCutIn.cancel();
        sandboxImpact.cancelAndRestoreAudio();
        sandboxJuice.clear();
        resetSandboxDummy();
        renderStageFrame();
    }

    public int getSelectedSkillIndex() {
        return selectedSkillIndex;
    }

    private void rebuildSkillActionButtons(SkillEntry entry) {
        skillActionBar.getChildren().clear();
        if (entry.kind() == SkillKind.ELEMENTAL_CARD) {
            Button b1 = UiSupport.secondaryButton("[试放 L1]");
            b1.setOnAction(e -> triggerSkillDemo(1));
            Button b2 = UiSupport.secondaryButton("[试放 L2]");
            b2.setOnAction(e -> triggerSkillDemo(2));
            Button b3 = UiSupport.primaryButton("[试放 L3 满级演出]");
            b3.setOnAction(e -> triggerSkillDemo(3));
            Button bEnchant = UiSupport.secondaryButton("右键附魔阿锈示范");
            bEnchant.setOnAction(e -> triggerEnchantDemo(entry.element()));
            skillActionBar.getChildren().addAll(b1, b2, b3, bEnchant);
        } else if (entry.kind() == SkillKind.VANGUARD_ACTIVE) {
            Button run = UiSupport.primaryButton("[立即演示]");
            run.setOnAction(e -> triggerSkillDemo(1));
            skillActionBar.getChildren().add(run);
        } else {
            Button p = UiSupport.secondaryButton("[白垩焚天]");
            p.setOnAction(e -> triggerUltimateDemo(20));
            Button r = UiSupport.secondaryButton("[信标脉冲]");
            r.setOnAction(e -> triggerUltimateDemo(50));
            Button s = UiSupport.secondaryButton("[苔庭共鸣]");
            s.setOnAction(e -> triggerUltimateDemo(85));
            Button dual = UiSupport.primaryButton("[试放 双极共鸣闪帧]");
            dual.setOnAction(e -> triggerDualResonanceDemo());
            Button exec = UiSupport.primaryButton("[试放 潮喉斩断处决]");
            exec.setOnAction(e -> triggerBossExecutionDemo());
            skillActionBar.getChildren().addAll(p, r, s, dual, exec);
        }
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label tip = UiSupport.muted("实时驱动 VfxFlipbookEngine + GameJuiceManager + P5CutInOverlay");
        skillActionBar.getChildren().addAll(spacer, tip);
    }

    /** Tab 1 生物舞台：触发受击闪白、受击挤压、斩击爆花与伤害飘字。 */
    public void triggerCreatureHitDemo() {
        CreatureEntry e = creatureEntries.get(selectedCreatureIndex);
        stageJuice.triggerEnemySquash(e.defId());
        double cx = STAGE_W * 0.5;
        double cy = e.boss() ? 156.0 : (e.airborne() ? 132.0 : 176.0);
        stageJuice.spawnHitImpactFlipbook(cx, cy);
        stageJuice.spawnHitSparks(cx, cy, 1, GOLD_BRIGHT, 10);
        stageJuice.spawnDamagePopup(cx, cy - 34.0, "-128", GOLD_BRIGHT, true);
        stageJuice.addTrauma(0.24);
    }

    /** Tab 1 生物舞台：切换蓄力/攻击态展示。 */
    public void toggleCreatureChargeDemo() {
        creatureChargeDemoActive = !creatureChargeDemoActive;
        creatureChargeToggle.setSelected(creatureChargeDemoActive);
    }

    /** Tab 2 技能沙盒：立即演示当前选中技能/卡牌（tier = 1 / 2 / 3）。 */
    public void triggerSkillDemo(int tier) {
        if (skillEntries.isEmpty()) {
            return;
        }
        SkillEntry entry = skillEntries.get(selectedSkillIndex);
        double dummyX = 835.0;
        double dummyY = 498.0;
        double captainPalmX = 230.0;
        double captainPalmY = 314.0;

        if (entry.kind() == SkillKind.ELEMENTAL_CARD) {
            int clampedTier = Math.max(1, Math.min(3, tier));
            Element el = entry.element();
            double radius = CardEffectDispatcher.resolveEffectiveRadius(el, clampedTier, true);
            int damage = estimateDemoCardDamage(el, clampedTier);

            sandboxCaptainCastRemaining = 0.45;
            sandboxCaptainCastElement = el;
            sandboxJuice.spawnResonanceBeam(captainPalmX, captainPalmY, dummyX, dummyY, colorForElement(el));
            sandboxJuice.spawnTieredSpellVfx(dummyX, dummyY, radius, el, clampedTier, null);
            applyDummyHit(damage, el, clampedTier >= 3);
            if (el == Element.SONIC_STUN) {
                sandboxDummyStunRemaining = clampedTier >= 3 ? 3.5 : 2.0;
            } else if (el == Element.SPORE_SLOW) {
                sandboxDummySlowRemaining = clampedTier >= 3 ? 5.0 : 3.2;
            }
            return;
        }

        if (entry.kind() == SkillKind.ULTIMATE) {
            triggerUltimateDemo(tier == 1 ? 20 : (tier == 2 ? 50 : 85));
            return;
        }

        // 阿锈 3 个主动技能演示
        switch (entry.id()) {
            case "vanguard_arc_wave" -> {
                sandboxVanguardAttackRemaining = 0.32;
                sandboxVanguardAttackElapsed = 0.0;
                sandboxJuice.spawnMeleeSlash(sandboxVanguardX + 36.0, 496.0, 1, 3, Element.SONIC_STUN);
                VfxFlipbookEngine fb = sandboxJuice.getVfxFlipbookEngine();
                if (fb != null) {
                    fb.spawn(VfxFlipbookEngine.VFX_ARC_WAVE, (sandboxVanguardX + dummyX) * 0.52, 492.0,
                            180.0, 18.0, 0.0, BlendMode.SRC_OVER);
                    fb.spawn(VfxFlipbookEngine.VFX_ARC_WAVE, dummyX - 30.0, 492.0,
                            200.0, 16.0, 0.0, BlendMode.SRC_OVER);
                }
                sandboxJuice.spawnHitImpactFlipbook(dummyX, 492.0);
                sandboxJuice.spawnDustOrbs(dummyX - 80.0, 480.0, 2);
                applyDummyHit(96, Element.SONIC_STUN, true);
            }
            case "vanguard_parry" -> {
                sandboxParryRemaining = 0.48;
                sandboxJuice.spawnBreakImpactFlipbook(sandboxVanguardX + 42.0, 488.0);
                sandboxJuice.spawnResonanceBeam(sandboxVanguardX + 42.0, 488.0, dummyX, 492.0, PARRY_GOLD_STROKE);
                sandboxJuice.spawnBreakStamp(dummyX, 464.0, true);
                sandboxJuice.spawnShockwave(sandboxVanguardX + 20.0, 492.0, 130.0, PARRY_GOLD_STROKE);
                sandboxJuice.spawnDustOrbs(sandboxVanguardX + 42.0, 480.0, 3);
                sandboxDummyStunRemaining = 2.0;
                applyDummyHit(150, Element.GALE_KNOCKBACK, true);
            }
            default -> {
                // 极限闪避：生成 3 道青色浪客冲刺残影 + 必破绽重斩 + 返还 +10 蓝尘
                sandboxJuice.spawnDashAfterimage(350.0, 508.0, 1);
                sandboxJuice.spawnDashAfterimage(430.0, 508.0, 1);
                sandboxJuice.spawnDashAfterimage(510.0, 508.0, 1);
                sandboxVanguardX = 600.0;
                sandboxVanguardDashReturnTimer = 0.72;
                sandboxVanguardAttackRemaining = 0.30;
                sandboxVanguardAttackElapsed = 0.0;
                sandboxJuice.spawnShockwave(560.0, 496.0, 96.0, CYAN_ACCENT);
                sandboxJuice.spawnDamagePopup(560.0, 438.0, "极闪 +10蓝尘 · 必破绽!", CYAN_ACCENT, true);
                sandboxJuice.spawnMeleeSlash(630.0, 496.0, 1, 3, Element.GALE_KNOCKBACK);
                sandboxJuice.spawnBreakStamp(dummyX, 464.0, false);
                sandboxJuice.spawnDustOrbs(560.0, 490.0, 3);
                applyDummyHit(135, Element.GALE_KNOCKBACK, true);
            }
        }
    }

    private void triggerEnchantDemo(Element element) {
        if (element == null) {
            return;
        }
        sandboxCaptainCastRemaining = 0.45;
        sandboxCaptainCastElement = element;
        sandboxVanguardEnchant = element;
        sandboxVanguardEnchantRemaining = 6.0;
        sandboxVanguardAttackRemaining = 0.30;
        sandboxVanguardAttackElapsed = 0.0;
        sandboxJuice.spawnResonanceBeam(230.0, 314.0, sandboxVanguardX, 492.0, GOLD_BRIGHT);
        sandboxJuice.spawnMeleeSlash(sandboxVanguardX + 34.0, 496.0, 1, 3, element);
        sandboxJuice.spawnDamagePopup(sandboxVanguardX, 426.0,
                "附魔 → " + TacticalHudRenderer.resolveEnchantWeaponName(element), GOLD_BRIGHT, true);
    }

    private void triggerUltimateDemo(int ashMark) {
        sandboxImpact.cancelAndRestoreAudio();
        sandboxCaptainCastRemaining = 0.45;
        sandboxCaptainCastElement = Element.SONIC_STUN;
        sandboxCutIn.trigger(ashMark, () -> {
            sandboxJuice.addTrauma(0.75);
            sandboxJuice.spawnShockwave(640.0, 380.0, 520.0, CYAN_ACCENT);
            sandboxJuice.spawnShockwave(640.0, 380.0, 340.0, GOLD_BRIGHT);
            applyDummyHit(260, Element.SONIC_STUN, true);
            sandboxDummyStunRemaining = 2.4;
        });
    }

    /** Tab 2 沙盒彩蛋：一键试放档位 2「双极共鸣闪帧」（阿锈 2 帧闪黑 → 0.12s → 07 2 帧闪白 → 爆发）。 */
    public void triggerDualResonanceDemo() {
        sandboxCutIn.cancel();
        sandboxCaptainCastRemaining = 0.45;
        sandboxCaptainCastElement = Element.SONIC_STUN;
        EnemyView dummy = new EnemyView(
                999, 4, "演武标靶 · 重甲锈犬",
                835.0, 502.0, 26.0,
                Math.max(1, sandboxDummyHp), sandboxDummyMaxHp,
                false, true, 120, false, false, false, 0);
        sandboxImpact.triggerDualUltimateResonance(212.0, 370.0, sandboxVanguardX, 508.0,
                835.0, 480.0, List.of(dummy));
        applyDummyHit(220, Element.SONIC_STUN, true);
    }

    /** Tab 2 沙盒彩蛋：一键试放最高光档位 3「潮喉 2.50s 斩断解体处决」。 */
    public void triggerBossExecutionDemo() {
        sandboxCutIn.cancel();
        sandboxJuice.clear();
        sandboxImpact.triggerBossExecution(820.0, 478.0, 3, 520.0, 508.0, null);
    }

    public ImpactFrameOverlay getSandboxImpact() {
        return sandboxImpact;
    }

    private void applyDummyHit(int damage, Element el, boolean crit) {
        sandboxJuice.triggerEnemySquash(999);
        sandboxJuice.spawnDamagePopup(835.0, 444.0, "-" + damage, colorForElement(el), crit);
        sandboxJuice.spawnHitSparks(835.0, 494.0, 1, colorForElement(el), crit ? 14 : 8);
        sandboxDummyHp = Math.max(0, sandboxDummyHp - damage);
        if (sandboxDummyHp <= 0) {
            sandboxDummyResetRemaining = 0.85;
            sandboxJuice.spawnDustOrbs(835.0, 494.0, 3);
        }
    }

    private void resetSandboxDummy() {
        sandboxDummyHp = sandboxDummyMaxHp;
        sandboxDummyStunRemaining = 0.0;
        sandboxDummySlowRemaining = 0.0;
        sandboxDummyResetRemaining = 0.0;
        sandboxVanguardX = 410.0;
        sandboxVanguardDashReturnTimer = 0.0;
        sandboxParryRemaining = 0.0;
        sandboxVanguardAttackRemaining = 0.0;
        sandboxCaptainCastRemaining = 0.0;
    }

    // ==================== 60FPS 模拟与渲染管线（纯 SRC_OVER，零 setEffect） ====================

    private void initAnimationTimer() {
        this.timer = new AnimationTimer() {
            @Override
            public void handle(long now) {
                if (lastNanos == 0L) {
                    lastNanos = now;
                    renderStageFrame();
                    return;
                }
                double dt = Math.min(0.05, Math.max(0.0, (now - lastNanos) / 1_000_000_000.0));
                lastNanos = now;
                stepSimulation(dt);
                renderStageFrame();
            }
        };
    }

    public void startAnimation() {
        if (timer != null) {
            lastNanos = 0L;
            timer.start();
        }
    }

    public void stopAnimation() {
        if (timer != null) {
            timer.stop();
        }
        backdrop.stopAnimation();
    }

    /** 推进图鉴活体舞台与技能演武沙盒状态（同时供 60FPS 动画循环与无头/截图测试调用）。 */
    public void stepSimulation(double dt) {
        if (dt <= 0.0) {
            return;
        }
        double clamped = Math.min(0.10, dt);
        simTimeSec += clamped;
        stageJuice.update(clamped);
        sandboxCutIn.update(clamped);
        sandboxImpact.update(clamped);
        sandboxJuice.update(clamped);

        if (sandboxCaptainCastRemaining > 0.0) {
            sandboxCaptainCastRemaining = Math.max(0.0, sandboxCaptainCastRemaining - clamped);
        }
        if (sandboxVanguardAttackRemaining > 0.0) {
            sandboxVanguardAttackRemaining = Math.max(0.0, sandboxVanguardAttackRemaining - clamped);
            sandboxVanguardAttackElapsed += clamped;
        }
        if (sandboxParryRemaining > 0.0) {
            sandboxParryRemaining = Math.max(0.0, sandboxParryRemaining - clamped);
        }
        if (sandboxVanguardEnchantRemaining > 0.0) {
            sandboxVanguardEnchantRemaining = Math.max(0.0, sandboxVanguardEnchantRemaining - clamped);
            if (sandboxVanguardEnchantRemaining <= 0.0) {
                sandboxVanguardEnchant = null;
            }
        }
        if (sandboxVanguardDashReturnTimer > 0.0) {
            sandboxVanguardDashReturnTimer = Math.max(0.0, sandboxVanguardDashReturnTimer - clamped);
            if (sandboxVanguardDashReturnTimer <= 0.0) {
                sandboxVanguardX = 410.0;
            }
        }
        if (sandboxDummyStunRemaining > 0.0) {
            sandboxDummyStunRemaining = Math.max(0.0, sandboxDummyStunRemaining - clamped);
        }
        if (sandboxDummySlowRemaining > 0.0) {
            sandboxDummySlowRemaining = Math.max(0.0, sandboxDummySlowRemaining - clamped);
        }
        if (sandboxDummyResetRemaining > 0.0) {
            sandboxDummyResetRemaining = Math.max(0.0, sandboxDummyResetRemaining - clamped);
            if (sandboxDummyResetRemaining <= 0.0) {
                sandboxDummyHp = sandboxDummyMaxHp;
            }
        }
    }

    /** 立即渲染当前激活页签的 60FPS Canvas 画面。 */
    public void renderStageFrame() {
        if (activeTabIndex == TAB_CREATURES) {
            renderCreatureStage(creatureStageCanvas.getGraphicsContext2D());
        } else if (activeTabIndex == TAB_SKILLS) {
            renderSkillSandbox(skillSandboxCanvas.getGraphicsContext2D());
        }
    }

    private void renderCreatureStage(GraphicsContext g) {
        if (g == null || creatureEntries.isEmpty()) {
            return;
        }
        CreatureEntry entry = creatureEntries.get(selectedCreatureIndex);
        double w = creatureStageCanvas.getWidth();
        double h = creatureStageCanvas.getHeight();

        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        g.clearRect(0, 0, w, h);
        drawStageBackdrop(g, w, h, 214.0,
                "SPECIMEN #0" + entry.defId() + "  //  " + entry.roleTag(),
                "VISUAL DRAW BOX: " + (int) entry.visualSizePx() + "px"
                        + (spriteRenderer.hasEnemyDynamicSheet(entry.defId()) ? "  ·  MULTI-FRAME SHEET" : "  ·  LIVE RIG"));

        g.save();
        g.translate(stageJuice.getShakeOffsetX() * 0.5, stageJuice.getShakeOffsetY() * 0.5);

        double cx = w * 0.5;
        boolean hitFlash = stageJuice.isEnemyHitFlashing(entry.defId());
        double sx = stageJuice.getEnemyScaleX(entry.defId());
        double sy = stageJuice.getEnemyScaleY(entry.defId());

        double bossChargeProg = creatureChargeDemoActive ? ((simTimeSec * 0.55) % 1.0) : 0.0;
        if (entry.boss()) {
            // 416px 潮喉整体等比缩放 0.55× 完整收纳进 266px 高舞台，蓄力剑锋与地面裂纹零裁切
            EnemyView bossView = new EnemyView(
                    entry.defId(), 5, entry.name(),
                    cx, 478.0, 46.0,
                    entry.enhancedL1Hp(), entry.enhancedL1Hp(),
                    false, creatureChargeDemoActive, creatureChargeDemoActive ? 220 : 0,
                    false, false, true, creatureChargeDemoActive ? 3 : 1);
            g.save();
            g.translate(cx, 240.0);
            g.scale(0.55, 0.55);
            g.translate(-cx, -524.0);
            spriteRenderer.renderEnemy(g, bossView, hitFlash, sx, sy,
                    creatureChargeDemoActive, bossChargeProg, false, 0.0, simTimeSec);
            g.restore();
        } else {
            double entityY = entry.airborne() ? 132.0 : 174.0;
            double radius = switch (entry.defId()) {
                case 2, 3 -> 20.0;
                case 4 -> 26.0;
                default -> 18.0;
            };
            EnemyView view = new EnemyView(
                    entry.defId(), entry.defId(), entry.name(),
                    cx, entityY, radius,
                    entry.enhancedL1Hp(), entry.enhancedL1Hp(),
                    entry.airborne(), entry.shielded(), entry.shielded() ? 140 : 0,
                    false, false, false, 0);

            if (creatureChargeDemoActive) {
                double wp = (simTimeSec * 1.4) % 1.0;
                double wr = entry.visualSizePx() * 0.44 + wp * 22.0;
                g.setFill(DANGER_FILL);
                g.fillOval(cx - wr, entityY - wr, wr * 2.0, wr * 2.0);
                g.setStroke(DANGER_RED);
                g.setLineWidth(3.0);
                g.strokeOval(cx - wr, entityY - wr, wr * 2.0, wr * 2.0);
            }

            // 居中略放大展示细节笔触，保留不同怪之间的真实体型落差（战狼 134px 远大于灰螨 78px）
            g.save();
            g.translate(cx, 208.0);
            g.scale(1.14, 1.14);
            g.translate(-cx, -196.0);
            spriteRenderer.renderEnemy(g, view, hitFlash, sx, sy, false, 0.0, false, 0.0, simTimeSec);
            g.restore();
        }

        stageJuice.renderWorldEffects(g);
        g.restore();
        g.restore();
    }

    private void renderSkillSandbox(GraphicsContext g) {
        if (g == null || skillEntries.isEmpty()) {
            return;
        }
        SkillEntry entry = skillEntries.get(selectedSkillIndex);
        double w = skillSandboxCanvas.getWidth();
        double h = skillSandboxCanvas.getHeight();

        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        g.clearRect(0, 0, w, h);
        drawStageBackdrop(g, w, h, (530.0 - SANDBOX_CROP_Y) * SANDBOX_SCALE,
                "LIVE SANDBOX  //  " + entry.name(),
                "CLICK BUTTONS BELOW TO FIRE REAL VfxFlipbookEngine");

        // 统一等比映射至 1280×720 世界坐标（裁切有效作战带 y=148..564，零畸变、零截断）
        g.save();
        g.scale(SANDBOX_SCALE, SANDBOX_SCALE);
        g.translate(0.0, -SANDBOX_CROP_Y);
        double camZoom = sandboxImpact.getCameraZoom();
        if (Math.abs(camZoom - 1.0) > 0.0005) {
            double fx = sandboxImpact.getCameraFocusX();
            double fy = sandboxImpact.getCameraFocusY();
            g.translate(fx, fy);
            g.scale(camZoom, camZoom);
            g.translate(-fx, -fy);
        }
        g.translate(sandboxJuice.getShakeOffsetX(), sandboxJuice.getShakeOffsetY());

        // 左侧高台甲板剪影（承托拓荒者 07）
        g.setFill(PLATFORM_FILL);
        g.fillRect(60.0, 370.0, 225.0, 16.0);
        g.setStroke(GOLD_DIM);
        g.setLineWidth(1.6);
        g.strokeRect(60.0, 370.0, 225.0, 16.0);

        // 真实渲染高台拓荒者 07（带施法前倾 + 掌心青金法阵联动！）
        double castProg = sandboxCaptainCastRemaining > 0.0
                ? Math.max(0.0, Math.min(1.0, 1.0 - sandboxCaptainCastRemaining / 0.45))
                : 0.0;
        spriteRenderer.renderUpperCaptain(g, 212.0, 370.0, castProg, sandboxCaptainCastElement, simTimeSec);

        // 真实渲染地面先锋阿锈（Boss 处决期间交由 ImpactFrameOverlay 呈现穿身残影与低姿收刀）
        if (!sandboxImpact.isTakingOverVanguard()) {
            PlayerView vanguard = new PlayerView(
                    true, sandboxVanguardX, 508.0, 1, 100, 100, false,
                    sandboxVanguardEnchant, sandboxVanguardEnchantRemaining);
            SpriteRenderer.VanguardAnimState vState = sandboxVanguardAttackRemaining > 0.0
                    ? SpriteRenderer.VanguardAnimState.ATTACK
                    : SpriteRenderer.VanguardAnimState.IDLE;
            spriteRenderer.renderLowerVanguard(g, vanguard, vState, sandboxVanguardAttackElapsed,
                    0.0, 0.0, false, 0.0, 1.0, 1.0, simTimeSec);
            if (sandboxParryRemaining > 0.0) {
                double pr = 86.0;
                g.setFill(PARRY_GOLD_FILL);
                g.fillOval(sandboxVanguardX - pr, 492.0 - pr, pr * 2.0, pr * 2.0);
                g.setStroke(PARRY_GOLD_STROKE);
                g.setLineWidth(3.4);
                g.strokeOval(sandboxVanguardX - pr, 492.0 - pr, pr * 2.0, pr * 2.0);
            }
        }

        // 真实渲染活体标靶怪（Boss 处决期间让位给潮喉斜切解体演出）
        if (sandboxDummyHp > 0 && !sandboxImpact.isBossExecutionActive()) {
            EnemyView dummy = new EnemyView(
                    999, 4, "演武标靶 · 重甲锈犬",
                    835.0, 502.0, 26.0,
                    sandboxDummyHp, sandboxDummyMaxHp,
                    false, sandboxDummyHp > sandboxDummyMaxHp / 2, 120,
                    sandboxDummyStunRemaining > 0.0, sandboxDummySlowRemaining > 0.0, false, 0);
            spriteRenderer.renderEnemy(g, dummy,
                    sandboxJuice.isEnemyHitFlashing(999),
                    sandboxJuice.getEnemyScaleX(999),
                    sandboxJuice.getEnemyScaleY(999),
                    false, 0.0, false, 0.0, simTimeSec);
        }

        // 冲击帧世界舞台底层 -> 序列帧 VFX -> 冲击帧前景层
        sandboxImpact.renderWorldStage(g);
        sandboxJuice.renderWorldEffects(g);
        sandboxImpact.renderWorldForeground(g);
        g.restore();

        // 屏幕空间特效（冲击帧横幅 + L3 真名宣召斜切横幅 + 霸屏 P5 Cut-in，原生 1280×720 等比无畸变！）
        g.save();
        g.scale(SANDBOX_SCALE, SANDBOX_SCALE);
        g.translate(0.0, -SANDBOX_CROP_Y);
        sandboxImpact.renderScreenPass(g);
        sandboxJuice.renderLevel3TrueNameBanner(g);
        if (!sandboxImpact.isFullScreenOverlayActive()) {
            sandboxCutIn.render(g);
        }
        g.restore();

        g.restore();
    }

    private void drawStageBackdrop(GraphicsContext g, double w, double h, double floorY,
                                   String topLeftTag, String topRightTag) {
        g.setFill(STAGE_BG);
        g.fillRect(0, 0, w, h);

        // 典籍透视底板与暗金细线
        g.setFill(STAGE_FLOOR);
        g.fillRect(0, floorY, w, h - floorY);
        g.setStroke(GOLD_DIM);
        g.setLineWidth(1.2);
        g.strokeLine(0, floorY, w, floorY);

        g.setStroke(STAGE_GRID);
        g.setLineWidth(1.0);
        for (double x = 70.0; x < w; x += 90.0) {
            g.strokeLine(x, 28.0, x, floorY);
        }

        // 四角蚀刻细框角标
        g.setStroke(GOLD_BRASS);
        g.setLineWidth(1.6);
        g.strokeLine(10, 10, 32, 10);
        g.strokeLine(10, 10, 10, 32);
        g.strokeLine(w - 10, 10, w - 32, 10);
        g.strokeLine(w - 10, 10, w - 10, 32);
        g.strokeLine(10, h - 10, 32, h - 10);
        g.strokeLine(10, h - 10, 10, h - 32);
        g.strokeLine(w - 10, h - 10, w - 32, h - 10);
        g.strokeLine(w - 10, h - 10, w - 10, h - 32);

        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_STAGE_META);
        g.setFill(GOLD_BRIGHT);
        g.fillText(topLeftTag, 22.0, 26.0);

        g.setTextAlign(TextAlignment.RIGHT);
        g.setFill(MUTED_TEXT);
        g.fillText(topRightTag, w - 22.0, 26.0);
    }

    private void handleBack() {
        stopAnimation();
        if (onBack != null) {
            onBack.run();
        }
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        backdrop.resizeRelocate(0, 0, getWidth(), getHeight());
    }

    // ==================== 数据装配与诊断查询接口 ====================

    public List<CreatureEntry> getCreatureEntries() {
        return creatureEntries;
    }

    public List<SkillEntry> getSkillEntries() {
        return skillEntries;
    }

    public GameJuiceManager getSandboxJuice() {
        return sandboxJuice;
    }

    public P5CutInOverlay getSandboxCutIn() {
        return sandboxCutIn;
    }

    public static List<CreatureEntry> buildCreatureEntries(ConfigRepository repo) {
        List<EnemyDef> defs = repo.loadEnemies();
        List<CreatureEntry> out = new ArrayList<>(5);
        out.add(createCreature(findEnemy(defs, 1), 1,
                "灰螨", "ASH MITE · 低伏群落节肢体", "集群 · 尘爆",
                60, 116, false, false, false, 68.0, 4, SpriteRenderer.DRAW_SIZE_ASH_MITE,
                "成群沿地面低伏推进；死亡触发酸雾尘爆并向玩家低抛可弹反【圆弹】酸液。近身触发 0.45s 红光蓄力扑咬。",
                "推荐【白垩热熔弹】范围清群，或【苔庭孢子网】集体减速后由阿锈三段连斩横扫，顺手用 [E] 剑气切碎酸液弹赚 +3 蓝尘。",
                "落灰原最底层的清道夫，单只脆弱，成群则噬铁。"));
        out.add(createCreature(findEnemy(defs, 2), 2,
                "闪蛾", "FLASH MOTH · 高空狙击翼兽", "浮空 · 尖弹",
                80, 155, false, true, false, 78.0, 6, SpriteRenderer.DRAW_SIZE_FLASH_MOTH,
                "持续悬停高空推进；释放 0.55s 细红预瞄锁定线（苔庭态 0.90s），随后射出不可弹反的高速菱形【尖弹】！",
                "推荐【裂隙气浪脉冲】一键击落至地面，或用阿锈二段跳 [W] 空中劈斩与向上瞄准的【电弧剑气 [E]】精准点杀。",
                "它们翅粉折射地穹的微光，瞄准线亮起便是起跳信号。"));
        out.add(createCreature(findEnemy(defs, 3), 3,
                "孢鼠", "SPORE RAT · 高速自爆突击体", "疾驰 · 自爆",
                95, 184, false, false, false, 112.0, 7, SpriteRenderer.DRAW_SIZE_SPORE_RAT,
                "全常规怪最高移速（112 px/s）冲向防线；贴近信标或阿锈后点燃背部发光孢囊，扩张红色自爆引信圈造成巨额爆破伤！",
                "推荐【苔庭孢子网】大幅减速接阿锈「破！」秒杀，或【地穹声波雷】眩晕打断引信、【裂隙气浪脉冲】强推远离防线。",
                "背囊发亮时切勿贴脸，给它一发气浪或声波。"));
        out.add(createCreature(findEnemy(defs, 4), 4,
                "重甲锈犬 · 战狼", "RUST HOUND · 破城重甲机械兽", "重甲 · 冲锋",
                180, 416, true, false, false, 58.0, 10, SpriteRenderer.DRAW_SIZE_RUST_HOUND,
                "134px 压迫体型 + 蓝青重装甲盾；定时架设红色冲锋预警线蓄力撞击，并向高空抛射可被弹反的【重炮圆弹】。",
                "首推【白垩热熔弹 / 余烬熔甲射线】高效融化重甲蓝盾，附魔【烈焰宽刃】持续破甲；遇重炮与冲锋直接按 [C] 铁壁弹反 3× 反杀！",
                "旧纪元巡逻犬的变异后裔，熔炉胸腔仍在燃烧。"));
        out.add(createCreature(findEnemy(defs, 5), 5,
                "沙渊霸主 · 潮喉", "TIDE THROAT · 第一章三阶段霸主", "霸主 · 三阶段",
                1400, 6622, false, false, true, 34.0, 50, 416.0,
                "416px 巨兽，70%/35% 血量切入二/三阶段：熔炉三连巨石（可弹反）、锯齿贴地冲击波（必跳！）、陨石红圈与深渊护盾，蓄满喷吐重砸防线。",
                "蓄力喷吐时立刻按 [T] 固定 12s 声波打断或【震荡共鸣钟】强断造巨额破绽！贴地波按 [W] 起跳躲避，满级 L3【白垩焚天矩阵】倾泻核爆输出。",
                "三千年灰潮的守门巨颚，也是地面重生的试炼场。"));
        return List.copyOf(out);
    }

    private static CreatureEntry createCreature(EnemyDef def, int defId,
                                                String displayName, String subtitle, String roleTag,
                                                int fallbackHp, int enhancedHp,
                                                boolean fallbackShield, boolean fallbackAir, boolean fallbackBoss,
                                                double fallbackSpeed, int fallbackDust, double visualSizePx,
                                                String mechanic, String counter, String lore) {
        int baseHp = def != null ? def.hp() : fallbackHp;
        int scaledHp = def != null
                ? (def.boss() ? (int) Math.round(baseHp * 2.15 * 2.2) : (int) Math.round(baseHp * 1.55 * 1.25))
                : enhancedHp;
        double speed = def != null ? def.speed() : fallbackSpeed;
        int dust = def != null ? def.blueDustReward() : fallbackDust;
        boolean shield = def != null ? def.shielded() : fallbackShield;
        boolean air = def != null ? def.airborne() : fallbackAir;
        boolean boss = def != null ? def.boss() : fallbackBoss;
        return new CreatureEntry(defId, displayName, subtitle, roleTag, baseHp, scaledHp,
                shield, air, boss, speed, dust, visualSizePx, mechanic, counter, lore);
    }

    private static EnemyDef findEnemy(List<EnemyDef> defs, int id) {
        if (defs == null) {
            return null;
        }
        for (EnemyDef d : defs) {
            if (d != null && d.id() == id) {
                return d;
            }
        }
        return null;
    }

    public static List<SkillEntry> buildSkillEntries(ConfigRepository repo) {
        CardEffectDispatcher calc = new CardEffectDispatcher(new com.nwpu.dome.engine.SimpleEventBus(), repo);
        calc.setEnhancedCombatMode(true);
        List<CardDef> cards = repo.loadCards();

        List<SkillEntry> list = new ArrayList<>(8);
        list.add(buildCardSkill("card_heat", "白垩热熔弹", "元素卡 · 白垩净化", Element.PURIFY_HEAT,
                calc, cards, 101, 201, 301, 302, "-8 / -12 / -18（降温）",
                "右键附魔 →【烈焰宽刃】\n射程 +32px，每次挥砍附加 +18 高热融甲灼烧，拆锈犬护盾如切纸。",
                "主力爆发与破盾核心。合到 L3 触发真名「白垩焚天·熔炉倾覆」与三连火柱核爆，一发清屏！"));
        list.add(buildCardSkill("card_spore", "苔庭孢子网", "元素卡 · 苔庭共生", Element.SPORE_SLOW,
                calc, cards, 102, 202, 303, 304, "+10 / +14 / +20（升温）",
                "右键附魔 →【菌丝吸血刃】\n每次命中回复阿锈 +6 生命并附带 2.5s 孢子减速，稳态续航神器。",
                "超大范围减速与破绽制造机，专治高速孢鼠与怪群冲线；拉高灰纹进入 70+ 预知强预警态。"));
        list.add(buildCardSkill("card_sonic", "地穹声波雷", "元素卡 · 震荡消弹", Element.SONIC_STUN,
                calc, cards, 103, 203, 305, 306, "0 / 0 / -6（稳态）",
                "右键附魔 →【音波共振刃】\n普攻自动额外射出穿透电弧波，边砍边切圆弹兼打空中闪蛾！",
                "强控眩晕 + 震碎范围内全部敌方圆弹（每颗爆 +3 蓝尘），L3 强断潮喉 Boss 蓄力。"));
        list.add(buildCardSkill("card_gale", "裂隙气浪脉冲", "元素卡 · 击退反制", Element.GALE_KNOCKBACK,
                calc, cards, 104, 204, 307, 308, "+6 / +9 / +12（轻升）",
                "右键附魔 →【旋风突刺枪】\n长枪化 +48px 射程与强击退，把自爆孢鼠与战狼牢牢顶在防线外。",
                "全卡牌最大覆盖半径（L3 达 325px），击落高空闪蛾并 3× 反弹范围内圆弹，爆蓝尘极爽！"));

        list.add(new SkillEntry(
                "vanguard_arc_wave", "阿锈 · 电弧剑气", "阿锈主动技", SkillKind.VANGUARD_ACTIVE, Element.SONIC_STUN,
                "[E] 或 [U]",
                "冷却时间：3.5 秒\n穿透直线电弧剑气，自动微瞄前方空中闪蛾；命中受控敌人引爆元素连锁范围伤！",
                "无（纯机械动能）",
                "消弹回尘机制：\n剑气沿途直接斩碎敌方【圆弹】，每切碎 1 颗原地爆 +3 蓝尘飞回 07！",
                "CD 一好就挥向弹幕密集处或高空闪蛾，既清弹又白嫖蓝尘加速上层抽牌合成。"));

        list.add(new SkillEntry(
                "vanguard_parry", "阿锈 · 铁壁弹反", "阿锈主动技", SkillKind.VANGUARD_ACTIVE, Element.GALE_KNOCKBACK,
                "[C] 或 [I]",
                "弹反半径：115 px\n瞬时架起金色高频护盾，3× 威力反弹范围内全部敌方【圆弹】，并震晕近身蓄力敌人 2.0s！",
                "无（反弹爆破绽）",
                "高额回馈：\n每次成功弹反立刻爆 +3 蓝尘并触发「破！」高额暴击窗口与金色星环爆花。",
                "紧盯敌人 0.45s 红光前摇圈与锈犬/潮喉抛出的巨石圆弹，卡点按 [C] 一键反杀！"));

        list.add(new SkillEntry(
                "vanguard_dodge", "阿锈 · 极限闪避", "阿锈主动技", SkillKind.VANGUARD_ACTIVE, Element.SPORE_SLOW,
                "[Shift] 或 [K]",
                "瞬时高速位移 + 无敌帧（苔庭态额外 +0.10s）；无敌帧内擦身规避伤害即触发【极限闪避】！",
                "白垩态冷却 -15%",
                "极闪奖赏：\n立刻返还 +10 蓝尘，并赋予阿锈下一次斩击【必定触发「破！」双倍暴击】！",
                "专门用来穿越闪蛾不可弹反的高速细红【尖弹】与潮喉贴地冲击波，反手就是一记必破绽重斩。"));

        list.add(new SkillEntry(
                "ultimate_resonance", "灰纹共鸣爆发", "07 终极奥义", SkillKind.ULTIMATE, Element.SONIC_STUN,
                "[R] 键",
                "消耗：3 点共鸣点 + 20 蓝尘（合成或每 2 次破绽自动充能）\n全屏 2000px 震荡清弹 + 0.65s 霸屏 P5 半身特写 Cut-in！",
                "按灰纹切三主题色",
                "三色主题联动：\n灰纹 ≤30 白垩焚天 · 31–69 信标脉冲 · ≥70 苔庭共鸣，0.48s 精确引爆全屏！",
                "精英压境或潮喉三阶段满屏弹幕时直接按 [R]，瞬间清场转守为攻，演出爽感拉满！"));

        return List.copyOf(list);
    }

    private static SkillEntry buildCardSkill(String id, String name, String badge, Element el,
                                             CardEffectDispatcher calc, List<CardDef> cards,
                                             int id1, int id2, int id3a, int id3b,
                                             String ashDelta, String morph, String usage) {
        CardDef c1 = findCard(cards, id1);
        CardDef c2 = findCard(cards, id2);
        CardDef c3a = findCard(cards, id3a);
        CardDef c3b = findCard(cards, id3b);
        int d1 = c1 != null ? calc.effectiveDamageFor(c1) : estimateDemoCardDamage(el, 1);
        int d2 = c2 != null ? calc.effectiveDamageFor(c2) : estimateDemoCardDamage(el, 2);
        int d3a = c3a != null ? calc.effectiveDamageFor(c3a) : estimateDemoCardDamage(el, 3);
        int d3b = c3b != null ? calc.effectiveDamageFor(c3b) : estimateDemoCardDamage(el, 3);
        int r1 = (int) CardEffectDispatcher.resolveEffectiveRadius(el, 1, true);
        int r2 = (int) CardEffectDispatcher.resolveEffectiveRadius(el, 2, true);
        int r3 = (int) CardEffectDispatcher.resolveEffectiveRadius(el, 3, true);
        String tierStats = String.format(Locale.ROOT,
                "• L1 基础：伤 %d  |  半径 %dpx（1.0×）\n"
                        + "• L2 强化：伤 %d（2.2×） |  半径 %dpx（+45）\n"
                        + "• L3 满级：伤 %d / %d（4.6×） |  半径 %dpx（+95）\n"
                        + "• 满级真名：「%s」",
                d1, r1, d2, r2, d3a, d3b, r3, GameJuiceManager.resolveLevel3TrueName(el));
        return new SkillEntry(id, name, badge, SkillKind.ELEMENTAL_CARD, el,
                "左键拖放 / 右键附魔", tierStats, ashDelta, morph, usage);
    }

    private static CardDef findCard(List<CardDef> cards, int id) {
        if (cards == null) {
            return null;
        }
        for (CardDef c : cards) {
            if (c != null && c.id() == id) {
                return c;
            }
        }
        return null;
    }

    private static int estimateDemoCardDamage(Element el, int tier) {
        int base = switch (el) {
            case PURIFY_HEAT -> 55;
            case SPORE_SLOW -> 30;
            case SONIC_STUN -> 42;
            case GALE_KNOCKBACK -> 38;
        };
        if (tier >= 3) {
            return (int) Math.round(base * 4.8);
        }
        if (tier == 2) {
            return (int) Math.round(base * 2.2);
        }
        return base;
    }

    private static Color colorForElement(Element el) {
        if (el == null) {
            return GOLD_BRIGHT;
        }
        return switch (el) {
            case PURIFY_HEAT -> Color.web("#F3B05A");
            case SPORE_SLOW -> CYAN_ACCENT;
            case SONIC_STUN -> Color.web("#7DD3FC");
            case GALE_KNOCKBACK -> Color.web("#FFD166");
        };
    }
}
