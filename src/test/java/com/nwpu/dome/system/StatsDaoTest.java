package com.nwpu.dome.system;

import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.MatchResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatsDaoTest {

    private TestDatabase testDatabase;
    private UserSession player;
    private UserSession admin;

    @BeforeEach
    void setUp() throws Exception {
        testDatabase = TestDatabase.create();
        player = testDatabase.player();
        admin = testDatabase.admin();
    }

    @AfterEach
    void tearDown() throws Exception {
        testDatabase.close();
    }

    @Test
    void playerViewOnlyCountsOwnMatchesWhileAdminSeesAll(@TempDir Path replayDir) throws Exception {
        testDatabase.matchRecordDao.saveMatch(player, MatchFixtures.result(1, GameMode.UPPER_ONLY,
                        true, MatchResult.EndingBranch.PURIFY_DAWN, 1_200, 85, 24, 180.0,
                        Map.of(101, new MatchResult.CardStatDelta(2, 1, 0)),
                        Map.of(1, new MatchResult.EnemyStatDelta(5, 1, 0))),
                MatchFixtures.replay(1, GameMode.UPPER_ONLY), replayDir, "test-1");
        testDatabase.matchRecordDao.saveMatch(admin, MatchFixtures.result(2, GameMode.DUAL_SYNC,
                        false, MatchResult.EndingBranch.DEFEAT, 300, 0, 88, 90.0,
                        Map.of(102, new MatchResult.CardStatDelta(2, 1, 0)),
                        Map.of(2, new MatchResult.EnemyStatDelta(1, 2, 0))),
                MatchFixtures.replay(2, GameMode.DUAL_SYNC), replayDir, "test-1");

        StatsDao.Overview playerOverview = testDatabase.statsDao.loadOverview(player, StatsDao.StatsFilter.none());
        StatsDao.Overview adminOverview = testDatabase.statsDao.loadOverview(admin, StatsDao.StatsFilter.none());

        assertEquals(1, playerOverview.totalMatches());
        assertEquals(1, playerOverview.wins());
        assertEquals(1.0, playerOverview.winRate());
        assertEquals(2, adminOverview.totalMatches());
        assertEquals(1, adminOverview.wins());
        assertEquals(0.5, adminOverview.winRate());
        assertEquals(180.0, adminOverview.averageDurationSeconds(), 0.001);
        assertEquals(750.0, adminOverview.averageScore(), 0.001);
    }

    @Test
    void topCardsEndingsDailyTrendAndFiltersUseTheSameScope(@TempDir Path replayDir) throws Exception {
        testDatabase.matchRecordDao.saveMatch(player, MatchFixtures.result(1, GameMode.UPPER_ONLY,
                        true, MatchResult.EndingBranch.PURIFY_DAWN, 1_200, 85, 24, 180.0,
                        Map.of(101, new MatchResult.CardStatDelta(2, 1, 0)),
                        Map.of()),
                MatchFixtures.replay(1, GameMode.UPPER_ONLY), replayDir, "test-1");
        testDatabase.matchRecordDao.saveMatch(admin, MatchFixtures.result(2, GameMode.DUAL_SYNC,
                        true, MatchResult.EndingBranch.SYMBIOSIS_GATE, 900, 40, 75, 120.0,
                        Map.of(102, new MatchResult.CardStatDelta(2, 1, 0)),
                        Map.of()),
                MatchFixtures.replay(2, GameMode.DUAL_SYNC), replayDir, "test-1");

        List<StatsDao.TopCard> playerCards = testDatabase.statsDao.topCards(player, StatsDao.StatsFilter.none(), 5);
        assertEquals(1, playerCards.size());
        assertEquals(101, playerCards.getFirst().cardId());
        assertEquals(1, playerCards.getFirst().casts());

        assertEquals(2, testDatabase.statsDao.endingDistribution(admin, StatsDao.StatsFilter.none()).size());
        assertEquals(1, testDatabase.statsDao.dailyWinRate(admin, StatsDao.StatsFilter.none(), 7).size());
        assertEquals(2, testDatabase.statsDao.recentMatches(admin, StatsDao.StatsFilter.none(), 20).size());

        StatsDao.StatsFilter onlyLevelOne = new StatsDao.StatsFilter(1, null, null, null);
        assertEquals(1, testDatabase.statsDao.loadOverview(admin, onlyLevelOne).totalMatches());
        StatsDao.StatsFilter onlyLoss = new StatsDao.StatsFilter(null, false, null, null);
        assertEquals(0, testDatabase.statsDao.loadOverview(admin, onlyLoss).totalMatches());

        assertTrue(testDatabase.statsDao.recentMatches(player, StatsDao.StatsFilter.none(), 20)
                .stream().allMatch(row -> "pioneer07".equals(row.username())));
    }
}
