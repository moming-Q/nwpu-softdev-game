
package com.nwpu.dome.combat;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 普通敌人的状态管理器。
 *
 * 负责：
 * 1. 管理敌人的行为状态转换。
 * 2. 管理闪蛾被击落后的落地时间。
 * 3. 管理锈犬护盾破除后的状态。
 *
 * 不负责：
 * 1. 敌人血量结算。
 * 2. 波次生成。
 * 3. 信标伤害结算。
 * 4. Boss阶段控制。
 */
public final class EnemyStateMachine {

    /** 闪蛾被击落后的落地时间，单位：秒。 */
    private static final double FLASH_MOTH_GROUNDED_SECONDS = 3.0;

    /** 每只敌人的剩余落地时间。 */
    private final Map<Integer, Double> groundedTimers = new HashMap<>();

    /**
     * 初始化敌人出生状态。
     */
    public void onSpawn(EnemyEntity enemy) {
        Objects.requireNonNull(enemy, "enemy must not be null");

        if (!enemy.isAlive()) {
            return;
        }

        if (enemy.isAirborne()) {
            enemy.setState(EnemyState.AIRBORNE);
        } else if (enemy.isShielded()) {
            enemy.setState(EnemyState.SHIELDED);
        } else {
            enemy.setState(EnemyState.APPROACHING);
        }
    }

    /**
     * 进入接近目标状态。
     */
    public void approach(EnemyEntity enemy) {
        transition(enemy, EnemyState.APPROACHING);
    }

    /**
     * 进入攻击前摇状态。
     */
    public void beginWindup(EnemyEntity enemy) {
        transition(enemy, EnemyState.WINDUP);
    }

    /**
     * 进入攻击状态。
     */
    public void beginAttack(EnemyEntity enemy) {
        transition(enemy, EnemyState.ATTACKING);
    }

    /**
     * 闪蛾被气浪或上层攻击击落。
     * 落地期间不能继续保持飞行状态。
     */
    public void knockDown(EnemyEntity enemy) {
        Objects.requireNonNull(enemy, "enemy must not be null");

        if (!enemy.isAlive() || !enemy.isAirborne()) {
            return;
        }

        enemy.setAirborne(false);
        enemy.setState(EnemyState.GROUNDED);
        groundedTimers.put(
                enemy.getId(),
                FLASH_MOTH_GROUNDED_SECONDS
        );
    }

    /**
     * 锈犬护盾被破除。
     */
    public void breakArmor(EnemyEntity enemy) {
        Objects.requireNonNull(enemy, "enemy must not be null");

        if (!enemy.isAlive() || !enemy.isShielded()) {
            return;
        }

        enemy.setShielded(false);
        enemy.setState(EnemyState.ARMOR_BROKEN);
    }

    /**
     * 孢鼠进入自爆状态。
     */
    public void beginExplosion(EnemyEntity enemy) {
        transition(enemy, EnemyState.EXPLODING);
    }

    /**
     * 更新敌人的状态计时。
     *
     * 注意：这里只更新状态机自身管理的落地计时，
     * 眩晕和减速计时仍由 EnemyEntity 管理。
     */
    public void update(EnemyEntity enemy, double deltaSeconds) {
        Objects.requireNonNull(enemy, "enemy must not be null");

        if (!Double.isFinite(deltaSeconds) || deltaSeconds < 0.0) {
            throw new IllegalArgumentException(
                    "deltaSeconds must be finite and non-negative"
            );
        }

        if (!enemy.isAlive()) {
            groundedTimers.remove(enemy.getId());
            return;
        }

        Double remaining = groundedTimers.get(enemy.getId());
        if (remaining == null) {
            return;
        }

        double nextRemaining = remaining - deltaSeconds;

        if (nextRemaining <= 1e-9) {
            groundedTimers.remove(enemy.getId());
            enemy.setAirborne(true);
            enemy.setState(EnemyState.AIRBORNE);
        } else {
            groundedTimers.put(enemy.getId(), nextRemaining);
        }
    }

    /**
     * 清理指定敌人的状态机数据。
     */
    public void remove(EnemyEntity enemy) {
        Objects.requireNonNull(enemy, "enemy must not be null");
        groundedTimers.remove(enemy.getId());
    }

    /**
     * 统一处理状态转换，避免修改已死亡敌人的状态。
     */
    private void transition(EnemyEntity enemy, EnemyState nextState) {
        Objects.requireNonNull(enemy, "enemy must not be null");
        Objects.requireNonNull(nextState, "nextState must not be null");

        if (!enemy.isAlive()) {
            return;
        }

        enemy.setState(nextState);
    }
}
