package com.nwpu.dome.replay;

import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.CommandSource;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.WorldView;

import java.util.List;
import java.util.Objects;

/**
 * 回放录制装饰器：透明包裹任意 {@link CommandSource}，在不侵入核心逻辑的前提下旁路记录指令流。
 *
 * <p><b>职责：</b>在每次 {@link #poll(WorldView, long)} 时将请求原样转发给被装饰的指令源，
 * 若当前处于录制状态且返回了非空指令列表，则把该 tick 的指令追加写入内部 {@link ReplayLog}；
 * 对局结束时通过 {@link #finish(long, long)} 停止录制并封存终局 tick 与状态哈希。</p>
 *
 * <p><b>设计原因：</b>采用经典的“装饰器模式（Decorator Pattern）”。无论是玩家键鼠输入、
 * 还是规则 AI 托管，只要实现了 {@link CommandSource} 接口，都可以零改动接入录像能力，
 * 做到录制逻辑与业务战斗逻辑彻底解耦。</p>
 *
 * <p><b>答辩怎么讲：</b>强调这是对“开闭原则（OCP）”的工程落地：
 * 核心战斗循环完全不知道自己正在被录像，只需在外层套一层 {@code ReplayRecorder} 装饰器，
 * 既能录像玩家操作，也能录像 AI 对局，且对指令返回内容保持 100% 透明透传。</p>
 */
public final class ReplayRecorder implements CommandSource {

    private final CommandSource delegate;
    private final ReplayLog replayLog;
    private boolean recording = true;

    /**
     * 构造回放录制装饰器。
     *
     * @param delegate   被包裹的真实指令来源（如键鼠输入、AI 策略源），不可为 {@code null}
     * @param levelId    关卡 ID
     * @param randomSeed 初始随机种子
     * @param mode       对局运行模式
     */
    public ReplayRecorder(CommandSource delegate, int levelId, long randomSeed, GameMode mode) {
        this.delegate = Objects.requireNonNull(delegate, "delegate 不能为 null");
        this.replayLog = new ReplayLog(levelId, randomSeed, mode);
    }

    /**
     * 透传拉取当前 tick 的指令，并在录制开启时旁路写入 {@link ReplayLog}。
     *
     * @param world 当前只读战场快照视图
     * @param tick  当前逻辑帧编号
     * @return 被装饰指令源返回的原始指令列表
     */
    @Override
    public List<Command> poll(WorldView world, long tick) {
        List<Command> commands = delegate.poll(world, tick);
        if (recording && commands != null && !commands.isEmpty()) {
            replayLog.record(tick, commands);
        }
        return commands;
    }

    /**
     * 结束录制并封存终局 tick 与确定性状态校验哈希。
     *
     * @param finalTick      对局结束时的 tick 编号
     * @param finalStateHash 终局状态哈希
     * @return 已标记完结的 {@link ReplayLog}
     */
    public ReplayLog finish(long finalTick, long finalStateHash) {
        this.recording = false;
        this.replayLog.markCompleted(finalTick, finalStateHash);
        return replayLog;
    }

    /**
     * 获取当前录制关联的回放日志对象。
     *
     * @return 回放日志实例
     */
    public ReplayLog getReplayLog() {
        return replayLog;
    }

    /**
     * 查询当前是否仍处于录制状态。
     *
     * @return 若仍在录制返回 {@code true}，调用 {@link #finish(long, long)} 后返回 {@code false}
     */
    public boolean isRecording() {
        return recording;
    }
}
