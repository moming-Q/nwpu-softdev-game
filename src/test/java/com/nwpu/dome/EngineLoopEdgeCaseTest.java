package com.nwpu.dome;

import com.nwpu.dome.engine.FixedStepLoop;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 固定步长器边界补充测试。只验证既有引擎工具类，不改变任何生产代码。
 */
class EngineLoopEdgeCaseTest {

    @Test
    void advanceRejectsNullCallback() {
        FixedStepLoop loop = new FixedStepLoop();
        assertThrows(NullPointerException.class, () -> loop.advance(0.1, null));
    }

    @Test
    void timeScaleIsClampedIntoSupportedRange() {
        FixedStepLoop loop = new FixedStepLoop();
        loop.setTimeScale(100.0);
        assertEquals(4.0, loop.getTimeScale());
        loop.setTimeScale(-3.0);
        assertEquals(0.0, loop.getTimeScale());
    }

    @Test
    void pausedLoopDoesNotAccumulateOrExecuteTicks() {
        FixedStepLoop loop = new FixedStepLoop();
        AtomicInteger ticks = new AtomicInteger();

        loop.setPaused(true);
        assertEquals(0, loop.advance(0.25, dt -> ticks.incrementAndGet()));
        assertEquals(0, ticks.get());
        assertEquals(0L, loop.getTickCount());
    }

    @Test
    void largeFrameDeltaIsClampedToQuarterSecond() {
        FixedStepLoop loop = new FixedStepLoop();
        AtomicInteger ticks = new AtomicInteger();
        double[] observedDelta = {-1.0};

        int steps = loop.advance(10.0, dt -> {
            observedDelta[0] = dt;
            ticks.incrementAndGet();
        });

        assertEquals(15, steps);
        assertEquals(15, ticks.get());
        assertEquals(15L, loop.getTickCount());
        assertEquals(FixedStepLoop.FIXED_DT, observedDelta[0], 1e-12);
    }

    @Test
    void zeroAndNegativeDeltasAreIgnored() {
        FixedStepLoop loop = new FixedStepLoop();
        assertEquals(0, loop.advance(0.0, dt -> { }));
        assertEquals(0, loop.advance(-1.0, dt -> { }));
        assertEquals(0L, loop.getTickCount());
    }

    @Test
    void fourTimesTimeScaleRunsAtExpectedTickRate() {
        FixedStepLoop loop = new FixedStepLoop();
        AtomicInteger ticks = new AtomicInteger();
        loop.setTimeScale(4.0);

        int steps = loop.advance(0.1, dt -> ticks.incrementAndGet());

        assertEquals(24, steps);
        assertEquals(24, ticks.get());
    }

    @Test
    void resetClearsTickCountAndRestoresDefaults() {
        FixedStepLoop loop = new FixedStepLoop();
        loop.setTimeScale(0.5);
        loop.setPaused(true);
        loop.advance(0.2, dt -> { });
        loop.reset();

        assertEquals(0L, loop.getTickCount());
        assertEquals(1.0, loop.getTimeScale());
        assertEquals(false, loop.isPaused());
    }

    @Test
    void callbackReceivesFixedStepAndNotRawDelta() {
        FixedStepLoop loop = new FixedStepLoop();
        AtomicInteger calls = new AtomicInteger();
        double[] last = {0.0};

        loop.advance(0.031, dt -> {
            calls.incrementAndGet();
            last[0] = dt;
        });

        assertEquals(1, calls.get());
        assertEquals(FixedStepLoop.FIXED_DT, last[0], 1e-12);
    }
}
