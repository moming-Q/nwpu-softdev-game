package com.nwpu.dome.api;

/**
 * 逻辑资源键名（美术贴图与音效全部通过 Key 寻址，不硬编码文件路径）。
 * 缺失对应资源文件时，AssetManager 自动回退到清晰的高对比度矢量剪影占位，
 * 后期放入 Nano Banana 3 / Flow Music 产出的正式资产即可自动生效。
 */
public final class AssetKeys {

    private AssetKeys() {
    }

    // 场景背景分层
    public static final String BG_ASH_PLAIN_SKY = "bg/ash_plain_sky.png";
    public static final String BG_ASH_PLAIN_MID = "bg/ash_plain_mid.png";
    public static final String BG_ASH_PLAIN_GROUND = "bg/ash_plain_ground.png";

    // 角色与设施
    public static final String CHAR_UPPER_CAPTAIN = "sprites/pioneer_07_upper.png";
    public static final String CHAR_LOWER_VANGUARD = "sprites/pioneer_vanguard_lower.png";
    public static final String PROP_BEACON_TOWER = "sprites/beacon_tower.png";

    // 落灰原 4 怪 + Boss 潮喉
    public static final String ENEMY_ASH_MITE = "sprites/enemy_ash_mite.png";
    public static final String ENEMY_FLASH_MOTH = "sprites/enemy_flash_moth.png";
    public static final String ENEMY_SPORE_RAT = "sprites/enemy_spore_rat.png";
    public static final String ENEMY_RUST_HOUND = "sprites/enemy_rust_hound.png";
    public static final String BOSS_TIDE_THROAT = "sprites/boss_tide_throat.png";

    // 音效与配乐（Flow Music WAV / jsfxr 音效）
    public static final String BGM_UNDERGROUND_MENU = "audio/bgm_underground_menu.wav";
    public static final String BGM_ASH_PLAIN_BATTLE = "audio/bgm_ash_plain_battle.wav";
    public static final String BGM_BOSS_TIDE_THROAT = "audio/bgm_boss_tide_throat.wav";
    public static final String SFX_CARD_DRAW = "audio/sfx_card_draw.wav";
    public static final String SFX_CARD_MERGE = "audio/sfx_card_merge.wav";
    public static final String SFX_MELEE_SLASH = "audio/sfx_melee_slash.wav";
    public static final String SFX_BREAK_STRIKE = "audio/sfx_break_strike.wav";
    public static final String SFX_SONIC_INTERRUPT = "audio/sfx_sonic_interrupt.wav";
}
