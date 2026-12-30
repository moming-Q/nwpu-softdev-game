-- 《地穹之上》第一章《落灰原》初始种子数据（幂等写入，可重复执行）

PRAGMA foreign_keys = ON;

-- 1. 角色与权限
INSERT OR IGNORE INTO sys_role (id, code, name) VALUES
    (1, 'ADMIN',  '系统管理员'),
    (2, 'PLAYER', '拓荒者玩家');

INSERT OR IGNORE INTO sys_permission (id, code, name) VALUES
    (1, 'GAME_PLAY',      '进行游戏对局'),
    (2, 'STATS_SELF',     '查看本人战绩与看板'),
    (3, 'STATS_ALL',      '查看全服战绩与看板'),
    (4, 'CONFIG_MANAGE',  '维护数值配置(CRUD)'),
    (5, 'USER_MANAGE',    '管理全部用户账户'),
    (6, 'AUDIT_LOG_READ', '查阅管理员操作日志');

INSERT OR IGNORE INTO sys_role_permission (role_id, permission_id) VALUES
    (1, 1), (1, 2), (1, 3), (1, 4), (1, 5), (1, 6),
    (2, 1), (2, 2);

-- 2. 全局可调参数
INSERT OR IGNORE INTO game_config (config_key, config_value, remark) VALUES
    ('draw.base_cost',            '20',   '紧急补给抽卡蓝尘固定费用'),
    ('draw.cost_step',            '0',    '每次抽卡递增费用(0=固定费用)'),
    ('draw.pity_threshold',       '10',   '连续无稀有保底阈值'),
    ('hand.max_size',             '6',    '上层最大手牌槽位数'),
    ('drag.time_scale',           '0.2',  '单机拖牌时逻辑时间缩放系数'),
    ('break.damage_multiplier',   '2.0',  '下层攻击受控敌人时的破绽伤害倍数'),
    ('ash_mark.initial',          '35',   '开局初始灰纹值(0-100)'),
    ('ash_mark.purify_ending',    '30',   '<=30 触发白垩黎明净化结局'),
    ('ash_mark.symbiosis_ending', '70',   '>=70 触发苔庭开门共生结局'),
    ('ultimate.points_required',  '3',    '释放共鸣大招所需合成点数'),
    ('ultimate.dust_cost',        '40',   '释放共鸣大招所需蓝尘'),
    ('suppressor.initial_count',  '2',    '每局初始灰纹抑制剂数量'),
    ('ash_mark.resonance_threshold', '40',   '灰纹>=40进入共鸣态(苔庭增幅+听兽弱点提示)'),
    ('ash_mark.critical_threshold',  '80',   '灰纹>=80进入临界高收益警示态'),
    ('ash_mark.overload_reset',      '40',   '灰纹满100触发全场暴走爆发后回落值'),
    ('ash_mark.overload_lock_seconds','5.0', '灰纹暴走爆发后的禁牌惩罚时长(秒)'),
    ('boss.fixed_sonic_cooldown',    '12.0', '1-3 Boss关固定赠送声波打断技能冷却(秒)'),
    ('hazard.l1_updraft_gravity_scale','0.55','1-1 灰井出口上升气流重力缩放系数'),
    ('hazard.l2_glass_dash_scale',   '1.35', '1-2 玻璃化公路滑面冲刺滑行倍率'),
    ('hazard.l3_sandtide_interval',  '14.0', '1-3 潮喉沙渊贴地沙潮波触发间隔(秒)'),
    ('vfx.impact_frame_enabled',     'true', '是否启用闪黑冲击帧与Boss斩断解体处决演出');

-- 3. 落灰原 4 种机制怪 + 三阶段 Boss《潮喉》
INSERT OR IGNORE INTO enemy_def (id, name, hp, speed, damage, blue_dust_reward, score_reward, behavior, airborne, shielded, is_boss) VALUES
    (1, '灰螨', 60,   56.0, 6,  4,  100,  'SWARM_DUST',    0, 0, 0),
    (2, '闪蛾', 80,   64.0, 8,  6,  150,  'AIR_FLASH',     1, 0, 0),
    (3, '孢鼠', 95,   92.0, 12, 7,  180,  'RUSH_EXPLODE',  0, 0, 0),
    (4, '锈犬', 180,  48.0, 14, 10, 260,  'ARMOR_CHARGE',  0, 1, 0),
    (5, '潮喉', 1400, 24.0, 35, 50, 2000, 'BOSS_TIDETHROAT',0, 0, 1);

-- 4. 武器配置（上层拓荒者07自动信标炮 + 下层阿锈近战钻刃）
INSERT OR IGNORE INTO weapon_def (id, name, damage, attack_range, arc_degrees, cooldown_seconds, knockback_force) VALUES
    (1, '信标自动射线', 18, 960.0, 360.0, 0.80, 0.0),
    (2, '阿锈高频钻刃', 32, 95.0,  120.0, 0.34, 48.0);

-- 5. 四类战术卡牌（1 级基础 -> 2 级强化 -> 3 级双分支）
INSERT OR IGNORE INTO card_def (id, name, element, faction, rarity, level, weight, effect_type, power_value, duration_seconds, ash_mark_delta) VALUES
    -- 1 级基础牌（进入抽卡池）
    (101, '白垩热熔弹 I',  'PURIFY_HEAT',    'CHALK_PURIFY',   1, 1, 35, 'AOE_BURN',     55.0, 3.0, -8),
    (102, '苔庭孢子网 I',  'SPORE_SLOW',     'MOSS_SYMBIOSIS', 1, 1, 35, 'AOE_SLOW',     30.0, 4.5, +10),
    (103, '地穹声波雷 I',  'SONIC_STUN',     'NEUTRAL',        2, 1, 20, 'AOE_STUN',     42.0, 2.2, 0),
    (104, '裂隙气浪脉冲 I','GALE_KNOCKBACK', 'MOSS_SYMBIOSIS', 2, 1, 20, 'AOE_KNOCKBACK',38.0, 1.5, +6),
    -- 2 级合成牌
    (201, '白垩热熔弹 II',  'PURIFY_HEAT',    'CHALK_PURIFY',   2, 2, 0, 'AOE_BURN',     92.0, 4.0, -12),
    (202, '苔庭孢子网 II',  'SPORE_SLOW',     'MOSS_SYMBIOSIS', 2, 2, 0, 'AOE_SLOW',     52.0, 5.5, +14),
    (203, '地穹声波雷 II',  'SONIC_STUN',     'NEUTRAL',        3, 2, 0, 'AOE_STUN',     70.0, 3.0, 0),
    (204, '裂隙气浪脉冲 II','GALE_KNOCKBACK', 'MOSS_SYMBIOSIS', 3, 2, 0, 'AOE_KNOCKBACK',65.0, 2.0, +9),
    -- 3 级分支牌（每类提供 2 条明确分支）
    (301, '白垩焚天矩阵(净化爆发)', 'PURIFY_HEAT',    'CHALK_PURIFY',   3, 3, 0, 'AOE_NUKE',      165.0, 4.5, -18),
    (302, '余烬熔甲射线(破甲专精)', 'PURIFY_HEAT',    'CHALK_PURIFY',   3, 3, 0, 'SHIELD_BREAKER',140.0, 5.0, -14),
    (303, '菌丝共生花潮(安抚定身)', 'SPORE_SLOW',     'MOSS_SYMBIOSIS', 3, 3, 0, 'SOOTHE_ROOT',    90.0, 5.0, +20),
    (304, '深井腐孢永雾(极寒滞留)', 'SPORE_SLOW',     'MOSS_SYMBIOSIS', 3, 3, 0, 'DEEP_SLOW_DOT',  85.0, 7.5, +16),
    (305, '震荡共鸣钟(BOSS强打断)', 'SONIC_STUN',     'NEUTRAL',        3, 3, 0, 'BOSS_INTERRUPT',120.0, 4.0, 0),
    (306, '破绽标记雷达(全员易伤)', 'SONIC_STUN',     'CHALK_PURIFY',   3, 3, 0, 'GLOBAL_BREAK',   95.0, 5.0, -6),
    (307, '天穹坠空风暴(全屏击落)', 'GALE_KNOCKBACK', 'MOSS_SYMBIOSIS', 3, 3, 0, 'GROUND_AIR',    110.0, 3.0, +12),
    (308, '回响护盾风障(信标修复)', 'GALE_KNOCKBACK', 'NEUTRAL',        3, 3, 0, 'BEACON_SHIELD',  80.0, 3.0, +4);

-- 6. 合成与 3 级二选一分支配方
INSERT OR IGNORE INTO card_recipe (id, card_a_id, card_b_id, result_card_id, branch_option_index) VALUES
    (1,  101, 101, 201, 0),
    (2,  102, 102, 202, 0),
    (3,  103, 103, 203, 0),
    (4,  104, 104, 204, 0),
    (5,  201, 201, 301, 0),
    (6,  201, 201, 302, 1),
    (7,  202, 202, 303, 0),
    (8,  202, 202, 304, 1),
    (9,  203, 203, 305, 0),
    (10, 203, 203, 306, 1),
    (11, 204, 204, 307, 0),
    (12, 204, 204, 308, 1);

-- 7. 第一章《落灰原》3 个递进关卡与波次
INSERT OR IGNORE INTO level_def (id, name, chapter_name, beacon_hp, initial_blue_dust) VALUES
    (1, '1-1 灰井出口',   '第一章：落灰原', 100, 36),
    (2, '1-2 玻璃化公路', '第一章：落灰原', 120, 42),
    (3, '1-3 潮喉沙渊',   '第一章：落灰原', 150, 50);

-- 兼容旧库升级：先为 1-3 原第 3 波 Boss 腾出 seq=6，再写入新增波次，避免 (level_id, seq) 唯一键冲突
UPDATE wave_def
   SET seq = 6, start_time_seconds = 110.0
 WHERE id = 9 AND (seq <> 6 OR start_time_seconds < 100.0);

INSERT OR IGNORE INTO wave_def (id, level_id, seq, start_time_seconds) VALUES
    (1, 1, 1, 2.0),
    (2, 1, 2, 18.0),
    (3, 1, 3, 36.0),
    (10,1, 4, 56.0),
    (11,1, 5, 78.0),
    (4, 2, 1, 2.0),
    (5, 2, 2, 20.0),
    (6, 2, 3, 40.0),
    (12,2, 4, 60.0),
    (13,2, 5, 82.0),
    (7, 3, 1, 2.0),
    (8, 3, 2, 22.0),
    (14,3, 3, 44.0),
    (15,3, 4, 66.0),
    (16,3, 5, 88.0),
    (9, 3, 6, 110.0);

INSERT OR IGNORE INTO wave_enemy (id, wave_id, enemy_id, quantity, spawn_interval_seconds) VALUES
    -- 1-1 灰井出口：灰螨 + 闪蛾教学
    (1, 1, 1, 6, 1.5),
    (2, 2, 1, 6, 1.2),
    (3, 2, 2, 3, 2.4),
    (4, 3, 1, 8, 1.0),
    (5, 3, 3, 4, 2.2),
    -- 1-2 玻璃化公路：4 怪齐上（含锈犬重甲）
    (6, 4, 1, 8, 1.2),
    (7, 4, 2, 4, 2.0),
    (8, 5, 3, 6, 1.6),
    (9, 5, 4, 3, 3.0),
    (10,6, 2, 5, 1.8),
    (11,6, 4, 4, 2.5),
    -- 1-3 潮喉沙渊：前哨压迫 + 三阶段 Boss《潮喉》
    (12,7, 1, 10, 1.0),
    (13,7, 3, 5,  1.8),
    (14,8, 2, 5,  1.8),
    (15,8, 4, 4,  2.4),
    (16,9, 5, 1,  0.0),
    (17,9, 1, 8,  2.5),
    -- v0.8 五~六波扩充：后段波次追加混编压力，Boss 仍居最终波
    (18,10, 1, 8, 1.2),
    (19,10, 3, 4, 2.2),
    (20,11, 4, 2, 3.0),
    (21,12, 1, 8, 1.2),
    (22,12, 3, 4, 2.0),
    (23,13, 4, 4, 2.6),
    (24,13, 3, 4, 2.0),
    (25,14, 1, 8, 1.1),
    (26,14, 3, 4, 2.0),
    (27,15, 2, 6, 1.8),
    (28,15, 4, 4, 2.4),
    (29,16, 3, 7, 1.6),
    (30,16, 2, 5, 1.8),
    (31,9,  4, 2, 2.8),
    (32,10, 2, 3, 2.0),
    (33,11, 1, 8, 1.0),
    (34,11, 3, 4, 2.2),
    (35,12, 2, 2, 2.0),
    (36,12, 4, 3, 2.8),
    (37,13, 2, 4, 1.8),
    (38,14, 2, 4, 1.8),
    (39,15, 3, 2, 2.0);
