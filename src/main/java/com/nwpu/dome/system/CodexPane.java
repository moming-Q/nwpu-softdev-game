package com.nwpu.dome.system;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.ConfigRepository.CardDef;
import com.nwpu.dome.api.ConfigRepository.EnemyDef;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.PlayerView;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.AudioEngine;
import com.nwpu.dome.engine.GameJuiceManager;
import com.nwpu.dome.engine.ImpactFrameOverlay;
import com.nwpu.dome.engine.P5CutInOverlay;
import com.nwpu.dome.engine.SpriteRenderer;
import com.nwpu.dome.engine.TacticalHudRenderer;
import com.nwpu.dome.engine.VfxFlipbookEngine;
import com.nwpu.dome.strategy.CardEffectDispatcher;
import javafx.animation.AnimationTimer;
import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.effect.BlendMode;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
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
    public static final int TAB_CARDS = 3;

    /** 博物志常规怪标本展示动画倍速（8.5 × 0.55 ≈ 4.68 FPS，自然稳重）。 */
    public static final double CREATURE_ANIM_TIME_SCALE = 0.55;
    /** 博物志潮喉 Boss 标本展示动画倍速（6.5 × 0.70 = 4.55 FPS，沉稳流畅）。 */
    public static final double BOSS_CREATURE_ANIM_TIME_SCALE = 0.70;
    /** 博物志演武沙盒标靶怪动画倍速。 */
    public static final double SANDBOX_ENEMY_ANIM_TIME_SCALE = 0.55;

    private static final int[] CARD_DISPLAY_ORDER = {
            101, 201, 301, 302,
            102, 202, 303, 304,
            103, 203, 305, 306,
            104, 204, 307, 308
    };
    private static final Element[] LINEAGE_ELEMENTS = {
            Element.PURIFY_HEAT, Element.SPORE_SLOW, Element.SONIC_STUN, Element.GALE_KNOCKBACK
    };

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

    /** 16 张全档位进化卡牌图鉴条目数据记录（L1 / L2 / L3 分支 A / L3 分支 B）。 */
    public record CardTierEntry(int cardDefId,
                                String name,
                                Element element,
                                EcologyFaction faction,
                                int level,
                                String tierBadge,
                                String branchTag,
                                int baseDamage,
                                int enhancedDamage,
                                double effectiveRadius,
                                double durationSeconds,
                                int ashMarkDelta,
                                String effectSummary,
                                String enchantMorph,
                                String tacticalRole) {
    }

    private final CoverBackdropCanvas backdrop;
    private final ConfigRepository configRepository;
    private final AssetManager assetManager;
    private final AudioEngine audioEngine;
    private final SpriteRenderer spriteRenderer;
    private final Runnable onBack;

    private final List<CreatureEntry> creatureEntries;
    private final List<SkillEntry> skillEntries;
    private final List<CardTierEntry> cardCompendiumEntries;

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
    private final ToggleButton[] topTabButtons = new ToggleButton[4];
    private final VBox creatureTabRoot;
    private final ScrollPane cardTabRoot;
    private final VBox skillTabRoot;
    private final ScrollPane controlsTabRoot;

    // Tab 2 卡牌图鉴（16 张全档位：Y 型双分支进化树 + 交互式手动拖牌合成演练台）
    private static final double MERGE_ARENA_W = 368.0;
    private static final double MERGE_ARENA_H = 226.0;
    private static final double MERGE_CARD_W = 104.0;
    private static final double MERGE_CARD_H = 154.0;
    private static final double MERGE_HOME_AX = 26.0;
    private static final double MERGE_HOME_BX = 238.0;
    private static final double MERGE_HOME_Y = 30.0;

    private final List<ToggleButton> lineageButtons = new ArrayList<>(4);
    private final ToggleGroup lineageGroup = new ToggleGroup();
    private final HBox cardEvolutionStrip = new HBox(8);
    private final Pane cardMergeArena = new Pane();
    private final Canvas cardMergeBurstCanvas = new Canvas(MERGE_ARENA_W, MERGE_ARENA_H);
    private final Label cardMergeStatusLabel = new Label();
    private final HBox cardMergeBranchBox = new HBox(8);
    private final Button cardMergeResetBtn = UiSupport.secondaryButton("重置合成演示");
    private final ToggleGroup cardSlotGroup = new ToggleGroup();
    private final ImageView cardPreviewImage = new ImageView();
    private final Label cardDetailNameLabel = new Label();
    private final Label cardTierPill = new Label();
    private final Label cardFactionPill = new Label();
    private final Label cardDmgPill = new Label();
    private final Label cardRadiusPill = new Label();
    private final Label cardDurationPill = new Label();
    private final Label cardAshPill = new Label();
    private final Label cardEffectLabel = new Label();
    private final Label cardEnchantLabel = new Label();
    private final Button cardTrySandboxBtn = UiSupport.primaryButton("在演武沙盒中试放此系  ▸");
    // 0 = Ⅰ+Ⅰ 待合, 1 = Ⅱ+Ⅱ 待合, 2 = Ⅲ 双分支择一, 3 = Ⅲ 满级觉醒
    private int cardMergeStage = 0;
    private int cardMergeChosenBranch = -1;
    private double cardMergeBurstRemaining = 0.0;
    private Color cardMergeBurstColor = GOLD_BRIGHT;
    private StackPane dragCardA;
    private StackPane dragCardB;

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
    private final HBox skillActionBar = new HBox(8);
    private final List<ToggleButton> skillListButtons = new ArrayList<>();

    private int activeTabIndex = TAB_CREATURES;
    private int selectedCreatureIndex = 0;
    private int selectedSkillIndex = 0;
    private int selectedCardLineageIndex = 0;
    private int selectedCardDefId = 101;
    private boolean creatureChargeDemoActive = false;
    private double creaturePreviewDamagedRemaining = 0.0;

    // 沙盒活体演武状态（标靶怪 + 阿锈 + 07 施法联动）
    private double simTimeSec = 0.0;
    private double sandboxCaptainCastRemaining = 0.0;
    private Element sandboxCaptainCastElement = Element.PURIFY_HEAT;
    private double sandboxVanguardAttackRemaining = 0.0;
    private double sandboxVanguardAttackElapsed = 0.0;
    private double sandboxParryRemaining = 0.0;
    private double sandboxParryElapsed = 0.0;
    private double sandboxDashTrailRemaining = 0.0;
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
        this(null, configRepository, null, null, onBack);
    }

    public CodexPane(UserSession session,
                     ConfigRepository configRepository,
                     AssetManager sharedAssetManager,
                     Runnable onBack) {
        this(session, configRepository, sharedAssetManager, null, onBack);
    }

    public CodexPane(UserSession session,
                     ConfigRepository configRepository,
                     AssetManager sharedAssetManager,
                     AudioEngine sharedAudioEngine,
                     Runnable onBack) {
        this.configRepository = Objects.requireNonNull(configRepository, "configRepository");
        this.assetManager = sharedAssetManager != null ? sharedAssetManager : new AssetManager();
        this.audioEngine = sharedAudioEngine;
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
        this.cardCompendiumEntries = buildCardCompendiumEntries(this.configRepository);

        getStyleClass().add("m4-root");
        this.backdrop = new CoverBackdropCanvas(CoverBackdropCanvas.ScrimMode.CONTENT_DIM);
        this.backdrop.setManaged(false);
        getChildren().add(0, backdrop);

        // 顶部导航 + 4 页典籍页签条
        HBox topBar = UiSupport.topBar("落灰原博物志", session, "返回主菜单", this::handleBack);
        HBox tabStrip = buildTopTabStrip();
        VBox header = new VBox(0, topBar, tabStrip);
        setTop(header);

        this.creatureTabRoot = buildCreaturesTab();
        this.cardTabRoot = buildCardsTab();
        this.skillTabRoot = buildSkillsTab();
        this.controlsTabRoot = buildControlsTab();

        tabContentHost.setPadding(new Insets(14, 24, 18, 24));
        tabContentHost.getChildren().setAll(creatureTabRoot);
        setCenter(tabContentHost);

        selectCreature(0);
        selectCardLineage(0);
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
                "Ⅱ · 战术卡牌图鉴 (16)",
                "Ⅲ · 技能演武沙盒 (8)",
                "Ⅳ · 键位与机制速查"
        };
        int[] mappedTabIds = {TAB_CREATURES, TAB_CARDS, TAB_SKILLS, TAB_CONTROLS};
        HBox strip = new HBox(10);
        strip.setAlignment(Pos.CENTER_LEFT);
        strip.setPadding(new Insets(10, 26, 10, 26));
        strip.getStyleClass().add("m4-codex-tabstrip");

        for (int i = 0; i < titles.length; i++) {
            final int tabIdx = mappedTabIds[i];
            ToggleButton btn = new ToggleButton(titles[i]);
            btn.setToggleGroup(topTabGroup);
            btn.setUserData(tabIdx);
            btn.getStyleClass().add("m4-codex-tab");
            btn.setOnAction(e -> {
                btn.setSelected(true);
                selectTab(tabIdx);
            });
            UiSupport.enhanceInteractiveButton(btn, false);
            topTabButtons[i] = btn;
            strip.getChildren().add(btn);
        }
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label badge = UiSupport.muted("实时演练场 · 支持拖牌合成与三阶战牌试放");
        strip.getChildren().addAll(spacer, badge);
        return strip;
    }

    private ScrollPane buildCardsTab() {
        // 左侧 4 大元素流派栏
        VBox lineageRail = new VBox(8);
        lineageRail.setPrefWidth(232);
        lineageRail.setMinWidth(218);
        lineageRail.getStyleClass().add("m4-dossier-panel");

        Label railHeader = new Label("四大元素进化系  ·  16");
        railHeader.getStyleClass().add("m4-serif-subtitle");
        Region railRule = new Region();
        railRule.getStyleClass().add("m4-gold-rule");
        lineageRail.getChildren().addAll(railHeader, railRule);

        String[] lineageNames = {"白垩热熔系 · 4张", "苔庭孢子系 · 4张", "地穹声波系 · 4张", "裂隙气浪系 · 4张"};
        String[] lineageMeta = {"白垩净化 · 烈焰宽刃", "苔庭共生 · 菌丝吸血刃", "震荡控场 · 音波共振刃", "击退反制 · 旋风突刺枪"};
        for (int i = 0; i < LINEAGE_ELEMENTS.length; i++) {
            final int idx = i;
            ToggleButton btn = new ToggleButton();
            btn.setToggleGroup(lineageGroup);
            btn.setMaxWidth(Double.MAX_VALUE);
            btn.getStyleClass().add("m4-codex-item");

            Label title = new Label(lineageNames[i]);
            title.getStyleClass().add("m4-codex-item-title");
            Label meta = new Label(lineageMeta[i]);
            meta.getStyleClass().add("m4-muted");
            meta.setWrapText(true);
            Region dot = new Region();
            dot.setMinSize(8, 8);
            dot.setPrefSize(8, 8);
            dot.setMaxSize(8, 8);
            String hex = toHex(colorForElement(LINEAGE_ELEMENTS[i]));
            dot.setStyle("-fx-background-color: " + hex + "; -fx-background-radius: 99px;");
            HBox titleRow = new HBox(8, dot, title);
            titleRow.setAlignment(Pos.CENTER_LEFT);
            btn.setGraphic(new VBox(3, titleRow, meta));
            btn.setOnAction(e -> {
                btn.setSelected(true);
                selectCardLineage(idx);
            });
            UiSupport.enhanceInteractiveButton(btn, false);
            lineageButtons.add(btn);
            lineageRail.getChildren().add(btn);
        }

        Label tipNote = new Label("Ⅰ 阶 → Ⅱ 阶 → Ⅲ 阶双分支为二选一平级进化。点击进化树节点可速查属性，也可在右侧拖动大卡面叠合体验升阶合成！");
        tipNote.getStyleClass().add("m4-muted");
        tipNote.setWrapText(true);
        tipNote.setMinHeight(Region.USE_PREF_SIZE);
        tipNote.setPadding(new Insets(10, 2, 0, 2));
        Region railSpacer = new Region();
        VBox.setVgrow(railSpacer, Priority.ALWAYS);
        lineageRail.getChildren().addAll(railSpacer, tipNote);

        // 右上左半：Y 型双分支拓扑进化树（Ⅰ → Ⅱ → Y 分叉 → 上下并列 ⅢA / ⅢB）
        Label stripHeading = new Label("进化拓扑树 · Ⅰ → Ⅱ → Ⅲ 双分支平级二选一");
        stripHeading.getStyleClass().add("m4-serif-subtitle");
        stripHeading.setWrapText(true);
        cardEvolutionStrip.setAlignment(Pos.CENTER_LEFT);
        cardEvolutionStrip.setPadding(new Insets(4, 2, 4, 2));
        VBox evolutionBox = new VBox(8, stripHeading, cardEvolutionStrip);
        evolutionBox.getStyleClass().add("m4-dossier-panel");
        HBox.setHgrow(evolutionBox, Priority.ALWAYS);

        // 右上右半：交互式大卡面拖牌合成演练台
        Label mergeHeading = new Label("手动拖牌合成演练台");
        mergeHeading.getStyleClass().add("m4-serif-subtitle");
        cardMergeResetBtn.setStyle(cardMergeResetBtn.getStyle()
                + (cardMergeResetBtn.getStyleClass().contains("m4-plate")
                ? " -fx-padding: 1px 4px; -fx-font-size: 11px;"
                : " -fx-padding: 3px 10px; -fx-font-size: 11px;"));
        cardMergeResetBtn.setOnAction(e -> resetCardMergeDemo());
        Region mergeHeaderSpacer = new Region();
        HBox.setHgrow(mergeHeaderSpacer, Priority.ALWAYS);
        HBox mergeHeader = new HBox(8, mergeHeading, mergeHeaderSpacer, cardMergeResetBtn);
        mergeHeader.setAlignment(Pos.CENTER_LEFT);

        cardMergeArena.getStyleClass().add("m4-codex-merge-arena");
        cardMergeArena.setMinSize(MERGE_ARENA_W, MERGE_ARENA_H);
        cardMergeArena.setPrefSize(MERGE_ARENA_W, MERGE_ARENA_H);
        cardMergeArena.setMaxSize(MERGE_ARENA_W, MERGE_ARENA_H);
        cardMergeBurstCanvas.setMouseTransparent(true);

        cardMergeStatusLabel.getStyleClass().add("m4-codex-lead");
        cardMergeStatusLabel.setWrapText(true);
        cardMergeStatusLabel.setMinHeight(Region.USE_PREF_SIZE);
        cardMergeStatusLabel.setMaxWidth(MERGE_ARENA_W);

        cardMergeBranchBox.setAlignment(Pos.CENTER);
        cardMergeBranchBox.setManaged(false);
        cardMergeBranchBox.setVisible(false);

        VBox mergeBox = new VBox(6, mergeHeader, cardMergeArena, cardMergeBranchBox, cardMergeStatusLabel);
        mergeBox.getStyleClass().add("m4-dossier-panel");
        mergeBox.setMinWidth(MERGE_ARENA_W + 44);
        mergeBox.setPrefWidth(MERGE_ARENA_W + 44);

        HBox topRow = new HBox(12, evolutionBox, mergeBox);
        topRow.setAlignment(Pos.TOP_LEFT);

        // 右下：放大主预览塔罗卡面 + 自动换行零截断属性面板
        cardPreviewImage.setFitWidth(140);
        cardPreviewImage.setFitHeight(210);
        cardPreviewImage.setPreserveRatio(true);
        cardPreviewImage.setSmooth(true);
        StackPane previewFrame = new StackPane(cardPreviewImage);
        previewFrame.getStyleClass().add("m4-codex-card-preview");
        previewFrame.setMinSize(152, 222);
        previewFrame.setPrefSize(152, 222);
        previewFrame.setMaxSize(152, 222);

        cardDetailNameLabel.getStyleClass().add("m4-page-title");
        cardDetailNameLabel.setWrapText(true);
        cardDetailNameLabel.setMinHeight(Region.USE_PREF_SIZE);
        for (Label p : List.of(cardTierPill, cardFactionPill, cardDmgPill, cardRadiusPill, cardDurationPill, cardAshPill)) {
            p.getStyleClass().add("m4-codex-stat-pill");
            p.setWrapText(true);
            p.setMinHeight(Region.USE_PREF_SIZE);
        }
        FlowPane tagRow = new FlowPane(8, 6, cardTierPill, cardFactionPill);
        FlowPane statRow = new FlowPane(8, 6, cardDmgPill, cardRadiusPill, cardDurationPill, cardAshPill);

        cardEffectLabel.setMinHeight(Region.USE_PREF_SIZE);
        cardEnchantLabel.setMinHeight(Region.USE_PREF_SIZE);
        VBox effectCard = createDossierSubCard("核心效果与分支定位", cardEffectLabel);
        VBox enchantCard = createDossierSubCard("右键附魔武器变身 · 连携建议", cardEnchantLabel);
        effectCard.setMinWidth(0);
        enchantCard.setMinWidth(0);
        HBox.setHgrow(effectCard, Priority.ALWAYS);
        HBox.setHgrow(enchantCard, Priority.ALWAYS);
        HBox detailRow = new HBox(10, effectCard, enchantCard);
        detailRow.setAlignment(Pos.TOP_LEFT);

        cardTrySandboxBtn.setMinWidth(Region.USE_PREF_SIZE);
        cardTrySandboxBtn.setOnAction(e -> {
            selectSkill(selectedCardLineageIndex);
            selectTab(TAB_SKILLS);
        });
        HBox actionRow = new HBox(10, cardTrySandboxBtn);
        actionRow.setAlignment(Pos.CENTER_RIGHT);

        VBox detailRight = new VBox(8, cardDetailNameLabel, tagRow, statRow, detailRow, actionRow);
        detailRight.setMinWidth(0);
        HBox.setHgrow(detailRight, Priority.ALWAYS);

        HBox detailBody = new HBox(18, previewFrame, detailRight);
        detailBody.setAlignment(Pos.TOP_LEFT);
        VBox detailPanel = new VBox(detailBody);
        detailPanel.getStyleClass().add("m4-dossier-panel");

        VBox rightCol = new VBox(12, topRow, detailPanel);
        rightCol.setMinWidth(0);
        HBox.setHgrow(rightCol, Priority.ALWAYS);

        HBox root = new HBox(14, lineageRail, rightCol);
        root.setMaxWidth(Double.MAX_VALUE);
        root.setPadding(new Insets(0, 2, 10, 0));

        ScrollPane scroll = new ScrollPane(root);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.setStyle("-fx-background: transparent; -fx-background-color: transparent;");
        return scroll;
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
            UiSupport.enhanceInteractiveButton(item, false);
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
            UiSupport.enhanceInteractiveButton(item, false);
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

    private ScrollPane buildControlsTab() {
        // 01 · 操作速查 (42%)
        VBox col1 = createQuickRefColumn(
                "01 · 操作速查",
                "左手控阿锈，右手控高台 07，各自独立不冲突。",
                "左手键盘 · 地面先锋【阿锈】",
                buildRichFlow(
                        keyCapText("A / D"), bodyText(" 或 "), keyCapText("← / →"), bodyText("　左右机动走位\n"),
                        keyCapText("W / ↑"), bodyText("　跳跃与二段跳，躲贴地波与沙潮\n"),
                        keyCapText("Space"), bodyText(" 按住 / "), keyCapText("J"), bodyText("　持续三段连斩\n"),
                        keyCapText("Shift / K"), bodyText("　极限闪避，成功返 "), cyanText("+10\u00A0蓝尘"), bodyText(" 并触发必破绽\n"),
                        keyCapText("E / U"), bodyText("　电弧剑气，穿透敌阵并斩碎圆弹\n"),
                        keyCapText("C / I"), bodyText("　近身精准弹反，"), goldText("3×\u00A0反弹"), bodyText("圆弹并震晕近战\n"),
                        keyCapText("G"), bodyText("　复苏耗尽时耗 "), cyanText("35\u00A0蓝尘"), bodyText(" 紧急拉起")
                ),
                "右手鼠标 · 高台指挥【拓荒者\u00A007】",
                buildRichFlow(
                        bodyText("滚轮 / "), keyCapText("1–6"), bodyText("　快速切换当前选中手牌\n"),
                        bodyText("左键拖拽 / 按住战场　预览范围并松手施放战牌\n"),
                        bodyText("右键单击战场　零拖拽直接把选中牌附魔给阿锈\n"),
                        keyCapText("Q"), bodyText(" 抽牌　"), keyCapText("F"), bodyText(" / 中键 一键合成　"), keyCapText("X"), bodyText(" 降温抑制\n"),
                        keyCapText("R"), bodyText(" 共鸣爆发　"), keyCapText("T"), bodyText(" 声波打断（1-3\u00A0Boss\u00A0关）\n"),
                        keyCapText("Tab"), bodyText("　战术冻结部署，展开完整卡面并合成三阶分支")
                )
        );

        // 02 · 世界观与灰纹 (30%)
        VBox col2 = createQuickRefColumn(
                "02 · 世界观与灰纹",
                "地穹裂隙之下，净化与共生的天平由你掌控。",
                "灰纹四段体感联动（0–100）",
                buildRichFlow(
                        goldText("0–35 白垩净化"), bodyText("　移速 "), cyanText("+8%"), bodyText("，冲刺冷却 "), cyanText("-15%"), bodyText("，冷白刀光\n"),
                        bodyText("36–69 灰纹平衡　标准攻防节奏，无过载风险\n"),
                        cyanText("70–99 苔庭共生"), bodyText("　预警提前\u00A0"), cyanText("0.35s"), bodyText("，无敌帧\u00A0"), cyanText("+0.10s"), bodyText("，菌丝暗角\n"),
                        bodyText("100 暴走过载　全场锁牌\u00A05s，请及时按 "), keyCapText("X"), bodyText(" 降温")
                ),
                "1-3 通关三结局分支",
                buildRichFlow(
                        bodyText("灰纹 ≤\u00A030　"), goldText("【白垩黎明】"), bodyText("高热净化地表灰雾\n"),
                        bodyText("灰纹 31–69　"), bodyText("【归穹平衡】地下与地表共存呼吸\n"),
                        bodyText("灰纹 ≥\u00A070　"), cyanText("【苔庭开门】"), bodyText("菌丝让路开启共生之门")
                )
        );

        // 03 · 战斗策略 (28%)
        VBox col3 = createQuickRefColumn(
                "03 · 战斗策略",
                "看懂圆弹与尖弹，用消弹回尘滚起三阶雪球。",
                "圆弹 vs 尖弹 · 消弹回尘",
                buildRichFlow(
                        goldText("圆弹"), bodyText("（红圈预警）：弹反 / 剑气 / 声波 / 气浪均可消除，每颗爆 "), cyanText("+3\u00A0蓝尘"), bodyText(" 飞回\u00A007\n"),
                        bodyText("尖弹与贴地波：不可弹反，必须靠 "), keyCapText("W"), bodyText(" 起跳或 "), keyCapText("Shift"), bodyText(" 闪避\n"),
                        bodyText("前哨信标自带被动青盾，每\u00A0"), cyanText("10s"), bodyText(" 自动恢复")
                ),
                "三阶质变 · 增幅 · 胜负",
                buildRichFlow(
                        bodyText("一阶基础 → 二阶 "), goldText("2.2×"), bodyText(" → 三阶真名 "), goldText("4.6×"), bodyText(" 核爆演出\n"),
                        bodyText("标准战役第\u00A01/3/5\u00A0波与 Boss 波各触发一次战地增幅三选一，无尽模式每波一次；每次弹窗可用\u00A0[4]\u00A0换牌一次\n"),
                        bodyText("清空全部\u00A03\u00A0波判胜，前哨信标生命归零判败")
                )
        );

        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setMaxWidth(Double.MAX_VALUE);
        ColumnConstraints c1 = new ColumnConstraints();
        c1.setPercentWidth(42.0);
        c1.setFillWidth(true);
        ColumnConstraints c2 = new ColumnConstraints();
        c2.setPercentWidth(30.0);
        c2.setFillWidth(true);
        ColumnConstraints c3 = new ColumnConstraints();
        c3.setPercentWidth(28.0);
        c3.setFillWidth(true);
        grid.getColumnConstraints().addAll(c1, c2, c3);

        GridPane.setHgrow(col1, Priority.ALWAYS);
        GridPane.setHgrow(col2, Priority.ALWAYS);
        GridPane.setHgrow(col3, Priority.ALWAYS);
        GridPane.setVgrow(col1, Priority.ALWAYS);
        GridPane.setVgrow(col2, Priority.ALWAYS);
        GridPane.setVgrow(col3, Priority.ALWAYS);
        grid.add(col1, 0, 0);
        grid.add(col2, 1, 0);
        grid.add(col3, 2, 0);

        ScrollPane scroll = new ScrollPane(grid);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("m4-scroll");
        return scroll;
    }

    private VBox createQuickRefColumn(String mainTitle,
                                      String intro,
                                      String sec1Title, TextFlow sec1Flow,
                                      String sec2Title, TextFlow sec2Flow) {
        VBox col = new VBox(10);
        col.getStyleClass().add("m4-dossier-panel");
        col.setMaxWidth(Double.MAX_VALUE);
        col.setMinWidth(0);

        Label title = new Label(mainTitle);
        title.getStyleClass().add("m4-section-title");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);

        Label lead = new Label(intro);
        lead.getStyleClass().add("m4-codex-lead");
        lead.setWrapText(true);
        lead.setMinHeight(Region.USE_PREF_SIZE);

        Region rule = new Region();
        rule.getStyleClass().add("m4-gold-rule");

        VBox box1 = createDossierFlowSubCard(sec1Title, sec1Flow);
        VBox box2 = createDossierFlowSubCard(sec2Title, sec2Flow);
        VBox.setVgrow(box1, Priority.ALWAYS);

        col.getChildren().addAll(title, lead, rule, box1, box2);
        return col;
    }

    private VBox createDossierFlowSubCard(String heading, TextFlow flow) {
        Label h = new Label(heading);
        h.getStyleClass().add("m4-codex-card-heading");
        h.setWrapText(true);
        h.setMinHeight(Region.USE_PREF_SIZE);
        flow.setLineSpacing(5.0);
        flow.setMinWidth(0);
        flow.setMaxWidth(Double.MAX_VALUE);
        VBox box = new VBox(7, h, flow);
        box.getStyleClass().add("m4-codex-subcard");
        box.setMinWidth(0);
        return box;
    }

    private static TextFlow buildRichFlow(javafx.scene.Node... nodes) {
        return new TextFlow(nodes);
    }

    private static Text bodyText(String s) {
        Text t = new Text(s);
        t.setFill(Color.web("#C8CBC4"));
        t.setFont(Font.font("Microsoft YaHei UI", 12.0));
        return t;
    }

    private static Text cyanText(String s) {
        Text t = new Text(s);
        t.setFill(Color.web("#5EEAD4"));
        t.setFont(Font.font("Microsoft YaHei UI", FontWeight.BOLD, 12.0));
        return t;
    }

    private static Text goldText(String s) {
        Text t = new Text(s);
        t.setFill(Color.web("#C6A468"));
        t.setFont(Font.font("Microsoft YaHei UI", FontWeight.BOLD, 12.0));
        return t;
    }

    private static Label keyCapText(String key) {
        Label cap = new Label(key);
        cap.getStyleClass().add("m4-codex-keycap");
        cap.setMinWidth(Region.USE_PREF_SIZE);
        return cap;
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
        int clamped = Math.max(0, Math.min(3, tabIndex));
        this.activeTabIndex = clamped;
        for (ToggleButton btn : topTabButtons) {
            if (btn != null && btn.getUserData() instanceof Integer id && id == clamped) {
                btn.setSelected(true);
                break;
            }
        }
        switch (clamped) {
            case TAB_CREATURES -> tabContentHost.getChildren().setAll(creatureTabRoot);
            case TAB_CARDS -> tabContentHost.getChildren().setAll(cardTabRoot);
            case TAB_SKILLS -> tabContentHost.getChildren().setAll(skillTabRoot);
            default -> tabContentHost.getChildren().setAll(controlsTabRoot);
        }
        renderStageFrame();
    }

    /** 切换 16 卡图鉴左侧四大元素流派（0=白垩热熔, 1=苔庭孢子, 2=地穹声波, 3=裂隙气浪）。 */
    public void selectCardLineage(int elementIndex) {
        int clamped = Math.max(0, Math.min(LINEAGE_ELEMENTS.length - 1, elementIndex));
        this.selectedCardLineageIndex = clamped;
        if (clamped < lineageButtons.size()) {
            lineageButtons.get(clamped).setSelected(true);
        }
        Element targetEl = LINEAGE_ELEMENTS[clamped];
        List<CardTierEntry> lineageCards = cardCompendiumEntries.stream()
                .filter(c -> c.element() == targetEl)
                .toList();
        cardEvolutionStrip.getChildren().clear();
        cardSlotGroup.getToggles().clear();

        if (lineageCards.size() >= 4) {
            CardTierEntry l1 = lineageCards.get(0);
            CardTierEntry l2 = lineageCards.get(1);
            CardTierEntry l3a = lineageCards.get(2);
            CardTierEntry l3b = lineageCards.get(3);

            ToggleButton tile1 = buildEvolutionTile(l1, 76, 114, 112);
            Label arrow1 = new Label("━━▸");
            arrow1.getStyleClass().add("m4-codex-card-arrow");
            ToggleButton tile2 = buildEvolutionTile(l2, 76, 114, 112);

            Canvas yConnector = buildYBranchConnectorCanvas(colorForElement(targetEl));

            ToggleButton tile3a = buildBranchRowTile(l3a, "分支 A");
            ToggleButton tile3b = buildBranchRowTile(l3b, "分支 B");
            VBox branchStack = new VBox(12, tile3a, tile3b);
            branchStack.setAlignment(Pos.CENTER_LEFT);

            cardEvolutionStrip.getChildren().addAll(tile1, arrow1, tile2, yConnector, branchStack);
        } else {
            for (int i = 0; i < lineageCards.size(); i++) {
                CardTierEntry card = lineageCards.get(i);
                cardEvolutionStrip.getChildren().add(buildEvolutionTile(card, 76, 114, 112));
                if (i < lineageCards.size() - 1) {
                    Label arrow = new Label("▸");
                    arrow.getStyleClass().add("m4-codex-card-arrow");
                    cardEvolutionStrip.getChildren().add(arrow);
                }
            }
        }

        if (!lineageCards.isEmpty()) {
            selectCardById(lineageCards.getFirst().cardDefId());
        }
        resetCardMergeDemo();
    }

    private ToggleButton buildEvolutionTile(CardTierEntry card, double imgW, double imgH, double maxTextW) {
        ToggleButton tile = new ToggleButton();
        tile.setToggleGroup(cardSlotGroup);
        tile.setUserData(card.cardDefId());
        tile.getStyleClass().add("m4-codex-card-tile");
        tile.setPadding(new Insets(7, 8, 7, 8));

        ImageView thumb = new ImageView();
        assetManager.getCardArtImage(card.cardDefId(), card.element()).ifPresent(thumb::setImage);
        thumb.setFitWidth(imgW);
        thumb.setFitHeight(imgH);
        thumb.setPreserveRatio(true);
        thumb.setSmooth(true);

        Label tierLbl = new Label(card.tierBadge());
        tierLbl.getStyleClass().add("m4-codex-card-tier");
        Label nameLbl = new Label(formatTwoLineCardName(card.name()));
        nameLbl.getStyleClass().add("m4-codex-card-tile-name");
        nameLbl.setWrapText(true);
        nameLbl.setMaxWidth(maxTextW);
        nameLbl.setMinHeight(Region.USE_PREF_SIZE);
        nameLbl.setAlignment(Pos.CENTER);

        VBox box = new VBox(4, tierLbl, thumb, nameLbl);
        box.setAlignment(Pos.CENTER);
        tile.setGraphic(box);
        tile.setOnAction(e -> {
            tile.setSelected(true);
            selectCardById(card.cardDefId());
        });
        UiSupport.enhanceInteractiveButton(tile, false);
        return tile;
    }

    private ToggleButton buildBranchRowTile(CardTierEntry card, String branchLabel) {
        ToggleButton tile = new ToggleButton();
        tile.setToggleGroup(cardSlotGroup);
        tile.setUserData(card.cardDefId());
        tile.getStyleClass().add("m4-codex-card-tile");
        tile.setPadding(new Insets(6, 10, 6, 8));
        tile.setPrefWidth(210);
        tile.setMinWidth(196);

        ImageView thumb = new ImageView();
        assetManager.getCardArtImage(card.cardDefId(), card.element()).ifPresent(thumb::setImage);
        thumb.setFitWidth(56);
        thumb.setFitHeight(84);
        thumb.setPreserveRatio(true);
        thumb.setSmooth(true);

        Label tierLbl = new Label("Ⅲ 满级 · " + branchLabel + "（二选一）");
        tierLbl.getStyleClass().add("m4-codex-card-tier");
        tierLbl.setWrapText(true);
        tierLbl.setMinHeight(Region.USE_PREF_SIZE);

        Label nameLbl = new Label(formatTwoLineCardName(card.name()));
        nameLbl.getStyleClass().add("m4-codex-card-tile-name");
        nameLbl.setWrapText(true);
        nameLbl.setTextAlignment(TextAlignment.LEFT);
        nameLbl.setAlignment(Pos.CENTER_LEFT);
        nameLbl.setMinHeight(Region.USE_PREF_SIZE);
        nameLbl.setMaxWidth(128);

        VBox textCol = new VBox(4, tierLbl, nameLbl);
        textCol.setAlignment(Pos.CENTER_LEFT);
        HBox row = new HBox(8, thumb, textCol);
        row.setAlignment(Pos.CENTER_LEFT);
        tile.setGraphic(row);
        tile.setOnAction(e -> {
            tile.setSelected(true);
            selectCardById(card.cardDefId());
        });
        UiSupport.enhanceInteractiveButton(tile, false);
        return tile;
    }

    /** 绘制明确的 Y 型双分叉暗金连线，直观呈现 ⅢA 与 ⅢB 是平级二选一关系。 */
    private static Canvas buildYBranchConnectorCanvas(Color accent) {
        double cw = 40.0;
        double ch = 216.0;
        Canvas c = new Canvas(cw, ch);
        GraphicsContext g = c.getGraphicsContext2D();
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        double midY = ch * 0.5;
        double topY = 52.0;
        double botY = ch - 52.0;
        double forkX = 18.0;

        g.setStroke(GOLD_BRASS);
        g.setLineWidth(2.0);
        g.strokeLine(0, midY, forkX, midY);
        g.strokeLine(forkX, topY, forkX, botY);
        g.strokeLine(forkX, topY, cw - 4.0, topY);
        g.strokeLine(forkX, botY, cw - 4.0, botY);

        // 箭头尖端
        g.setFill(GOLD_BRIGHT);
        g.fillPolygon(new double[]{cw, cw - 7, cw - 7}, new double[]{topY, topY - 4.5, topY + 4.5}, 3);
        g.fillPolygon(new double[]{cw, cw - 7, cw - 7}, new double[]{botY, botY - 4.5, botY + 4.5}, 3);

        // 分叉枢纽菱形节点
        g.setFill(INK_DARK);
        g.fillPolygon(new double[]{forkX, forkX + 5.5, forkX, forkX - 5.5},
                new double[]{midY - 5.5, midY, midY + 5.5, midY}, 4);
        g.setStroke(accent);
        g.setLineWidth(1.5);
        g.strokePolygon(new double[]{forkX, forkX + 5.5, forkX, forkX - 5.5},
                new double[]{midY - 5.5, midY, midY + 5.5, midY}, 4);
        g.restore();
        return c;
    }

    private static String formatTwoLineCardName(String raw) {
        if (raw == null) {
            return "";
        }
        int openCn = raw.indexOf('（');
        if (openCn > 0) {
            return raw.substring(0, openCn) + "\n" + raw.substring(openCn);
        }
        int openEn = raw.indexOf('(');
        if (openEn > 0) {
            return raw.substring(0, openEn) + "\n" + raw.substring(openEn);
        }
        return raw;
    }

    private List<CardTierEntry> currentLineageCards() {
        Element targetEl = LINEAGE_ELEMENTS[Math.max(0, Math.min(LINEAGE_ELEMENTS.length - 1, selectedCardLineageIndex))];
        return cardCompendiumEntries.stream().filter(c -> c.element() == targetEl).toList();
    }

    /** 重置当前元素系的交互式手动拖牌合成演练台至 Ⅰ + Ⅰ。 */
    public void resetCardMergeDemo() {
        this.cardMergeStage = 0;
        this.cardMergeChosenBranch = -1;
        this.cardMergeBurstRemaining = 0.0;
        rebuildMergeArena();
    }

    /** 以程序方式执行一次当前阶段的合成（便于按钮或无头单测驱动：0→1 或 1→2）。 */
    public boolean performCardMergeStep() {
        List<CardTierEntry> lineage = currentLineageCards();
        if (lineage.size() < 4) {
            return false;
        }
        if (cardMergeStage == 0) {
            cardMergeStage = 1;
            triggerMergeAlchemyBurst(colorForElement(lineage.get(1).element()));
            selectCardById(lineage.get(1).cardDefId());
            rebuildMergeArena();
            return true;
        }
        if (cardMergeStage == 1) {
            cardMergeStage = 2;
            triggerMergeAlchemyBurst(GOLD_BRIGHT);
            rebuildMergeArena();
            return true;
        }
        return false;
    }

    /** 在 Ⅱ + Ⅱ 合成后的分叉选择阶段择一唤醒 Ⅲ 阶真名卡面（0=分支 A, 1=分支 B）。 */
    public boolean chooseCardMergeBranch(int branchIndex) {
        List<CardTierEntry> lineage = currentLineageCards();
        if (cardMergeStage != 2 || lineage.size() < 4) {
            return false;
        }
        int clamped = branchIndex == 1 ? 1 : 0;
        this.cardMergeChosenBranch = clamped;
        this.cardMergeStage = 3;
        CardTierEntry chosen = lineage.get(2 + clamped);
        triggerMergeAlchemyBurst(colorForElement(chosen.element()));
        selectCardById(chosen.cardDefId());
        rebuildMergeArena();
        return true;
    }

    public int getCardMergeStage() {
        return cardMergeStage;
    }

    public int getCardMergeChosenBranch() {
        return cardMergeChosenBranch;
    }

    private void triggerMergeAlchemyBurst(Color color) {
        this.cardMergeBurstColor = color != null ? color : GOLD_BRIGHT;
        this.cardMergeBurstRemaining = 0.55;
        if (audioEngine != null) {
            audioEngine.playSfx(AssetKeys.SFX_CARD_MERGE);
        }
        renderMergeBurstCanvas();
    }

    private void rebuildMergeArena() {
        cardMergeArena.getChildren().clear();
        cardMergeBranchBox.getChildren().clear();
        cardMergeBranchBox.setVisible(false);
        cardMergeBranchBox.setManaged(false);
        dragCardA = null;
        dragCardB = null;

        List<CardTierEntry> lineage = currentLineageCards();
        if (lineage.size() < 4) {
            return;
        }

        if (cardMergeStage == 0 || cardMergeStage == 1) {
            CardTierEntry card = lineage.get(cardMergeStage == 0 ? 0 : 1);
            Label plus = new Label("＋");
            plus.setStyle("-fx-text-fill: #c6a468; -fx-font-size: 26px; -fx-font-weight: bold;");
            plus.setLayoutX(MERGE_ARENA_W * 0.5 - 14.0);
            plus.setLayoutY(MERGE_HOME_Y + MERGE_CARD_H * 0.5 - 20.0);
            plus.setMouseTransparent(true);

            Label hint = new Label("← 拖动任意大卡面叠合到另一张上 →");
            hint.setStyle("-fx-text-fill: #8e9a96; -fx-font-size: 11px;");
            hint.setLayoutX(84.0);
            hint.setLayoutY(MERGE_ARENA_H - 26.0);
            hint.setMouseTransparent(true);

            dragCardA = createDraggableTarotCard(card, MERGE_HOME_AX, MERGE_HOME_Y, true);
            dragCardB = createDraggableTarotCard(card, MERGE_HOME_BX, MERGE_HOME_Y, false);
            cardMergeArena.getChildren().addAll(plus, hint, dragCardA, dragCardB, cardMergeBurstCanvas);

            cardMergeStatusLabel.setText(cardMergeStage == 0
                    ? "第 1 步：拖动两张同系「Ⅰ 初阶」卡面叠合，晋升为「Ⅱ 进阶」！"
                    : "第 2 步：再次拖动两张「Ⅱ 进阶」卡面叠合，开启「Ⅲ 满级双分支」二选一！");
        } else if (cardMergeStage == 2) {
            CardTierEntry l3a = lineage.get(2);
            CardTierEntry l3b = lineage.get(3);
            StackPane previewA = createStaticTarotCard(l3a, 34.0, 26.0, MERGE_CARD_W, MERGE_CARD_H);
            StackPane previewB = createStaticTarotCard(l3b, 230.0, 26.0, MERGE_CARD_W, MERGE_CARD_H);
            previewA.setCursor(javafx.scene.Cursor.HAND);
            previewB.setCursor(javafx.scene.Cursor.HAND);
            previewA.setOnMouseClicked(e -> chooseCardMergeBranch(0));
            previewB.setOnMouseClicked(e -> chooseCardMergeBranch(1));

            Label orLbl = new Label("二\n选\n一");
            orLbl.setStyle("-fx-text-fill: #5eead4; -fx-font-size: 12px; -fx-font-weight: bold;");
            orLbl.setLayoutX(MERGE_ARENA_W * 0.5 - 7.0);
            orLbl.setLayoutY(74.0);
            orLbl.setMouseTransparent(true);

            cardMergeArena.getChildren().addAll(orLbl, previewA, previewB, cardMergeBurstCanvas);

            Button pickA = new Button("选分支 A · " + shortBranchName(l3a.name()));
            pickA.getStyleClass().add("m4-codex-branch-btn");
            pickA.setOnAction(e -> chooseCardMergeBranch(0));
            UiSupport.enhanceInteractiveButton(pickA, false);

            Button pickB = new Button("选分支 B · " + shortBranchName(l3b.name()));
            pickB.getStyleClass().add("m4-codex-branch-btn");
            pickB.setOnAction(e -> chooseCardMergeBranch(1));
            UiSupport.enhanceInteractiveButton(pickB, false);

            cardMergeBranchBox.getChildren().setAll(pickA, pickB);
            cardMergeBranchBox.setVisible(true);
            cardMergeBranchBox.setManaged(true);
            cardMergeStatusLabel.setText("进化共鸣达成！点击上方卡面或下方按钮，择一显现满级真名大卡面。");
        } else {
            CardTierEntry chosen = lineage.get(cardMergeChosenBranch == 1 ? 3 : 2);
            double bigW = 122.0;
            double bigH = 182.0;
            StackPane awakened = createStaticTarotCard(
                    chosen, (MERGE_ARENA_W - bigW) * 0.5, 16.0, bigW, bigH);
            awakened.setStyle("-fx-background-color: #0e2029; -fx-border-color: #e2c285; -fx-border-width: 2px; -fx-border-radius: 3px; -fx-background-radius: 3px;");

            Label tag = new Label("✦ 满级真名已觉醒：" + chosen.name() + " ✦");
            tag.setStyle("-fx-text-fill: #e2c285; -fx-font-family: 'STSong', 'SimSun', serif; -fx-font-size: 12px; -fx-font-weight: bold;");
            tag.setMaxWidth(MERGE_ARENA_W - 12.0);
            tag.setAlignment(Pos.CENTER);
            tag.setLayoutX(6.0);
            tag.setLayoutY(MERGE_ARENA_H - 22.0);
            tag.setMouseTransparent(true);

            cardMergeArena.getChildren().addAll(awakened, tag, cardMergeBurstCanvas);
            cardMergeStatusLabel.setText("已完成 Ⅰ → Ⅱ → Ⅲ 完整合成链演示；下方已同步完整属性，可点击右上「重置合成演示」再试另一分支。");
        }
        renderMergeBurstCanvas();
    }

    private static String shortBranchName(String name) {
        if (name == null) {
            return "";
        }
        int openCn = name.indexOf('（');
        if (openCn > 0) {
            return name.substring(0, openCn);
        }
        int openEn = name.indexOf('(');
        if (openEn > 0) {
            return name.substring(0, openEn);
        }
        return name;
    }

    private StackPane createStaticTarotCard(CardTierEntry card, double x, double y, double w, double h) {
        ImageView iv = new ImageView();
        assetManager.getCardArtImage(card.cardDefId(), card.element()).ifPresent(iv::setImage);
        iv.setFitWidth(w - 10.0);
        iv.setFitHeight(h - 26.0);
        iv.setPreserveRatio(true);
        iv.setSmooth(true);

        Label tier = new Label(card.tierBadge() + (card.branchTag().isEmpty() ? "" : "·" + card.branchTag()));
        tier.setStyle("-fx-text-fill: #c6a468; -fx-font-size: 10px; -fx-font-weight: bold;");

        VBox content = new VBox(3, tier, iv);
        content.setAlignment(Pos.CENTER);
        StackPane frame = new StackPane(content);
        frame.setPrefSize(w, h);
        frame.setMinSize(w, h);
        frame.setMaxSize(w, h);
        frame.setLayoutX(x);
        frame.setLayoutY(y);
        frame.setStyle("-fx-background-color: #0e2029; -fx-border-color: #c6a468; -fx-border-width: 1.5px; -fx-border-radius: 3px; -fx-background-radius: 3px;");
        return frame;
    }

    private StackPane createDraggableTarotCard(CardTierEntry card, double homeX, double homeY, boolean isA) {
        StackPane cardNode = createStaticTarotCard(card, homeX, homeY, MERGE_CARD_W, MERGE_CARD_H);
        cardNode.setCursor(javafx.scene.Cursor.OPEN_HAND);
        final double[] dragOffset = new double[2];

        cardNode.setOnMousePressed(e -> {
            Point2D local = cardMergeArena.sceneToLocal(e.getSceneX(), e.getSceneY());
            dragOffset[0] = local.getX() - cardNode.getLayoutX();
            dragOffset[1] = local.getY() - cardNode.getLayoutY();
            cardNode.toFront();
            cardMergeBurstCanvas.toFront();
            cardNode.setCursor(javafx.scene.Cursor.CLOSED_HAND);
            if (audioEngine != null) {
                audioEngine.playUiClickSfx();
            }
            e.consume();
        });
        cardNode.setOnMouseDragged(e -> {
            Point2D local = cardMergeArena.sceneToLocal(e.getSceneX(), e.getSceneY());
            double nx = Math.max(0.0, Math.min(MERGE_ARENA_W - MERGE_CARD_W, local.getX() - dragOffset[0]));
            double ny = Math.max(0.0, Math.min(MERGE_ARENA_H - MERGE_CARD_H, local.getY() - dragOffset[1]));
            cardNode.setLayoutX(nx);
            cardNode.setLayoutY(ny);
            e.consume();
        });
        cardNode.setOnMouseReleased(e -> {
            cardNode.setCursor(javafx.scene.Cursor.OPEN_HAND);
            StackPane other = isA ? dragCardB : dragCardA;
            if (other != null) {
                double dx = (cardNode.getLayoutX() + MERGE_CARD_W * 0.5) - (other.getLayoutX() + MERGE_CARD_W * 0.5);
                double dy = (cardNode.getLayoutY() + MERGE_CARD_H * 0.5) - (other.getLayoutY() + MERGE_CARD_H * 0.5);
                if (Math.hypot(dx, dy) < 112.0) {
                    performCardMergeStep();
                    e.consume();
                    return;
                }
            }
            cardNode.setLayoutX(homeX);
            cardNode.setLayoutY(homeY);
            e.consume();
        });
        return cardNode;
    }

    private void renderMergeBurstCanvas() {
        GraphicsContext g = cardMergeBurstCanvas.getGraphicsContext2D();
        if (g == null) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        g.clearRect(0, 0, MERGE_ARENA_W, MERGE_ARENA_H);
        if (cardMergeBurstRemaining > 0.0) {
            double progress = 1.0 - (cardMergeBurstRemaining / 0.55);
            double alpha = Math.max(0.0, 1.0 - progress);
            double cx = MERGE_ARENA_W * 0.5;
            double cy = MERGE_ARENA_H * 0.45;
            double r1 = 22.0 + progress * 116.0;
            double r2 = 14.0 + progress * 76.0;

            g.setGlobalAlpha(alpha * 0.30);
            g.setFill(cardMergeBurstColor);
            g.fillOval(cx - r2, cy - r2, r2 * 2.0, r2 * 2.0);

            g.setGlobalAlpha(alpha * 0.90);
            g.setStroke(Color.web("#FFF6E8"));
            g.setLineWidth(3.0 * (1.0 - progress * 0.5));
            g.strokeOval(cx - r1, cy - r1, r1 * 2.0, r1 * 2.0);

            g.setStroke(cardMergeBurstColor);
            g.setLineWidth(2.0);
            g.strokeOval(cx - r2, cy - r2, r2 * 2.0, r2 * 2.0);
        }
        g.restore();
    }

    /** 根据卡牌定义 ID 选中 16 卡图鉴中对应的档位卡面并刷新右侧详情。 */
    public void selectCardById(int cardDefId) {
        CardTierEntry found = null;
        for (CardTierEntry c : cardCompendiumEntries) {
            if (c.cardDefId() == cardDefId) {
                found = c;
                break;
            }
        }
        if (found == null) {
            return;
        }
        this.selectedCardDefId = found.cardDefId();
        for (var toggle : cardSlotGroup.getToggles()) {
            if (toggle.getUserData() instanceof Integer id && id == cardDefId) {
                toggle.setSelected(true);
                break;
            }
        }
        Image art = assetManager.getCardArtImage(found.cardDefId(), found.element()).orElse(null);
        cardPreviewImage.setImage(art);
        cardDetailNameLabel.setText(found.name());
        cardTierPill.setText(found.tierBadge() + (found.branchTag().isEmpty() ? "" : " · " + found.branchTag()));
        cardFactionPill.setText(switch (found.faction()) {
            case CHALK_PURIFY -> "白垩净化";
            case MOSS_SYMBIOSIS -> "苔庭共生";
            case NEUTRAL -> "通用中立";
        });
        cardDmgPill.setText("实战伤害 " + found.enhancedDamage() + "（基准 " + found.baseDamage() + "）");
        cardRadiusPill.setText("作用半径 " + (int) Math.round(found.effectiveRadius()) + "px");
        cardDurationPill.setText(String.format(Locale.ROOT, "控场 %.1fs", found.durationSeconds()));
        String ashStr = found.ashMarkDelta() > 0 ? ("+" + found.ashMarkDelta()) : String.valueOf(found.ashMarkDelta());
        cardAshPill.setText("灰纹 " + ashStr);
        cardEffectLabel.setText(found.effectSummary());
        cardEnchantLabel.setText(found.enchantMorph() + "\n" + found.tacticalRole());
    }

    public List<CardTierEntry> getCardCompendiumEntries() {
        return cardCompendiumEntries;
    }

    public CardTierEntry getSelectedCardEntry() {
        for (CardTierEntry c : cardCompendiumEntries) {
            if (c.cardDefId() == selectedCardDefId) {
                return c;
            }
        }
        return cardCompendiumEntries.isEmpty() ? null : cardCompendiumEntries.getFirst();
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
        for (var node : skillActionBar.getChildren()) {
            if (node instanceof Button btn) {
                btn.setMinWidth(Region.USE_PREF_SIZE);
            }
        }
    }

    /** Tab 1 生物舞台：触发受击闪白、受击挤压、斩击爆花与伤害飘字。 */
    public void triggerCreatureHitDemo() {
        CreatureEntry e = creatureEntries.get(selectedCreatureIndex);
        stageJuice.triggerEnemySquash(e.defId());
        creaturePreviewDamagedRemaining = 1.6;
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
                sandboxParryElapsed = 0.0;
                sandboxJuice.spawnBreakImpactFlipbook(sandboxVanguardX + 42.0, 488.0);
                sandboxJuice.spawnResonanceBeam(sandboxVanguardX + 42.0, 488.0, dummyX, 492.0, PARRY_GOLD_STROKE);
                sandboxJuice.spawnBreakStamp(dummyX, 464.0, Element.GALE_KNOCKBACK);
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
                sandboxDashTrailRemaining = 0.22;
                sandboxVanguardAttackRemaining = 0.30;
                sandboxVanguardAttackElapsed = 0.0;
                sandboxJuice.spawnShockwave(560.0, 496.0, 96.0, CYAN_ACCENT);
                sandboxJuice.spawnDamagePopup(560.0, 438.0, "极闪 +10蓝尘 · 必破绽!", CYAN_ACCENT, true);
                sandboxJuice.spawnMeleeSlash(630.0, 496.0, 1, 3, Element.GALE_KNOCKBACK);
                sandboxJuice.spawnBreakStamp(dummyX, 464.0, Element.GALE_KNOCKBACK);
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
        P5CutInOverlay.Theme theme = P5CutInOverlay.resolveTheme(ashMark);
        Element elem = switch (theme) {
            case PURIFY -> Element.PURIFY_HEAT;
            case SYMBIOSIS -> Element.SPORE_SLOW;
            case RESONANCE -> Element.SONIC_STUN;
        };
        sandboxCaptainCastRemaining = 0.45;
        sandboxCaptainCastElement = elem;
        sandboxCutIn.trigger(ashMark, () -> {
            sandboxJuice.addTrauma(0.75);
            sandboxJuice.triggerUltimateThemeVfx(theme);
            sandboxJuice.spawnShockwave(640.0, 380.0, 520.0, CYAN_ACCENT);
            sandboxJuice.spawnShockwave(640.0, 380.0, 340.0, GOLD_BRIGHT);
            applyDummyHit(260, elem, true);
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
        sandboxParryElapsed = 0.0;
        sandboxDashTrailRemaining = 0.0;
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
            sandboxParryElapsed += clamped;
        }
        if (sandboxDashTrailRemaining > 0.0) {
            sandboxDashTrailRemaining = Math.max(0.0, sandboxDashTrailRemaining - clamped);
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
        if (creaturePreviewDamagedRemaining > 0.0) {
            creaturePreviewDamagedRemaining = Math.max(0.0, creaturePreviewDamagedRemaining - clamped);
        }
        if (cardMergeBurstRemaining > 0.0) {
            cardMergeBurstRemaining = Math.max(0.0, cardMergeBurstRemaining - clamped);
        }
    }

    /** 立即渲染当前激活页签的实时 Canvas 画面。 */
    public void renderStageFrame() {
        if (activeTabIndex == TAB_CREATURES) {
            renderCreatureStage(creatureStageCanvas.getGraphicsContext2D());
        } else if (activeTabIndex == TAB_SKILLS) {
            renderSkillSandbox(skillSandboxCanvas.getGraphicsContext2D());
        } else if (activeTabIndex == TAB_CARDS) {
            renderMergeBurstCanvas();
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

        double specimenAnimTime = simTimeSec * (entry.boss() ? BOSS_CREATURE_ANIM_TIME_SCALE : CREATURE_ANIM_TIME_SCALE);
        double bossChargeProg = creatureChargeDemoActive ? ((simTimeSec * 0.42) % 1.0) : 0.0;
        int displayHp = creaturePreviewDamagedRemaining > 0.0
                ? Math.max(1, (int) Math.round(entry.enhancedL1Hp() * 0.72))
                : entry.enhancedL1Hp();
        double stageFloorY = 242.0;
        double realStageScale = 0.58;
        if (entry.boss()) {
            // 统一 0.58x 真实世界比例尺：Boss 416px -> 241px，完整展现与小怪的震撼体型差
            EnemyView bossView = new EnemyView(
                    entry.defId(), 5, entry.name(),
                    cx, 478.0, 46.0,
                    displayHp, entry.enhancedL1Hp(),
                    false, creatureChargeDemoActive, creatureChargeDemoActive ? 220 : 0,
                    false, false, true, creatureChargeDemoActive ? 3 : 1);
            g.save();
            g.translate(cx, stageFloorY);
            g.scale(realStageScale, realStageScale);
            g.translate(-cx, -SpriteRenderer.BOSS_FOOT_Y);
            spriteRenderer.renderEnemy(g, bossView, hitFlash, sx, sy,
                    creatureChargeDemoActive, bossChargeProg, false, 0.0, specimenAnimTime);
            g.restore();
        } else {
            double entityY = entry.airborne() ? (SpriteRenderer.GROUND_Y - 140.0) : (SpriteRenderer.GROUND_Y - 18.0);
            double radius = switch (entry.defId()) {
                case 2, 3 -> 20.0;
                case 4 -> 26.0;
                default -> 18.0;
            };
            EnemyView view = new EnemyView(
                    entry.defId(), entry.defId(), entry.name(),
                    cx, entityY, radius,
                    displayHp, entry.enhancedL1Hp(),
                    entry.airborne(), entry.shielded(), entry.shielded() ? 140 : 0,
                    false, false, false, 0);

            // 全部生物统一使用同一 0.58x 真实世界比例尺 + GROUND_Y 基准线（彻底修复地面怪偏移消失，真实展现体型差）
            g.save();
            g.translate(cx, stageFloorY);
            g.scale(realStageScale, realStageScale);
            g.translate(-cx, -SpriteRenderer.GROUND_Y);
            if (creatureChargeDemoActive) {
                double wp = (simTimeSec * 0.85) % 1.0;
                double pulse = 0.5 + 0.5 * Math.sin(wp * Math.PI);
                double centerY = SpriteRenderer.computeEnemyVisualCenterY(
                        entry.defId(), entityY, entry.visualSizePx(), entry.airborne(), false);
                Image chargeRing = assetManager.getImage(VfxFlipbookEngine.VFX_CHARGE_TELEGRAPH).orElse(null);
                if (chargeRing != null) {
                    double rSz = entry.visualSizePx() * 1.30 * (0.96 + 0.06 * pulse);
                    g.save();
                    g.translate(cx, centerY);
                    g.rotate((simTimeSec * 72.0) % 360.0);
                    g.setGlobalAlpha(0.62 + 0.08 * pulse);
                    g.drawImage(chargeRing, -rSz * 0.5, -rSz * 0.5, rSz, rSz);
                    g.restore();
                } else {
                    double wr = entry.visualSizePx() * 0.65;
                    g.setFill(DANGER_FILL);
                    g.setGlobalAlpha(0.66);
                    g.fillOval(cx - wr, centerY - wr, wr * 2.0, wr * 2.0);
                    g.setStroke(DANGER_RED);
                    g.setLineWidth(3.0);
                    g.strokeOval(cx - wr, centerY - wr, wr * 2.0, wr * 2.0);
                    g.setGlobalAlpha(1.0);
                }
            }
            spriteRenderer.renderEnemy(g, view, hitFlash, sx, sy, false, 0.0, false, 0.0, specimenAnimTime);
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
            SpriteRenderer.VanguardAnimState vState = sandboxParryRemaining > 0.0
                    ? SpriteRenderer.VanguardAnimState.PARRY
                    : (sandboxVanguardAttackRemaining > 0.0
                    ? SpriteRenderer.VanguardAnimState.ATTACK
                    : SpriteRenderer.VanguardAnimState.IDLE);
            double vElapsed = vState == SpriteRenderer.VanguardAnimState.PARRY
                    ? sandboxParryElapsed
                    : sandboxVanguardAttackElapsed;
            spriteRenderer.renderLowerVanguard(g, vanguard, vState, vElapsed,
                    0.0, 0.0, false, sandboxDashTrailRemaining > 0.0, 0.0, 1.0, 1.0, simTimeSec);
            if (sandboxParryRemaining > 0.0) {
                double parryProg = Math.min(1.0, sandboxParryElapsed / 0.48);
                Image parryImg = assetManager.getImage(VfxFlipbookEngine.VFX_PARRY_FLASH).orElse(null);
                if (parryImg != null) {
                    double expand = 0.78 + 0.36 * (1.0 - Math.pow(1.0 - Math.min(1.0, parryProg * 2.4), 3.0));
                    double sz = 196.0 * expand;
                    double alpha = parryProg < 0.70 ? 0.94 : Math.max(0.0, 0.94 * (1.0 - (parryProg - 0.70) / 0.30));
                    g.save();
                    g.translate(sandboxVanguardX + 20.0, 492.0);
                    g.setGlobalAlpha(alpha);
                    g.drawImage(parryImg, -sz * 0.5, -sz * 0.5, sz, sz);
                    g.restore();
                } else {
                    double pr = 86.0;
                    g.setFill(PARRY_GOLD_FILL);
                    g.fillOval(sandboxVanguardX - pr, 492.0 - pr, pr * 2.0, pr * 2.0);
                    g.setStroke(PARRY_GOLD_STROKE);
                    g.setLineWidth(3.4);
                    g.strokeOval(sandboxVanguardX - pr, 492.0 - pr, pr * 2.0, pr * 2.0);
                }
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
                    false, 0.0, false, 0.0, simTimeSec * SANDBOX_ENEMY_ANIM_TIME_SCALE);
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

    /** 构建 16 张全档位战术卡牌图鉴清单（4 元素系 × L1 / L2 / L3 分支 A / L3 分支 B）。 */
    public static List<CardTierEntry> buildCardCompendiumEntries(ConfigRepository repo) {
        CardEffectDispatcher calc = new CardEffectDispatcher(new com.nwpu.dome.engine.SimpleEventBus(), repo);
        calc.setEnhancedCombatMode(true);
        List<CardDef> defs = repo.loadCards();
        List<CardTierEntry> list = new ArrayList<>(CARD_DISPLAY_ORDER.length);
        for (int id : CARD_DISPLAY_ORDER) {
            CardDef def = findCard(defs, id);
            if (def == null) {
                continue;
            }
            int tier = def.level();
            String levelBadge = tier == 1 ? "Ⅰ 初阶" : (tier == 2 ? "Ⅱ 进阶" : "Ⅲ 满级");
            String qualityBadge = switch (Math.max(1, Math.min(3, def.rarity()))) {
                case 2 -> "精英";
                case 3 -> "传说";
                default -> "普通";
            };
            String tierBadge = levelBadge + " · " + qualityBadge;
            String branchTag = tier < 3 ? "" : ((id % 2 == 1) ? "分支 A" : "分支 B");
            int baseDmg = (int) Math.round(def.powerValue());
            int enhDmg = calc.effectiveDamageFor(def);
            double radius = CardEffectDispatcher.resolveEffectiveRadius(def.element(), tier, true);
            String morph = switch (def.element()) {
                case PURIFY_HEAT -> "右键附魔 →【烈焰宽刃】：射程 +32px，每次命中附加 +18 高热融甲。";
                case SPORE_SLOW -> "右键附魔 →【菌丝吸血刃】：每次命中回血 +6 并施加 2.5s 孢子减速。";
                case SONIC_STUN -> "右键附魔 →【音波共振刃】：普攻额外射出穿透电弧波并切碎圆弹。";
                case GALE_KNOCKBACK -> "右键附魔 →【旋风突刺枪】：+48px 长枪射程与强力击退控线。";
            };
            String effect = describeCardEffect(def);
            String role = describeCardRole(def);
            list.add(new CardTierEntry(def.id(), def.name(), def.element(), def.faction(),
                    tier, tierBadge, branchTag, baseDmg, enhDmg, radius, def.durationSeconds(),
                    def.ashMarkDelta(), effect, morph, role));
        }
        return List.copyOf(list);
    }

    private static String describeCardEffect(CardDef def) {
        return switch (def.effectType()) {
            case "AOE_BURN" -> "高热爆燃：范围灼烧伤害并融化重甲护盾，小幅降低灰纹温度。";
            case "AOE_SLOW" -> "孢子扩散：大范围减速并挂破绽易伤，小幅提高灰纹向苔庭共生倾斜。";
            case "AOE_STUN" -> "高频声震：眩晕敌人并震碎范围内全部敌方圆弹，每颗爆 +3 蓝尘。";
            case "AOE_KNOCKBACK" -> "裂隙气浪：强击退、击落高空闪蛾并 3× 反弹范围内圆弹爆蓝尘。";
            case "AOE_NUKE" -> "真名核爆（分支 A）：超大范围三连火柱爆发，清群主力与 Boss 输出巅峰。";
            case "SHIELD_BREAKER" -> "破甲专精（分支 B）：专克重甲锈犬与潮喉深渊护盾，高效熔解蓝盾。";
            case "SOOTHE_ROOT" -> "安抚定身（分支 A）：强控定身与大范围花潮滞留，为阿锈创造无风险输出窗。";
            case "DEEP_SLOW_DOT" -> "极寒滞留（分支 B）：超长 7.5s 腐孢缓速并持续蚀血，拉满苔庭预知优势。";
            case "BOSS_INTERRUPT" -> "强打断（分支 A）：远距震荡巨钟强行打断潮喉蓄力重砸与自爆孢鼠引信。";
            case "GLOBAL_BREAK" -> "全员易伤（分支 B）：为全场敌人标记破绽雷达，配合阿锈收割暴击伤害。";
            case "GROUND_AIR" -> "全屏击落（分支 A）：狂澜风暴把高空闪蛾全数击落地面，彻底解除狙击威胁。";
            case "BEACON_SHIELD" -> "信标修复（分支 B）：释放回响风障护盾并修补前哨信标，稳守极限波次。";
            default -> "元素战术强化，可与同名同级卡牌合成升阶。";
        };
    }

    private static String describeCardRole(CardDef def) {
        if (def.level() == 1) {
            return "起手过渡牌：优先保留一对同名卡按 [F] 升至 II 阶，伤害即跃升 2.2×。";
        }
        if (def.level() == 2) {
            return "核心战力牌：再合一张可在战术冻结态弹出真名双分支二选一进化！";
        }
        return "终局真名牌：触发专属斜切横幅与强化序列帧演出，决定本局流派走向。";
    }

    private static String toHex(Color c) {
        return String.format(Locale.ROOT, "#%02X%02X%02X",
                (int) Math.round(c.getRed() * 255.0),
                (int) Math.round(c.getGreen() * 255.0),
                (int) Math.round(c.getBlue() * 255.0));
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
