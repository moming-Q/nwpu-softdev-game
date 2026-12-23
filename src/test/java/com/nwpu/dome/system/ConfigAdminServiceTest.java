package com.nwpu.dome.system;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigAdminServiceTest {

    private TestDatabase testDatabase;
    private UserSession admin;

    @BeforeEach
    void setUp() throws Exception {
        testDatabase = TestDatabase.create();
        admin = testDatabase.admin();
    }

    @AfterEach
    void tearDown() throws Exception {
        testDatabase.close();
    }

    @Test
    void updateEnemyWritesAuditAndRefreshesSnapshot() throws Exception {
        ConfigAdminService.EnemyRow old = testDatabase.configAdminService.listEnemies(admin).stream()
                .filter(enemy -> enemy.id() == 1).findFirst().orElseThrow();
        ConfigAdminService.EnemyRow updated = new ConfigAdminService.EnemyRow(
                old.id(), old.name(), 70, 80.0, old.damage(), old.blueDustReward(),
                old.scoreReward(), old.behavior(), old.airborne(), old.shielded(), old.boss());

        testDatabase.configAdminService.saveEnemy(admin, updated);

        assertEquals(70, testDatabase.configRepository.loadEnemies().stream()
                .filter(enemy -> enemy.id() == 1).findFirst().orElseThrow().hp());
        List<OperationLogDao.OperationLogRow> logs =
                testDatabase.operationLogDao.findRecent(admin, "enemy_def", 20);
        assertFalse(logs.isEmpty());
        OperationLogDao.OperationLogRow log = logs.getFirst();
        assertEquals("UPDATE", log.action());
        assertEquals("enemy_def", log.tableName());
        assertTrue(log.oldValue().contains("\"hp\":60"));
        assertTrue(log.newValue().contains("\"hp\":70"));
    }

    @Test
    void invalidEnemyAndCardValuesAreRejectedBeforeCommit() throws Exception {
        ConfigAdminService.EnemyRow enemy = new ConfigAdminService.EnemyRow(
                0, "测试生命值", 0, 10, 1, 1, 1, "TEST", false, false, false);
        assertThrows(ConfigValidationException.class,
                () -> testDatabase.configAdminService.saveEnemy(admin, enemy));

        ConfigAdminService.CardRow card = new ConfigAdminService.CardRow(
                0, "测试权重", com.nwpu.dome.api.Element.SONIC_STUN,
                com.nwpu.dome.api.EcologyFaction.NEUTRAL, 1, 1, -1, "AOE_STUN",
                10.0, 1.0, 0);
        assertThrows(ConfigValidationException.class,
                () -> testDatabase.configAdminService.saveCard(admin, card));
    }

    @Test
    void referencingEnemyCannotBeDeletedButCanBeInsertedAndDeleted() throws Exception {
        assertThrows(ConfigValidationException.class,
                () -> testDatabase.configAdminService.deleteEnemy(admin, 1));

        int id = testDatabase.configAdminService.saveEnemy(admin, new ConfigAdminService.EnemyRow(
                0, "测试敌人", 20, 20, 2, 2, 20, "TEST_RULE", false, false, false));
        assertTrue(id > 0);
        testDatabase.configAdminService.deleteEnemy(admin, id);
        assertTrue(testDatabase.configAdminService.listEnemies(admin).stream().noneMatch(enemy -> enemy.id() == id));
        List<OperationLogDao.OperationLogRow> logs =
                testDatabase.operationLogDao.findRecent(admin, "enemy_def", 20);
        assertTrue(logs.stream().anyMatch(log -> "INSERT".equals(log.action())));
        assertTrue(logs.stream().anyMatch(log -> "DELETE".equals(log.action())));
    }

    @Test
    void playerCannotReadOrMutateConfiguration() {
        UserSession player = testDatabase.player();

        assertThrows(AccessDeniedException.class,
                () -> testDatabase.configAdminService.listEnemies(player));
        assertThrows(AccessDeniedException.class,
                () -> testDatabase.configAdminService.saveEnemy(player, new ConfigAdminService.EnemyRow(
                        1, "灰螨", 60, 68, 6, 4, 100, "SWARM_DUST", false, false, false)));
        assertThrows(AccessDeniedException.class,
                () -> testDatabase.operationLogDao.findRecent(player, null, 10));
    }

    @Test
    void waveAndGlobalConfigChangesKeepDatabaseConsistent() throws Exception {
        ConfigAdminService.WaveRow wave = testDatabase.configAdminService.listWaves(admin, 1).getFirst();
        testDatabase.configAdminService.saveWave(admin, new ConfigAdminService.WaveRow(
                wave.id(), wave.levelId(), wave.seq(), 3.5));
        assertEquals(3.5, testDatabase.configAdminService.listWaves(admin, 1).getFirst().startTimeSeconds());

        ConfigAdminService.WaveEnemyRow waveEnemy = testDatabase.configAdminService
                .listWaveEnemies(admin, wave.id()).getFirst();
        testDatabase.configAdminService.saveWaveEnemy(admin, new ConfigAdminService.WaveEnemyRow(
                waveEnemy.id(), waveEnemy.waveId(), waveEnemy.enemyId(), 7, 1.3));
        assertEquals(7, testDatabase.configAdminService.listWaveEnemies(admin, wave.id()).getFirst().quantity());

        testDatabase.configAdminService.saveGlobalConfig(admin,
                new ConfigAdminService.GlobalConfigRow("draw.base_cost", "12", "测试修改"));
        assertEquals("12", testDatabase.configRepository.getConfigValue("draw.base_cost", "?"));
    }
}
