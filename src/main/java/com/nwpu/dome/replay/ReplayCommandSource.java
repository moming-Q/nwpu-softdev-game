package com.nwpu.dome.replay;

import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.CommandSource;
import com.nwpu.dome.api.WorldView;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 回放播放器：将 {@link ReplayLog} 适配为标准 {@link CommandSource}，按逻辑帧顺序重演历史指令。
 *
 * <p><b>职责：</b>内部维护单调递增的游标 {@code cursor}，每次 {@link #poll(WorldView, long)} 时
 * 跳过 {@code frame.tick() < tick} 的过期帧，收集并返回所有 {@code frame.tick() == tick} 的指令；
 * 无指令时返回空不可变列表 {@link List#of()}，同时提供进度查询、结束判定与重置重播能力。</p>
 *
 * <p><b>设计原因：</b>回放过程需要与 60Hz 主循环实时对齐，若每 tick 都从头遍历或构造哈希表会带来不必要的内存与时间开销。
 * 借助顺序游标 {@code cursor}，整个回放过程每个帧最多被扫描一次，实现 <b>O(1) 均摊时间复杂度</b>，
 * 且同一 tick 存在多条 {@link ReplayFrame} 时也能正确合并。</p>
 *
 * <p><b>答辩怎么讲：</b>可以展示“多态替换（LSP）”的威力：回放时根本不需要写一套新的游戏引擎，
 * 只需要把玩家输入源替换成 {@code ReplayCommandSource}，主循环完全无感知地把历史对局一帧不差地重新跑一遍，
 * 游标推进还保证了 O(1) 的均摊性能。</p>
 */
public final class ReplayCommandSource implements CommandSource {

    private final ReplayLog replayLog;
    private int cursor = 0;

    /**
     * 构造回放指令源。
     *
     * @param replayLog 待回放的日志对象，不可为 {@code null}
     */
    public ReplayCommandSource(ReplayLog replayLog) {
        this.replayLog = Objects.requireNonNull(replayLog, "replayLog 不能为 null");
    }

    /**
     * 按当前逻辑 tick 拉取对应的历史指令。
     *
     * @param world 当前只读战场快照视图（回放模式不依赖此参数）
     * @param tick  当前逻辑帧编号
     * @return 该 tick 的全部指令；若无指令则返回 {@link List#of()}
     */
    @Override
    public List<Command> poll(WorldView world, long tick) {
        List<ReplayFrame> frames = replayLog.getFrames();
        int size = frames.size();

        // 跳过早于当前 tick 的过期帧，游标只向前移动以保证 O(1) 均摊性能
        while (cursor < size && frames.get(cursor).tick() < tick) {
            cursor++;
        }

        List<Command> singleFrame = null;
        List<Command> merged = null;

        while (cursor < size && frames.get(cursor).tick() == tick) {
            List<Command> frameCommands = frames.get(cursor).commands();
            if (frameCommands != null && !frameCommands.isEmpty()) {
                if (singleFrame == null && merged == null) {
                    singleFrame = frameCommands;
                } else {
                    if (merged == null) {
                        merged = new ArrayList<>(singleFrame);
                        singleFrame = null;
                    }
                    merged.addAll(frameCommands);
                }
            }
            cursor++;
        }

        if (merged != null) {
            return List.copyOf(merged);
        }
        if (singleFrame != null) {
            return List.copyOf(singleFrame);
        }
        return List.of();
    }

    /**
     * 将回放游标重置到第 0 帧，以便从头重新播放。
     */
    public void reset() {
        this.cursor = 0;
    }

    /**
     * 获取当前回放关联的日志对象。
     *
     * @return 回放日志实例
     */
    public ReplayLog getReplayLog() {
        return replayLog;
    }

    /**
     * 计算当前回放进度（范围 {@code 0.0 ~ 1.0}）。
     *
     * <p>总时长优先采用 {@link ReplayLog#getFinalTick()}；若未显式标记终局 tick（{@code <= 0}），
     * 则退回到末帧的 {@code tick}。</p>
     *
     * @param currentTick 当前逻辑帧编号
     * @return 归一化后的回放进度，介于 {@code 0.0} 与 {@code 1.0} 之间
     */
    public double getProgress(long currentTick) {
        long totalTick = resolveTotalTick();
        if (totalTick <= 0L) {
            return isFinished(currentTick) ? 1.0 : 0.0;
        }
        if (currentTick <= 0L) {
            return 0.0;
        }
        if (currentTick >= totalTick) {
            return 1.0;
        }
        return (double) currentTick / (double) totalTick;
    }

    /**
     * 判断当前回放是否已全部播完。
     *
     * @param currentTick 当前逻辑帧编号
     * @return 当所有帧均已消费且 {@code currentTick} 已到达总时长终点时返回 {@code true}
     */
    public boolean isFinished(long currentTick) {
        return cursor >= replayLog.getFrames().size() && currentTick >= resolveTotalTick();
    }

    private long resolveTotalTick() {
        if (replayLog.getFinalTick() > 0L) {
            return replayLog.getFinalTick();
        }
        List<ReplayFrame> frames = replayLog.getFrames();
        if (!frames.isEmpty()) {
            return frames.get(frames.size() - 1).tick();
        }
        return 0L;
    }
}
