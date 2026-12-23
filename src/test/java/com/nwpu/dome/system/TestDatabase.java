package com.nwpu.dome.system;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

/**
 * 共享内存 SQLite 测试夹具：保留一个“守门连接”，让 DatabaseBootstrap 每次新建的
 * 连接都能访问同一个内存数据库；测试结束关闭守门连接即销毁数据库。
 */
final class TestDatabase implements AutoCloseable {

    final DatabaseBootstrap bootstrap;
    final AuthService authService;
    final UserDao userDao;
    final SQLiteConfigRepository configRepository;
    final OperationLogDao operationLogDao;
    final ConfigAdminService configAdminService;
    final MatchRecordDao matchRecordDao;
    final StatsDao statsDao;
    final Connection keeper;

    private TestDatabase() throws Exception {
        String name = "m4test_" + UUID.randomUUID().toString().replace("-", "");
        bootstrap = new DatabaseBootstrap("jdbc:sqlite:file:" + name + "?mode=memory&cache=shared");
        keeper = bootstrap.openConnection();
        bootstrap.initializeSchemaAndSeed(keeper);
        authService = new AuthService(bootstrap);
        authService.ensureDefaultAccounts();
        userDao = new UserDao(bootstrap);
        configRepository = new SQLiteConfigRepository(bootstrap);
        operationLogDao = new OperationLogDao(bootstrap);
        configAdminService = new ConfigAdminService(bootstrap, configRepository, operationLogDao);
        matchRecordDao = new MatchRecordDao(bootstrap);
        statsDao = new StatsDao(bootstrap);
    }

    static TestDatabase create() throws Exception {
        return new TestDatabase();
    }

    UserSession admin() {
        return authService.login("admin", "admin123");
    }

    UserSession player() {
        return authService.login("pioneer07", "123456");
    }

    @Override
    public void close() throws SQLException {
        keeper.close();
    }
}
