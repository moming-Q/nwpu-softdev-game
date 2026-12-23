package com.nwpu.dome.system;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 统计看板 DAO。
 *
 * <p>权限与数据范围：普通玩家强制 user_id = 当前用户；管理员凭 STATS_ALL
 * 查看全服。筛选条件均通过 PreparedStatement 绑定参数，不在 SQL 中拼接用户输入。</p>
 */
public final class StatsDao {

    private final DatabaseBootstrap database;

    public StatsDao(DatabaseBootstrap database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    public Overview loadOverview(UserSession session, StatsFilter filter) throws SQLException {
        requireStats(session);
        ScopedQuery query = new ScopedQuery("match_record m", session, filter);
        String sql = """
                SELECT COUNT(*) AS total_matches,
                       COALESCE(SUM(m.victory), 0) AS wins,
                       COALESCE(AVG(CASE WHEN m.victory = 1 THEN m.duration_seconds END), 0) AS avg_duration,
                       COALESCE(AVG(m.score), 0) AS avg_score
                  FROM match_record m
                 %s
                """.formatted(query.whereClause());
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            query.bind(ps, 1);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return new Overview(0, 0, 0, 0, 0);
                }
                long total = rs.getLong("total_matches");
                long wins = rs.getLong("wins");
                return new Overview(
                        total,
                        wins,
                        total == 0 ? 0 : (double) wins / total,
                        rs.getDouble("avg_duration"),
                        rs.getDouble("avg_score")
                );
            }
        }
    }

    public Map<String, Long> endingDistribution(UserSession session, StatsFilter filter) throws SQLException {
        requireStats(session);
        ScopedQuery query = new ScopedQuery("match_record m", session, filter);
        String sql = """
                SELECT m.ending_branch, COUNT(*) AS total
                  FROM match_record m
                 %s
                 GROUP BY m.ending_branch
                 ORDER BY total DESC
                """.formatted(query.whereClause());
        Map<String, Long> result = new LinkedHashMap<>();
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            query.bind(ps, 1);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.put(rs.getString("ending_branch"), rs.getLong("total"));
                }
            }
        }
        return result;
    }

    public List<TopCard> topCards(UserSession session, StatsFilter filter, int limit) throws SQLException {
        requireStats(session);
        int safeLimit = Math.max(1, Math.min(20, limit));
        ScopedQuery query = new ScopedQuery("match_card_stat mcs JOIN match_record m ON m.id = mcs.match_id",
                session, filter);
        String sql = """
                SELECT c.id, c.name,
                       SUM(mcs.drawn) AS drawn,
                       SUM(mcs.cast_count) AS casts,
                       SUM(mcs.merged) AS merges
                  FROM match_card_stat mcs
                  JOIN match_record m ON m.id = mcs.match_id
                  JOIN card_def c ON c.id = mcs.card_id
                 %s
                 GROUP BY c.id, c.name
                 ORDER BY casts DESC, drawn DESC, c.id
                 LIMIT ?
                """.formatted(query.whereClause());
        List<TopCard> result = new ArrayList<>();
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int index = query.bind(ps, 1);
            ps.setInt(index, safeLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new TopCard(
                            rs.getInt("id"),
                            rs.getString("name"),
                            rs.getLong("drawn"),
                            rs.getLong("casts"),
                            rs.getLong("merges")
                    ));
                }
            }
        }
        return List.copyOf(result);
    }

    /**
     * 最近 days 天（含今天）的每日对局量与胜率，用于折线图。
     */
    public List<DailyWinRate> dailyWinRate(UserSession session, StatsFilter filter, int days) throws SQLException {
        requireStats(session);
        int safeDays = Math.max(1, Math.min(31, days));
        ScopedQuery query = new ScopedQuery("match_record m", session, filter);
        String sql = """
                SELECT date(m.started_at) AS day,
                       COUNT(*) AS total,
                       COALESCE(SUM(m.victory), 0) AS wins
                  FROM match_record m
                 %s
                   AND date(m.started_at) >= date('now', 'localtime', ?)
                 GROUP BY date(m.started_at)
                 ORDER BY day
                """.formatted(query.whereClause());
        List<DailyWinRate> result = new ArrayList<>();
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int index = query.bind(ps, 1);
            ps.setString(index, "-" + (safeDays - 1) + " days");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long total = rs.getLong("total");
                    long wins = rs.getLong("wins");
                    result.add(new DailyWinRate(
                            rs.getString("day"),
                            total,
                            wins,
                            total == 0 ? 0 : (double) wins / total
                    ));
                }
            }
        }
        return List.copyOf(result);
    }

    public List<RecentMatch> recentMatches(UserSession session, StatsFilter filter, int limit) throws SQLException {
        requireStats(session);
        int safeLimit = Math.max(1, Math.min(200, limit));
        ScopedQuery query = new ScopedQuery("match_record m", session, filter);
        String sql = """
                SELECT m.id, u.username, l.name AS level_name, m.victory, m.ending_branch,
                       m.score, m.duration_seconds, m.started_at
                  FROM match_record m
                  JOIN sys_user u ON u.id = m.user_id
                  JOIN level_def l ON l.id = m.level_id
                 %s
                 ORDER BY m.started_at DESC, m.id DESC
                 LIMIT ?
                """.formatted(query.whereClause());
        List<RecentMatch> result = new ArrayList<>();
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int index = query.bind(ps, 1);
            ps.setInt(index, safeLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new RecentMatch(
                            rs.getLong("id"),
                            rs.getString("username"),
                            rs.getString("level_name"),
                            rs.getInt("victory") == 1,
                            rs.getString("ending_branch"),
                            rs.getInt("score"),
                            rs.getDouble("duration_seconds"),
                            rs.getString("started_at")
                    ));
                }
            }
        }
        return List.copyOf(result);
    }

    private static void requireStats(UserSession session) {
        if (session == null) {
            throw new AccessDeniedException("请先登录");
        }
        if (!session.hasPermission(Permission.STATS_ALL) && !session.hasPermission(Permission.STATS_SELF)) {
            throw new AccessDeniedException("缺少权限: STATS_SELF 或 STATS_ALL");
        }
    }

    /**
     * 统一生成 WHERE 与绑定参数，确保不会漏掉玩家 user_id 条件。
     */
    private static final class ScopedQuery {
        private final UserSession session;
        private final StatsFilter filter;
        private final List<Object> params = new ArrayList<>();

        private ScopedQuery(String from, UserSession session, StatsFilter filter) {
            this.session = session;
            this.filter = filter == null ? StatsFilter.none() : filter;
        }

        private String whereClause() {
            StringBuilder where = new StringBuilder(" WHERE 1 = 1");
            if (!session.hasPermission(Permission.STATS_ALL)) {
                where.append(" AND m.user_id = ?");
                params.add(session.userId());
            }
            if (filter.levelId() != null) {
                where.append(" AND m.level_id = ?");
                params.add(filter.levelId());
            }
            if (filter.victory() != null) {
                where.append(" AND m.victory = ?");
                params.add(filter.victory() ? 1 : 0);
            }
            if (filter.from() != null) {
                where.append(" AND date(m.started_at) >= ?");
                params.add(filter.from());
            }
            if (filter.to() != null) {
                where.append(" AND date(m.started_at) <= ?");
                params.add(filter.to());
            }
            return where.toString();
        }

        private int bind(PreparedStatement ps, int startIndex) throws SQLException {
            int index = startIndex;
            for (Object param : params) {
                if (param instanceof Integer integer) {
                    ps.setInt(index++, integer);
                } else {
                    ps.setString(index++, String.valueOf(param));
                }
            }
            return index;
        }
    }

    public record StatsFilter(Integer levelId, Boolean victory, java.time.LocalDate from, java.time.LocalDate to) {
        public static StatsFilter none() {
            return new StatsFilter(null, null, null, null);
        }
    }

    public record Overview(long totalMatches, long wins, double winRate,
                           double averageDurationSeconds, double averageScore) {
    }

    public record TopCard(int cardId, String cardName, long drawn, long casts, long merges) {
    }

    public record DailyWinRate(String date, long total, long wins, double winRate) {
    }

    public record RecentMatch(long id, String username, String levelName, boolean victory,
                              String endingBranch, int score, double durationSeconds, String startedAt) {
    }
}
