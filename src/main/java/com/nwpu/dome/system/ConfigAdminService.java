package com.nwpu.dome.system;

import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 管理后台的配置 CRUD 服务。
 *
 * <p>每次写配置和写 operation_log 处于同一个事务中；事务提交后再刷新
 * SQLiteConfigRepository 的内存快照，使下一局自动读取新值。</p>
 */
public final class ConfigAdminService {

    private final DatabaseBootstrap database;
    private final SQLiteConfigRepository repository;
    private final OperationLogDao operationLogDao;
    private final PermissionService permissionService = new PermissionService();

    public ConfigAdminService(DatabaseBootstrap database,
                              SQLiteConfigRepository repository,
                              OperationLogDao operationLogDao) {
        this.database = Objects.requireNonNull(database, "database");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.operationLogDao = Objects.requireNonNull(operationLogDao, "operationLogDao");
    }

    // ------------------------------------------------------------------ reads

    public List<EnemyRow> listEnemies(UserSession session) throws SQLException {
        requireConfig(session);
        String sql = """
                SELECT id, name, hp, speed, damage, blue_dust_reward, score_reward,
                       behavior, airborne, shielded, is_boss
                  FROM enemy_def
                 ORDER BY id
                """;
        return queryRows(session, sql, rs -> new EnemyRow(
                rs.getInt("id"), rs.getString("name"), rs.getInt("hp"), rs.getDouble("speed"),
                rs.getInt("damage"), rs.getInt("blue_dust_reward"), rs.getInt("score_reward"),
                rs.getString("behavior"), rs.getInt("airborne") == 1,
                rs.getInt("shielded") == 1, rs.getInt("is_boss") == 1));
    }

    public List<CardRow> listCards(UserSession session) throws SQLException {
        requireConfig(session);
        String sql = """
                SELECT id, name, element, faction, rarity, level, weight, effect_type,
                       power_value, duration_seconds, ash_mark_delta
                  FROM card_def
                 ORDER BY id
                """;
        return queryRows(session, sql, rs -> new CardRow(
                rs.getInt("id"), rs.getString("name"),
                Element.valueOf(rs.getString("element")),
                EcologyFaction.valueOf(rs.getString("faction")),
                rs.getInt("rarity"), rs.getInt("level"), rs.getInt("weight"),
                rs.getString("effect_type"), rs.getDouble("power_value"),
                rs.getDouble("duration_seconds"), rs.getInt("ash_mark_delta")));
    }

    public List<WeaponRow> listWeapons(UserSession session) throws SQLException {
        requireConfig(session);
        String sql = """
                SELECT id, name, damage, attack_range, arc_degrees, cooldown_seconds, knockback_force
                  FROM weapon_def
                 ORDER BY id
                """;
        return queryRows(session, sql, rs -> new WeaponRow(
                rs.getInt("id"), rs.getString("name"), rs.getInt("damage"),
                rs.getDouble("attack_range"), rs.getDouble("arc_degrees"),
                rs.getDouble("cooldown_seconds"), rs.getDouble("knockback_force")));
    }

    public List<RecipeRow> listRecipes(UserSession session) throws SQLException {
        requireConfig(session);
        String sql = """
                SELECT id, card_a_id, card_b_id, result_card_id, branch_option_index
                  FROM card_recipe
                 ORDER BY id
                """;
        return queryRows(session, sql, rs -> new RecipeRow(
                rs.getInt("id"), rs.getInt("card_a_id"), rs.getInt("card_b_id"),
                rs.getInt("result_card_id"), rs.getInt("branch_option_index")));
    }

    public List<LevelRow> listLevels(UserSession session) throws SQLException {
        requireConfig(session);
        String sql = "SELECT id, name, chapter_name, beacon_hp, initial_blue_dust FROM level_def ORDER BY id";
        return queryRows(session, sql, rs -> new LevelRow(
                rs.getInt("id"), rs.getString("name"), rs.getString("chapter_name"),
                rs.getInt("beacon_hp"), rs.getInt("initial_blue_dust")));
    }

    public List<WaveRow> listWaves(UserSession session, int levelId) throws SQLException {
        requireConfig(session);
        String sql = """
                SELECT id, level_id, seq, start_time_seconds
                  FROM wave_def
                 WHERE level_id = ?
                 ORDER BY seq
                """;
        List<WaveRow> rows = new ArrayList<>();
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, levelId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new WaveRow(rs.getInt("id"), rs.getInt("level_id"),
                            rs.getInt("seq"), rs.getDouble("start_time_seconds")));
                }
            }
        }
        return List.copyOf(rows);
    }

    public List<WaveEnemyRow> listWaveEnemies(UserSession session, int waveId) throws SQLException {
        requireConfig(session);
        String sql = """
                SELECT id, wave_id, enemy_id, quantity, spawn_interval_seconds
                  FROM wave_enemy
                 WHERE wave_id = ?
                 ORDER BY id
                """;
        List<WaveEnemyRow> rows = new ArrayList<>();
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, waveId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new WaveEnemyRow(rs.getInt("id"), rs.getInt("wave_id"),
                            rs.getInt("enemy_id"), rs.getInt("quantity"),
                            rs.getDouble("spawn_interval_seconds")));
                }
            }
        }
        return List.copyOf(rows);
    }

    public List<GlobalConfigRow> listGlobalConfig(UserSession session) throws SQLException {
        requireConfig(session);
        String sql = "SELECT config_key, config_value, remark FROM game_config ORDER BY config_key";
        List<GlobalConfigRow> rows = new ArrayList<>();
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add(new GlobalConfigRow(rs.getString("config_key"),
                        rs.getString("config_value"), rs.getString("remark")));
            }
        }
        return List.copyOf(rows);
    }

    // ------------------------------------------------------------------ enemy

    public int saveEnemy(UserSession session, EnemyRow row) throws SQLException {
        requireConfig(session);
        validateEnemy(row);
        if (row.id() > 0) {
            Map<String, Object> before = readRow("enemy_def", row.id());
            if (before == null) {
                throw new ConfigValidationException("敌人不存在");
            }
            Map<String, Object> after = enemyValues(row);
            updateWithLog(session, "enemy_def", """
                    UPDATE enemy_def
                       SET name = ?, hp = ?, speed = ?, damage = ?, blue_dust_reward = ?,
                           score_reward = ?, behavior = ?, airborne = ?, shielded = ?, is_boss = ?
                     WHERE id = ?
                    """, ps -> {
                bindEnemy(ps, row);
                ps.setInt(11, row.id());
            }, row.id(), before, after);
            return row.id();
        }
        Map<String, Object> after = enemyValues(row);
        return insertWithLog(session, "enemy_def", """
                INSERT INTO enemy_def
                    (name, hp, speed, damage, blue_dust_reward, score_reward, behavior, airborne, shielded, is_boss)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, ps -> bindEnemy(ps, row), after, "INSERT");
    }

    public void deleteEnemy(UserSession session, int id) throws SQLException {
        requireConfig(session);
        deleteWithLog(session, "enemy_def", "DELETE FROM enemy_def WHERE id = ?", id);
    }

    private static void bindEnemy(PreparedStatement ps, EnemyRow row) throws SQLException {
        ps.setString(1, row.name());
        ps.setInt(2, row.hp());
        ps.setDouble(3, row.speed());
        ps.setInt(4, row.damage());
        ps.setInt(5, row.blueDustReward());
        ps.setInt(6, row.scoreReward());
        ps.setString(7, row.behavior());
        ps.setInt(8, row.airborne() ? 1 : 0);
        ps.setInt(9, row.shielded() ? 1 : 0);
        ps.setInt(10, row.boss() ? 1 : 0);
    }

    private static Map<String, Object> enemyValues(EnemyRow row) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("name", row.name());
        values.put("hp", row.hp());
        values.put("speed", row.speed());
        values.put("damage", row.damage());
        values.put("blue_dust_reward", row.blueDustReward());
        values.put("score_reward", row.scoreReward());
        values.put("behavior", row.behavior());
        values.put("airborne", row.airborne());
        values.put("shielded", row.shielded());
        values.put("is_boss", row.boss());
        return values;
    }

    private static void validateEnemy(EnemyRow row) {
        if (row == null) {
            throw new ConfigValidationException("敌人数据不能为空");
        }
        if (row.name() == null || row.name().isBlank()) {
            throw new ConfigValidationException("敌人名称不能为空");
        }
        if (row.hp() <= 0) {
            throw new ConfigValidationException("最大生命必须大于 0");
        }
        if (row.speed() <= 0) {
            throw new ConfigValidationException("移动速度必须大于 0");
        }
        if (row.damage() < 0 || row.blueDustReward() < 0 || row.scoreReward() < 0) {
            throw new ConfigValidationException("伤害与奖励不能为负数");
        }
        if (row.behavior() == null || row.behavior().isBlank()) {
            throw new ConfigValidationException("行为类型不能为空");
        }
    }

    // ------------------------------------------------------------------ card

    public int saveCard(UserSession session, CardRow row) throws SQLException {
        requireConfig(session);
        validateCard(row);
        if (row.id() > 0) {
            Map<String, Object> before = readRow("card_def", row.id());
            if (before == null) {
                throw new ConfigValidationException("卡牌不存在");
            }
            Map<String, Object> after = cardValues(row);
            updateWithLog(session, "card_def", """
                    UPDATE card_def
                       SET name = ?, element = ?, faction = ?, rarity = ?, level = ?, weight = ?,
                           effect_type = ?, power_value = ?, duration_seconds = ?, ash_mark_delta = ?
                     WHERE id = ?
                    """, ps -> {
                bindCard(ps, row);
                ps.setInt(11, row.id());
            }, row.id(), before, after);
            return row.id();
        }
        Map<String, Object> after = cardValues(row);
        return insertWithLog(session, "card_def", """
                INSERT INTO card_def
                    (name, element, faction, rarity, level, weight, effect_type,
                     power_value, duration_seconds, ash_mark_delta)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, ps -> bindCard(ps, row), after, "INSERT");
    }

    public void deleteCard(UserSession session, int id) throws SQLException {
        requireConfig(session);
        deleteWithLog(session, "card_def", "DELETE FROM card_def WHERE id = ?", id);
    }

    private static void bindCard(PreparedStatement ps, CardRow row) throws SQLException {
        ps.setString(1, row.name());
        ps.setString(2, row.element().name());
        ps.setString(3, row.faction().name());
        ps.setInt(4, row.rarity());
        ps.setInt(5, row.level());
        ps.setInt(6, row.weight());
        ps.setString(7, row.effectType());
        ps.setDouble(8, row.powerValue());
        ps.setDouble(9, row.durationSeconds());
        ps.setInt(10, row.ashMarkDelta());
    }

    private static Map<String, Object> cardValues(CardRow row) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("name", row.name());
        values.put("element", row.element().name());
        values.put("faction", row.faction().name());
        values.put("rarity", row.rarity());
        values.put("level", row.level());
        values.put("weight", row.weight());
        values.put("effect_type", row.effectType());
        values.put("power_value", row.powerValue());
        values.put("duration_seconds", row.durationSeconds());
        values.put("ash_mark_delta", row.ashMarkDelta());
        return values;
    }

    private static void validateCard(CardRow row) {
        if (row == null) {
            throw new ConfigValidationException("卡牌数据不能为空");
        }
        if (row.name() == null || row.name().isBlank()) {
            throw new ConfigValidationException("卡牌名称不能为空");
        }
        if (row.element() == null || row.faction() == null) {
            throw new ConfigValidationException("卡牌元素与阵营不能为空");
        }
        if (row.rarity() < 1 || row.rarity() > 3) {
            throw new ConfigValidationException("稀有度必须在 1～3 之间");
        }
        if (row.level() < 1 || row.level() > 3) {
            throw new ConfigValidationException("卡牌等级必须在 1～3 之间");
        }
        if (row.weight() < 0) {
            throw new ConfigValidationException("权重不能为负数");
        }
        if (row.powerValue() < 0) {
            throw new ConfigValidationException("卡牌威力不能为负数");
        }
        if (row.ashMarkDelta() < -100 || row.ashMarkDelta() > 100) {
            throw new ConfigValidationException("灰纹值变化必须在 -100～100 之间");
        }
        if (row.effectType() == null || row.effectType().isBlank()) {
            throw new ConfigValidationException("效果类型不能为空");
        }
    }

    // ------------------------------------------------------------------ weapon / recipe

    public int saveWeapon(UserSession session, WeaponRow row) throws SQLException {
        requireConfig(session);
        validateWeapon(row);
        if (row.id() > 0) {
            Map<String, Object> before = readRow("weapon_def", row.id());
            if (before == null) {
                throw new ConfigValidationException("武器不存在");
            }
            Map<String, Object> after = weaponValues(row);
            updateWithLog(session, "weapon_def", """
                    UPDATE weapon_def
                       SET name = ?, damage = ?, attack_range = ?, arc_degrees = ?,
                           cooldown_seconds = ?, knockback_force = ?
                     WHERE id = ?
                    """, ps -> {
                bindWeapon(ps, row);
                ps.setInt(7, row.id());
            }, row.id(), before, after);
            return row.id();
        }
        return insertWithLog(session, "weapon_def", """
                INSERT INTO weapon_def (name, damage, attack_range, arc_degrees, cooldown_seconds, knockback_force)
                VALUES (?, ?, ?, ?, ?, ?)
                """, ps -> bindWeapon(ps, row), weaponValues(row), "INSERT");
    }

    public void deleteWeapon(UserSession session, int id) throws SQLException {
        requireConfig(session);
        deleteWithLog(session, "weapon_def", "DELETE FROM weapon_def WHERE id = ?", id);
    }

    private static void bindWeapon(PreparedStatement ps, WeaponRow row) throws SQLException {
        ps.setString(1, row.name());
        ps.setInt(2, row.damage());
        ps.setDouble(3, row.attackRange());
        ps.setDouble(4, row.arcDegrees());
        ps.setDouble(5, row.cooldownSeconds());
        ps.setDouble(6, row.knockbackForce());
    }

    private static Map<String, Object> weaponValues(WeaponRow row) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("name", row.name());
        values.put("damage", row.damage());
        values.put("attack_range", row.attackRange());
        values.put("arc_degrees", row.arcDegrees());
        values.put("cooldown_seconds", row.cooldownSeconds());
        values.put("knockback_force", row.knockbackForce());
        return values;
    }

    private static void validateWeapon(WeaponRow row) {
        if (row == null || row.name() == null || row.name().isBlank()) {
            throw new ConfigValidationException("武器名称不能为空");
        }
        if (row.damage() <= 0) {
            throw new ConfigValidationException("武器伤害必须大于 0");
        }
        if (row.attackRange() <= 0 || row.arcDegrees() <= 0 || row.arcDegrees() > 360) {
            throw new ConfigValidationException("攻击距离与角度不合法");
        }
        if (row.cooldownSeconds() <= 0 || row.knockbackForce() < 0) {
            throw new ConfigValidationException("冷却时间必须大于 0，击退力不能为负数");
        }
    }

    public int saveRecipe(UserSession session, RecipeRow row) throws SQLException {
        requireConfig(session);
        validateRecipe(row);
        if (row.id() > 0) {
            Map<String, Object> before = readRow("card_recipe", row.id());
            if (before == null) {
                throw new ConfigValidationException("配方不存在");
            }
            Map<String, Object> after = recipeValues(row);
            updateWithLog(session, "card_recipe", """
                    UPDATE card_recipe
                       SET card_a_id = ?, card_b_id = ?, result_card_id = ?, branch_option_index = ?
                     WHERE id = ?
                    """, ps -> {
                bindRecipe(ps, row);
                ps.setInt(5, row.id());
            }, row.id(), before, after);
            return row.id();
        }
        return insertWithLog(session, "card_recipe", """
                INSERT INTO card_recipe (card_a_id, card_b_id, result_card_id, branch_option_index)
                VALUES (?, ?, ?, ?)
                """, ps -> bindRecipe(ps, row), recipeValues(row), "INSERT");
    }

    public void deleteRecipe(UserSession session, int id) throws SQLException {
        requireConfig(session);
        deleteWithLog(session, "card_recipe", "DELETE FROM card_recipe WHERE id = ?", id);
    }

    private static void bindRecipe(PreparedStatement ps, RecipeRow row) throws SQLException {
        ps.setInt(1, row.cardAId());
        ps.setInt(2, row.cardBId());
        ps.setInt(3, row.resultCardId());
        ps.setInt(4, row.branchOptionIndex());
    }

    private static Map<String, Object> recipeValues(RecipeRow row) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("card_a_id", row.cardAId());
        values.put("card_b_id", row.cardBId());
        values.put("result_card_id", row.resultCardId());
        values.put("branch_option_index", row.branchOptionIndex());
        return values;
    }

    private static void validateRecipe(RecipeRow row) {
        if (row == null) {
            throw new ConfigValidationException("配方数据不能为空");
        }
        if (row.cardAId() <= 0 || row.cardBId() <= 0 || row.resultCardId() <= 0) {
            throw new ConfigValidationException("配方卡牌 ID 必须为正整数");
        }
        if (row.branchOptionIndex() < 0) {
            throw new ConfigValidationException("分支序号不能为负数");
        }
    }

    // ------------------------------------------------------------------ levels and waves

    public int saveLevel(UserSession session, LevelRow row) throws SQLException {
        requireConfig(session);
        validateLevel(row);
        if (row.id() > 0) {
            Map<String, Object> before = readRow("level_def", row.id());
            if (before == null) {
                throw new ConfigValidationException("关卡不存在");
            }
            Map<String, Object> after = levelValues(row);
            updateWithLog(session, "level_def", """
                    UPDATE level_def
                       SET name = ?, chapter_name = ?, beacon_hp = ?, initial_blue_dust = ?
                     WHERE id = ?
                    """, ps -> {
                ps.setString(1, row.name());
                ps.setString(2, row.chapterName());
                ps.setInt(3, row.beaconHp());
                ps.setInt(4, row.initialBlueDust());
                ps.setInt(5, row.id());
            }, row.id(), before, after);
            return row.id();
        }
        return insertWithLog(session, "level_def", """
                INSERT INTO level_def (name, chapter_name, beacon_hp, initial_blue_dust)
                VALUES (?, ?, ?, ?)
                """, ps -> {
            ps.setString(1, row.name());
            ps.setString(2, row.chapterName());
            ps.setInt(3, row.beaconHp());
            ps.setInt(4, row.initialBlueDust());
        }, levelValues(row), "INSERT");
    }

    public void deleteLevel(UserSession session, int id) throws SQLException {
        requireConfig(session);
        deleteWithLog(session, "level_def", "DELETE FROM level_def WHERE id = ?", id);
    }

    private static void validateLevel(LevelRow row) {
        if (row == null || row.name() == null || row.name().isBlank() || row.chapterName() == null) {
            throw new ConfigValidationException("关卡名称与章节名称不能为空");
        }
        if (row.beaconHp() <= 0) {
            throw new ConfigValidationException("信标生命必须大于 0");
        }
        if (row.initialBlueDust() < 0) {
            throw new ConfigValidationException("初始蓝尘不能为负数");
        }
    }

    private static Map<String, Object> levelValues(LevelRow row) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("name", row.name());
        values.put("chapter_name", row.chapterName());
        values.put("beacon_hp", row.beaconHp());
        values.put("initial_blue_dust", row.initialBlueDust());
        return values;
    }

    public int saveWave(UserSession session, WaveRow row) throws SQLException {
        requireConfig(session);
        if (row == null || row.levelId() <= 0 || row.seq() <= 0 || row.startTimeSeconds() < 0) {
            throw new ConfigValidationException("波次序号必须大于 0，开始时间不能为负数");
        }
        if (row.id() > 0) {
            Map<String, Object> before = readRow("wave_def", row.id());
            if (before == null) {
                throw new ConfigValidationException("波次不存在");
            }
            Map<String, Object> after = waveValues(row);
            updateWithLog(session, "wave_def", """
                    UPDATE wave_def SET level_id = ?, seq = ?, start_time_seconds = ? WHERE id = ?
                    """, ps -> {
                ps.setInt(1, row.levelId());
                ps.setInt(2, row.seq());
                ps.setDouble(3, row.startTimeSeconds());
                ps.setInt(4, row.id());
            }, row.id(), before, after);
            return row.id();
        }
        return insertWithLog(session, "wave_def", """
                INSERT INTO wave_def (level_id, seq, start_time_seconds) VALUES (?, ?, ?)
                """, ps -> {
            ps.setInt(1, row.levelId());
            ps.setInt(2, row.seq());
            ps.setDouble(3, row.startTimeSeconds());
        }, waveValues(row), "INSERT");
    }

    public void deleteWave(UserSession session, int id) throws SQLException {
        requireConfig(session);
        deleteWithLog(session, "wave_def", "DELETE FROM wave_def WHERE id = ?", id);
    }

    private static Map<String, Object> waveValues(WaveRow row) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("level_id", row.levelId());
        values.put("seq", row.seq());
        values.put("start_time_seconds", row.startTimeSeconds());
        return values;
    }

    public int saveWaveEnemy(UserSession session, WaveEnemyRow row) throws SQLException {
        requireConfig(session);
        if (row == null || row.waveId() <= 0 || row.enemyId() <= 0 || row.quantity() <= 0
                || row.spawnIntervalSeconds() < 0) {
            throw new ConfigValidationException("敌人数量必须大于 0，生成间隔不能为负数");
        }
        if (row.id() > 0) {
            Map<String, Object> before = readRow("wave_enemy", row.id());
            if (before == null) {
                throw new ConfigValidationException("波次敌人不存在");
            }
            Map<String, Object> after = waveEnemyValues(row);
            updateWithLog(session, "wave_enemy", """
                    UPDATE wave_enemy
                       SET wave_id = ?, enemy_id = ?, quantity = ?, spawn_interval_seconds = ?
                     WHERE id = ?
                    """, ps -> {
                ps.setInt(1, row.waveId());
                ps.setInt(2, row.enemyId());
                ps.setInt(3, row.quantity());
                ps.setDouble(4, row.spawnIntervalSeconds());
                ps.setInt(5, row.id());
            }, row.id(), before, after);
            return row.id();
        }
        return insertWithLog(session, "wave_enemy", """
                INSERT INTO wave_enemy (wave_id, enemy_id, quantity, spawn_interval_seconds)
                VALUES (?, ?, ?, ?)
                """, ps -> {
            ps.setInt(1, row.waveId());
            ps.setInt(2, row.enemyId());
            ps.setInt(3, row.quantity());
            ps.setDouble(4, row.spawnIntervalSeconds());
        }, waveEnemyValues(row), "INSERT");
    }

    public void deleteWaveEnemy(UserSession session, int id) throws SQLException {
        requireConfig(session);
        deleteWithLog(session, "wave_enemy", "DELETE FROM wave_enemy WHERE id = ?", id);
    }

    private static Map<String, Object> waveEnemyValues(WaveEnemyRow row) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("wave_id", row.waveId());
        values.put("enemy_id", row.enemyId());
        values.put("quantity", row.quantity());
        values.put("spawn_interval_seconds", row.spawnIntervalSeconds());
        return values;
    }

    // ------------------------------------------------------------------ global config

    public void saveGlobalConfig(UserSession session, GlobalConfigRow row) throws SQLException {
        requireConfig(session);
        if (row == null || row.key() == null || row.key().isBlank()) {
            throw new ConfigValidationException("参数键不能为空");
        }
        if (row.value() == null) {
            throw new ConfigValidationException("参数值不能为空");
        }
        String sql = """
                INSERT INTO game_config (config_key, config_value, remark)
                VALUES (?, ?, ?)
                ON CONFLICT(config_key) DO UPDATE SET
                    config_value = excluded.config_value,
                    remark = excluded.remark
                """;
        try (Connection conn = database.openConnection()) {
            conn.setAutoCommit(false);
            try {
                Map<String, Object> before = readGlobalRow(conn, row.key());
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setString(1, row.key());
                    ps.setString(2, row.value());
                    ps.setString(3, row.remark());
                    ps.executeUpdate();
                }
                Map<String, Object> after = new LinkedHashMap<>();
                after.put("config_key", row.key());
                after.put("config_value", row.value());
                after.put("remark", row.remark());
                operationLogDao.insert(conn, session.userId(), before == null ? "INSERT" : "UPDATE",
                        "game_config", row.key(), JsonUtil.toJson(before), JsonUtil.toJson(after));
                conn.commit();
            } catch (SQLException | RuntimeException ex) {
                rollback(conn, ex);
                throw translateConstraint(ex);
            }
        }
        repository.reload();
    }

    // ------------------------------------------------------------------ generic helpers

    private void requireConfig(UserSession session) {
        permissionService.require(session, Permission.CONFIG_MANAGE);
    }

    private int insertWithLog(UserSession session,
                              String table,
                              String sql,
                              StatementBinder binder,
                              Map<String, Object> after,
                              String action) throws SQLException {
        Map<String, Object> newValues = new LinkedHashMap<>(after);
        int id;
        try (Connection conn = database.openConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                    binder.bind(ps);
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new SQLException("保存配置后未取得自增主键");
                        }
                        id = keys.getInt(1);
                    }
                }
                newValues.put("id", id);
                operationLogDao.insert(conn, session.userId(), action, table, Integer.toString(id),
                        null, JsonUtil.toJson(newValues));
                conn.commit();
            } catch (SQLException | RuntimeException ex) {
                rollback(conn, ex);
                throw translateConstraint(ex);
            }
        }
        repository.reload();
        return id;
    }

    private void updateWithLog(UserSession session,
                               String table,
                               String sql,
                               StatementBinder binder,
                               int id,
                               Map<String, Object> before,
                               Map<String, Object> after) throws SQLException {
        try (Connection conn = database.openConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    binder.bind(ps);
                    int updated = ps.executeUpdate();
                    if (updated != 1) {
                        throw new ConfigValidationException("要修改的记录不存在");
                    }
                }
                Map<String, Object> newValues = new LinkedHashMap<>(after);
                newValues.put("id", id);
                operationLogDao.insert(conn, session.userId(), "UPDATE", table, Integer.toString(id),
                        JsonUtil.toJson(before), JsonUtil.toJson(newValues));
                conn.commit();
            } catch (SQLException | RuntimeException ex) {
                rollback(conn, ex);
                throw translateConstraint(ex);
            }
        }
        repository.reload();
    }

    private void deleteWithLog(UserSession session, String table, String sql, int id) throws SQLException {
        try (Connection conn = database.openConnection()) {
            conn.setAutoCommit(false);
            try {
                Map<String, Object> before = readRow(conn, table, id);
                if (before == null) {
                    throw new ConfigValidationException("要删除的记录不存在");
                }
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, id);
                    ps.executeUpdate();
                }
                operationLogDao.insert(conn, session.userId(), "DELETE", table, Integer.toString(id),
                        JsonUtil.toJson(before), null);
                conn.commit();
            } catch (SQLException | RuntimeException ex) {
                rollback(conn, ex);
                throw translateConstraint(ex);
            }
        }
        repository.reload();
    }

    private Map<String, Object> readRow(String table, int id) throws SQLException {
        try (Connection conn = database.openConnection()) {
            return readRow(conn, table, id);
        }
    }

    private Map<String, Object> readRow(Connection conn, String table, int id) throws SQLException {
        String sql = switch (table) {
            case "enemy_def" -> "SELECT * FROM enemy_def WHERE id = ?";
            case "card_def" -> "SELECT * FROM card_def WHERE id = ?";
            case "weapon_def" -> "SELECT * FROM weapon_def WHERE id = ?";
            case "card_recipe" -> "SELECT * FROM card_recipe WHERE id = ?";
            case "level_def" -> "SELECT * FROM level_def WHERE id = ?";
            case "wave_def" -> "SELECT * FROM wave_def WHERE id = ?";
            case "wave_enemy" -> "SELECT * FROM wave_enemy WHERE id = ?";
            default -> throw new IllegalArgumentException("不允许读取表: " + table);
        };
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return rowToMap(rs);
            }
        }
    }

    private Map<String, Object> readGlobalRow(Connection conn, String key) throws SQLException {
        String sql = "SELECT * FROM game_config WHERE config_key = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return rowToMap(rs);
            }
        }
    }

    private static Map<String, Object> rowToMap(ResultSet rs) throws SQLException {
        ResultSetMetaData meta = rs.getMetaData();
        Map<String, Object> values = new LinkedHashMap<>();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            Object value = rs.getObject(i);
            if (value instanceof Number number && !(value instanceof Double) && !(value instanceof Float)) {
                values.put(meta.getColumnLabel(i), number.intValue());
            } else {
                values.put(meta.getColumnLabel(i), value);
            }
        }
        return values;
    }

    private <T> List<T> queryRows(UserSession session, String sql, RowMapper<T> mapper) throws SQLException {
        if (session == null) {
            throw new AccessDeniedException("请先登录");
        }
        List<T> rows = new ArrayList<>();
        try (Connection conn = database.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add(mapper.map(rs));
            }
        }
        return List.copyOf(rows);
    }

    private static void rollback(Connection conn, Exception original) {
        try {
            conn.rollback();
        } catch (SQLException rollbackFailure) {
            original.addSuppressed(rollbackFailure);
        }
    }

    private static RuntimeException translateConstraint(Exception ex) {
        if (ex instanceof ConfigValidationException validation) {
            return validation;
        }
        String message = ex.getMessage() == null ? "" : ex.getMessage();
        if (message.contains("UNIQUE constraint failed")) {
            return new ConfigValidationException("名称或组合已存在，请修改后重试", ex);
        }
        if (message.contains("FOREIGN KEY constraint failed")) {
            return new ConfigValidationException("该记录被其他配置或历史数据引用，无法删除或修改", ex);
        }
        if (message.contains("CHECK constraint failed")) {
            return new ConfigValidationException("数值超出数据库允许范围", ex);
        }
        if (ex instanceof RuntimeException runtime) {
            return runtime;
        }
        return new ConfigValidationException("保存配置失败，请稍后重试", ex);
    }

    @FunctionalInterface
    private interface StatementBinder {
        void bind(PreparedStatement ps) throws SQLException;
    }

    @FunctionalInterface
    private interface RowMapper<T> {
        T map(ResultSet rs) throws SQLException;
    }

    // ------------------------------------------------------------------ rows

    public record EnemyRow(int id, String name, int hp, double speed, int damage, int blueDustReward,
                           int scoreReward, String behavior, boolean airborne, boolean shielded, boolean boss) {
    }

    public record CardRow(int id, String name, Element element, EcologyFaction faction, int rarity, int level,
                          int weight, String effectType, double powerValue, double durationSeconds,
                          int ashMarkDelta) {
    }

    public record WeaponRow(int id, String name, int damage, double attackRange, double arcDegrees,
                            double cooldownSeconds, double knockbackForce) {
    }

    public record RecipeRow(int id, int cardAId, int cardBId, int resultCardId, int branchOptionIndex) {
    }

    public record LevelRow(int id, String name, String chapterName, int beaconHp, int initialBlueDust) {
    }

    public record WaveRow(int id, int levelId, int seq, double startTimeSeconds) {
    }

    public record WaveEnemyRow(int id, int waveId, int enemyId, int quantity, double spawnIntervalSeconds) {
    }

    public record GlobalConfigRow(String key, String value, String remark) {
    }
}
