package com.nwpu.dome.combat;

import java.util.Objects;

/**
 * M3 孢鼠冲锋、自爆触发与爆炸范围判定。
 * 数值均为临时平衡参数，等待组长确认。
 */
public final class RushExplodeBehavior {

    private static final int RAT_DEF_ID = 3;
    private static final String RUSH_EXPLODE = "RUSH_EXPLODE";

    /** 临时冲锋触发半径，单位：像素。 */
    public static final double TEMP_TRIGGER_RADIUS = 32.0;

    /** 临时爆炸伤害半径，单位：像素。 */
    public static final double TEMP_EXPLOSION_RADIUS = 72.0;

    /** 临时自爆引信时间，单位：秒。 */
    public static final double TEMP_FUSE_SECONDS = 0.35;

    public record Movement(double dx, double dy, boolean shouldExplode) {
        public Movement {
            if (!Double.isFinite(dx) || !Double.isFinite(dy)) {
                throw new IllegalArgumentException("移动结果必须是有限数值");
            }
        }
    }

    /** 计算孢鼠朝信标移动的单帧位移。 */
    public Movement calculate(
            EnemyEntity rat,
            double targetX,
            double targetY,
            double deltaSeconds
    ) {
        Objects.requireNonNull(rat, "rat must not be null");
        validateFinite(targetX, "targetX");
        validateFinite(targetY, "targetY");

        if (!Double.isFinite(deltaSeconds) || deltaSeconds < 0.0) {
            throw new IllegalArgumentException(
                    "deltaSeconds must be finite and non-negative"
            );
        }

        if (rat.getEnemyDefId() != RAT_DEF_ID
                || !RUSH_EXPLODE.equals(rat.getBehavior())) {
            return new Movement(0.0, 0.0, false);
        }

        if (!rat.isAlive()
                || rat.getState() == EnemyState.EXPLODING
                || rat.isStunned()
                || deltaSeconds == 0.0) {
            return new Movement(0.0, 0.0, false);
        }

        double directionX = targetX - rat.getX();
        double directionY = targetY - rat.getY();
        double distance = Math.hypot(directionX, directionY);

        if (distance <= TEMP_TRIGGER_RADIUS) {
            return new Movement(0.0, 0.0, true);
        }

        double travelDistance = Math.min(
                rat.getSpeed() * deltaSeconds,
                distance - TEMP_TRIGGER_RADIUS
        );

        double dx = directionX / distance * travelDistance;
        double dy = directionY / distance * travelDistance;
        return new Movement(dx, dy, false);
    }

    /** 计算并应用单帧冲锋位移。 */
    public Movement moveToward(
            EnemyEntity rat,
            double targetX,
            double targetY,
            double deltaSeconds
    ) {
        Movement movement = calculate(rat, targetX, targetY, deltaSeconds);
        rat.move(movement.dx(), movement.dy());
        return movement;
    }

    /** 判断圆形爆炸范围是否命中一个点目标。 */
    public boolean isWithinExplosionRadius(
            double explosionX,
            double explosionY,
            double targetX,
            double targetY
    ) {
        validateFinite(explosionX, "explosionX");
        validateFinite(explosionY, "explosionY");
        validateFinite(targetX, "targetX");
        validateFinite(targetY, "targetY");
        return Math.hypot(targetX - explosionX, targetY - explosionY)
                <= TEMP_EXPLOSION_RADIUS;
    }

    private static void validateFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
    }
}
