package com.nwpu.dome.engine;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.CommandSource;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.WorldView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * 本地键鼠输入指令源（实现 {@link CommandSource}）。
 *
 * <p><b>职责：</b>
 * 将 JavaFX 窗口异步捕获的键盘与鼠标操作统一缓冲为不可变的 {@link Command} 列表，
 * 在 {@link BattleSession} 的每个 60Hz 逻辑 tick 开始时一次性拉取（poll）执行。
 * 同时管理左右移动持续按键的状态合并，以及上层手牌拖拽施法的状态机辅助。
 *
 * <p><b>设计原因：</b>
 * UI 键鼠回调发生的时机不受逻辑帧控制；通过“队列缓冲 + 定频 poll”将输入严格对齐到逻辑 tick 边界，
 * 避免同一逻辑步内出现重复或丢失的移动停止信号，也让本地操作、规则 AI 和回放播放器完全同构。
 *
 * <p><b>答辩怎么讲：</b>
 * “我们不让按键事件直接去改角色坐标，而是先放进 LocalInputCommandSource 缓冲区，
 * 等到 60Hz 主循环的每一个 tick 再统一取出来执行。这样无论是人手按键、AI 托管还是回放文件，
 * 对核心引擎来说都只是不同来源的指令流，架构非常干净。”
 */
public final class LocalInputCommandSource implements CommandSource {

    public static final double DEFAULT_BUFFER_WINDOW_SECONDS = 0.12;
    /** 鼠标滚轮切牌最小防抖间隔（120ms），每次最多步进 1 张。 */
    public static final long SCROLL_DEBOUNCE_NANOS = 120_000_000L;
    private static final int MAX_BUFFERED_ACTIONS = 8;
    private static final long HELD_ATTACK_INTERVAL_TICKS = 6L;

    private record BufferedCommand(Command command, long enqueuedTick) {}

    private final Deque<Command> commandQueue = new ArrayDeque<>();
    private final Deque<BufferedCommand> actionBuffer = new ArrayDeque<>();
    private double bufferWindowSeconds = DEFAULT_BUFFER_WINDOW_SECONDS;

    private boolean moveLeftPressed = false;
    private boolean moveRightPressed = false;
    private boolean attackHeld = false;
    private long lastHeldAttackTick = -1000L;
    private int lastMoveDir = 0;
    private int pendingAimAttackDir = 0;
    private boolean pendingMoveRestore = false;

    private int selectedCardSlot = 0;
    private long lastScrollNanos = 0L;

    private boolean draggingCard = false;
    private int dragSlotIndex = -1;
    private double dragX = 0.0;
    private double dragY = 0.0;

    /** 入队一条瞬时指令（忽略 null）。 */
    public void enqueue(Command cmd) {
        if (cmd != null) {
            commandQueue.addLast(cmd);
        }
    }

    /** 将动作指令写入输入缓冲队列（忽略 null；超过上限时移除最旧条目再入尾）。 */
    public void bufferActionAtTick(Command cmd, long currentTick) {
        if (cmd == null) {
            return;
        }
        while (actionBuffer.size() >= MAX_BUFFERED_ACTIONS) {
            actionBuffer.pollFirst();
        }
        actionBuffer.addLast(new BufferedCommand(cmd, currentTick));
    }

    /**
     * 先清理过期缓冲指令，再从队头查找首条满足 {@code canExecute} 的未过期指令并移除返回。
     * {@code canExecute} 为 null 时视为全部可执行。
     */
    public Optional<Command> consumeBufferedAction(long currentTick, Predicate<Command> canExecute) {
        purgeExpiredBufferedActions(currentTick);
        Iterator<BufferedCommand> it = actionBuffer.iterator();
        while (it.hasNext()) {
            BufferedCommand item = it.next();
            if (canExecute == null || canExecute.test(item.command())) {
                it.remove();
                return Optional.of(item.command());
            }
        }
        return Optional.empty();
    }

    /** 清理超过当前缓冲时间窗口的过期指令。 */
    public void purgeExpiredBufferedActions(long currentTick) {
        long maxAgeTicks = Math.max(1L, Math.round(bufferWindowSeconds / FixedStepLoop.FIXED_DT));
        actionBuffer.removeIf(item -> currentTick - item.enqueuedTick() > maxAgeTicks);
    }

    public int getBufferedActionCount() {
        return actionBuffer.size();
    }

    public double getBufferWindowSeconds() {
        return bufferWindowSeconds;
    }

    /** 设置输入缓冲窗口时长（秒）；非法或小于等于 0 时回退默认 {@value #DEFAULT_BUFFER_WINDOW_SECONDS}。 */
    public void setBufferWindowSeconds(double seconds) {
        if (Double.isNaN(seconds) || Double.isInfinite(seconds) || seconds <= 0.0) {
            this.bufferWindowSeconds = DEFAULT_BUFFER_WINDOW_SECONDS;
            return;
        }
        this.bufferWindowSeconds = seconds;
    }

    /** 更新左移键按下状态。 */
    public void setMoveLeft(boolean pressed) {
        this.moveLeftPressed = pressed;
    }

    /** 更新右移键按下状态。 */
    public void setMoveRight(boolean pressed) {
        this.moveRightPressed = pressed;
    }

    /** 更新 Space 按住持续三段斩状态；由松开切至按下时立即补发 1 次 Attack。 */
    public void setAttackHeld(boolean held) {
        if (held && !this.attackHeld) {
            enqueue(new Command.Attack());
        }
        this.attackHeld = held;
    }

    public boolean isAttackHeld() {
        return attackHeld;
    }

    /** 窗口失焦时安全释放全部持续按住的移动/连斩键。 */
    public void releaseHeldKeys() {
        this.moveLeftPressed = false;
        this.moveRightPressed = false;
        this.attackHeld = false;
    }

    public int getSelectedCardSlot() {
        return selectedCardSlot;
    }

    public void setSelectedCardSlot(int slot) {
        if (slot >= 0 && slot < 6) {
            this.selectedCardSlot = slot;
        }
    }

    /** 解析当前右手选中的可用手牌（当前槽空或待选分支时自动回落首张可用牌）。 */
    public CardView resolveSelectedCard(List<CardView> hand) {
        if (hand == null || hand.isEmpty()) {
            return null;
        }
        CardView firstValid = null;
        for (int i = 0; i < hand.size(); i++) {
            CardView c = hand.get(i);
            if (c == null || c.awaitingBranchChoice()) {
                continue;
            }
            if (c.slotIndex() == selectedCardSlot) {
                return c;
            }
            if (firstValid == null || c.slotIndex() < firstValid.slotIndex()) {
                firstValid = c;
            }
        }
        if (firstValid != null) {
            selectedCardSlot = firstValid.slotIndex();
        }
        return firstValid;
    }

    /**
     * 鼠标滚轮切换选中手牌（强制 {@value #SCROLL_DEBOUNCE_NANOS}ns 防抖，每次最多步进 1 张）。
     */
    public int scrollSelectedSlot(List<CardView> hand, int direction, long nowNanos) {
        if (direction == 0 || hand == null || hand.isEmpty()) {
            return selectedCardSlot;
        }
        if (lastScrollNanos != 0L && nowNanos - lastScrollNanos < SCROLL_DEBOUNCE_NANOS) {
            return selectedCardSlot;
        }
        List<Integer> slots = new ArrayList<>(hand.size());
        for (int i = 0; i < hand.size(); i++) {
            CardView c = hand.get(i);
            if (c != null && !c.awaitingBranchChoice()) {
                slots.add(c.slotIndex());
            }
        }
        if (slots.isEmpty()) {
            return selectedCardSlot;
        }
        slots.sort(Integer::compareTo);
        int currentIdx = slots.indexOf(selectedCardSlot);
        if (currentIdx < 0) {
            currentIdx = 0;
        }
        int step = direction > 0 ? 1 : -1;
        int nextIdx = Math.floorMod(currentIdx + step, slots.size());
        selectedCardSlot = slots.get(nextIdx);
        lastScrollNanos = nowNanos;
        return selectedCardSlot;
    }

    /** 仅提取 Tab 0.0x 战术冻结暂停期间允许即时落盘的上层策略指令。 */
    public List<Command> pollTacticalPauseCommands() {
        if (commandQueue.isEmpty()) {
            return List.of();
        }
        List<Command> immediate = null;
        Deque<Command> deferred = null;
        while (!commandQueue.isEmpty()) {
            Command cmd = commandQueue.pollFirst();
            if (cmd instanceof Command.MergeCard
                    || cmd instanceof Command.SelectBranch
                    || cmd instanceof Command.DrawCard
                    || cmd instanceof Command.UseSuppressor
                    || (cmd instanceof Command.CastCard c
                    && (c.slotIndex() == com.nwpu.dome.combat.CombatArenaSystem.SLOT_RESERVED_SELECT_AUGMENT
                    || c.slotIndex() == com.nwpu.dome.combat.CombatArenaSystem.SLOT_RESERVED_REROLL_AUGMENT))) {
                if (immediate == null) {
                    immediate = new ArrayList<>(4);
                }
                immediate.add(cmd);
            } else {
                if (deferred == null) {
                    deferred = new ArrayDeque<>(4);
                }
                deferred.addLast(cmd);
            }
        }
        if (deferred != null) {
            commandQueue.addAll(deferred);
        }
        return immediate == null ? List.of() : List.copyOf(immediate);
    }

    /**
     * 入队一次“朝光标方向转身并立即挥砍”指令（不修改玩家持续按住的 A/D 移动键状态）。
     */
    public void enqueueAimedAttack(int aimDir) {
        int dir = Integer.compare(aimDir, 0);
        if (dir == 0) {
            enqueue(new Command.Attack());
            return;
        }
        this.pendingAimAttackDir = dir;
    }

    /**
     * 确定性扫描手牌中第一对同名、同级（&lt;3）且未待选分支的卡牌：
     * 优先且先扫 1→2 级（不弹分支窗）；仅当 {@code allowLevel2To3} 为 true 时再扫 2→3 级。
     */
    public static Optional<Command.MergeCard> findSmartMergeCommand(List<CardView> hand, boolean allowLevel2To3) {
        if (hand == null || hand.size() < 2) {
            return Optional.empty();
        }
        List<CardView> sorted = new ArrayList<>(hand.size());
        for (int i = 0; i < hand.size(); i++) {
            CardView c = hand.get(i);
            if (c != null && !c.awaitingBranchChoice() && c.level() < 3) {
                sorted.add(c);
            }
        }
        sorted.sort(Comparator.comparingInt(CardView::slotIndex));
        Optional<Command.MergeCard> l1Pair = findPairByLevel(sorted, 1);
        if (l1Pair.isPresent() || !allowLevel2To3) {
            return l1Pair;
        }
        return findPairByLevel(sorted, 2);
    }

    /** 兼容旧版 1 参调用（允许 1→2 与 2→3）。 */
    public static Optional<Command.MergeCard> findSmartMergeCommand(List<CardView> hand) {
        return findSmartMergeCommand(hand, true);
    }

    public static boolean hasSafeLevel1MergePair(List<CardView> hand) {
        return findSmartMergeCommand(hand, false).isPresent();
    }

    public static boolean hasLevel2MergePair(List<CardView> hand) {
        if (hand == null || hand.size() < 2) {
            return false;
        }
        List<CardView> sorted = new ArrayList<>(hand.size());
        for (int i = 0; i < hand.size(); i++) {
            CardView c = hand.get(i);
            if (c != null && !c.awaitingBranchChoice() && c.level() == 2) {
                sorted.add(c);
            }
        }
        sorted.sort(Comparator.comparingInt(CardView::slotIndex));
        return findPairByLevel(sorted, 2).isPresent();
    }

    private static Optional<Command.MergeCard> findPairByLevel(List<CardView> sorted, int targetLevel) {
        for (int i = 0; i < sorted.size(); i++) {
            CardView a = sorted.get(i);
            if (a.level() != targetLevel) {
                continue;
            }
            for (int j = i + 1; j < sorted.size(); j++) {
                CardView b = sorted.get(j);
                if (b.level() == targetLevel && a.cardDefId() == b.cardDefId()) {
                    return Optional.of(new Command.MergeCard(a.slotIndex(), b.slotIndex()));
                }
            }
        }
        return Optional.empty();
    }

    /** 查找并直接入队一键智能合成指令（可选是否允许触发 2→3 级分支）。 */
    public Optional<Command.MergeCard> enqueueSmartMerge(WorldView world, boolean allowLevel2To3) {
        if (world == null) {
            return Optional.empty();
        }
        Optional<Command.MergeCard> found = findSmartMergeCommand(world.handCards(), allowLevel2To3);
        found.ifPresent(this::enqueue);
        return found;
    }

    /** 查找并直接入队一键智能合成指令。 */
    public Optional<Command.MergeCard> enqueueSmartMerge(WorldView world) {
        return enqueueSmartMerge(world, true);
    }

    /**
     * 解析速发目标坐标：优先锁定距前哨信标最近（X 最小，平局取 ID 最小）的存活敌人；
     * 无存活敌人时返回战场中央 {@code (640.0, 420.0)}。
     */
    public static double[] resolveQuickCastTarget(WorldView world) {
        if (world != null && world.enemies() != null) {
            EnemyView best = null;
            for (int i = 0; i < world.enemies().size(); i++) {
                EnemyView e = world.enemies().get(i);
                if (e == null || e.hp() <= 0) {
                    continue;
                }
                if (best == null || e.x() < best.x()
                        || (e.x() == best.x() && e.id() < best.id())) {
                    best = e;
                }
            }
            if (best != null) {
                return new double[]{best.x(), best.y()};
            }
        }
        return new double[]{640.0, 420.0};
    }

    /**
     * 无拖拽右键速发指定槽位手牌至当前最近存活敌人（无敌时落战场中央）。
     */
    public boolean enqueueQuickCastToNearest(WorldView world, int slotIndex) {
        if (world == null || slotIndex < 0 || world.handCards() == null) {
            return false;
        }
        CardView targetCard = null;
        for (int i = 0; i < world.handCards().size(); i++) {
            CardView c = world.handCards().get(i);
            if (c != null && c.slotIndex() == slotIndex) {
                targetCard = c;
                break;
            }
        }
        if (targetCard == null || targetCard.awaitingBranchChoice()) {
            return false;
        }
        double[] xy = resolveQuickCastTarget(world);
        enqueue(new Command.CastCard(slotIndex, xy[0], xy[1], false));
        return true;
    }

    /** 判断本 tick 玩家是否存在主动下层操控输入（用于覆盖下层自动辅助 AI）。 */
    public boolean hasManualLowerInput() {
        if (moveLeftPressed || moveRightPressed || attackHeld || pendingAimAttackDir != 0) {
            return true;
        }
        for (Command cmd : commandQueue) {
            if (cmd instanceof Command.Move
                    || cmd instanceof Command.Jump
                    || cmd instanceof Command.Dash
                    || cmd instanceof Command.Attack
                    || (cmd instanceof Command.CastCard c && c.slotIndex() <= -100)) {
                return true;
            }
        }
        return false;
    }

    // ===== 手牌拖拽辅助 =====

    /** 开始拖拽指定槽位的手牌。 */
    public void beginCardDrag(int slotIndex, double startX, double startY) {
        this.draggingCard = true;
        this.dragSlotIndex = slotIndex;
        this.dragX = startX;
        this.dragY = startY;
    }

    /** 更新拖拽中的手牌目标坐标。 */
    public void updateCardDrag(double x, double y) {
        if (!draggingCard) {
            return;
        }
        this.dragX = x;
        this.dragY = y;
    }

    /**
     * 结束当前手牌拖拽；若正在拖拽且 {@code commitCast} 为 true，则自动入队一条施法指令。
     *
     * @param commitCast   是否提交施法（false 表示取消拖牌）
     * @param enchantLower 是否附魔下层近战先锋武器
     */
    public void endCardDrag(boolean commitCast, boolean enchantLower) {
        if (draggingCard && commitCast) {
            enqueue(new Command.CastCard(dragSlotIndex, dragX, dragY, enchantLower));
        }
        resetDragState();
    }

    public boolean isDraggingCard() {
        return draggingCard;
    }

    public int getDragSlotIndex() {
        return dragSlotIndex;
    }

    public double getDragX() {
        return dragX;
    }

    public double getDragY() {
        return dragY;
    }

    /** 清空待执行指令队列、输入缓冲、移动按键状态与手牌拖拽状态。 */
    public void clear() {
        commandQueue.clear();
        actionBuffer.clear();
        moveLeftPressed = false;
        moveRightPressed = false;
        attackHeld = false;
        lastHeldAttackTick = -1000L;
        lastMoveDir = 0;
        pendingAimAttackDir = 0;
        pendingMoveRestore = false;
        selectedCardSlot = 0;
        lastScrollNanos = 0L;
        resetDragState();
    }

    private void resetDragState() {
        draggingCard = false;
        dragSlotIndex = -1;
        dragX = 0.0;
        dragY = 0.0;
    }

    @Override
    public List<Command> poll(WorldView world, long tick) {
        if (pendingAimAttackDir != 0) {
            int aimDir = pendingAimAttackDir;
            pendingAimAttackDir = 0;
            pendingMoveRestore = true;
            lastMoveDir = aimDir;

            List<Command> batch = new ArrayList<>(commandQueue.size() + 2);
            batch.add(new Command.Move(aimDir));
            batch.add(new Command.Attack());
            while (!commandQueue.isEmpty()) {
                batch.add(commandQueue.pollFirst());
            }
            return List.copyOf(batch);
        }

        int dir = (moveRightPressed ? 1 : 0) - (moveLeftPressed ? 1 : 0);
        boolean emitMove;
        if (pendingMoveRestore) {
            pendingMoveRestore = false;
            emitMove = true;
        } else {
            emitMove = (dir != 0) || (lastMoveDir != 0);
        }
        lastMoveDir = dir;

        boolean emitHeldAttack = attackHeld && (tick - lastHeldAttackTick >= HELD_ATTACK_INTERVAL_TICKS);
        if (emitHeldAttack) {
            lastHeldAttackTick = tick;
        }

        if (!emitMove && !emitHeldAttack && commandQueue.isEmpty()) {
            return List.of();
        }

        List<Command> batch = new ArrayList<>(commandQueue.size() + (emitMove ? 1 : 0) + (emitHeldAttack ? 1 : 0));
        if (emitMove) {
            batch.add(new Command.Move(dir));
        }
        if (emitHeldAttack) {
            batch.add(new Command.Attack());
        }
        while (!commandQueue.isEmpty()) {
            batch.add(commandQueue.pollFirst());
        }
        return List.copyOf(batch);
    }
}
