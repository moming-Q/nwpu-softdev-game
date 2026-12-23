package com.nwpu.dome.system;

import com.nwpu.dome.api.MatchResult;
import com.nwpu.dome.replay.ReplayLog;
import com.nwpu.dome.replay.ReplaySerializer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 对局结算 DAO。
 *
 * <p>核心保证：match_record、match_card_stat、match_enemy_stat、replay 在同一个 JDBC 事务里写入；
 * 任一 SQL 或回放写文件失败都会回滚数据库并清理回放文件。查询方法必须传入登录会话，
 * 普通玩家只能查询 user_id = 当前用户的数据，管理员凭 STATS_ALL 查看全服。</p>
 */
public final class MatchRecordDao {

    private static final int MAX_QUERY_LIMIT = 500;
    private static final Logger LOGGER = Logger.getLogger(MatchRecordDao.class.getName());

    private final DatabaseBootstrap database;

    public MatchRecordDao(DatabaseBootstrap database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * 保存一局结算。replayDir 可以是任意可写目录；测试使用 @TempDir。
     */
    public long saveMatch(UserSession session,
                          MatchResult result,
                          ReplayLog replayLog,
                          Path replayDir,
                          String gameVersion) throws SQLException, IOException {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(replayLog, "replayLog");
        Objects.requireNonNull(replayDir, "replayDir");
        if (!session.canPlay()) {
            throw new AccessDeniedException("缺少权限: GAME_PLAY");
        }
        validateResult(result);
        if (!replayLog.isCompleted()) {
            throw new IllegalArgumentException("回放记录尚未完成，不能结算");
        }
        String version = gameVersion == null || gameVersion.isBlank() ? "unknown" : gameVersion.trim();
        Path replayPath = replayDir.toAbsolutePath().normalize()
                .resolve("match-" + UUID.randomUUID() + ".dome");
        Files.createDirectories(replayPath.getParent());
        ReplaySerializer.saveToFile(replayLog, replayPath);

        boolean success = false;
        try (Connection conn = database.openConnection()) {
            conn.setAutoCommit(false);
            try {
                long matchId = insertMatch(conn, session.userId(), result);
                insertCardStats(conn, matchId, result.cardStats());
                insertEnemyStats(conn, matchId, result.enemyStats());
                insertReplay(conn, matchId, replayPath.toString(), version);
                conn.commit();
                success = true;
                return matchId;
            } catch (SQLException | RuntimeException ex) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackFailure) {
                    ex.addSuppressed(rollbackFailure);
                }
                throw ex;
            }
        } finally {
            if (!success) {
                try {
                    Files.deleteIfExists(replayPath);
                } catch (IOException cleanupFailure) {
                    LOGGER.log(Level.WARNING, "结算回滚后清理回放文件失败: " + replayPath, cleanupFailure);
                }
            }
        }
    }

    private long insertMatch(Connection conn, int userId, MatchResult result) throws SQLException {
        String sql = """
                INSERT INTO match_record
                    (user_id, level_id, seed, mode, victory, ending_branch, score,
                     remaining_beacon, final_ash_mark, duration_seconds)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, userId);
            ps.setInt(2, result.levelId());
            ps.setLong(3, result.randomSeed());
            ps.setString(4, result.mode().name());
            ps.setInt(5, result.victory() ? 1 : 0);
            ps.setString(6, result.endingBranch().name());
            ps.setInt(7, result.finalScore());
            ps.setInt(8, result.remainingBeaconHp());
            ps.setInt(9, result.finalAshMark());
            ps.setDouble(10, result.durationSeconds());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
        }
        throw new SQLException("保存对局后未取得 match_id");
    }

    private void insertCardStats(Connection conn, long matchId, Map<Integer, MatchResult.CardStatDelta> stats)
            throws SQLException {
        if (stats == null || stats.isEmpty()) {
            return;
        }
        String sql = """
                INSERT INTO match_card_stat (match_id, card_id, drawn, cast_count, merged)
                VALUES (?, ?, ?, ?, ?)
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (Map.Entry<Integer, MatchResult.CardStatDelta> entry : stats.entrySet()) {
                MatchResult.CardStatDelta delta = entry.getValue();
                if (delta == null) {
                    continue;
                }
                requireNonNegative(delta.drawn(), "drawn");
                requireNonNegative(delta.castCount(), "cast_count");
                requireNonNegative(delta.merged(), "merged");
                ps.setLong(1, matchId);
                ps.setInt(2, entry.getKey());
                ps.setInt(3, delta.drawn());
                ps.setInt(4, delta.castCount());
                ps.setInt(5, delta.merged());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private void insertEnemyStats(Connection conn, long matchId, Map<Integer, MatchResult.EnemyStatDelta> stats)
            throws SQLException {
        if (stats == null || stats.isEmpty()) {
            return;
        }
        String sql = """
                INSERT INTO match_enemy_stat (match_id, enemy_id, killed, leaked, melee_kills)
                VALUES (?, ?, ?, ?, ?)
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (Map.Entry<Integer, MatchResult.EnemyStatDelta> entry : stats.entrySet()) {
                MatchResult.EnemyStatDelta delta = entry.getValue();
                if (delta == null) {
                    continue;
                }
                requireNonNegative(delta.killed(), "killed");
                requireNonNegative(delta.leaked(), "leaked");
                requireNonNegative(delta.meleeKills(), "melee_kills");
                ps.setLong(1, matchId);
                ps.setInt(2, entry.getKey());
                ps.setInt(3, delta.killed());
                ps.setInt(4, delta.leaked());
                ps.setInt(5, delta.meleeKills());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private void insertReplay(Connection conn, long matchId, String filePath, String gameVersion) throws SQLException {
        String sql = """
                INSERT INTO replay (match_id, file_path, game_version)
                VALUES (?, ?, ?)
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, matchId);
            ps.setString(2, filePath);
            ps.setString(3, gameVersion);
            ps.executeUpdate();
        }
    }

    /**
     * 查询当前会话可见的最近对局。玩家限定本人，管理员可看全服。
     */
    public List<MatchRecordRow> findRecent(UserSession session, int limit) throws SQLException {
        if (session == null) {
            throw new AccessDeniedException("请先登录");
        }
        if (!session.hasPermission(Permission.STATS_ALL) && !session.hasPermission(Permission.STATS_SELF)) {
            throw new AccessDeniedException("缺少权限: STATS_SELF 或 STATS_ALL");
        }
        int safeLimit = Math.max(1, Math.min(MAX_QUERY_LIMIT, limit));
        String sql = """
                SELECT m.id, m.user_id, u.username, m.level_id, l.name AS level_name,
                       m.seed, m.mode, m.victory, m.ending_branch, m.score,
                       m.remaining_beacon, m.final_ash_mark, m.duration_seconds, m.started_at
                  FROM match_record m
                  JOIN sys_user u ON u.id = m.user_id
                  JOIN level_def l ON l.id = m.level_id
                %s
                 ORDER BY m.started_at DESC, m.id DESC
                 LIMIT ?
                """;
        boolean all = session.hasPermission(Permission.STATS_ALL);
        String where = all ? "" : "WHERE m.user_id = ?";
        List<MatchRecordRow> result = new java.util.ArrayList<>();
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql.formatted(where))) {
            int index = 1;
            if (!all) {
                ps.setInt(index++, session.userId());
            }
            ps.setInt(index, safeLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapRow(rs));
                }
            }
        }
        return List.copyOf(result);
    }

    public Optional<MatchRecordRow> findById(UserSession session, long matchId) throws SQLException {
        if (session == null) {
            throw new AccessDeniedException("请先登录");
        }
        boolean all = session.hasPermission(Permission.STATS_ALL);
        if (!all && !session.hasPermission(Permission.STATS_SELF)) {
            throw new AccessDeniedException("缺少权限: STATS_SELF 或 STATS_ALL");
        }
        String sql = """
                SELECT m.id, m.user_id, u.username, m.level_id, l.name AS level_name,
                       m.seed, m.mode, m.victory, m.ending_branch, m.score,
                       m.remaining_beacon, m.final_ash_mark, m.duration_seconds, m.started_at
                  FROM match_record m
                  JOIN sys_user u ON u.id = m.user_id
                  JOIN level_def l ON l.id = m.level_id
                 WHERE m.id = ? %s
                """;
        String scope = all ? "" : "AND m.user_id = ?";
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql.formatted(scope))) {
            ps.setLong(1, matchId);
            if (!all) {
                ps.setInt(2, session.userId());
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
            }
        }
        return Optional.empty();
    }

    /**
     * 读取当前会话可见的回放文件路径。回放文件缺失时返回空。
     */
    public Optional<Path> findReplayPath(UserSession session, long matchId) throws SQLException {
        Optional<MatchRecordRow> visible = findById(session, matchId);
        if (visible.isEmpty()) {
            return Optional.empty();
        }
        String sql = "SELECT file_path FROM replay WHERE match_id = ?";
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, matchId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    Path path = Path.of(rs.getString("file_path"));
                    return Files.isRegularFile(path) ? Optional.of(path) : Optional.empty();
                }
            }
        }
        return Optional.empty();
    }

    private static MatchRecordRow mapRow(ResultSet rs) throws SQLException {
        return new MatchRecordRow(
                rs.getLong("id"),
                rs.getInt("user_id"),
                rs.getString("username"),
                rs.getInt("level_id"),
                rs.getString("level_name"),
                rs.getLong("seed"),
                rs.getString("mode"),
                rs.getInt("victory") == 1,
                rs.getString("ending_branch"),
                rs.getInt("score"),
                rs.getInt("remaining_beacon"),
                rs.getInt("final_ash_mark"),
                rs.getDouble("duration_seconds"),
                rs.getString("started_at")
        );
    }

    private static void validateResult(MatchResult result) {
        if (result.levelId() <= 0) {
            throw new IllegalArgumentException("关卡 ID 必须大于 0");
        }
        if (result.mode() == null || !UserSession.isValidMode(result.mode())) {
            throw new IllegalArgumentException("非法对局模式");
        }
        if (result.endingBranch() == null) {
            throw new IllegalArgumentException("结局分支不能为空");
        }
        if (result.finalScore() < 0) {
            throw new IllegalArgumentException("得分不能为负数");
        }
        if (result.finalAshMark() < 0 || result.finalAshMark() > 100) {
            throw new IllegalArgumentException("最终灰纹值必须在 0～100 之间");
        }
        if (result.durationSeconds() < 0) {
            throw new IllegalArgumentException("对局时长不能为负数");
        }
    }

    private static void requireNonNegative(int value, String field) {
        if (value < 0) {
            throw new IllegalArgumentException(field + " 不能为负数");
        }
    }

    public record MatchRecordRow(
            long id,
            int userId,
            String username,
            int levelId,
            String levelName,
            long seed,
            String mode,
            boolean victory,
            String endingBranch,
            int score,
            int remainingBeacon,
            int finalAshMark,
            double durationSeconds,
            String startedAt
    ) {
    }
}
