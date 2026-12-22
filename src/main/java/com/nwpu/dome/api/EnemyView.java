package com.nwpu.dome.api;

/**
 * 敌人只读快照（跨模块读取敌人坐标与状态，严禁直接暴露 M3 内部可变实体类）。
 */
public record EnemyView(
        int id,
        int enemyDefId,
        String name,
        double x,
        double y,
        double radius,
        int hp,
        int maxHp,
        boolean airborne,
        boolean shielded,
        int shieldHp,
        boolean stunned,
        boolean slowed,
        boolean boss,
        int bossPhase
) {
    public boolean isControlled() {
        return stunned || slowed;
    }
}
