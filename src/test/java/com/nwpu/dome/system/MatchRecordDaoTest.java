package com.nwpu.dome.system;

import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.MatchResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatchRecordDaoTest {

    private TestDatabase testDatabase;

    @BeforeEach
    void setUp() throws Exception {
        testDatabase = TestDatabase.create();
    }

    @AfterEach
    void tearDown() throws Exception {
        testDatabase.close();
    }

    @Test
    void savesWholeMatchInOneTransactionAndEnforcesPlayerScope(@TempDir Path replayDir) throws Exception {
        UserSession player = testDatabase.player();
        UserSession admin = testDatabase.admin();
        MatchResult playerResult = MatchFixtures.result(1, GameMode.UPPER_ONLY, true,
                MatchResult.EndingBranch.PURIFY_DAWN, 1_200, 85, 24, 180.0,
                Map.of(101, new MatchResult.CardStatDelta(2, 1, 0)),
                Map.of(1, new MatchResult.EnemyStatDelta(5, 1, 0)));
        long playerMatch = testDatabase.matchRecordDao.saveMatch(player, playerResult,
                MatchFixtures.replay(1, GameMode.UPPER_ONLY), replayDir, "test-1");

        MatchResult adminResult = MatchFixtures.result(2, GameMode.DUAL_SYNC, false,
                MatchResult.EndingBranch.DEFEAT, 300, 0, 88, 90.0,
                Map.of(102, new MatchResult.CardStatDelta(1, 1, 0)),
                Map.of(2, new MatchResult.EnemyStatDelta(1, 2, 0)));
        long adminMatch = testDatabase.matchRecordDao.saveMatch(admin, adminResult,
                MatchFixtures.replay(2, GameMode.DUAL_SYNC), replayDir, "test-1");

        assertEquals(2, count("match_record"));
        assertEquals(2, count("match_card_stat"));
        assertEquals(2, count("match_enemy_stat"));
        assertEquals(2, count("replay"));
        assertEquals(2, Files.list(replayDir).count());

        List<MatchRecordDao.MatchRecordRow> playerRows =
                testDatabase.matchRecordDao.findRecent(player, 20);
        assertEquals(1, playerRows.size());
        assertEquals(playerMatch, playerRows.getFirst().id());
        assertTrue(testDatabase.matchRecordDao.findById(player, adminMatch).isEmpty());
        assertTrue(testDatabase.matchRecordDao.findReplayPath(player, adminMatch).isEmpty());

        List<MatchRecordDao.MatchRecordRow> adminRows =
                testDatabase.matchRecordDao.findRecent(admin, 20);
        assertEquals(2, adminRows.size());
        assertTrue(testDatabase.matchRecordDao.findById(admin, adminMatch).isPresent());
        assertTrue(testDatabase.matchRecordDao.findReplayPath(admin, adminMatch).isPresent());
        assertFalse(testDatabase.matchRecordDao.findReplayPath(player, playerMatch).isEmpty());
    }

    @Test
    void newUserCannotSeeAnotherPlayersMatch(@TempDir Path replayDir) throws Exception {
        UserSession player = testDatabase.player();
        testDatabase.matchRecordDao.saveMatch(player, MatchFixtures.result(1, GameMode.UPPER_ONLY,
                        false, MatchResult.EndingBranch.DEFEAT, 10, 0, 50, 20.0,
                        Map.of(), Map.of()),
                MatchFixtures.replay(1, GameMode.UPPER_ONLY), replayDir, "test-1");

        UserSession other = testDatabase.authService.register("other_player", "OtherPass123", "OtherPass123");

        assertTrue(testDatabase.matchRecordDao.findRecent(other, 20).isEmpty());
        assertEquals(1, testDatabase.matchRecordDao.findRecent(player, 20).size());
    }

    @Test
    void invalidStatRollsBackMatchAndRemovesReplayFile(@TempDir Path replayDir) throws Exception {
        UserSession player = testDatabase.player();
        Path freshReplayDir = replayDir.resolve("rollback");
        Files.createDirectories(freshReplayDir);

        assertThrows(SQLException.class, () -> testDatabase.matchRecordDao.saveMatch(player,
                MatchFixtures.result(1, GameMode.UPPER_ONLY, false, MatchResult.EndingBranch.DEFEAT,
                        10, 0, 50, 20.0,
                        Map.of(999_999, new MatchResult.CardStatDelta(1, 1, 0)),
                        Map.of()),
                MatchFixtures.replay(1, GameMode.UPPER_ONLY), freshReplayDir, "test-1"));

        assertEquals(0, count("match_record"));
        assertEquals(0, count("match_card_stat"));
        assertEquals(0, count("match_enemy_stat"));
        assertEquals(0, count("replay"));
        assertEquals(0, Files.list(freshReplayDir).count());
    }

    private int count(String table) throws SQLException {
        String sql = "SELECT COUNT(*) FROM " + table;
        try (PreparedStatement ps = testDatabase.keeper.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }
}
