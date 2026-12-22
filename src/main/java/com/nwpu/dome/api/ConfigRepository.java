package com.nwpu.dome.api;

import java.util.List;

/**
 * 统一数据驱动配置仓库契约（冻结接口）。
 * M2/M3 前期可直接使用 M1 提供的 InMemoryConfigRepository 独立开发测试，
 * 后期零修改无缝切换为 M4 的 SQLiteConfigRepository。
 */
public interface ConfigRepository {

    record EnemyDef(
            int id,
            String name,
            int hp,
            double speed,
            int damage,
            int blueDustReward,
            int scoreReward,
            String behavior,
            boolean airborne,
            boolean shielded,
            boolean boss
    ) {}

    record CardDef(
            int id,
            String name,
            Element element,
            EcologyFaction faction,
            int rarity,
            int level,
            int weight,
            String effectType,
            double powerValue,
            double durationSeconds,
            int ashMarkDelta
    ) {}

    record CardRecipe(
            int cardAId,
            int cardBId,
            int resultCardId,
            int branchOptionIndex
    ) {}

    record WeaponDef(
            int id,
            String name,
            int damage,
            double attackRange,
            double arcDegrees,
            double cooldownSeconds,
            double knockbackForce
    ) {}

    record WaveEnemyDef(
            int enemyId,
            int quantity,
            double spawnIntervalSeconds
    ) {}

    record WaveDef(
            int id,
            int levelId,
            int seq,
            double startTimeSeconds,
            List<WaveEnemyDef> enemies
    ) {}

    record LevelDef(
            int id,
            String name,
            String chapterName,
            int beaconHp,
            int initialBlueDust,
            List<WaveDef> waves
    ) {}

    List<EnemyDef> loadEnemies();

    List<CardDef> loadCards();

    List<CardRecipe> loadRecipes();

    List<WeaponDef> loadWeapons();

    List<LevelDef> loadLevels();

    String getConfigValue(String key, String defaultValue);
}
