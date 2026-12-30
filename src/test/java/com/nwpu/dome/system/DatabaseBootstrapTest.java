package com.nwpu.dome.system;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseBootstrapTest {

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
    void bootstrapCreatesSeventeenBusinessTablesAndEnablesForeignKeys() throws Exception {
        Set<String> tables = new HashSet<>();
        try (Statement statement = testDatabase.keeper.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'")) {
            while (rs.next()) {
                tables.add(rs.getString(1));
            }
        }
        assertEquals(17, tables.size());
        assertTrue(tables.containsAll(Set.of(
                "sys_user", "sys_role", "sys_permission", "sys_role_permission",
                "game_config", "enemy_def", "card_def", "card_recipe", "weapon_def",
                "level_def", "wave_def", "wave_enemy", "match_record", "match_card_stat",
                "match_enemy_stat", "replay", "operation_log")));

        try (Statement statement = testDatabase.keeper.createStatement();
             ResultSet rs = statement.executeQuery("PRAGMA foreign_keys")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }
}
