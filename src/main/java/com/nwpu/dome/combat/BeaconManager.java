package com.nwpu.dome.combat;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.ConfigRepository.LevelDef;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.WorldView;
import com.nwpu.dome.engine.BattleWorld;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 前哨信标攻防与结算判定管理器（M3）。
 *
 * <p>职责：
 * <ul>
 *     <li>从 {@link ConfigRepository.LevelDef#beaconHp()} 读取初始与最大血量；</li>
 *     <li>跟踪抵达防线 {@code x <= 240} 的敌人并按固定周期 {@value #SIEGE_ATTACK_INTERVAL}s 结算攻城伤害
 *         （带盾锈犬攻城伤害翻倍，眩晕与自爆状态跳过）；</li>
 *     <li>尊重 {@code world.isBeaconInvincible()}（通过 {@link BattleWorld}）与本地 {@link #setInvincible(boolean)} 无敌开关；</li>
 *     <li>扣血发布 {@link GameEvent.BeaconDamaged}，血量归零时判定战败。</li>
 * </ul>
 * </p>
 */
public final class BeaconManager {

    public static final double BEACON_X = 132.0;
    public static final double BEACON_Y = 460.0;
    public static final double DEFENSE_LINE_X = 192.0;
    public static final double SIEGE_ATTACK_INTERVAL = 1.40;
    public static final int SHIELDED_HOUND_SIEGE_MULTIPLIER = 2;
    public static final double HIT_WARNING_DURATION = 0.45;
    public static final double PROJECTILE_SHIELD_REGEN_SECONDS = 10.0;
    public static final double SHIELD_RIPPLE_DURATION = 0.45;
    private static final int DEFAULT_BEACON_HP = 100;

    private final EventBus eventBus;
    private int maxHp;
    private int hp;
    private boolean invincible;
    private boolean projectileShieldEnabled;
    private boolean projectileShieldReady;
    private double projectileShieldCooldown;
    private double shieldRippleRemaining;
    private double hitWarningRemaining;
    private int totalDamageTaken;
    private int blockedHitsWhenInvincible;

    private final Map<Integer, Double> enemySiegeCooldowns = new HashMap<>();

    public BeaconManager(EventBus eventBus, ConfigRepository configRepository, int levelId) {
        this(eventBus, resolveBeaconHp(configRepository, levelId));
    }

    public BeaconManager(EventBus eventBus, int maxHp) {
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus must not be null");
        if (maxHp <= 0) {
            throw new IllegalArgumentException("信标最大血量必须大于 0");
        }
        this.maxHp = maxHp;
        this.hp = maxHp;
    }

    private static int resolveBeaconHp(ConfigRepository configRepository, int levelId) {
        Objects.requireNonNull(configRepository, "configRepository must not be null");
        List<LevelDef> levels = configRepository.loadLevels();
        if (levels == null || levels.isEmpty()) {
            return DEFAULT_BEACON_HP;
        }
        for (LevelDef level : levels) {
            if (level != null && level.id() == levelId) {
                return Math.max(1, level.beaconHp());
            }
        }
        return Math.max(1, levels.getFirst().beaconHp());
    }

    /**
     * 对信标施加一次伤害并发布 {@link GameEvent.BeaconDamaged}。
     * 若无敌开关开启则拦截伤害并返回 0。
     */
    public int applyDamage(int amount, WorldView world) {
        if (amount < 0) {
            throw new IllegalArgumentException("信标伤害不能为负数");
        }
        if (amount == 0 || hp <= 0) {
            return 0;
        }
        if (isEffectivelyInvincible(world)) {
            blockedHitsWhenInvincible++;
            return 0;
        }
        int actual = Math.min(hp, amount);
        hp -= actual;
        totalDamageTaken += actual;
        hitWarningRemaining = HIT_WARNING_DURATION;
        eventBus.publish(new GameEvent.BeaconDamaged(actual, hp));
        return actual;
    }

    /**
     * 恢复信标生命值（钳制不超过 {@link #getMaxHp()}），返回实际恢复量。
     */
    public int heal(int amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("信标治疗量不能为负数");
        }
        if (amount == 0 || hp <= 0) {
            return 0;
        }
        int nextHp = Math.min(maxHp, hp + amount);
        int healed = nextHp - hp;
        hp = nextHp;
        return healed;
    }

    /** 按倍率缩放信标最大生命值并同步抬升当前血量（用于纯策略模式 1.35x 补强，绝不污染双层同控）。 */
    public void scaleMaxHp(double multiplier) {
        if (!Double.isFinite(multiplier) || multiplier <= 0.0) {
            return;
        }
        int nextMax = Math.max(1, (int) Math.round(this.maxHp * multiplier));
        int delta = nextMax - this.maxHp;
        this.maxHp = nextMax;
        if (delta > 0) {
            this.hp = Math.min(this.maxHp, this.hp + delta);
        } else {
            this.hp = Math.min(this.maxHp, this.hp);
        }
    }

    /**
     * 更新全部抵达防线敌人的周期攻城伤害。
     *
     * @param dt                 步长（秒）
     * @param sortedAliveEnemies 已按 ID 升序排列的存活敌人列表
     * @param world              只读世界视图（用于检查 {@link BattleWorld#isBeaconInvincible()}）
     * @return 本帧实际对信标造成的总伤害
     */
    public int updateSiege(double dt, List<EnemyEntity> sortedAliveEnemies, WorldView world) {
        if (!Double.isFinite(dt) || dt < 0.0) {
            throw new IllegalArgumentException("dt must be finite and non-negative");
        }
        hitWarningRemaining = Math.max(0.0, hitWarningRemaining - dt);
        shieldRippleRemaining = Math.max(0.0, shieldRippleRemaining - dt);
        if (projectileShieldEnabled && !projectileShieldReady) {
            projectileShieldCooldown = Math.max(0.0, projectileShieldCooldown - dt);
            if (projectileShieldCooldown <= 1e-9) {
                projectileShieldCooldown = 0.0;
                projectileShieldReady = true;
            }
        }

        if (sortedAliveEnemies == null || sortedAliveEnemies.isEmpty()) {
            enemySiegeCooldowns.clear();
            return 0;
        }

        Set<Integer> aliveIds = new HashSet<>(sortedAliveEnemies.size());
        int totalDealt = 0;

        for (EnemyEntity enemy : sortedAliveEnemies) {
            if (enemy == null || !enemy.isAlive()) {
                continue;
            }
            aliveIds.add(enemy.getId());

            // 孢鼠自爆由 RushExplodeBehavior 一次性结算；眩晕敌人不能攻城
            if (enemy.getState() == EnemyState.EXPLODING) {
                enemySiegeCooldowns.remove(enemy.getId());
                continue;
            }
            double contactEdgeX = DEFENSE_LINE_X + WaveSpawner.radiusFor(enemy.getEnemyDefId()) + 2.0;
            if (enemy.getX() > contactEdgeX) {
                // 被击退离开防线后重置攻城冷却
                enemySiegeCooldowns.remove(enemy.getId());
                continue;
            }
            if (enemy.isStunned()) {
                continue;
            }

            Double cooldown = enemySiegeCooldowns.get(enemy.getId());
            if (cooldown == null) {
                // 首次抵达防线立刻攻城一次
                totalDealt += dealEnemySiegeHit(enemy, world);
                enemySiegeCooldowns.put(enemy.getId(), SIEGE_ATTACK_INTERVAL);
                continue;
            }

            double nextCooldown = cooldown - dt;
            if (nextCooldown <= 1e-9) {
                totalDealt += dealEnemySiegeHit(enemy, world);
                enemySiegeCooldowns.put(enemy.getId(), SIEGE_ATTACK_INTERVAL);
            } else {
                enemySiegeCooldowns.put(enemy.getId(), nextCooldown);
            }
        }

        enemySiegeCooldowns.keySet().retainAll(aliveIds);
        return totalDealt;
    }

    private int dealEnemySiegeHit(EnemyEntity enemy, WorldView world) {
        int base = Math.max(0, enemy.getDamage());
        if (RustHoundArmorBehavior.isRustHound(enemy) && enemy.isShielded()) {
            base *= SHIELDED_HOUND_SIEGE_MULTIPLIER;
        }
        return applyDamage(base, world);
    }

    private boolean isEffectivelyInvincible(WorldView world) {
        return invincible || (world instanceof BattleWorld bw && bw.isBeaconInvincible());
    }

    public void clearEnemyCooldown(int enemyId) {
        enemySiegeCooldowns.remove(enemyId);
    }

    public int getHp() {
        return hp;
    }

    public int getMaxHp() {
        return maxHp;
    }

    public boolean isDefeated() {
        return hp <= 0;
    }

    public boolean isInvincible() {
        return invincible;
    }

    public void setInvincible(boolean invincible) {
        this.invincible = invincible;
    }

    /** 开启/关闭信标每 10s 自动恢复 1 层的被动防流弹护盾（Opt-in，保障旧单测零回归）。 */
    public void enableProjectileShield(boolean enabled) {
        this.projectileShieldEnabled = enabled;
        this.projectileShieldReady = enabled;
        this.projectileShieldCooldown = 0.0;
        this.shieldRippleRemaining = 0.0;
    }

    /** 尝试用被动防流弹护盾吸收 1 发敌方弹幕；成功拦截返回 {@code true}。 */
    public boolean tryAbsorbProjectile() {
        if (!projectileShieldEnabled || !projectileShieldReady || hp <= 0) {
            return false;
        }
        projectileShieldReady = false;
        projectileShieldCooldown = PROJECTILE_SHIELD_REGEN_SECONDS;
        shieldRippleRemaining = SHIELD_RIPPLE_DURATION;
        return true;
    }

    public boolean isProjectileShieldEnabled() {
        return projectileShieldEnabled;
    }

    public boolean hasProjectileShield() {
        return projectileShieldEnabled && projectileShieldReady;
    }

    public double getProjectileShieldCooldown() {
        return projectileShieldCooldown;
    }

    public double getShieldRippleRemaining() {
        return shieldRippleRemaining;
    }

    public double getHitWarningRemaining() {
        return hitWarningRemaining;
    }

    public int getTotalDamageTaken() {
        return totalDamageTaken;
    }

    public int getBlockedHitsWhenInvincible() {
        return blockedHitsWhenInvincible;
    }
}
