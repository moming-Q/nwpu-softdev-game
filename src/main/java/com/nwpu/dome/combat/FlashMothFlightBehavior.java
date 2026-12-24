
package com.nwpu.dome.combat;

import java.util.Objects;

/**
 * 闪蛾飞行行为。
 *
 * 负责让处于飞行状态的闪蛾朝指定目标移动。
 * 落地、眩晕、死亡状态下不会移动。
 *
 * 移动速度直接使用 EnemyDef 中配置的速度，
 * 不在此处额外定义平衡参数。
 */
public final class FlashMothFlightBehavior {

    /**
     * 飞行移动结果。
     */
    public record Movement(double dx, double dy) {

        public Movement {
            if (!Double.isFinite(dx) || !Double.isFinite(dy)) {
                throw new IllegalArgumentException(
                        "移动结果必须是有限数值"
                );
            }
        }
    }

    /**
     * 计算闪蛾朝目标移动的位移。
     *
     * @param moth 闪蛾实体
     * @param targetX 目标横坐标
     * @param targetY 目标纵坐标
     * @param deltaSeconds 帧时间
     * @return 本次移动位移
     */
    public Movement calculate(
            EnemyEntity moth,
            double targetX,
            double targetY,
            double deltaSeconds
    ) {
        Objects.requireNonNull(moth, "moth must not be null");

        validateFinite(targetX, "targetX");
        validateFinite(targetY, "targetY");

        if (!Double.isFinite(deltaSeconds) || deltaSeconds < 0.0) {
            throw new IllegalArgumentException(
                    "deltaSeconds must be finite and non-negative"
            );
        }

        // 只处理闪蛾。
        if (moth.getEnemyDefId() != 2
                || !"AIR_FLASH".equals(moth.getBehavior())) {
            return new Movement(0.0, 0.0);
        }

        // 死亡、落地、眩晕或零帧时间时不移动。
        if (!moth.isAlive()
                || !moth.isAirborne()
                || moth.isStunned()
                || deltaSeconds == 0.0) {
            return new Movement(0.0, 0.0);
        }

        double directionX = targetX - moth.getX();
        double directionY = targetY - moth.getY();

        double distance = Math.hypot(directionX, directionY);

        // 已经抵达目标，不再移动。
        if (distance <= 1e-9) {
            return new Movement(0.0, 0.0);
        }

        // 使用敌人配置速度，并限制单帧位移不超过目标距离。
        double travelDistance = Math.min(
                moth.getSpeed() * deltaSeconds,
                distance
        );

        double dx = directionX / distance * travelDistance;
        double dy = directionY / distance * travelDistance;

        return new Movement(dx, dy);
    }

    /**
     * 计算并应用一次飞行移动。
     */
    public Movement moveToward(
            EnemyEntity moth,
            double targetX,
            double targetY,
            double deltaSeconds
    ) {
        Movement movement = calculate(
                moth,
                targetX,
                targetY,
                deltaSeconds
        );

        moth.move(movement.dx(), movement.dy());

        return movement;
    }

    private static void validateFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(
                    name + " must be finite"
            );
        }
    }
}
