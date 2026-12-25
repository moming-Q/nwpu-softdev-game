package com.nwpu.dome.engine;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.CommandSource;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.GameSystem;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * M1 纯逻辑 60Hz 对局总控会话（零 JavaFX UI 依赖，可无头高速运行与单元测试）。
 *
 * <p><b>职责：</b>
 * 串联固定步长循环 {@link FixedStepLoop}、指令来源 {@link CommandSource}、事件总线 {@link EventBus}、
 * 战局只读视图 {@link BattleWorld} 与各业务子系统 {@link GameSystem}，形成可复现的主循环管线：
 * 拉取指令 → 按模式过滤 → 分发指令 → 更新子系统 → 衰减轻提示。
 *
 * <p><b>设计原因：</b>
 * <ul>
 *   <li><b>双 {@link Random} 严格隔离：</b>逻辑随机（抽卡/掉落/刷怪）与表现随机（粒子/抖动）分流，防止特效变动污染回放确定性；</li>
 *   <li><b>回放模式与玩法模式解耦：</b>回放时 {@code world.mode()} 仍保持原对局 {@code gameplayMode}，界面层通过 {@link #getDisplayMode()} 展示 {@code REPLAY}，避免哈希漂移；</li>
 *   <li><b>拖牌 20% 慢放：</b>通过缩放 {@link FixedStepLoop#setTimeScale(double)} 实现丝滑战术慢放，而不改变固定逻辑步长 {@code FIXED_DT}；</li>
 *   <li><b>纯逻辑无头设计：</b>不引入任何 JavaFX 窗口或渲染类，便于 CI/单元测试里以毫秒级跑完数千 tick。</li>
 * </ul>
 *
 * <p><b>答辩怎么讲：</b>
 * “BattleSession 是我们游戏引擎的‘心脏’，它彻底脱离了画面渲染，只负责每 1/60 秒精确推进一次世界状态。
 * 无论帧率高低、拖牌慢放还是事后高速回放，每一步逻辑增量都是固定的，逻辑随机数和特效随机数也完全分开，
 * 这就是我们能做到‘同种子 + 同指令 = 100% 复现战局’的根本原因。”
 */
public final class BattleSession {

    private static final long VISUAL_SEED_SALT = 0x9E3779B97F4A7C15L;
    private static final double DEFAULT_DRAG_TIME_SCALE = 0.2;
    /** Tab 主动战术慢放与三级分支弹窗自动慢放倍率。 */
    public static final double TACTICAL_SLOW_TIME_SCALE = 0.15;

    private final int levelId;
    private final long randomSeed;
    private final GameMode gameplayMode;
    private final boolean replaying;
    private final ConfigRepository config;
    private final EventBus eventBus;
    private final BattleWorld world;
    private final FixedStepLoop loop;
    private final List<GameSystem> systems;
    private final CommandSource commandSource;

    private final Random logicRandom;
    private final Random visualRandom;
    private final double dragTimeScale;

    private boolean dragSlowMotion = false;
    private boolean tacticalSlowMotion = false;
    private boolean branchChoiceSlowMotion = false;
    private boolean augmentChoiceSlowMotion = false;
    private boolean userPaused = false;
    private boolean tacticalPaused = false;
    private boolean modalChoicePaused = false;
    private long dispatchedCommandCount = 0L;

    /**
     * 使用默认新建的 {@link FixedStepLoop} 构造对局会话。
     */
    public BattleSession(int levelId,
                         long randomSeed,
                         GameMode gameplayMode,
                         boolean replaying,
                         ConfigRepository config,
                         EventBus eventBus,
                         BattleWorld world,
                         List<GameSystem> systems,
                         CommandSource commandSource) {
        this(levelId, randomSeed, gameplayMode, replaying, config, eventBus, world,
                new FixedStepLoop(), systems, commandSource);
    }

    /**
     * 使用指定的 {@link FixedStepLoop} 构造对局会话（便于测试注入）。
     */
    public BattleSession(int levelId,
                         long randomSeed,
                         GameMode gameplayMode,
                         boolean replaying,
                         ConfigRepository config,
                         EventBus eventBus,
                         BattleWorld world,
                         FixedStepLoop loop,
                         List<GameSystem> systems,
                         CommandSource commandSource) {
        this.levelId = levelId;
        this.randomSeed = randomSeed;
        this.gameplayMode = Objects.requireNonNull(gameplayMode, "gameplayMode 不能为空");
        this.replaying = replaying;
        this.config = Objects.requireNonNull(config, "config 不能为空");
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus 不能为空");
        this.world = Objects.requireNonNull(world, "world 不能为空");
        this.loop = Objects.requireNonNull(loop, "loop 不能为空");
        this.systems = systems == null ? List.of() : List.copyOf(systems);
        this.commandSource = Objects.requireNonNull(commandSource, "commandSource 不能为空");

        this.logicRandom = new Random(randomSeed);
        this.visualRandom = new Random(randomSeed ^ VISUAL_SEED_SALT);
        this.dragTimeScale = parseDragTimeScale(config);
    }

    private static double parseDragTimeScale(ConfigRepository config) {
        String raw = config.getConfigValue("drag.time_scale", Double.toString(DEFAULT_DRAG_TIME_SCALE));
        if (raw == null || raw.isBlank()) {
            return DEFAULT_DRAG_TIME_SCALE;
        }
        try {
            double parsed = Double.parseDouble(raw.trim());
            return (Double.isFinite(parsed) && parsed > 0.0) ? parsed : DEFAULT_DRAG_TIME_SCALE;
        } catch (NumberFormatException ignored) {
            return DEFAULT_DRAG_TIME_SCALE;
        }
    }

    // ===== 随机数严格隔离 =====

    /** 获取确定性逻辑随机数生成器（仅用于抽卡、掉落、AI 与战斗判定）。 */
    public Random getLogicRandom() {
        return logicRandom;
    }

    /** 获取表现层随机数生成器（仅用于粒子、震屏等纯视觉效果，禁止影响逻辑）。 */
    public Random getVisualRandom() {
        return visualRandom;
    }

    // ===== 拖牌 / 主动 / 分支弹窗战术慢放控制 =====

    /** 开启或关闭拖牌慢放（默认缩放至 0.2x，不改变固定逻辑步长）。 */
    public void setDragSlowMotion(boolean active) {
        this.dragSlowMotion = active;
        recomputeTimeScale();
    }

    public boolean isDragSlowMotion() {
        return dragSlowMotion;
    }

    /** 开启或关闭按住 Tab 触发的 0.15x 主动战术慢放。 */
    public void setTacticalSlowMotion(boolean active) {
        this.tacticalSlowMotion = active;
        recomputeTimeScale();
    }

    public boolean isTacticalSlowMotion() {
        return tacticalSlowMotion;
    }

    /** 开启或关闭三级合成二选一分支弹窗自动触发的 0.15x 慢放。 */
    public void setBranchChoiceSlowMotion(boolean active) {
        this.branchChoiceSlowMotion = active;
        recomputeTimeScale();
    }

    public boolean isBranchChoiceSlowMotion() {
        return branchChoiceSlowMotion;
    }

    /** 开启或关闭波间战地增幅三选一弹窗自动触发的 0.15x 慢放。 */
    public void setAugmentChoiceSlowMotion(boolean active) {
        this.augmentChoiceSlowMotion = active;
        recomputeTimeScale();
    }

    public boolean isAugmentChoiceSlowMotion() {
        return augmentChoiceSlowMotion;
    }

    /** 任一战术慢放源处于激活状态时返回 true。 */
    public boolean isSlowMotionActive() {
        return dragSlowMotion || tacticalSlowMotion || branchChoiceSlowMotion || augmentChoiceSlowMotion;
    }

    /** 设置常规 [P] 暂停状态，并与 Tab / 弹窗 0.0x 冻结暂停合并驱动 loop.paused。 */
    public void setUserPaused(boolean paused) {
        this.userPaused = paused;
        this.loop.setPaused(this.userPaused || this.tacticalPaused || this.modalChoicePaused);
    }

    public boolean isUserPaused() {
        return userPaused;
    }

    public boolean toggleUserPaused() {
        setUserPaused(!this.userPaused);
        return this.userPaused;
    }

    /** 设置 Tab 0.0x 战术冻结暂停状态（世界零推进、零卡顿、零回放漂移）。 */
    public void setTacticalPaused(boolean paused) {
        this.tacticalPaused = paused;
        this.loop.setPaused(this.userPaused || this.tacticalPaused || this.modalChoicePaused);
    }

    public boolean isTacticalPaused() {
        return tacticalPaused;
    }

    public boolean toggleTacticalPaused() {
        setTacticalPaused(!this.tacticalPaused);
        return this.tacticalPaused;
    }

    /** 设置波间三选一词条或 3 级二选一分支弹窗引发的 0.0x 暂停（防读字时被敌怪拆信标）。 */
    public void setModalChoicePaused(boolean paused) {
        this.modalChoicePaused = paused;
        this.loop.setPaused(this.userPaused || this.tacticalPaused || this.modalChoicePaused);
    }

    public boolean isModalChoicePaused() {
        return modalChoicePaused;
    }

    /** 是否处于任意 0.0x 战术冻结状态（Tab 冻结或弹窗选择冻结）。 */
    public boolean isAnyTacticalFreezeActive() {
        return tacticalPaused || modalChoicePaused;
    }

    /**
     * 在 Tab / 弹窗 0.0x 冻结暂停期间即时消费上层策略指令（合成 / 选分支 / 抽卡 / 抑制剂），
     * 不推进物理时间或逻辑 tick；通过当前 tick 的 {@link CommandSource#poll} 写入回放日志确保零漂移。
     */
    public int flushTacticalPauseCommands() {
        if (!isAnyTacticalFreezeActive() || replaying) {
            return 0;
        }
        long currentTick = loop.getTickCount();
        world.setTick(currentTick);
        List<Command> polled = commandSource.poll(world, currentTick);
        if (polled == null || polled.isEmpty()) {
            return 0;
        }
        int handled = 0;
        for (Command cmd : polled) {
            if (cmd == null || shouldFilterCommand(cmd)) {
                continue;
            }
            for (GameSystem system : systems) {
                system.handle(cmd, world);
            }
            handled++;
            dispatchedCommandCount++;
        }
        return handled;
    }

    /** 根据当前手牌是否存在待选 3 级分支卡牌，自动同步分支慢放状态（回放模式不干预）。 */
    public void syncBranchChoiceSlowMotion() {
        if (replaying) {
            setBranchChoiceSlowMotion(false);
            return;
        }
        boolean awaiting = false;
        List<CardView> hand = world.handCards();
        if (hand != null) {
            for (int i = 0; i < hand.size(); i++) {
                CardView c = hand.get(i);
                if (c != null && c.awaitingBranchChoice()) {
                    awaiting = true;
                    break;
                }
            }
        }
        if (awaiting != branchChoiceSlowMotion) {
            setBranchChoiceSlowMotion(awaiting);
        }
    }

    private void recomputeTimeScale() {
        if (tacticalSlowMotion || branchChoiceSlowMotion || augmentChoiceSlowMotion) {
            double base = dragSlowMotion ? dragTimeScale : 1.0;
            this.loop.setTimeScale(Math.min(base, TACTICAL_SLOW_TIME_SCALE));
        } else if (dragSlowMotion) {
            this.loop.setTimeScale(dragTimeScale);
        } else {
            this.loop.setTimeScale(1.0);
        }
    }

    // ===== 60Hz 主循环推进管线 =====

    /**
     * 喂入真实渲染帧耗时（秒），按固定 60Hz 推进 0 到多次逻辑步进。
     *
     * @return 本帧实际执行的逻辑 tick 次数
     */
    public int advance(double rawDeltaSeconds) {
        int steps = loop.advance(rawDeltaSeconds, this::stepFixed);
        world.setTick(loop.getTickCount());
        return steps;
    }

    /**
     * 精确推进单个 60Hz 逻辑 tick（常用于无头测试、单步调试与确定性回放）。
     * 即使当前处于暂停或慢放状态，也会临时按 1.0x 推进 1 步后恢复原状态。
     */
    public void stepOnce() {
        boolean prevPaused = loop.isPaused();
        double prevScale = loop.getTimeScale();
        if (!prevPaused && prevScale == 1.0) {
            loop.advance(FixedStepLoop.FIXED_DT, this::stepFixed);
            world.setTick(loop.getTickCount());
            return;
        }
        try {
            loop.setPaused(false);
            loop.setTimeScale(1.0);
            loop.advance(FixedStepLoop.FIXED_DT, this::stepFixed);
        } finally {
            loop.setTimeScale(prevScale);
            loop.setPaused(prevPaused);
            world.setTick(loop.getTickCount());
        }
    }

    private void stepFixed(double dt) {
        long currentTick = loop.getTickCount();
        world.setTick(currentTick);

        List<Command> polled = commandSource.poll(world, currentTick);
        if (polled != null && !polled.isEmpty()) {
            for (Command cmd : polled) {
                if (cmd == null || shouldFilterCommand(cmd)) {
                    continue;
                }
                for (GameSystem system : systems) {
                    system.handle(cmd, world);
                }
                dispatchedCommandCount++;
            }
        }

        for (GameSystem system : systems) {
            system.update(dt, world);
        }

        world.decayToast(dt);
        syncBranchChoiceSlowMotion();
    }

    private boolean shouldFilterCommand(Command cmd) {
        if (gameplayMode != GameMode.UPPER_ONLY) {
            return false;
        }
        return cmd instanceof Command.Move
                || cmd instanceof Command.Jump
                || cmd instanceof Command.Dash
                || cmd instanceof Command.Attack
                || (cmd instanceof Command.CastCard c && c.slotIndex() <= -100);
    }

    // ===== 子系统状态快照序列化 =====

    /** 按注册顺序序列化全部子系统内部状态（供回放校验或联机快照预留）。 */
    public void writeSystemsState(DataOutput out) throws IOException {
        Objects.requireNonNull(out, "out 不能为空");
        for (GameSystem system : systems) {
            system.writeState(out);
        }
    }

    /** 按注册顺序反序列化恢复全部子系统内部状态。 */
    public void readSystemsState(DataInput in) throws IOException {
        Objects.requireNonNull(in, "in 不能为空");
        for (GameSystem system : systems) {
            system.readState(in);
        }
    }

    // ===== 答辩演示热键代理 =====

    /** 演示热键：将蓝尘补满至 999。 */
    public void triggerMaxBlueDust() {
        world.grantMaxBlueDust();
    }

    /** 演示热键：直接跳转至 Boss 波次。 */
    public void triggerJumpToBoss() {
        world.jumpToBossWave(eventBus);
    }

    /** 演示热键：翻转信标无敌状态。 */
    public boolean toggleBeaconInvincible() {
        return world.toggleBeaconInvincible();
    }

    // ===== 常用只读 Getter =====

    public int getLevelId() {
        return levelId;
    }

    public long getRandomSeed() {
        return randomSeed;
    }

    /** 返回真实玩法模式（与 {@code world.mode()} 一致）。 */
    public GameMode getGameplayMode() {
        return gameplayMode;
    }

    /** 当前是否处于回放运行中。 */
    public boolean isReplaying() {
        return replaying;
    }

    /** 返回供界面标题/HUD 展示的模式（回放中显示为 {@link GameMode#REPLAY}）。 */
    public GameMode getDisplayMode() {
        return replaying ? GameMode.REPLAY : gameplayMode;
    }

    public ConfigRepository getConfig() {
        return config;
    }

    public EventBus getEventBus() {
        return eventBus;
    }

    public BattleWorld getWorld() {
        return world;
    }

    public FixedStepLoop getLoop() {
        return loop;
    }

    public List<GameSystem> getSystems() {
        return systems;
    }

    public CommandSource getCommandSource() {
        return commandSource;
    }

    public long getDispatchedCommandCount() {
        return dispatchedCommandCount;
    }

    public double getDragTimeScale() {
        return dragTimeScale;
    }

    public long computeDeterministicHash() {
        return world.computeDeterministicHash();
    }
}
