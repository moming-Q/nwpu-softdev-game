package com.nwpu.dome.system;

import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.MatchResult;
import com.nwpu.dome.replay.ReplayLog;

import java.util.Map;

final class MatchFixtures {

    private MatchFixtures() {
    }

    static MatchResult result(int levelId,
                              GameMode mode,
                              boolean victory,
                              MatchResult.EndingBranch ending,
                              int score,
                              int remainingBeacon,
                              int finalAsh,
                              double durationSeconds,
                              Map<Integer, MatchResult.CardStatDelta> cardStats,
                              Map<Integer, MatchResult.EnemyStatDelta> enemyStats) {
        return new MatchResult(levelId, 20261223L, mode, victory, ending, score,
                remainingBeacon, finalAsh, durationSeconds, cardStats, enemyStats);
    }

    static ReplayLog replay(int levelId, GameMode mode) {
        ReplayLog log = new ReplayLog(levelId, 20261223L, mode);
        log.markCompleted(7_200L, 987_654_321L);
        return log;
    }
}
