package com.nwpu.dome.engine;

import java.util.Objects;
import java.util.function.DoubleConsumer;

/**
 * 固定 60 Hz 逻辑时间步进器（与 JavaFX AnimationTimer 解耦，方便单元测试与确定性回放）。
 * 时间放慢（例如拖牌 0.2x）只缩放累加器增量，不改变 FIXED_DT，保证物理与回放 100% 确定性。
 */
public final class FixedStepLoop {

    public static final double FIXED_DT = 1.0 / 60.0;
    private static final double MAX_FRAME_DELTA = 0.25;

    private double accumulator = 0.0;
    private double timeScale = 1.0;
    private boolean paused = false;
    private long tickCount = 0L;

    public void setTimeScale(double scale) {
        this.timeScale = Math.max(0.0, Math.min(4.0, scale));
    }

    public double getTimeScale() {
        return timeScale;
    }

    public void setPaused(boolean paused) {
        this.paused = paused;
    }

    public boolean isPaused() {
        return paused;
    }

    public long getTickCount() {
        return tickCount;
    }

    /**
     * 喂入真实渲染帧间隔（秒），按固定 60Hz 执行 0 到多次逻辑步进。
     *
     * @return 本次帧内执行的逻辑 tick 次数
     */
    public int advance(double rawDeltaSeconds, DoubleConsumer fixedUpdate) {
        Objects.requireNonNull(fixedUpdate, "fixedUpdate 不能为空");
        if (paused || rawDeltaSeconds <= 0.0) {
            return 0;
        }
        double clamped = Math.min(rawDeltaSeconds, MAX_FRAME_DELTA);
        accumulator += clamped * timeScale;

        int steps = 0;
        while (accumulator >= FIXED_DT) {
            fixedUpdate.accept(FIXED_DT);
            accumulator -= FIXED_DT;
            tickCount++;
            steps++;
        }
        return steps;
    }

    public void reset() {
        accumulator = 0.0;
        timeScale = 1.0;
        paused = false;
        tickCount = 0L;
    }
}
