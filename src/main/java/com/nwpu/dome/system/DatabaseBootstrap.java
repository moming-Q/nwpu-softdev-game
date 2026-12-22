package com.nwpu.dome.system;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.stream.Collectors;

/**
 * M4（SQLite 持久化与系统管理）数据库初始化器。
 * 工程铁律：
 *  1. 每次打开 JDBC 连接强制执行 PRAGMA foreign_keys = ON;
 *  2. 正式数据库文件存放于用户目录 ~/.above-the-dome/dome.db，避免打包只读目录权限问题；
 *  3. 对局中零数据库访问（开局一次性读入内存，结算时单事务写入）。
 */
public final class DatabaseBootstrap {

    private final String jdbcUrl;

    public DatabaseBootstrap(Path dbFilePath) throws IOException {
        Path parent = dbFilePath.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        this.jdbcUrl = "jdbc:sqlite:" + dbFilePath.toAbsolutePath();
    }

    /**
     * 供单元测试使用的自定义 JDBC URL（如 jdbc:sqlite::memory:）。
     */
    public DatabaseBootstrap(String customJdbcUrl) {
        this.jdbcUrl = customJdbcUrl;
    }

    public static DatabaseBootstrap defaultUserDatabase() throws IOException {
        Path dbPath = Path.of(System.getProperty("user.home"), ".above-the-dome", "dome.db");
        return new DatabaseBootstrap(dbPath);
    }

    public Connection openConnection() throws SQLException {
        Connection conn = DriverManager.getConnection(jdbcUrl);
        try (Statement st = conn.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON;");
        }
        return conn;
    }

    public void initializeSchemaAndSeed() throws SQLException, IOException {
        try (Connection conn = openConnection()) {
            initializeSchemaAndSeed(conn);
        }
    }

    public void initializeSchemaAndSeed(Connection conn) throws SQLException, IOException {
        executeSqlResource(conn, "/db/schema.sql");
        executeSqlResource(conn, "/db/data.sql");
    }

    private void executeSqlResource(Connection conn, String resourcePath) throws SQLException, IOException {
        String rawSql = readResourceText(resourcePath);
        StringBuilder cleaned = new StringBuilder();
        for (String line : rawSql.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                continue;
            }
            cleaned.append(line).append('\n');
        }
        String[] statements = cleaned.toString().split(";");
        try (Statement st = conn.createStatement()) {
            for (String stmt : statements) {
                String sql = stmt.trim();
                if (!sql.isEmpty()) {
                    st.execute(sql);
                }
            }
        }
    }

    private String readResourceText(String resourcePath) throws IOException {
        try (InputStream in = getClass().getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IOException("找不到 SQL 资源文件: " + resourcePath);
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                return reader.lines().collect(Collectors.joining("\n"));
            }
        }
    }
}
