package com.nwpu.dome.strategy;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.ConfigRepository.WeaponDef;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.WorldView;

import java.util.Objects;

/**
 * M2 上层前哨信标自动普攻。
 *
 * <p>每 {@code cooldownSeconds}（默认 0.8 秒）攻击距信标最近且处于射程内的敌人。
 * 攻击只发布 {@link GameEvent.DamageRequest}，由 M3 统一扣除敌人生命。</p>
 */
public final class UpperAutoTurret {

    private static final double DEFAULT_BEACON_X = 78.0;
    private static final double DEFAULT_BEACON_Y = 410.0;
    private static final int DEFAULT_DAMAGE = 18;
    private static final double DEFAULT_RANGE = 960.0;
    private static final double DEFAULT_COOLDOWN_SECONDS = 0.8;

    private final EventBus eventBus;
    private final int damage;
    private final double attackRange;
    private final double cooldownSeconds;
    private final Element element;
    private final double beaconX;
    private final double beaconY;

    private double cooldownRemaining;

    public UpperAutoTurret(EventBus eventBus, ConfigRepository config) {
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus 不能为空");
        Objects.requireNonNull(config, "config 不能为空");

        WeaponDef weapon = config.loadWeapons().stream()
                .filter(def -> def.id() == 1)
                .findFirst()
                .orElse(null);

        this.damage = weapon == null ? DEFAULT_DAMAGE : Math.max(0, weapon.damage());
        this.attackRange = weapon == null
                ? DEFAULT_RANGE
                : Math.max(1.0, weapon.attackRange());
        this.cooldownSeconds = weapon == null
                ? DEFAULT_COOLDOWN_SECONDS
                : Math.max(0.05, weapon.cooldownSeconds());
        this.element = StrategyConfig.elementValue(config, "beacon.element", Element.PURIFY_HEAT);
        this.beaconX = StrategyConfig.doubleValue(config, "beacon.x", DEFAULT_BEACON_X);
        this.beaconY = StrategyConfig.doubleValue(config, "beacon.y", DEFAULT_BEACON_Y);
    }

    public void update(double dt, WorldView world) {
        cooldownRemaining = Math.max(0.0, cooldownRemaining - Math.max(0.0, dt));
        if (cooldownRemaining > 0.0) {
            return;
        }
        EnemyView target = nearestTargetInRange(world);
        if (target == null) {
            return;
        }
        eventBus.publish(new GameEvent.DamageRequest(target.id(), damage, element, false));
        cooldownRemaining = cooldownSeconds;
    }

    private EnemyView nearestTargetInRange(WorldView world) {
        if (world == null || world.enemies() == null) {
            return null;
        }
        EnemyView best = null;
        double bestDistanceSquared = Double.POSITIVE_INFINITY;
        double maxDistanceSquared = attackRange * attackRange;
        for (EnemyView enemy : world.enemies()) {
            if (enemy == null || enemy.hp() <= 0) {
                continue;
            }
            double dx = enemy.x() - beaconX;
            double dy = enemy.y() - beaconY;
            double distanceSquared = dx * dx + dy * dy;
            if (distanceSquared > maxDistanceSquared) {
                continue;
            }
            if (best == null
                    || distanceSquared < bestDistanceSquared
                    || (distanceSquared == bestDistanceSquared && enemy.id() < best.id())) {
                best = enemy;
                bestDistanceSquared = distanceSquared;
            }
        }
        return best;
    }

    public int damage() {
        return damage;
    }

    public double attackRange() {
        return attackRange;
    }

    public double cooldownSeconds() {
        return cooldownSeconds;
    }

    public double cooldownRemaining() {
        return cooldownRemaining;
    }
}
