package com.nwpu.dome.api;

/**
 * 下层近战先锋只读快照。
 * 当处于 GameMode.UPPER_ONLY 单上层模式时，active 为 false。
 */
public record PlayerView(
        boolean active,
        double x,
        double y,
        int facing,
        int hp,
        int maxHp,
        boolean downed,
        Element enchant,
        double enchantRemainingSeconds
) {
    public static PlayerView inactive() {
        return new PlayerView(false, 0, 0, 1, 0, 0, false, null, 0);
    }
}
