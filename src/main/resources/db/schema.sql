-- 《地穹之上》SQLite 3 完整建表脚本（12 张基础数据表 + 5 张业务数据表 = 17 张表）
-- 铁律：每次建立 JDBC 连接必须执行 PRAGMA foreign_keys = ON;

PRAGMA foreign_keys = ON;

-- ============================================================================
-- 一、基础数据表（12 张）
-- ============================================================================

CREATE TABLE IF NOT EXISTS sys_role (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    code        TEXT    NOT NULL UNIQUE,
    name        TEXT    NOT NULL
);

CREATE TABLE IF NOT EXISTS sys_permission (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    code        TEXT    NOT NULL UNIQUE,
    name        TEXT    NOT NULL
);

CREATE TABLE IF NOT EXISTS sys_role_permission (
    role_id       INTEGER NOT NULL,
    permission_id INTEGER NOT NULL,
    PRIMARY KEY (role_id, permission_id),
    FOREIGN KEY (role_id)       REFERENCES sys_role(id) ON DELETE CASCADE,
    FOREIGN KEY (permission_id) REFERENCES sys_permission(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS sys_user (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    username      TEXT    NOT NULL UNIQUE,
    password_hash TEXT    NOT NULL,
    salt          TEXT    NOT NULL,
    role_id       INTEGER NOT NULL,
    status        INTEGER NOT NULL DEFAULT 1 CHECK (status IN (0, 1)),
    created_at    TEXT    NOT NULL DEFAULT (datetime('now', 'localtime')),
    FOREIGN KEY (role_id) REFERENCES sys_role(id)
);

CREATE TABLE IF NOT EXISTS game_config (
    config_key   TEXT PRIMARY KEY,
    config_value TEXT NOT NULL,
    remark       TEXT
);

CREATE TABLE IF NOT EXISTS enemy_def (
    id               INTEGER PRIMARY KEY AUTOINCREMENT,
    name             TEXT    NOT NULL UNIQUE,
    hp               INTEGER NOT NULL CHECK (hp > 0),
    speed            REAL    NOT NULL CHECK (speed > 0),
    damage           INTEGER NOT NULL CHECK (damage >= 0),
    blue_dust_reward INTEGER NOT NULL CHECK (blue_dust_reward >= 0),
    score_reward     INTEGER NOT NULL CHECK (score_reward >= 0),
    behavior         TEXT    NOT NULL,
    airborne         INTEGER NOT NULL DEFAULT 0 CHECK (airborne IN (0, 1)),
    shielded         INTEGER NOT NULL DEFAULT 0 CHECK (shielded IN (0, 1)),
    is_boss          INTEGER NOT NULL DEFAULT 0 CHECK (is_boss IN (0, 1))
);

CREATE TABLE IF NOT EXISTS card_def (
    id               INTEGER PRIMARY KEY AUTOINCREMENT,
    name             TEXT    NOT NULL,
    element          TEXT    NOT NULL CHECK (element IN ('PURIFY_HEAT', 'SPORE_SLOW', 'SONIC_STUN', 'GALE_KNOCKBACK')),
    faction          TEXT    NOT NULL CHECK (faction IN ('CHALK_PURIFY', 'MOSS_SYMBIOSIS', 'NEUTRAL')),
    rarity           INTEGER NOT NULL CHECK (rarity BETWEEN 1 AND 3),
    level            INTEGER NOT NULL CHECK (level BETWEEN 1 AND 3),
    weight           INTEGER NOT NULL CHECK (weight >= 0),
    effect_type      TEXT    NOT NULL,
    power_value      REAL    NOT NULL CHECK (power_value >= 0),
    duration_seconds REAL    NOT NULL DEFAULT 0 CHECK (duration_seconds >= 0),
    ash_mark_delta   INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS card_recipe (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    card_a_id           INTEGER NOT NULL,
    card_b_id           INTEGER NOT NULL,
    result_card_id      INTEGER NOT NULL,
    branch_option_index INTEGER NOT NULL DEFAULT 0,
    FOREIGN KEY (card_a_id)      REFERENCES card_def(id) ON DELETE CASCADE,
    FOREIGN KEY (card_b_id)      REFERENCES card_def(id) ON DELETE CASCADE,
    FOREIGN KEY (result_card_id) REFERENCES card_def(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS weapon_def (
    id               INTEGER PRIMARY KEY AUTOINCREMENT,
    name             TEXT    NOT NULL UNIQUE,
    damage           INTEGER NOT NULL CHECK (damage > 0),
    attack_range     REAL    NOT NULL CHECK (attack_range > 0),
    arc_degrees      REAL    NOT NULL CHECK (arc_degrees > 0 AND arc_degrees <= 360),
    cooldown_seconds REAL    NOT NULL CHECK (cooldown_seconds > 0),
    knockback_force  REAL    NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS level_def (
    id                INTEGER PRIMARY KEY AUTOINCREMENT,
    name              TEXT    NOT NULL UNIQUE,
    chapter_name      TEXT    NOT NULL,
    beacon_hp         INTEGER NOT NULL CHECK (beacon_hp > 0),
    initial_blue_dust INTEGER NOT NULL DEFAULT 30 CHECK (initial_blue_dust >= 0)
);

CREATE TABLE IF NOT EXISTS wave_def (
    id                 INTEGER PRIMARY KEY AUTOINCREMENT,
    level_id           INTEGER NOT NULL,
    seq                INTEGER NOT NULL CHECK (seq > 0),
    start_time_seconds REAL    NOT NULL CHECK (start_time_seconds >= 0),
    UNIQUE (level_id, seq),
    FOREIGN KEY (level_id) REFERENCES level_def(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS wave_enemy (
    id                     INTEGER PRIMARY KEY AUTOINCREMENT,
    wave_id                INTEGER NOT NULL,
    enemy_id               INTEGER NOT NULL,
    quantity               INTEGER NOT NULL CHECK (quantity > 0),
    spawn_interval_seconds REAL    NOT NULL CHECK (spawn_interval_seconds >= 0),
    FOREIGN KEY (wave_id)  REFERENCES wave_def(id) ON DELETE CASCADE,
    FOREIGN KEY (enemy_id) REFERENCES enemy_def(id)
);

-- ============================================================================
-- 二、业务数据表（5 张）
-- ============================================================================

CREATE TABLE IF NOT EXISTS match_record (
    id                 INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id            INTEGER NOT NULL,
    level_id           INTEGER NOT NULL,
    seed               INTEGER NOT NULL,
    mode               TEXT    NOT NULL,
    victory            INTEGER NOT NULL CHECK (victory IN (0, 1)),
    ending_branch      TEXT    NOT NULL,
    score              INTEGER NOT NULL,
    remaining_beacon   INTEGER NOT NULL,
    final_ash_mark     INTEGER NOT NULL CHECK (final_ash_mark BETWEEN 0 AND 100),
    duration_seconds   REAL    NOT NULL CHECK (duration_seconds >= 0),
    started_at         TEXT    NOT NULL DEFAULT (datetime('now', 'localtime')),
    FOREIGN KEY (user_id)  REFERENCES sys_user(id),
    FOREIGN KEY (level_id) REFERENCES level_def(id)
);

CREATE TABLE IF NOT EXISTS match_card_stat (
    match_id   INTEGER NOT NULL,
    card_id    INTEGER NOT NULL,
    drawn      INTEGER NOT NULL DEFAULT 0,
    cast_count INTEGER NOT NULL DEFAULT 0,
    merged     INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (match_id, card_id),
    FOREIGN KEY (match_id) REFERENCES match_record(id) ON DELETE CASCADE,
    FOREIGN KEY (card_id)  REFERENCES card_def(id)
);

CREATE TABLE IF NOT EXISTS match_enemy_stat (
    match_id    INTEGER NOT NULL,
    enemy_id    INTEGER NOT NULL,
    killed      INTEGER NOT NULL DEFAULT 0,
    leaked      INTEGER NOT NULL DEFAULT 0,
    melee_kills INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (match_id, enemy_id),
    FOREIGN KEY (match_id) REFERENCES match_record(id) ON DELETE CASCADE,
    FOREIGN KEY (enemy_id) REFERENCES enemy_def(id)
);

CREATE TABLE IF NOT EXISTS replay (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    match_id     INTEGER NOT NULL UNIQUE,
    file_path    TEXT    NOT NULL,
    game_version TEXT    NOT NULL,
    created_at   TEXT    NOT NULL DEFAULT (datetime('now', 'localtime')),
    FOREIGN KEY (match_id) REFERENCES match_record(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS operation_log (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id    INTEGER NOT NULL,
    action     TEXT    NOT NULL,
    table_name TEXT    NOT NULL,
    row_id     TEXT    NOT NULL,
    old_value  TEXT,
    new_value  TEXT,
    created_at TEXT    NOT NULL DEFAULT (datetime('now', 'localtime')),
    FOREIGN KEY (user_id) REFERENCES sys_user(id)
);

CREATE INDEX IF NOT EXISTS idx_match_record_user   ON match_record(user_id, started_at);
CREATE INDEX IF NOT EXISTS idx_wave_def_level      ON wave_def(level_id, seq);
CREATE INDEX IF NOT EXISTS idx_operation_log_time  ON operation_log(created_at DESC);
