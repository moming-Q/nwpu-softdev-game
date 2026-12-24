
package com.nwpu.dome.combat;

import java.util.ArrayList;
import java.util.List;

/**
 * 灰螨死亡尘爆的纯表现模型。
 *
 * 只负责计算粒子位置和生命周期，不造成范围伤害。
 * 表现参数暂为调试值，后续可根据美术和组长意见调整。
 */
public final class DustExplosionEffect {

    private static final double DURATION_SECONDS = 0.55;
    private static final int PARTICLE_COUNT = 8;
    private static final double MAX_RADIUS = 36.0;

    private final double centerX;
    private final double centerY;

    private double elapsedSeconds;

    public record Particle(
            double x,
            double y,
            double radius,
            double opacity
    ) {
    }

    public DustExplosionEffect(double centerX, double centerY) {
        if (!Double.isFinite(centerX)
                || !Double.isFinite(centerY)) {
            throw new IllegalArgumentException(
                    "尘爆中心坐标必须是有限数值"
            );
        }

        this.centerX = centerX;
        this.centerY = centerY;
    }

    /**
     * 更新尘爆生命周期。
     */
    public void update(double dt) {
        if (!Double.isFinite(dt) || dt < 0.0) {
            throw new IllegalArgumentException(
                    "dt 必须是非负有限数值"
            );
        }

        elapsedSeconds = Math.min(
                DURATION_SECONDS,
                elapsedSeconds + dt
        );
    }

    /**
     * 返回当前表现进度，范围为 0 到 1。
     */
    public double getProgress() {
        return Math.min(
                1.0,
                elapsedSeconds / DURATION_SECONDS
        );
    }

    /**
     * 尘爆是否已经结束。
     */
    public boolean isFinished() {
        return elapsedSeconds >= DURATION_SECONDS;
    }

    /**
     * 计算当前帧的粒子位置。
     *
     * 使用固定角度分布，不使用随机数，
     * 保证相同输入下表现结果一致。
     */
    public List<Particle> getParticles() {
        double progress = getProgress();
        double easedProgress = 1.0 - (1.0 - progress)
                * (1.0 - progress);

        double distance = MAX_RADIUS * easedProgress;
        double opacity = 1.0 - progress;

        List<Particle> particles =
                new ArrayList<>(PARTICLE_COUNT);

        for (int i = 0; i < PARTICLE_COUNT; i++) {

            double angle = Math.PI * 2.0
                    * i / PARTICLE_COUNT;

            double x = centerX
                    + Math.cos(angle) * distance;

            double y = centerY
                    + Math.sin(angle) * distance;

            double radius = 2.0 + 2.0 * opacity;

            particles.add(
                    new Particle(
                            x,
                            y,
                            radius,
                            opacity
                    )
            );
        }

        return List.copyOf(particles);
    }

    public double getCenterX() {
        return centerX;
    }

    public double getCenterY() {
        return centerY;
    }
}
