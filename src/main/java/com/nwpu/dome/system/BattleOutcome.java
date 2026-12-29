package com.nwpu.dome.system;

import com.nwpu.dome.api.MatchResult;
import com.nwpu.dome.replay.ReplayLog;

/**
 * 战斗层交给 M4 结算页的完整产物。
 */
public record BattleOutcome(MatchResult result, ReplayLog replayLog, boolean endless, int endlessWaveReached) {
    public BattleOutcome(MatchResult result, ReplayLog replayLog) {
        this(result, replayLog, false, 0);
    }
}
