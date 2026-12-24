package com.nwpu.dome.engine;

import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.CommandSource;
import com.nwpu.dome.api.WorldView;

import java.util.ArrayDeque;
import java.util.ArrayList;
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
    private static final int MAX_BUFFERED_ACTIONS = 8;

    private record BufferedCommand(Command command, long enqueuedTick) {}

    private final Deque<Command> commandQueue = new ArrayDeque<>();
    private final Deque<BufferedCommand> actionBuffer = new ArrayDeque<>();
    private double bufferWindowSeconds = DEFAULT_BUFFER_WINDOW_SECONDS;

    private boolean moveLeftPressed = false;
    private boolean moveRightPressed = false;
    private int lastMoveDir = 0;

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
        lastMoveDir = 0;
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
        int dir = (moveRightPressed ? 1 : 0) - (moveLeftPressed ? 1 : 0);
        boolean emitMove = (dir != 0) || (lastMoveDir != 0);
        lastMoveDir = dir;

        if (!emitMove && commandQueue.isEmpty()) {
            return List.of();
        }

        List<Command> batch = new ArrayList<>(commandQueue.size() + (emitMove ? 1 : 0));
        if (emitMove) {
            batch.add(new Command.Move(dir));
        }
        while (!commandQueue.isEmpty()) {
            batch.add(commandQueue.pollFirst());
        }
        return List.copyOf(batch);
    }
}
