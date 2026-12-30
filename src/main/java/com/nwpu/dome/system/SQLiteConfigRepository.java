package com.nwpu.dome.system;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;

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
 * SQLite 配置仓库：启动/刷新时一次性读入不可变快照，业务模块在局内只读内存。
 *
 * <p>管理员保存配置后调用 {@link #reload()}，随后新开的对局自动看到新值；
 * 已创建的对局持有旧的不可变配置对象，不会被中途改写。</p>
 */
public final class SQLiteConfigRepository implements ConfigRepository {

    private final DatabaseBootstrap database;
    private volatile Snapshot snapshot;

    public SQLiteConfigRepository(DatabaseBootstrap database) throws SQLException {
        this.database = Objects.requireNonNull(database, "database");
        reload();
    }

    /**
     * 在单个读事务中重建全部配置，成功后才整体替换快照。
     */
    public synchronized void reload() throws SQLException {
        try (Connection conn = database.openConnection()) {
            conn.setAutoCommit(false);
            try {
                Snapshot next = new Snapshot(
                        readEnemies(conn),
                        readCards(conn),
                        readRecipes(conn),
                        readWeapons(conn),
                        readLevels(conn),
                        readConfigValues(conn)
                );
                conn.commit();
                this.snapshot = next;
            } catch (SQLException | RuntimeException ex) {
                conn.rollback();
                throw ex;
            }
        }
    }

    @Override
    public List<EnemyDef> loadEnemies() {
        return snapshot.enemies();
    }

    @Override
    public List<CardDef> loadCards() {
        return snapshot.cards();
    }

    @Override
    public List<CardRecipe> loadRecipes() {
        return snapshot.recipes();
    }

    @Override
    public List<WeaponDef> loadWeapons() {
        return snapshot.weapons();
    }

    @Override
    public List<LevelDef> loadLevels() {
        return snapshot.levels();
    }

    @Override
    public String getConfigValue(String key, String defaultValue) {
        return snapshot.config().getOrDefault(key, defaultValue);
    }

    private List<EnemyDef> readEnemies(Connection conn) throws SQLException {
        String sql = """
                SELECT id, name, hp, speed, damage, blue_dust_reward, score_reward,
                       behavior, airborne, shielded, is_boss
                  FROM enemy_def
                 ORDER BY id
                """;
        List<EnemyDef> result = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new EnemyDef(
                        rs.getInt("id"),
                        rs.getString("name"),
                        rs.getInt("hp"),
                        rs.getDouble("speed"),
                        rs.getInt("damage"),
                        rs.getInt("blue_dust_reward"),
                        rs.getInt("score_reward"),
                        rs.getString("behavior"),
                        rs.getInt("airborne") == 1,
                        rs.getInt("shielded") == 1,
                        rs.getInt("is_boss") == 1
                ));
            }
        }
        return List.copyOf(result);
    }

    private List<CardDef> readCards(Connection conn) throws SQLException {
        String sql = """
                SELECT id, name, element, faction, rarity, level, weight, effect_type,
                       power_value, duration_seconds, ash_mark_delta
                  FROM card_def
                 ORDER BY id
                """;
        List<CardDef> result = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new CardDef(
                        rs.getInt("id"),
                        rs.getString("name"),
                        Element.valueOf(rs.getString("element")),
                        EcologyFaction.valueOf(rs.getString("faction")),
                        rs.getInt("rarity"),
                        rs.getInt("level"),
                        rs.getInt("weight"),
                        rs.getString("effect_type"),
                        rs.getDouble("power_value"),
                        rs.getDouble("duration_seconds"),
                        rs.getInt("ash_mark_delta")
                ));
            }
        }
        return List.copyOf(result);
    }

    private List<CardRecipe> readRecipes(Connection conn) throws SQLException {
        String sql = """
                SELECT card_a_id, card_b_id, result_card_id, branch_option_index
                  FROM card_recipe
                 ORDER BY id
                """;
        List<CardRecipe> result = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new CardRecipe(
                        rs.getInt("card_a_id"),
                        rs.getInt("card_b_id"),
                        rs.getInt("result_card_id"),
                        rs.getInt("branch_option_index")
                ));
            }
        }
        return List.copyOf(result);
    }

    private List<WeaponDef> readWeapons(Connection conn) throws SQLException {
        String sql = """
                SELECT id, name, damage, attack_range, arc_degrees, cooldown_seconds, knockback_force
                  FROM weapon_def
                 ORDER BY id
                """;
        List<WeaponDef> result = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(new WeaponDef(
                        rs.getInt("id"),
                        rs.getString("name"),
                        rs.getInt("damage"),
                        rs.getDouble("attack_range"),
                        rs.getDouble("arc_degrees"),
                        rs.getDouble("cooldown_seconds"),
                        rs.getDouble("knockback_force")
                ));
            }
        }
        return List.copyOf(result);
    }

    private List<LevelDef> readLevels(Connection conn) throws SQLException {
        Map<Integer, List<WaveDef>> wavesByLevel = readWaves(conn);
        String sql = """
                SELECT id, name, chapter_name, beacon_hp, initial_blue_dust
                  FROM level_def
                 ORDER BY id
                """;
        List<LevelDef> result = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                int levelId = rs.getInt("id");
                result.add(new LevelDef(
                        levelId,
                        rs.getString("name"),
                        rs.getString("chapter_name"),
                        rs.getInt("beacon_hp"),
                        rs.getInt("initial_blue_dust"),
                        wavesByLevel.getOrDefault(levelId, List.of())
                ));
            }
        }
        return List.copyOf(result);
    }

    private Map<Integer, List<WaveDef>> readWaves(Connection conn) throws SQLException {
        Map<Integer, List<WaveEnemyDef>> enemiesByWave = readWaveEnemies(conn);
        Map<Integer, List<WaveDef>> result = new LinkedHashMap<>();
        String sql = """
                SELECT id, level_id, seq, start_time_seconds
                  FROM wave_def
                 ORDER BY level_id, seq
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                int waveId = rs.getInt("id");
                int levelId = rs.getInt("level_id");
                WaveDef wave = new WaveDef(
                        waveId,
                        levelId,
                        rs.getInt("seq"),
                        rs.getDouble("start_time_seconds"),
                        enemiesByWave.getOrDefault(waveId, List.of())
                );
                result.computeIfAbsent(levelId, ignored -> new ArrayList<>()).add(wave);
            }
        }
        result.replaceAll((ignored, waves) -> List.copyOf(waves));
        return result;
    }

    private Map<Integer, List<WaveEnemyDef>> readWaveEnemies(Connection conn) throws SQLException {
        Map<Integer, List<WaveEnemyDef>> result = new LinkedHashMap<>();
        String sql = """
                SELECT wave_id, enemy_id, quantity, spawn_interval_seconds
                  FROM wave_enemy
                 ORDER BY wave_id, id
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                int waveId = rs.getInt("wave_id");
                result.computeIfAbsent(waveId, ignored -> new ArrayList<>())
                        .add(new WaveEnemyDef(
                                rs.getInt("enemy_id"),
                                rs.getInt("quantity"),
                                rs.getDouble("spawn_interval_seconds")
                        ));
            }
        }
        result.replaceAll((ignored, enemies) -> List.copyOf(enemies));
        return result;
    }

    private Map<String, String> readConfigValues(Connection conn) throws SQLException {
        Map<String, String> result = new LinkedHashMap<>();
        String sql = "SELECT config_key, config_value FROM game_config ORDER BY config_key";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.put(rs.getString("config_key"), rs.getString("config_value"));
            }
        }
        return Map.copyOf(result);
    }

    private record Snapshot(
            List<EnemyDef> enemies,
            List<CardDef> cards,
            List<CardRecipe> recipes,
            List<WeaponDef> weapons,
            List<LevelDef> levels,
            Map<String, String> config
    ) {
    }
}
