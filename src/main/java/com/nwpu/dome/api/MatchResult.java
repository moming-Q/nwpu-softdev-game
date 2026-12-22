package com.nwpu.dome.api;

import java.util.Map;

/**
 * 单局结算单（供 M4 单事务写入 match_record / match_card_stat / match_enemy_stat）。
 */
public record MatchResult(
        int levelId,
        long randomSeed,
        GameMode mode,
        boolean victory,
        EndingBranch endingBranch,
        int finalScore,
        int remainingBeaconHp,
        int finalAshMark,
        double durationSeconds,
        Map<Integer, CardStatDelta> cardStats,
        Map<Integer, EnemyStatDelta> enemyStats
) {
    public enum EndingBranch {
        /** 白垩黎明：低灰纹通关（净化主导） */
        PURIFY_DAWN,
        /** 苔庭开门：高灰纹通关（共生主导） */
        SYMBIOSIS_GATE,
        /** 归穹平衡：中灰纹通关（生态平衡） */
        BALANCED_RETURN,
        /** 落灰失守：信标归零失败 */
        DEFEAT
    }

    public record CardStatDelta(int drawn, int castCount, int merged) {}

    public record EnemyStatDelta(int killed, int leaked, int meleeKills) {}
}
