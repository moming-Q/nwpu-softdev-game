package com.nwpu.dome.system;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 操作日志 DAO。写入可在业务事务内完成；查询强制要求 AUDIT_LOG_READ。
 */
public final class OperationLogDao {

    private final DatabaseBootstrap database;

    public OperationLogDao(DatabaseBootstrap database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * 在调用方的事务连接中追加日志，避免配置已改但审计缺失。
     */
    public void insert(Connection conn,
                       int userId,
                       String action,
                       String tableName,
                       String rowId,
                       String oldValue,
                       String newValue) throws SQLException {
        String sql = """
                INSERT INTO operation_log (user_id, action, table_name, row_id, old_value, new_value)
                VALUES (?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.setString(2, action);
            ps.setString(3, tableName);
            ps.setString(4, rowId);
            ps.setString(5, oldValue);
            ps.setString(6, newValue);
            ps.executeUpdate();
        }
    }

    public List<OperationLogRow> findRecent(UserSession session, String tableName, int limit) throws SQLException {
        if (session == null || !session.hasPermission(Permission.AUDIT_LOG_READ)) {
            throw new AccessDeniedException("缺少权限: AUDIT_LOG_READ");
        }
        int safeLimit = Math.max(1, Math.min(500, limit));
        StringBuilder sql = new StringBuilder("""
                SELECT l.id, l.user_id, u.username, l.action, l.table_name, l.row_id,
                       l.old_value, l.new_value, l.created_at
                  FROM operation_log l
                  LEFT JOIN sys_user u ON u.id = l.user_id
                """);
        boolean filterTable = tableName != null && !tableName.isBlank();
        if (filterTable) {
            sql.append(" WHERE l.table_name = ?");
        }
        sql.append(" ORDER BY l.created_at DESC, l.id DESC LIMIT ?");

        List<OperationLogRow> rows = new ArrayList<>();
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int index = 1;
            if (filterTable) {
                ps.setString(index++, tableName);
            }
            ps.setInt(index, safeLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new OperationLogRow(
                            rs.getInt("id"),
                            rs.getInt("user_id"),
                            rs.getString("username"),
                            rs.getString("action"),
                            rs.getString("table_name"),
                            rs.getString("row_id"),
                            rs.getString("old_value"),
                            rs.getString("new_value"),
                            rs.getString("created_at")
                    ));
                }
            }
        }
        return List.copyOf(rows);
    }

    public record OperationLogRow(
            int id,
            int userId,
            String operatorUsername,
            String action,
            String tableName,
            String rowId,
            String oldValue,
            String newValue,
            String createdAt
    ) {
    }
}
