package com.nwpu.dome.system;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * 用户与 RBAC 权限查询 DAO。
 *
 * <p>所有 SQL 均使用 PreparedStatement；每次调用通过 DatabaseBootstrap 获取新连接，
 * 由 DatabaseBootstrap 统一执行 {@code PRAGMA foreign_keys = ON}。</p>
 */
public final class UserDao {

    private final DatabaseBootstrap database;

    public UserDao(DatabaseBootstrap database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    public Optional<DbUser> findByUsername(String username) throws SQLException {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        String sql = """
                SELECT u.id, u.username, u.password_hash, u.salt, u.role_id, u.status,
                       r.code AS role_code, r.name AS role_name
                  FROM sys_user u
                  JOIN sys_role r ON r.id = u.role_id
                 WHERE u.username = ? COLLATE NOCASE
                """;
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new DbUser(
                        rs.getInt("id"),
                        rs.getString("username"),
                        rs.getString("password_hash"),
                        rs.getString("salt"),
                        rs.getInt("role_id"),
                        rs.getInt("status"),
                        rs.getString("role_code"),
                        rs.getString("role_name")
                ));
            }
        }
    }

    public Optional<DbUser> findById(int userId) throws SQLException {
        String sql = """
                SELECT u.id, u.username, u.password_hash, u.salt, u.role_id, u.status,
                       r.code AS role_code, r.name AS role_name
                  FROM sys_user u
                  JOIN sys_role r ON r.id = u.role_id
                 WHERE u.id = ?
                """;
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new DbUser(
                        rs.getInt("id"),
                        rs.getString("username"),
                        rs.getString("password_hash"),
                        rs.getString("salt"),
                        rs.getInt("role_id"),
                        rs.getInt("status"),
                        rs.getString("role_code"),
                        rs.getString("role_name")
                ));
            }
        }
    }

    public boolean usernameExists(String username) throws SQLException {
        String sql = "SELECT 1 FROM sys_user WHERE username = ? COLLATE NOCASE LIMIT 1";
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username == null ? "" : username.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public int insertUser(String username, String passwordHash, String salt, int roleId) throws SQLException {
        String sql = "INSERT INTO sys_user (username, password_hash, salt, role_id, status) VALUES (?, ?, ?, ?, 1)";
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, username);
            ps.setString(2, passwordHash);
            ps.setString(3, salt);
            ps.setInt(4, roleId);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getInt(1);
                }
            }
        }
        throw new SQLException("创建用户后未取得自增主键");
    }

    public int findRoleIdByCode(String code) throws SQLException {
        String sql = "SELECT id FROM sys_role WHERE code = ?";
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        }
        throw new SQLException("缺少角色配置: " + code);
    }

    /**
     * 按 sys_user.role_id → sys_role_permission → sys_permission 加载权限码。
     */
    public Set<String> loadPermissions(int userId) throws SQLException {
        String sql = """
                SELECT p.code
                  FROM sys_user u
                  JOIN sys_role_permission rp ON rp.role_id = u.role_id
                  JOIN sys_permission p ON p.id = rp.permission_id
                 WHERE u.id = ?
                """;
        Set<String> permissions = new TreeSet<>();
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    permissions.add(rs.getString("code"));
                }
            }
        }
        return Set.copyOf(permissions);
    }

    /**
     * 仅用于 DAO 内部认证流程的账户快照；不包含明文口令。
     */
    public record DbUser(
            int id,
            String username,
            String passwordHash,
            String salt,
            int roleId,
            int status,
            String roleCode,
            String roleName
    ) {
        public boolean active() {
            return status == 1;
        }
    }
}
