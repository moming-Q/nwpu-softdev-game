package com.nwpu.dome.system;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.PreparedStatement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class SQLiteConfigRepositoryTest {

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
    void loadsAllSeededConfiguration() {
        assertEquals(5, testDatabase.configRepository.loadEnemies().size());
        assertEquals(16, testDatabase.configRepository.loadCards().size());
        assertEquals(12, testDatabase.configRepository.loadRecipes().size());
        assertEquals(2, testDatabase.configRepository.loadWeapons().size());
        assertEquals(3, testDatabase.configRepository.loadLevels().size());

        ConfigRepositoryProbe.assertLevelWaves(testDatabase.configRepository);
        assertEquals("10", testDatabase.configRepository.getConfigValue("draw.base_cost", "?"));
        assertEquals("fallback", testDatabase.configRepository.getConfigValue("missing.key", "fallback"));
        assertEquals("1-1 灰井出口", testDatabase.configRepository.loadLevels().getFirst().name());
    }

    @Test
    void reloadPublishesAnAtomicNewSnapshot() throws Exception {
        try (PreparedStatement ps = testDatabase.keeper.prepareStatement(
                "UPDATE game_config SET config_value = '99' WHERE config_key = 'draw.base_cost'")) {
            ps.executeUpdate();
        }

        testDatabase.configRepository.reload();

        assertEquals("99", testDatabase.configRepository.getConfigValue("draw.base_cost", "?"));
        assertNotNull(testDatabase.configRepository.loadLevels());
    }
}
