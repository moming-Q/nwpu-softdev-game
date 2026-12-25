
package com.nwpu.dome.combat;

import com.nwpu.dome.api.ConfigRepository;

import java.util.Objects;

/**
 * 战场中的敌人实例。
 *
 * EnemyDef 保存静态配置，EnemyEntity 保存运行时数据。
 * 每个实例拥有独立的生命值、位置和行为状态。
 */
public final class EnemyEntity {

    private final int id;
    private final ConfigRepository.EnemyDef definition;

    private double x;
    private double y;

    private int hp;
    private EnemyState state;

    private boolean airborne;
    private boolean shielded;

    /** 声波眩晕剩余时间，单位：秒 */
    private double stunRemaining;

    /** 孢子减速剩余时间，单位：秒 */
    private double slowRemaining;

    /** 独立受击硬直剩余时间（不污染眩晕状态），单位：秒 */
    private double hitStaggerRemaining;

    // 进阶实战/精英怪运行时数值覆盖（未覆盖时回退 definition.*）
    private String nameOverride;
    private int maxHpOverride = -1;
    private int damageOverride = -1;
    private int blueDustRewardOverride = -1;
    private int scoreRewardOverride = -1;

    public EnemyEntity(
            int id,
            ConfigRepository.EnemyDef definition,
            double x,
            double y
    ) {
        if (id <= 0) {
            throw new IllegalArgumentException("敌人实例 ID 必须大于 0");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("敌人坐标必须是有限数值");
        }

        this.id = id;
        this.definition = Objects.requireNonNull(definition, "敌人配置不能为空");

        if (definition.hp() <= 0) {
            throw new IllegalArgumentException("敌人基础生命值必须大于 0");
        }

        this.x = x;
        this.y = y;
        this.hp = definition.hp();
        this.state = EnemyState.SPAWNING;
        this.airborne = definition.airborne();
        this.shielded = definition.shielded();
    }

    public int getId() {
        return id;
    }

    public ConfigRepository.EnemyDef getDefinition() {
        return definition;
    }

    public int getEnemyDefId() {
        return definition.id();
    }

    public String getName() {
        return nameOverride != null ? nameOverride : definition.name();
    }

    public double getX() {
        return x;
    }

    public double getY() {
        return y;
    }

    public int getHp() {
        return hp;
    }

    public int getMaxHp() {
        return maxHpOverride > 0 ? maxHpOverride : definition.hp();
    }

    public double getSpeed() {
        return definition.speed();
    }

    public int getDamage() {
        return damageOverride > 0 ? damageOverride : definition.damage();
    }

    public int getBlueDustReward() {
        return blueDustRewardOverride >= 0 ? blueDustRewardOverride : definition.blueDustReward();
    }

    public int getScoreReward() {
        return scoreRewardOverride >= 0 ? scoreRewardOverride : definition.scoreReward();
    }

    /** 施加进阶模式或精英怪的运行时数值覆盖并重置当前血量。 */
    void applyRuntimeOverrides(String name, int maxHp, int damage, int dustReward, int scoreReward) {
        if (name != null && !name.isBlank()) {
            this.nameOverride = name;
        }
        if (maxHp > 0) {
            this.maxHpOverride = maxHp;
            this.hp = maxHp;
        }
        if (damage > 0) {
            this.damageOverride = damage;
        }
        if (dustReward >= 0) {
            this.blueDustRewardOverride = dustReward;
        }
        if (scoreReward >= 0) {
            this.scoreRewardOverride = scoreReward;
        }
    }

    void applyHitStagger(double seconds) {
        if (seconds > 0.0) {
            this.hitStaggerRemaining = Math.max(this.hitStaggerRemaining, seconds);
        }
    }

    void updateHitStagger(double dt) {
        if (dt > 0.0 && this.hitStaggerRemaining > 0.0) {
            this.hitStaggerRemaining = Math.max(0.0, this.hitStaggerRemaining - dt);
        }
    }

    boolean isHitStaggered() {
        return hitStaggerRemaining > 0.0;
    }

    double getHitStaggerRemaining() {
        return hitStaggerRemaining;
    }

    public String getBehavior() {
        return definition.behavior();
    }

    public EnemyState getState() {
        return state;
    }

    public boolean isAirborne() {
        return airborne;
    }

    public boolean isShielded() {
        return shielded;
    }

    public boolean isBoss() {
        return definition.boss();
    }

    public boolean isAlive() {
        return hp > 0 && state != EnemyState.DEAD;
    }

    public boolean isStunned() {
        return stunRemaining > 0.0;
    }

    public boolean isSlowed() {
        return slowRemaining > 0.0;
    }

    public double getStunRemaining() {
        return stunRemaining;
    }

    public double getSlowRemaining() {
        return slowRemaining;
    }

    public void setPosition(double x, double y) {
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("敌人坐标必须是有限数值");
        }
        this.x = x;
        this.y = y;
    }

    public void move(double dx, double dy) {
        if (!Double.isFinite(dx) || !Double.isFinite(dy)) {
            throw new IllegalArgumentException("移动距离必须是有限数值");
        }
        x += dx;
        y += dy;
    }

    /**
     * 设置行为状态。死亡状态不可被普通状态覆盖。
     */
    public void setState(EnemyState state) {
        Objects.requireNonNull(state, "敌人状态不能为空");

        if (this.state == EnemyState.DEAD) {
            return;
        }

        this.state = state;
    }

    public void setAirborne(boolean airborne) {
        this.airborne = airborne;
    }

    public void setShielded(boolean shielded) {
        this.shielded = shielded;
    }

    /**
     * 对敌人造成伤害，返回实际扣除的生命值。
     */
    public int takeDamage(int amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("伤害不能为负数");
        }

        if (!isAlive() || amount == 0) {
            return 0;
        }

        int actualDamage = Math.min(hp, amount);
        hp -= actualDamage;

        if (hp == 0) {
            state = EnemyState.DEAD;
            airborne = false;
        }

        return actualDamage;
    }

    public void applyStun(double seconds) {
        validateDuration(seconds);
        stunRemaining = Math.max(stunRemaining, seconds);
    }

    public void applySlow(double seconds) {
        validateDuration(seconds);
        slowRemaining = Math.max(slowRemaining, seconds);
    }

    /**
     * 更新控制效果计时器。
     */
    public void updateControlTimers(double dt) {
        validateDuration(dt);

        stunRemaining = Math.max(0.0, stunRemaining - dt);
        slowRemaining = Math.max(0.0, slowRemaining - dt);
    }

    private static void validateDuration(double seconds) {
        if (!Double.isFinite(seconds) || seconds < 0.0) {
            throw new IllegalArgumentException("持续时间必须是非负有限数值");
        }
    }
}
