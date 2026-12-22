package com.nwpu.dome.replay;

import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.GameMode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 确定性录像回放日志容器（仅记录初始随机种子、关卡、模式及每 tick 发生的 {@link Command}）。
 *
 * <p><b>职责：</b>作为回放录制、二进制序列化与回放重演共享的内存数据模型，完整承载一局游戏重演所需的全部确定性输入元数据。</p>
 *
 * <p><b>设计原因：</b>游戏主机逻辑为 60Hz 确定性固定步长模拟，只需保存“初始条件（关卡 + 随机种子 + 模式）+ 离散输入指令流”，
 * 无需录制像素视频或全量世界快照，即可实现 KB 级体积极速存读与精确状态校验（通过 {@code expectedStateHash}）。</p>
 *
 * <p><b>答辩怎么讲：</b>可以强调这是“输入驱动的确定性回放（Deterministic Input Replay）”架构：
 * 我们记录每 tick 的 {@link Command} 而不是视频画面，既大幅节省存储空间，又能在结束时比对 {@code expectedStateHash}
 * 自动验证回放是否发生逻辑漂移或浮点数不同步问题。</p>
 */
public final class ReplayLog {

    private final int levelId;
    private final long randomSeed;
    private final GameMode mode;
    private final List<ReplayFrame> frames = new ArrayList<>();
    private long finalTick = 0L;
    private long expectedStateHash = 0L;
    private boolean completed = false;

    public ReplayLog(int levelId, long randomSeed, GameMode mode) {
        this.levelId = levelId;
        this.randomSeed = randomSeed;
        this.mode = mode;
    }

    public void record(long tick, List<Command> commands) {
        if (commands == null || commands.isEmpty()) {
            return;
        }
        frames.add(new ReplayFrame(tick, List.copyOf(commands)));
    }

    /**
     * 标记该回放日志已完成录制，并记录终局 tick 与确定性状态校验哈希。
     *
     * @param finalTick         对局结束时的 tick 编号
     * @param expectedStateHash 终局世界状态的确定性校验哈希，用于回放时防漂移比对
     */
    public void markCompleted(long finalTick, long expectedStateHash) {
        this.finalTick = finalTick;
        this.expectedStateHash = expectedStateHash;
        this.completed = true;
    }

    public int getLevelId() {
        return levelId;
    }

    public long getRandomSeed() {
        return randomSeed;
    }

    public GameMode getMode() {
        return mode;
    }

    public List<ReplayFrame> getFrames() {
        return Collections.unmodifiableList(frames);
    }

    public long getFinalTick() {
        return finalTick;
    }

    public long getExpectedStateHash() {
        return expectedStateHash;
    }

    public boolean isCompleted() {
        return completed;
    }

    /**
     * 统计所有回放帧中记录的指令总数。
     *
     * @return 指令总条数
     */
    public int getTotalCommandCount() {
        int total = 0;
        for (ReplayFrame frame : frames) {
            if (frame.commands() != null) {
                total += frame.commands().size();
            }
        }
        return total;
    }
}
