package com.nwpu.dome.engine;

import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.CommandSource;
import com.nwpu.dome.api.WorldView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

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

    private final Deque<Command> commandQueue = new ArrayDeque<>();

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

    /** 清空待执行指令队列、移动按键状态与手牌拖拽状态。 */
    public void clear() {
        commandQueue.clear();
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
