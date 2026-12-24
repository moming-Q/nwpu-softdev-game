
package com.nwpu.dome.combat;

import java.util.List;
import java.util.Objects;

/**
 * 灰螨群聚移动行为。
 *
 * 使用聚合、分离和目标趋近三个方向计算移动结果。
 * 本类只负责计算和执行移动，不负责创建敌人或结算伤害。
 */
public final class SwarmMovementBehavior {

    /**
     * 移动计算结果。
     */
    public record Movement(double dx, double dy) {

        public Movement {
            if (!Double.isFinite(dx) || !Double.isFinite(dy)) {
                throw new IllegalArgumentException("移动结果必须是有限数值");
            }
        }
    }

    /**
     * 计算灰螨的群聚移动方向。
     *
     * @param self 当前灰螨
     * @param nearbyEnemies 附近敌人
     * @param targetX 目标横坐标
     * @param targetY 目标纵坐标
     * @param deltaSeconds 帧时间
     * @param cohesionWeight 聚合权重
     * @param separationWeight 分离权重
     * @param targetWeight 目标趋近权重
     * @param separationDistance 分离距离
     * @return 本次移动的位移
     */
    public Movement calculate(
            EnemyEntity self,
            List<EnemyEntity> nearbyEnemies,
            double targetX,
            double targetY,
            double deltaSeconds,
            double cohesionWeight,
            double separationWeight,
            double targetWeight,
            double separationDistance
    ) {
        Objects.requireNonNull(self, "self must not be null");
        Objects.requireNonNull(nearbyEnemies, "nearbyEnemies must not be null");

        validateFinite(targetX, "targetX");
        validateFinite(targetY, "targetY");
        validateNonNegative(deltaSeconds, "deltaSeconds");
        validateNonNegative(cohesionWeight, "cohesionWeight");
        validateNonNegative(separationWeight, "separationWeight");
        validateNonNegative(targetWeight, "targetWeight");
        validateNonNegative(separationDistance, "separationDistance");

        if (!self.isAlive() || deltaSeconds == 0.0) {
            return new Movement(0.0, 0.0);
        }

        double centerX = 0.0;
        double centerY = 0.0;
        double separationX = 0.0;
        double separationY = 0.0;
        int neighborCount = 0;

        for (EnemyEntity other : nearbyEnemies) {
            if (other == null || other == self || !other.isAlive()) {
                continue;
            }

            if (other.getEnemyDefId() != self.getEnemyDefId()) {
                continue;
            }

            double offsetX = other.getX() - self.getX();
            double offsetY = other.getY() - self.getY();
            double distanceSquared = offsetX * offsetX + offsetY * offsetY;

            centerX += other.getX();
            centerY += other.getY();
            neighborCount++;

            if (separationDistance > 0.0
                    && distanceSquared > 1e-12
                    && distanceSquared < separationDistance * separationDistance) {

                double distance = Math.sqrt(distanceSquared);
                double strength = (separationDistance - distance)
                        / (separationDistance * distance);

                separationX -= offsetX * strength;
                separationY -= offsetY * strength;
            }
        }

        double cohesionX = 0.0;
        double cohesionY = 0.0;

        if (neighborCount > 0) {
            cohesionX = centerX / neighborCount - self.getX();
            cohesionY = centerY / neighborCount - self.getY();
        }

        double targetXDirection = targetX - self.getX();
        double targetYDirection = targetY - self.getY();

        double directionX =
                cohesionX * cohesionWeight
                        + separationX * separationWeight
                        + targetXDirection * targetWeight;

        double directionY =
                cohesionY * cohesionWeight
                        + separationY * separationWeight
                        + targetYDirection * targetWeight;

        double length = Math.hypot(directionX, directionY);

        if (length <= 1e-9) {
            return new Movement(0.0, 0.0);
        }

        double speed = self.getSpeed();

        double dx = directionX / length * speed * deltaSeconds;
        double dy = directionY / length * speed * deltaSeconds;

        return new Movement(dx, dy);
    }

    /**
     * 计算并应用一次群聚移动。
     */
    public Movement move(
            EnemyEntity self,
            List<EnemyEntity> nearbyEnemies,
            double targetX,
            double targetY,
            double deltaSeconds,
            double cohesionWeight,
            double separationWeight,
            double targetWeight,
            double separationDistance
    ) {
        Movement movement = calculate(
                self,
                nearbyEnemies,
                targetX,
                targetY,
                deltaSeconds,
                cohesionWeight,
                separationWeight,
                targetWeight,
                separationDistance
        );

        self.move(movement.dx(), movement.dy());
        return movement;
    }

    private static void validateFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
    }

    private static void validateNonNegative(double value, String name) {
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException(
                    name + " must be finite and non-negative"
            );
        }
    }
}
