package com.nwpu.dome.engine;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;

import java.util.List;
import java.util.Map;

/**
 * 内存版默认配置仓库（与 db/data.sql 完全同源）。
 * 作用：让 M2（上层卡牌）和 M3（敌人/Boss/下层）在 M4 完成 SQLite DAO 之前即可零等待独立开发测试，
 * 后期仅需替换传入的 ConfigRepository 实例即可无缝切入真实数据库。
 */
public final class InMemoryConfigRepository implements ConfigRepository {

    private final List<EnemyDef> enemies = List.of(
            new EnemyDef(1, "灰螨", 60, 56.0, 6, 4, 100, "SWARM_DUST", false, false, false),
            new EnemyDef(2, "闪蛾", 80, 64.0, 8, 6, 150, "AIR_FLASH", true, false, false),
            new EnemyDef(3, "孢鼠", 95, 92.0, 12, 7, 180, "RUSH_EXPLODE", false, false, false),
            new EnemyDef(4, "锈犬", 180, 48.0, 14, 10, 260, "ARMOR_CHARGE", false, true, false),
            new EnemyDef(5, "潮喉", 1400, 24.0, 35, 50, 2000, "BOSS_TIDETHROAT", false, false, true)
    );

    private final List<CardDef> cards = List.of(
            new CardDef(101, "白垩热熔弹 I", Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 1, 1, 35, "AOE_BURN", 55.0, 3.0, -8),
            new CardDef(102, "苔庭孢子网 I", Element.SPORE_SLOW, EcologyFaction.MOSS_SYMBIOSIS, 1, 1, 35, "AOE_SLOW", 30.0, 4.5, 10),
            new CardDef(103, "地穹声波雷 I", Element.SONIC_STUN, EcologyFaction.NEUTRAL, 2, 1, 20, "AOE_STUN", 42.0, 2.2, 0),
            new CardDef(104, "裂隙气浪脉冲 I", Element.GALE_KNOCKBACK, EcologyFaction.MOSS_SYMBIOSIS, 2, 1, 20, "AOE_KNOCKBACK", 38.0, 1.5, 6),
            new CardDef(201, "白垩热熔弹 II", Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 2, 2, 0, "AOE_BURN", 92.0, 4.0, -12),
            new CardDef(202, "苔庭孢子网 II", Element.SPORE_SLOW, EcologyFaction.MOSS_SYMBIOSIS, 2, 2, 0, "AOE_SLOW", 52.0, 5.5, 14),
            new CardDef(203, "地穹声波雷 II", Element.SONIC_STUN, EcologyFaction.NEUTRAL, 3, 2, 0, "AOE_STUN", 70.0, 3.0, 0),
            new CardDef(204, "裂隙气浪脉冲 II", Element.GALE_KNOCKBACK, EcologyFaction.MOSS_SYMBIOSIS, 3, 2, 0, "AOE_KNOCKBACK", 65.0, 2.0, 9),
            new CardDef(301, "白垩焚天矩阵(净化爆发)", Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 3, 3, 0, "AOE_NUKE", 165.0, 4.5, -18),
            new CardDef(302, "余烬熔甲射线(破甲专精)", Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 3, 3, 0, "SHIELD_BREAKER", 140.0, 5.0, -14),
            new CardDef(303, "菌丝共生花潮(安抚定身)", Element.SPORE_SLOW, EcologyFaction.MOSS_SYMBIOSIS, 3, 3, 0, "SOOTHE_ROOT", 90.0, 5.0, 20),
            new CardDef(304, "深井腐孢永雾(极寒滞留)", Element.SPORE_SLOW, EcologyFaction.MOSS_SYMBIOSIS, 3, 3, 0, "DEEP_SLOW_DOT", 85.0, 7.5, 16),
            new CardDef(305, "震荡共鸣钟(BOSS强打断)", Element.SONIC_STUN, EcologyFaction.NEUTRAL, 3, 3, 0, "BOSS_INTERRUPT", 120.0, 4.0, 0),
            new CardDef(306, "破绽标记雷达(全员易伤)", Element.SONIC_STUN, EcologyFaction.CHALK_PURIFY, 3, 3, 0, "GLOBAL_BREAK", 95.0, 5.0, -6),
            new CardDef(307, "天穹坠空风暴(全屏击落)", Element.GALE_KNOCKBACK, EcologyFaction.MOSS_SYMBIOSIS, 3, 3, 0, "GROUND_AIR", 110.0, 3.0, 12),
            new CardDef(308, "回响护盾风障(信标修复)", Element.GALE_KNOCKBACK, EcologyFaction.NEUTRAL, 3, 3, 0, "BEACON_SHIELD", 80.0, 3.0, 4)
    );

    private final List<CardRecipe> recipes = List.of(
            new CardRecipe(101, 101, 201, 0),
            new CardRecipe(102, 102, 202, 0),
            new CardRecipe(103, 103, 203, 0),
            new CardRecipe(104, 104, 204, 0),
            new CardRecipe(201, 201, 301, 0),
            new CardRecipe(201, 201, 302, 1),
            new CardRecipe(202, 202, 303, 0),
            new CardRecipe(202, 202, 304, 1),
            new CardRecipe(203, 203, 305, 0),
            new CardRecipe(203, 203, 306, 1),
            new CardRecipe(204, 204, 307, 0),
            new CardRecipe(204, 204, 308, 1)
    );

    private final List<WeaponDef> weapons = List.of(
            new WeaponDef(1, "信标自动射线", 18, 960.0, 360.0, 0.80, 0.0),
            new WeaponDef(2, "阿锈高频钻刃", 32, 95.0, 120.0, 0.34, 48.0)
    );

    private final List<LevelDef> levels = List.of(
            new LevelDef(1, "1-1 灰井出口", "第一章：落灰原", 100, 36, List.of(
                    new WaveDef(1, 1, 1, 2.0, List.of(new WaveEnemyDef(1, 6, 1.5))),
                    new WaveDef(2, 1, 2, 18.0, List.of(new WaveEnemyDef(1, 6, 1.2), new WaveEnemyDef(2, 3, 2.4))),
                    new WaveDef(3, 1, 3, 36.0, List.of(new WaveEnemyDef(1, 8, 1.0), new WaveEnemyDef(3, 4, 2.2))),
                    new WaveDef(10, 1, 4, 56.0, List.of(new WaveEnemyDef(1, 8, 1.2), new WaveEnemyDef(3, 4, 2.2),
                            new WaveEnemyDef(2, 3, 2.0))),
                    new WaveDef(11, 1, 5, 78.0, List.of(new WaveEnemyDef(4, 2, 3.0), new WaveEnemyDef(1, 8, 1.0),
                            new WaveEnemyDef(3, 4, 2.2)))
            )),
            new LevelDef(2, "1-2 玻璃化公路", "第一章：落灰原", 120, 42, List.of(
                    new WaveDef(4, 2, 1, 2.0, List.of(new WaveEnemyDef(1, 8, 1.2), new WaveEnemyDef(2, 4, 2.0))),
                    new WaveDef(5, 2, 2, 20.0, List.of(new WaveEnemyDef(3, 6, 1.6), new WaveEnemyDef(4, 3, 3.0))),
                    new WaveDef(6, 2, 3, 40.0, List.of(new WaveEnemyDef(2, 5, 1.8), new WaveEnemyDef(4, 4, 2.5))),
                    new WaveDef(12, 2, 4, 60.0, List.of(new WaveEnemyDef(1, 8, 1.2), new WaveEnemyDef(3, 4, 2.0),
                            new WaveEnemyDef(2, 2, 2.0), new WaveEnemyDef(4, 3, 2.8))),
                    new WaveDef(13, 2, 5, 82.0, List.of(new WaveEnemyDef(4, 4, 2.6), new WaveEnemyDef(3, 4, 2.0),
                            new WaveEnemyDef(2, 4, 1.8)))
            )),
            new LevelDef(3, "1-3 潮喉沙渊", "第一章：落灰原", 150, 50, List.of(
                    new WaveDef(7, 3, 1, 2.0, List.of(new WaveEnemyDef(1, 10, 1.0), new WaveEnemyDef(3, 5, 1.8))),
                    new WaveDef(8, 3, 2, 22.0, List.of(new WaveEnemyDef(2, 5, 1.8), new WaveEnemyDef(4, 4, 2.4))),
                    new WaveDef(14, 3, 3, 44.0, List.of(new WaveEnemyDef(1, 8, 1.1), new WaveEnemyDef(3, 4, 2.0),
                            new WaveEnemyDef(2, 4, 1.8))),
                    new WaveDef(15, 3, 4, 66.0, List.of(new WaveEnemyDef(2, 6, 1.8), new WaveEnemyDef(4, 4, 2.4),
                            new WaveEnemyDef(3, 2, 2.0))),
                    new WaveDef(16, 3, 5, 88.0, List.of(new WaveEnemyDef(3, 7, 1.6), new WaveEnemyDef(2, 5, 1.8))),
                    new WaveDef(9, 3, 6, 110.0, List.of(new WaveEnemyDef(5, 1, 0.0), new WaveEnemyDef(1, 8, 2.5),
                            new WaveEnemyDef(4, 2, 2.8)))
            ))
    );

    private final Map<String, String> configs = Map.ofEntries(
            Map.entry("draw.base_cost", "20"),
            Map.entry("draw.cost_step", "0"),
            Map.entry("draw.pity_threshold", "10"),
            Map.entry("hand.max_size", "6"),
            Map.entry("drag.time_scale", "0.2"),
            Map.entry("break.damage_multiplier", "2.0"),
            Map.entry("ash_mark.initial", "35"),
            Map.entry("ash_mark.purify_ending", "30"),
            Map.entry("ash_mark.symbiosis_ending", "70"),
            Map.entry("ultimate.points_required", "3"),
            Map.entry("ultimate.dust_cost", "40"),
            Map.entry("suppressor.initial_count", "2"),
            Map.entry("ash_mark.resonance_threshold", "40"),
            Map.entry("ash_mark.critical_threshold", "80"),
            Map.entry("ash_mark.overload_reset", "40"),
            Map.entry("ash_mark.overload_lock_seconds", "5.0"),
            Map.entry("boss.fixed_sonic_cooldown", "12.0"),
            Map.entry("hazard.l1_updraft_gravity_scale", "0.55"),
            Map.entry("hazard.l2_glass_dash_scale", "1.35"),
            Map.entry("hazard.l3_sandtide_interval", "14.0"),
            Map.entry("vfx.impact_frame_enabled", "true")
    );

    @Override
    public List<EnemyDef> loadEnemies() {
        return enemies;
    }

    @Override
    public List<CardDef> loadCards() {
        return cards;
    }

    @Override
    public List<CardRecipe> loadRecipes() {
        return recipes;
    }

    @Override
    public List<WeaponDef> loadWeapons() {
        return weapons;
    }

    @Override
    public List<LevelDef> loadLevels() {
        return levels;
    }

    @Override
    public String getConfigValue(String key, String defaultValue) {
        return configs.getOrDefault(key, defaultValue);
    }
}
