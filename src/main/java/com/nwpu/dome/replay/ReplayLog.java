package com.nwpu.dome.replay;

import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.GameMode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 确定性录像回放日志容器（仅记录初始随机种子、关卡、模式及每 tick 发生的 Command）。
 */
public final class ReplayLog {

    private final int levelId;
    private final long randomSeed;
    private final GameMode mode;
    private final List<ReplayFrame> frames = new ArrayList<>();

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
}
