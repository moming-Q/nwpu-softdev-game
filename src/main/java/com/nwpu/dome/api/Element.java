package com.nwpu.dome.api;

/**
 * 四类战术职能元素（同时服务上层策略卡牌效果与下层武器附魔）。
 * 冻结契约：增删枚举需由 M1（组长）统一协调。
 */
public enum Element {
    /** 高热净化：高爆发 + 灼烧，清除孢子云 */
    PURIFY_HEAT,
    /** 孢子减速：范围减速 + 持续侵蚀 */
    SPORE_SLOW,
    /** 声波眩晕：眩晕控制，可打断 Boss《潮喉》关键技能并触发“破绽” */
    SONIC_STUN,
    /** 气浪击退：大范围击退聚怪，强制击落飞行单位 */
    GALE_KNOCKBACK
}
