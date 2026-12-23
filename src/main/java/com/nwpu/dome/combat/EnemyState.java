
package com.nwpu.dome.combat;

/**
 * 敌人行为状态。
 *
 * 元素控制效果（眩晕、减速等）独立管理，
 * 不与基础行为状态混用。
 */
public enum EnemyState {

    /** 刚生成，等待进入战场 */
    SPAWNING,

    /** 正常移动，接近目标 */
    APPROACHING,

    /** 正在准备攻击 */
    WINDUP,

    /** 正在执行攻击 */
    ATTACKING,

    /** 飞行中 */
    AIRBORNE,

    /** 被击落，处于地面状态 */
    GROUNDED,

    /** 自爆准备或爆炸过程 */
    EXPLODING,

    /** 护盾保护中 */
    SHIELDED,

    /** 护甲被破坏 */
    ARMOR_BROKEN,

    /** 死亡 */
    DEAD
}
