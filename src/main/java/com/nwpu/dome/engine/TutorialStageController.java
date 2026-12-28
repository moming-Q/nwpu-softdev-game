package com.nwpu.dome.engine;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameSystem;
import com.nwpu.dome.api.WorldView;
import com.nwpu.dome.combat.CombatArenaSystem;
import com.nwpu.dome.combat.LowerPlayerController;
import com.nwpu.dome.combat.WaveSpawner;
import com.nwpu.dome.strategy.UpperStrategySystem;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.BlendMode;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * 《地穹之上》0-0 前哨战术演练（60 秒 6 步实操打卡互动教学控制器，M1 引擎层）。
 *
 * <p><b>架构边界：</b>
 * <ul>
 *     <li>位于 {@code com.nwpu.dome.engine}，严守单向分层，绝不反向依赖 {@code com.nwpu.dome.system}；</li>
 *     <li>实现 {@link GameSystem}，挂入演练局 {@link BattleSession} 系统列表，既可无头单元测试，也可由
 *         {@link BattleCanvasView} 在真实帧上同步推进过步绿勾缓冲与大招后延迟结算弹框；</li>
 *     <li>渲染全程使用纯 {@link BlendMode#SRC_OVER} 与静态预缓存 {@link Color}/{@link Font}，
 *         不挂载滤镜特效、不使用叠亮混合模式、热路径零每帧对象分配；</li>
 *     <li>不写入任何数据库表或 {@code match_record}，并常驻右上角 {@code [跳过教学]} 按钮，彻底防卡死。</li>
 * </ul>
 * </p>
 */
public final class TutorialStageController implements GameSystem {

    public static final double LOGICAL_WIDTH = 1280.0;
    public static final double LOGICAL_HEIGHT = 720.0;

    /** 每步完成亮绿勾后的平滑切步缓冲时长（秒）。 */
    public static final double STEP_ADVANCE_DELAY_SECONDS = 0.55;
    /** Step 6 大招及冲击帧播完后弹出通关结算卡的延迟时长（秒）。 */
    public static final double COMPLETION_MODAL_DELAY_SECONDS = 0.80;

    // ===== 顶部居中暗黑鎏金引导胶囊坐标（错开顶部 HUD y=12..60，居中留足 100px 呼吸感） =====
    public static final double CAPSULE_W = 796.0;
    public static final double CAPSULE_H = 76.0;
    public static final double CAPSULE_X = (LOGICAL_WIDTH - CAPSULE_W) * 0.5;
    public static final double CAPSULE_Y = 70.0;

    // ===== 右上角常驻 [跳过教学] 按钮（位于 [H]指南 y=38..58 下方，右缘对齐 1252px） =====
    public static final double SKIP_BTN_W = 114.0;
    public static final double SKIP_BTN_H = 30.0;
    public static final double SKIP_BTN_X = 1138.0;
    public static final double SKIP_BTN_Y = 72.0;

    // ===== 通关结算弹框几何坐标 =====
    public static final double MODAL_W = 580.0;
    public static final double MODAL_H = 264.0;
    public static final double MODAL_X = (LOGICAL_WIDTH - MODAL_W) * 0.5;
    public static final double MODAL_Y = (LOGICAL_HEIGHT - MODAL_H) * 0.5;
    public static final double COMPLETE_BTN_Y = MODAL_Y + 190.0;
    public static final double COMPLETE_BTN_H = 44.0;
    public static final double COMPLETE_START_BTN_X = MODAL_X + 46.0;
    public static final double COMPLETE_START_BTN_W = 248.0;
    public static final double COMPLETE_BACK_BTN_X = MODAL_X + 314.0;
    public static final double COMPLETE_BACK_BTN_W = 220.0;

    public static final String MODAL_TITLE = "演 练 通 过";
    public static final String MODAL_BODY = "演练通过！单人实战推荐先用【指挥官模式】，按 [H] 随时查阅百科。";
    public static final String MODAL_BODY_LINE1 = "演练通过！单人实战推荐先用【指挥官模式】，";
    public static final String MODAL_BODY_LINE2 = "按 [H] 随时查阅百科。";
    public static final String BTN_START_LEVEL1_TEXT = "立即进入 1-1 灰井出口";
    public static final String BTN_BACK_SELECT_TEXT = "返回选关";
    public static final String BTN_SKIP_TEXT = "跳过教学";

    /** 6 步互动演练状态机枚举。 */
    public enum Step {
        STEP_1_MOVE_JUMP(1, "1/6",
                "【演练 1/6 · 下层阿锈】按 [A / D] 左右移动，按 [W] 跳跃 / 二段跳（建议切英文输入法）"),
        STEP_2_COMBAT_BURST(2, "2/6",
                "【演练 2/6 · 近战爆发】按住 [Space] 三段连斩，[Shift] 冲刺，[E] 发穿透电弧剑气"),
        STEP_3_PARRY_ORB(3, "3/6",
                "【演练 3/6 · 铁壁弹反】红圈【圆弹】飞来时按 [C] 开 115px 弹反盾，3x 反弹砸回敌人并爆 +3 蓝尘！"),
        STEP_4_CAST_ENCHANT(4, "4/6",
                "【演练 4/6 · 上层 07】滚轮/[1-6] 切牌；左键按住战场松开放牌控怪；右键单击战场给阿锈附魔"),
        STEP_5_MERGE_FREEZE(5, "5/6",
                "【演练 5/6 · 合成与冻结】按 [F] 或中键同名合成升阶；按 [Tab] 0.0x 冻结从容看牌与选 3 级分支"),
        STEP_6_BREAK_ULTIMATE(6, "6/6",
                "【演练 6/6 · 终极闭环】先放控场牌打出「破！」，再按 [R] 释放 07 霸屏共鸣大招清场！"),
        COMPLETED(6, "6/6",
                "【演练达成 6/6】全部基础战术操作已完成！");

        private final int stepNumber;
        private final String progressText;
        private final String instruction;

        Step(int stepNumber, String progressText, String instruction) {
            this.stepNumber = stepNumber;
            this.progressText = progressText;
            this.instruction = instruction;
        }

        public int stepNumber() {
            return stepNumber;
        }

        public String progressText() {
            return progressText;
        }

        public String instruction() {
            return instruction;
        }

        public Step next() {
            return switch (this) {
                case STEP_1_MOVE_JUMP -> STEP_2_COMBAT_BURST;
                case STEP_2_COMBAT_BURST -> STEP_3_PARRY_ORB;
                case STEP_3_PARRY_ORB -> STEP_4_CAST_ENCHANT;
                case STEP_4_CAST_ENCHANT -> STEP_5_MERGE_FREEZE;
                case STEP_5_MERGE_FREEZE -> STEP_6_BREAK_ULTIMATE;
                case STEP_6_BREAK_ULTIMATE, COMPLETED -> COMPLETED;
            };
        }
    }

    /** 单步内的实时子任务打卡条目（供 UI 绘制与单元测试校验）。 */
    public record SubGoal(String label, boolean completed, boolean optionalBonus) {
    }

    // ===== 预缓存暗黑鎏金典籍色板与字体（零每帧堆分配，纯 SRC_OVER 无滤镜） =====
    private static final Color OBSIDIAN_BG = Color.rgb(10, 14, 18, 0.92);
    private static final Color OBSIDIAN_MODAL = Color.rgb(9, 13, 18, 0.96);
    private static final Color OBSIDIAN_HOVER = Color.rgb(26, 32, 38, 0.95);
    private static final Color SCRIM_MODAL = Color.rgb(6, 10, 16, 0.68);
    private static final Color GOLD_BRASS = Color.web("#C8A96E");
    private static final Color GOLD_BRIGHT = Color.web("#E8CA8E");
    private static final Color GOLD_DIM = Color.rgb(200, 169, 110, 0.36);
    private static final Color GOLD_TINT = Color.rgb(200, 169, 110, 0.14);
    private static final Color GOLD_BTN_FILL = Color.web("#D4B475");
    private static final Color GOLD_BTN_HOVER = Color.web("#ECCF92");
    private static final Color GOLD_BTN_TEXT = Color.web("#0D1115");
    private static final Color EMERALD_DONE = Color.web("#3DD69C");
    private static final Color EMERALD_BG = Color.rgb(61, 214, 156, 0.16);
    private static final Color EMERALD_BORDER = Color.rgb(61, 214, 156, 0.85);
    private static final Color BONE_TEXT = Color.web("#F0EAE0");
    private static final Color MUTED_TEXT = Color.web("#A8B4BE");
    private static final Color PIP_DIM = Color.rgb(168, 180, 190, 0.28);
    private static final Color CHIP_PENDING_BG = Color.rgb(20, 26, 34, 0.88);
    private static final Color TEXT_INK = Color.rgb(6, 9, 12, 0.94);

    private static final Font FONT_CAPSULE_PROGRESS = Font.font("Consolas", FontWeight.BOLD, 12.0);
    private static final Font FONT_CAPSULE_MAIN = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 13.5);
    private static final Font FONT_CAPSULE_SUB = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 11.5);
    private static final Font FONT_SKIP_BTN = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 12.0);
    private static final Font FONT_MODAL_TITLE = Font.font("STSong", FontWeight.BOLD, 30.0);
    private static final Font FONT_MODAL_BODY = Font.font("Microsoft YaHei UI", FontWeight.NORMAL, 15.0);
    private static final Font FONT_MODAL_BADGE = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 12.0);
    private static final Font FONT_MODAL_BTN = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 14.0);

    private final EventBus eventBus;
    private final CombatArenaSystem combatSystem;
    private final UpperStrategySystem strategySystem;

    private Step currentStep = Step.STEP_1_MOVE_JUMP;
    private boolean started = false;
    private boolean skipped = false;
    private boolean realtimeDriven = false;
    private boolean advancingToNextStep = false;
    private double stepAdvanceRemaining = 0.0;
    private double completionModalDelayRemaining = 0.0;
    private boolean completionModalVisible = false;
    private int stepClearSoundCount = 0;

    // 各步实时打卡标志
    private boolean movedLeftOrRight = false;
    private boolean jumpedOnce = false;
    private int meleeHitCount = 0;
    private boolean dashedOnce = false;
    private boolean arcWaveFiredOnce = false;
    private int parryReflectedCount = 0;
    private boolean cardCastOnce = false;
    private boolean weaponEnchantedOnce = false;
    private boolean cardMergedOnce = false;
    private boolean tacticalFreezeUsedOnce = false;
    private boolean breakTriggeredBonus = false;
    private boolean ultimateCastOnce = false;

    // 进步基线计数器（避免历史动作串步误判）
    private int stepBaseJumps = 0;
    private int stepBaseMeleeHits = 0;
    private int stepBaseDashes = 0;
    private int stepBaseArcWaves = 0;
    private int stepBaseParryReflected = 0;
    private int stepBaseCardsCast = 0;
    private int stepBaseMerges = 0;
    private int stepBaseUltimates = 0;
    private int lastObservedCardsCast = 0;
    private boolean sawEnchantCastThisStep = false;

    // 外部轻量回调（零 system 包依赖）
    private Runnable onStepClearSfx = () -> { };
    private Runnable onSkipCallback = () -> { };
    private BooleanSupplier tacticalFreezeActiveSupplier = () -> false;
    private Runnable onReleaseTacticalFreeze = () -> { };

    public TutorialStageController(EventBus eventBus,
                                   CombatArenaSystem combatSystem,
                                   UpperStrategySystem strategySystem) {
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus 不能为空");
        this.combatSystem = Objects.requireNonNull(combatSystem, "combatSystem 不能为空");
        this.strategySystem = Objects.requireNonNull(strategySystem, "strategySystem 不能为空");

        this.eventBus.subscribe(GameEvent.WeaponEnchanted.class, event -> {
            if (started && !skipped && currentStep == Step.STEP_4_CAST_ENCHANT && !advancingToNextStep) {
                weaponEnchantedOnce = true;
                sawEnchantCastThisStep = true;
            }
        });
        this.eventBus.subscribe(GameEvent.BreakStrikeTriggered.class, event -> {
            if (started && !skipped && currentStep == Step.STEP_6_BREAK_ULTIMATE) {
                breakTriggeredBonus = true;
            }
        });
    }

    /** 配置过步清脆提示音回调（如播放 {@code AssetKeys.SFX_CARD_MERGE}）。 */
    public void setOnStepClearSfx(Runnable callback) {
        this.onStepClearSfx = callback == null ? () -> { } : callback;
    }

    /** 配置点击 [跳过教学] 时的退出回调。 */
    public void setOnSkipCallback(Runnable callback) {
        this.onSkipCallback = callback == null ? () -> { } : callback;
    }

    /** 配置 Tab 0.0x 战术冻结状态探测与切出 Step 5 时的自动解冻回调。 */
    public void setTacticalFreezeControl(BooleanSupplier activeSupplier, Runnable releaseAction) {
        this.tacticalFreezeActiveSupplier = activeSupplier == null ? () -> false : activeSupplier;
        this.onReleaseTacticalFreeze = releaseAction == null ? () -> { } : releaseAction;
    }

    /**
     * 声明是否由 {@link BattleCanvasView} 真实渲染帧驱动过步/通关弹框计时器（含 Tab 冻结与大招 Cut-in 期间）。
     * 无头单元测试保持默认 {@code false}，由 {@link #update(double, WorldView)} 一体化推进全部计时器。
     */
    public void setRealtimeDriven(boolean realtimeDriven) {
        this.realtimeDriven = realtimeDriven;
    }

    /** 初始化并启动 0-0 前哨战术演练（进入 Step 1）。 */
    public void start() {
        this.started = true;
        this.skipped = false;
        this.advancingToNextStep = false;
        this.stepAdvanceRemaining = 0.0;
        this.completionModalDelayRemaining = 0.0;
        this.completionModalVisible = false;
        this.combatSystem.setTutorialMode(true);
        enterStep(Step.STEP_1_MOVE_JUMP);
    }

    /** 由快捷键 [Tab] 触发时显式通知演练控制器已使用 0.0x 战术冻结。 */
    public void notifyTacticalFreezeTriggered() {
        if (!started || skipped) {
            return;
        }
        if (currentStep == Step.STEP_5_MERGE_FREEZE && !advancingToNextStep) {
            tacticalFreezeUsedOnce = true;
        }
    }

    /** 立即跳过演练（防卡死兜底，幂等）。 */
    public void skip() {
        if (skipped) {
            return;
        }
        skipped = true;
        onSkipCallback.run();
    }

    public boolean isSkipped() {
        return skipped;
    }

    public boolean isStarted() {
        return started;
    }

    public Step getCurrentStep() {
        return currentStep;
    }

    public boolean isAdvancingToNextStep() {
        return advancingToNextStep;
    }

    public boolean isCompleted() {
        return currentStep == Step.COMPLETED;
    }

    public boolean isCompletionModalVisible() {
        return completionModalVisible;
    }

    public int getStepClearSoundCount() {
        return stepClearSoundCount;
    }

    public boolean isMovedLeftOrRight() {
        return movedLeftOrRight;
    }

    public boolean isJumpedOnce() {
        return jumpedOnce;
    }

    public int getMeleeHitCount() {
        return meleeHitCount;
    }

    public boolean isDashedOnce() {
        return dashedOnce;
    }

    public boolean isArcWaveFiredOnce() {
        return arcWaveFiredOnce;
    }

    public int getParryReflectedCount() {
        return parryReflectedCount;
    }

    public boolean isCardCastOnce() {
        return cardCastOnce;
    }

    public boolean isWeaponEnchantedOnce() {
        return weaponEnchantedOnce;
    }

    public boolean isCardMergedOnce() {
        return cardMergedOnce;
    }

    public boolean isTacticalFreezeUsedOnce() {
        return tacticalFreezeUsedOnce;
    }

    public boolean isBreakTriggeredBonus() {
        return breakTriggeredBonus;
    }

    public boolean isUltimateCastOnce() {
        return ultimateCastOnce;
    }

    /** 返回当前步骤的实时子任务清单（用于 UI 绿勾展示与单元测试校验）。 */
    public List<SubGoal> getCurrentSubGoals() {
        List<SubGoal> goals = new ArrayList<>(3);
        switch (currentStep) {
            case STEP_1_MOVE_JUMP -> {
                goals.add(new SubGoal("[A/D] 左右移动", movedLeftOrRight, false));
                goals.add(new SubGoal("[W] 跳跃", jumpedOnce, false));
            }
            case STEP_2_COMBAT_BURST -> {
                goals.add(new SubGoal("[Space] 连斩命中", meleeHitCount >= 1, false));
                goals.add(new SubGoal("[Shift] 冲刺", dashedOnce, false));
                goals.add(new SubGoal("[E] 电弧剑气", arcWaveFiredOnce, false));
            }
            case STEP_3_PARRY_ORB -> goals.add(new SubGoal("[C] 弹反红圈圆弹（3x 反伤）", parryReflectedCount >= 1, false));
            case STEP_4_CAST_ENCHANT -> {
                goals.add(new SubGoal("左键放牌控怪", cardCastOnce, false));
                goals.add(new SubGoal("右键给阿锈附魔", weaponEnchantedOnce, false));
            }
            case STEP_5_MERGE_FREEZE -> {
                goals.add(new SubGoal("[F]/中键 同名合成", cardMergedOnce, false));
                goals.add(new SubGoal("[Tab] 0.0x 战术冻结", tacticalFreezeUsedOnce, false));
            }
            case STEP_6_BREAK_ULTIMATE -> {
                goals.add(new SubGoal("控场打出「破！」(加分)", breakTriggeredBonus, true));
                goals.add(new SubGoal("[R] 释放 07 共鸣大招", ultimateCastOnce, false));
            }
            case COMPLETED -> goals.add(new SubGoal("全部 6 项演练考核已达成", true, false));
        }
        return List.copyOf(goals);
    }

    // ===== 精确命中检测 =====

    /** 右上角 [跳过教学] 按钮命中检测（弹框展示后自动失效防误触）。 */
    public boolean hitTestSkipButton(double x, double y) {
        if (skipped || completionModalVisible) {
            return false;
        }
        return hitRect(x, y, SKIP_BTN_X, SKIP_BTN_Y, SKIP_BTN_W, SKIP_BTN_H);
    }

    /** 通关弹框左侧「立即进入 1-1 灰井出口」按钮命中检测。 */
    public boolean hitTestCompleteStartLevel1(double x, double y) {
        if (!completionModalVisible || skipped) {
            return false;
        }
        return hitRect(x, y, COMPLETE_START_BTN_X, COMPLETE_BTN_Y, COMPLETE_START_BTN_W, COMPLETE_BTN_H);
    }

    /** 通关弹框右侧「返回选关」按钮命中检测。 */
    public boolean hitTestCompleteBackToSelect(double x, double y) {
        if (!completionModalVisible || skipped) {
            return false;
        }
        return hitRect(x, y, COMPLETE_BACK_BTN_X, COMPLETE_BTN_Y, COMPLETE_BACK_BTN_W, COMPLETE_BTN_H);
    }

    // ===== GameSystem 逻辑钩子（捕获全量指令，含 Tab 0.0x 冻结期指令） =====

    @Override
    public void handle(Command command, WorldView world) {
        if (!started || skipped || command == null || advancingToNextStep || currentStep == Step.COMPLETED) {
            return;
        }
        switch (currentStep) {
            case STEP_1_MOVE_JUMP -> {
                if (command instanceof Command.Move move && move.dir() != 0) {
                    movedLeftOrRight = true;
                } else if (command instanceof Command.Jump) {
                    jumpedOnce = true;
                }
            }
            case STEP_2_COMBAT_BURST -> {
                if (command instanceof Command.Dash) {
                    dashedOnce = true;
                } else if (command instanceof Command.CastCard cast
                        && cast.slotIndex() == LowerPlayerController.SLOT_RESERVED_ARC_WAVE) {
                    arcWaveFiredOnce = true;
                }
            }
            case STEP_4_CAST_ENCHANT -> {
                if (command instanceof Command.CastCard cast
                        && cast.slotIndex() >= 0
                        && !cast.enchantLower()
                        && hasCastableCardAt(world, cast.slotIndex())) {
                    cardCastOnce = true;
                }
            }
            default -> {
                // Step 3/5/6 通过真实结算计数器与事件精准判定，零误判
            }
        }
    }

    @Override
    public void update(double dt, WorldView world) {
        if (!started || skipped || !Double.isFinite(dt) || dt < 0.0) {
            return;
        }
        maintainAntiSoftlockState();
        syncCountersAndEvaluate();
        if (!realtimeDriven) {
            advanceTimers(dt, false);
        }
    }

    /**
     * 由 {@link BattleCanvasView} 真实帧回调驱动（在 Tab 冻结与大招 Cut-in/冲击帧期间仍稳定推进）。
     *
     * @param realDt          真实帧增量（秒）
     * @param world           当前世界视图
     * @param cinematicActive 当前是否仍在播放大招 Cut-in 或全屏冲击帧
     */
    public void updateRealtime(double realDt, WorldView world, boolean cinematicActive) {
        if (!started || skipped || !Double.isFinite(realDt) || realDt < 0.0) {
            return;
        }
        maintainAntiSoftlockState();
        syncCountersAndEvaluate();
        advanceTimers(realDt, cinematicActive);
    }

    private void syncCountersAndEvaluate() {
        if (currentStep == Step.COMPLETED) {
            return;
        }
        if (advancingToNextStep) {
            return;
        }
        switch (currentStep) {
            case STEP_1_MOVE_JUMP -> {
                if (combatSystem.getTotalJumpsPerformed() > stepBaseJumps) {
                    jumpedOnce = true;
                }
            }
            case STEP_2_COMBAT_BURST -> {
                meleeHitCount = Math.max(meleeHitCount, combatSystem.getTotalMeleeHitsLanded() - stepBaseMeleeHits);
                if (combatSystem.getTotalDashesPerformed() > stepBaseDashes) {
                    dashedOnce = true;
                }
                if (combatSystem.getTotalArcWavesFired() > stepBaseArcWaves) {
                    arcWaveFiredOnce = true;
                }
            }
            case STEP_3_PARRY_ORB -> {
                parryReflectedCount = Math.max(parryReflectedCount,
                        combatSystem.getTotalParryReflected() - stepBaseParryReflected);
            }
            case STEP_4_CAST_ENCHANT -> {
                int nowCast = strategySystem.getTotalCardsCast();
                if (nowCast > lastObservedCardsCast) {
                    if (!sawEnchantCastThisStep) {
                        cardCastOnce = true;
                    }
                    sawEnchantCastThisStep = false;
                    lastObservedCardsCast = nowCast;
                }
            }
            case STEP_5_MERGE_FREEZE -> {
                if (strategySystem.getTotalMergeCount() > stepBaseMerges) {
                    cardMergedOnce = true;
                }
                if (tacticalFreezeActiveSupplier.getAsBoolean()) {
                    tacticalFreezeUsedOnce = true;
                }
            }
            case STEP_6_BREAK_ULTIMATE -> {
                if (strategySystem.getTotalUltimatesCast() > stepBaseUltimates) {
                    ultimateCastOnce = true;
                }
            }
            case COMPLETED -> {
                // 已完成
            }
        }

        if (isCurrentStepSatisfied()) {
            advancingToNextStep = true;
            stepAdvanceRemaining = STEP_ADVANCE_DELAY_SECONDS;
            stepClearSoundCount++;
            onStepClearSfx.run();
        }
    }

    private boolean isCurrentStepSatisfied() {
        return switch (currentStep) {
            case STEP_1_MOVE_JUMP -> movedLeftOrRight && jumpedOnce;
            case STEP_2_COMBAT_BURST -> meleeHitCount >= 1 && dashedOnce && arcWaveFiredOnce;
            case STEP_3_PARRY_ORB -> parryReflectedCount >= 1;
            case STEP_4_CAST_ENCHANT -> cardCastOnce && weaponEnchantedOnce;
            case STEP_5_MERGE_FREEZE -> cardMergedOnce && tacticalFreezeUsedOnce;
            case STEP_6_BREAK_ULTIMATE -> ultimateCastOnce;
            case COMPLETED -> true;
        };
    }

    private void advanceTimers(double dt, boolean cinematicActive) {
        if (advancingToNextStep) {
            stepAdvanceRemaining = Math.max(0.0, stepAdvanceRemaining - dt);
            if (stepAdvanceRemaining <= 1e-9) {
                Step previous = currentStep;
                Step next = currentStep.next();
                advancingToNextStep = false;
                if (previous == Step.STEP_5_MERGE_FREEZE) {
                    onReleaseTacticalFreeze.run();
                }
                enterStep(next);
            }
            return;
        }
        if (currentStep == Step.COMPLETED && !completionModalVisible) {
            if (!cinematicActive) {
                completionModalDelayRemaining = Math.max(0.0, completionModalDelayRemaining - dt);
                if (completionModalDelayRemaining <= 1e-9) {
                    completionModalVisible = true;
                    stepClearSoundCount++;
                    onStepClearSfx.run();
                }
            }
        }
    }

    private void enterStep(Step step) {
        this.currentStep = step;
        this.advancingToNextStep = false;
        this.stepAdvanceRemaining = 0.0;

        this.stepBaseJumps = combatSystem.getTotalJumpsPerformed();
        this.stepBaseMeleeHits = combatSystem.getTotalMeleeHitsLanded();
        this.stepBaseDashes = combatSystem.getTotalDashesPerformed();
        this.stepBaseArcWaves = combatSystem.getTotalArcWavesFired();
        this.stepBaseParryReflected = combatSystem.getTotalParryReflected();
        this.stepBaseCardsCast = strategySystem.getTotalCardsCast();
        this.lastObservedCardsCast = this.stepBaseCardsCast;
        this.sawEnchantCastThisStep = false;
        this.stepBaseMerges = strategySystem.getTotalMergeCount();
        this.stepBaseUltimates = strategySystem.getTotalUltimatesCast();

        switch (step) {
            case STEP_1_MOVE_JUMP -> {
                movedLeftOrRight = false;
                jumpedOnce = false;
                combatSystem.clearTutorialEnemies();
            }
            case STEP_2_COMBAT_BURST -> {
                meleeHitCount = 0;
                dashedOnce = false;
                arcWaveFiredOnce = false;
                combatSystem.clearTutorialEnemies();
                combatSystem.spawnTutorialDummy(WaveSpawner.GRAY_MITE_ID, 760.0, 600, false);
            }
            case STEP_3_PARRY_ORB -> {
                parryReflectedCount = 0;
                combatSystem.clearTutorialEnemies();
                combatSystem.setTutorialParryCooldown(1.0);
                combatSystem.spawnTutorialDummy(WaveSpawner.GRAY_MITE_ID, 860.0, 1200, true);
            }
            case STEP_4_CAST_ENCHANT -> {
                cardCastOnce = false;
                weaponEnchantedOnce = false;
                combatSystem.clearTutorialEnemies();
                combatSystem.spawnTutorialDummy(WaveSpawner.GRAY_MITE_ID, 760.0, 800, false);
                strategySystem.ensureTutorialCards(false);
            }
            case STEP_5_MERGE_FREEZE -> {
                cardMergedOnce = false;
                tacticalFreezeUsedOnce = false;
                if (combatSystem.getAliveEnemyCount() == 0) {
                    combatSystem.spawnTutorialDummy(WaveSpawner.GRAY_MITE_ID, 780.0, 800, false);
                }
                strategySystem.ensureTutorialCards(true);
            }
            case STEP_6_BREAK_ULTIMATE -> {
                breakTriggeredBonus = false;
                ultimateCastOnce = false;
                combatSystem.clearTutorialEnemies();
                combatSystem.spawnTutorialDummy(WaveSpawner.RUST_HOUND_ID, 820.0, 1600, false);
                strategySystem.ensureTutorialUltimateReady(60);
            }
            case COMPLETED -> {
                completionModalDelayRemaining = COMPLETION_MODAL_DELAY_SECONDS;
                completionModalVisible = false;
            }
        }
    }

    /** 防卡死自动补怪、补牌、补蓝尘与补共鸣点。 */
    private void maintainAntiSoftlockState() {
        if (advancingToNextStep || currentStep == Step.COMPLETED) {
            return;
        }
        switch (currentStep) {
            case STEP_2_COMBAT_BURST -> {
                if (combatSystem.getAliveEnemyCount() == 0) {
                    combatSystem.spawnTutorialDummy(WaveSpawner.GRAY_MITE_ID, 760.0, 600, false);
                }
            }
            case STEP_3_PARRY_ORB -> {
                if (combatSystem.getAliveEnemyCount() == 0) {
                    combatSystem.spawnTutorialDummy(WaveSpawner.GRAY_MITE_ID, 860.0, 1200, true);
                }
            }
            case STEP_4_CAST_ENCHANT -> {
                if (combatSystem.getAliveEnemyCount() == 0) {
                    combatSystem.spawnTutorialDummy(WaveSpawner.GRAY_MITE_ID, 760.0, 800, false);
                }
                if (strategySystem.blueDust() < 60 || strategySystem.handSize() < 2) {
                    strategySystem.ensureTutorialCards(false);
                }
            }
            case STEP_5_MERGE_FREEZE -> {
                if (!cardMergedOnce) {
                    strategySystem.ensureTutorialCards(true);
                } else if (strategySystem.blueDust() < 60) {
                    strategySystem.grantBonusBlueDust(60 - strategySystem.blueDust());
                }
            }
            case STEP_6_BREAK_ULTIMATE -> {
                if (!ultimateCastOnce) {
                    if (combatSystem.getAliveEnemyCount() == 0) {
                        combatSystem.spawnTutorialDummy(WaveSpawner.RUST_HOUND_ID, 820.0, 1600, false);
                    }
                    strategySystem.ensureTutorialUltimateReady(60);
                }
            }
            default -> {
                // Step 1 不刷怪
            }
        }
    }

    private static boolean hasCastableCardAt(WorldView world, int slotIndex) {
        if (world == null || world.handCards() == null) {
            return false;
        }
        List<CardView> hand = world.handCards();
        for (int i = 0; i < hand.size(); i++) {
            CardView c = hand.get(i);
            if (c != null && c.slotIndex() == slotIndex && !c.awaitingBranchChoice()) {
                return true;
            }
        }
        return false;
    }

    // ===== 纯 SRC_OVER 暗黑鎏金 HUD 与通关弹框渲染（零滤镜、零热路径分配） =====

    @Override
    public void render(GraphicsContext g, WorldView world) {
        render(g, -1.0, -1.0, 0.0);
    }

    /** 一体化渲染顶部引导胶囊、右上角 [跳过教学] 按钮与通关结算弹框。 */
    public void render(GraphicsContext g, double mouseX, double mouseY, double elapsedSeconds) {
        renderCapsuleAndSkip(g, mouseX, mouseY, elapsedSeconds);
        renderCompletionModal(g, mouseX, mouseY);
    }

    /** 绘制顶部居中暗黑鎏金引导胶囊与右上角常驻 [跳过教学] 按钮（置于 Cut-in 之下避免遮挡大招特写）。 */
    public void renderCapsuleAndSkip(GraphicsContext g, double mouseX, double mouseY, double elapsedSeconds) {
        if (g == null || !started || skipped) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);

        if (!completionModalVisible) {
            drawGuideCapsule(g, elapsedSeconds);
            drawSkipButton(g, mouseX, mouseY);
        }

        g.restore();
    }

    /** 绘制 6 步通关结算弹框（置于 Cut-in 之上、[H] 指南之下）。 */
    public void renderCompletionModal(GraphicsContext g, double mouseX, double mouseY) {
        if (g == null || !started || skipped || !completionModalVisible) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);

        // 半透明压暗遮罩
        g.setFill(SCRIM_MODAL);
        g.fillRect(0.0, 0.0, LOGICAL_WIDTH, LOGICAL_HEIGHT);

        // 暗黑鎏金典籍弹窗卡片
        g.setFill(OBSIDIAN_MODAL);
        g.fillRoundRect(MODAL_X, MODAL_Y, MODAL_W, MODAL_H, 10.0, 10.0);
        g.setFill(GOLD_TINT);
        g.fillRoundRect(MODAL_X + 2.0, MODAL_Y + 2.0, MODAL_W - 4.0, 6.0, 6.0, 6.0);
        g.setStroke(GOLD_BRIGHT);
        g.setLineWidth(2.0);
        g.strokeRoundRect(MODAL_X, MODAL_Y, MODAL_W, MODAL_H, 10.0, 10.0);
        g.setStroke(GOLD_DIM);
        g.setLineWidth(1.0);
        g.strokeRoundRect(MODAL_X + 6.0, MODAL_Y + 6.0, MODAL_W - 12.0, MODAL_H - 12.0, 7.0, 7.0);

        double centerX = MODAL_X + MODAL_W * 0.5;

        // 顶部达成绿标
        double badgeW = 148.0;
        double badgeH = 24.0;
        g.setFill(EMERALD_BG);
        g.fillRoundRect(centerX - badgeW * 0.5, MODAL_Y + 22.0, badgeW, badgeH, 12.0, 12.0);
        g.setStroke(EMERALD_BORDER);
        g.setLineWidth(1.2);
        g.strokeRoundRect(centerX - badgeW * 0.5, MODAL_Y + 22.0, badgeW, badgeH, 12.0, 12.0);
        g.setFont(FONT_MODAL_BADGE);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFill(EMERALD_DONE);
        g.fillText("✓  6/6 全项达成", centerX, MODAL_Y + 38.5);

        // 主标题：演 练 通 过
        g.setFont(FONT_MODAL_TITLE);
        g.setStroke(TEXT_INK);
        g.setLineWidth(3.5);
        g.strokeText(MODAL_TITLE, centerX, MODAL_Y + 86.0);
        g.setFill(GOLD_BRIGHT);
        g.fillText(MODAL_TITLE, centerX, MODAL_Y + 86.0);

        // 细金分割线
        g.setStroke(GOLD_DIM);
        g.setLineWidth(1.0);
        g.strokeLine(MODAL_X + 56.0, MODAL_Y + 102.0, MODAL_X + MODAL_W - 56.0, MODAL_Y + 102.0);

        // 正文（两行居中清晰可读）
        g.setFont(FONT_MODAL_BODY);
        g.setFill(BONE_TEXT);
        g.fillText(MODAL_BODY_LINE1, centerX, MODAL_Y + 134.0);
        g.fillText(MODAL_BODY_LINE2, centerX, MODAL_Y + 160.0);

        // 左按钮：立即进入 1-1 灰井出口（鎏金主按钮）
        boolean hoverStart = hitRect(mouseX, mouseY, COMPLETE_START_BTN_X, COMPLETE_BTN_Y, COMPLETE_START_BTN_W, COMPLETE_BTN_H);
        g.setFill(hoverStart ? GOLD_BTN_HOVER : GOLD_BTN_FILL);
        g.fillRoundRect(COMPLETE_START_BTN_X, COMPLETE_BTN_Y, COMPLETE_START_BTN_W, COMPLETE_BTN_H, 6.0, 6.0);
        g.setStroke(GOLD_BRIGHT);
        g.setLineWidth(1.6);
        g.strokeRoundRect(COMPLETE_START_BTN_X, COMPLETE_BTN_Y, COMPLETE_START_BTN_W, COMPLETE_BTN_H, 6.0, 6.0);
        g.setFont(FONT_MODAL_BTN);
        g.setFill(GOLD_BTN_TEXT);
        g.fillText(BTN_START_LEVEL1_TEXT, COMPLETE_START_BTN_X + COMPLETE_START_BTN_W * 0.5, COMPLETE_BTN_Y + 27.0);

        // 右按钮：返回选关（暗黑鎏金次按钮）
        boolean hoverBack = hitRect(mouseX, mouseY, COMPLETE_BACK_BTN_X, COMPLETE_BTN_Y, COMPLETE_BACK_BTN_W, COMPLETE_BTN_H);
        g.setFill(hoverBack ? OBSIDIAN_HOVER : OBSIDIAN_BG);
        g.fillRoundRect(COMPLETE_BACK_BTN_X, COMPLETE_BTN_Y, COMPLETE_BACK_BTN_W, COMPLETE_BTN_H, 6.0, 6.0);
        g.setStroke(hoverBack ? GOLD_BRIGHT : GOLD_BRASS);
        g.setLineWidth(1.4);
        g.strokeRoundRect(COMPLETE_BACK_BTN_X, COMPLETE_BTN_Y, COMPLETE_BACK_BTN_W, COMPLETE_BTN_H, 6.0, 6.0);
        g.setFont(FONT_MODAL_BTN);
        g.setFill(BONE_TEXT);
        g.fillText(BTN_BACK_SELECT_TEXT, COMPLETE_BACK_BTN_X + COMPLETE_BACK_BTN_W * 0.5, COMPLETE_BTN_Y + 27.0);

        g.restore();
    }

    private void drawGuideCapsule(GraphicsContext g, double elapsedSeconds) {
        boolean clearedFlash = advancingToNextStep || currentStep == Step.COMPLETED;

        g.setFill(OBSIDIAN_BG);
        g.fillRoundRect(CAPSULE_X, CAPSULE_Y, CAPSULE_W, CAPSULE_H, 10.0, 10.0);
        g.setFill(clearedFlash ? EMERALD_BG : GOLD_TINT);
        g.fillRoundRect(CAPSULE_X + 2.0, CAPSULE_Y + 2.0, CAPSULE_W - 4.0, 4.0, 4.0, 4.0);
        g.setStroke(clearedFlash ? EMERALD_BORDER : GOLD_BRASS);
        g.setLineWidth(clearedFlash ? 2.2 : 1.5);
        g.strokeRoundRect(CAPSULE_X, CAPSULE_Y, CAPSULE_W, CAPSULE_H, 10.0, 10.0);

        // 第一行左：进度标签 1/6..6/6 + 6 颗阶段圆点
        double row1Y = CAPSULE_Y + 23.0;
        g.setFont(FONT_CAPSULE_PROGRESS);
        g.setTextAlign(TextAlignment.LEFT);
        g.setFill(clearedFlash ? EMERALD_DONE : GOLD_BRIGHT);
        g.fillText("0-0 演练  " + currentStep.progressText(), CAPSULE_X + 16.0, row1Y);

        int activeNum = currentStep.stepNumber();
        double pipStartX = CAPSULE_X + 128.0;
        double pipY = CAPSULE_Y + 18.5;
        for (int i = 1; i <= 6; i++) {
            double px = pipStartX + (i - 1) * 14.0;
            boolean done = (currentStep == Step.COMPLETED) || (i < activeNum) || (i == activeNum && advancingToNextStep);
            boolean current = (i == activeNum && !done);
            g.setFill(done ? EMERALD_DONE : (current ? GOLD_BRIGHT : PIP_DIM));
            double r = current ? 4.2 : 3.4;
            g.fillOval(px - r, pipY - r, r * 2.0, r * 2.0);
        }

        // 第一行右：本步完成绿勾徽标（0.55s 缓冲高亮）
        if (clearedFlash) {
            double pulse = 0.80 + 0.20 * Math.sin(elapsedSeconds * 16.0);
            g.setGlobalAlpha(pulse);
            g.setFont(FONT_CAPSULE_SUB);
            g.setTextAlign(TextAlignment.RIGHT);
            g.setFill(EMERALD_DONE);
            g.fillText("✓ 本步达成！即将切换", CAPSULE_X + CAPSULE_W - 16.0, row1Y);
            g.setGlobalAlpha(1.0);
        }

        // 主引导文案（居中加粗骨白）
        g.setFont(FONT_CAPSULE_MAIN);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFill(BONE_TEXT);
        g.fillText(currentStep.instruction(), CAPSULE_X + CAPSULE_W * 0.5, CAPSULE_Y + 44.0);

        // 第三行：实时子目标 [ ] -> [✓] 绿勾状态条（零堆分配内联绘制）
        drawSubGoalRow(g, CAPSULE_Y + 53.0);
    }

    private void drawSubGoalRow(GraphicsContext g, double chipY) {
        double centerX = CAPSULE_X + CAPSULE_W * 0.5;
        switch (currentStep) {
            case STEP_1_MOVE_JUMP -> {
                drawTwoSubGoalChips(g, centerX, chipY,
                        "[A/D] 左右移动", movedLeftOrRight,
                        "[W] 跳跃", jumpedOnce);
            }
            case STEP_2_COMBAT_BURST -> {
                drawThreeSubGoalChips(g, centerX, chipY,
                        "[Space] 连斩命中", meleeHitCount >= 1,
                        "[Shift] 冲刺", dashedOnce,
                        "[E] 电弧剑气", arcWaveFiredOnce);
            }
            case STEP_3_PARRY_ORB -> {
                drawSingleSubGoalChip(g, centerX, chipY,
                        "[C] 弹反红圈圆弹（3x 反伤）", parryReflectedCount >= 1, 250.0);
            }
            case STEP_4_CAST_ENCHANT -> {
                drawTwoSubGoalChips(g, centerX, chipY,
                        "左键放牌控怪", cardCastOnce,
                        "右键给阿锈附魔", weaponEnchantedOnce);
            }
            case STEP_5_MERGE_FREEZE -> {
                drawTwoSubGoalChips(g, centerX, chipY,
                        "[F]/中键 同名合成", cardMergedOnce,
                        "[Tab] 0.0x 战术冻结", tacticalFreezeUsedOnce);
            }
            case STEP_6_BREAK_ULTIMATE -> {
                drawTwoSubGoalChips(g, centerX, chipY,
                        "控场打出「破！」(加分)", breakTriggeredBonus,
                        "[R] 释放 07 共鸣大招", ultimateCastOnce);
            }
            case COMPLETED -> {
                drawSingleSubGoalChip(g, centerX, chipY,
                        "全部 6 项演练考核已达成", true, 230.0);
            }
        }
    }

    private void drawSingleSubGoalChip(GraphicsContext g, double centerX, double y,
                                       String label, boolean done, double chipW) {
        drawSubGoalChip(g, centerX - chipW * 0.5, y, chipW, label, done);
    }

    private void drawTwoSubGoalChips(GraphicsContext g, double centerX, double y,
                                     String l1, boolean d1, String l2, boolean d2) {
        double w = 216.0;
        double gap = 16.0;
        double startX = centerX - (w * 2.0 + gap) * 0.5;
        drawSubGoalChip(g, startX, y, w, l1, d1);
        drawSubGoalChip(g, startX + w + gap, y, w, l2, d2);
    }

    private void drawThreeSubGoalChips(GraphicsContext g, double centerX, double y,
                                       String l1, boolean d1, String l2, boolean d2, String l3, boolean d3) {
        double w = 178.0;
        double gap = 12.0;
        double startX = centerX - (w * 3.0 + gap * 2.0) * 0.5;
        drawSubGoalChip(g, startX, y, w, l1, d1);
        drawSubGoalChip(g, startX + w + gap, y, w, l2, d2);
        drawSubGoalChip(g, startX + (w + gap) * 2.0, y, w, l3, d3);
    }

    private void drawSubGoalChip(GraphicsContext g, double x, double y, double w, String label, boolean done) {
        double h = 18.0;
        g.setFill(done ? EMERALD_BG : CHIP_PENDING_BG);
        g.fillRoundRect(x, y, w, h, 9.0, 9.0);
        g.setStroke(done ? EMERALD_BORDER : GOLD_DIM);
        g.setLineWidth(1.0);
        g.strokeRoundRect(x, y, w, h, 9.0, 9.0);
        g.setFont(FONT_CAPSULE_SUB);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFill(done ? EMERALD_DONE : MUTED_TEXT);
        g.fillText((done ? "[✓] " : "[ ] ") + label, x + w * 0.5, y + 13.0);
    }

    private void drawSkipButton(GraphicsContext g, double mouseX, double mouseY) {
        boolean hovered = hitRect(mouseX, mouseY, SKIP_BTN_X, SKIP_BTN_Y, SKIP_BTN_W, SKIP_BTN_H);
        g.setFill(hovered ? OBSIDIAN_HOVER : OBSIDIAN_BG);
        g.fillRoundRect(SKIP_BTN_X, SKIP_BTN_Y, SKIP_BTN_W, SKIP_BTN_H, 6.0, 6.0);
        g.setStroke(hovered ? GOLD_BRIGHT : GOLD_BRASS);
        g.setLineWidth(hovered ? 1.6 : 1.1);
        g.strokeRoundRect(SKIP_BTN_X, SKIP_BTN_Y, SKIP_BTN_W, SKIP_BTN_H, 6.0, 6.0);
        g.setFont(FONT_SKIP_BTN);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFill(hovered ? GOLD_BRIGHT : BONE_TEXT);
        g.fillText(BTN_SKIP_TEXT, SKIP_BTN_X + SKIP_BTN_W * 0.5, SKIP_BTN_Y + 19.5);
    }

    private static boolean hitRect(double mx, double my, double x, double y, double w, double h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }
}
