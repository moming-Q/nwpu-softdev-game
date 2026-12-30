package com.nwpu.dome.combat;

import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 锈犬（enemyDefId=4, behavior="ARMOR_CHARGE"）护盾重甲承伤与前冲扑咬行为。
 *
 * <p>核心机制：
 * <ul>
 *     <li>出生携带 {@value #DEFAULT_MAX_SHIELD_HP} 点重甲护盾；</li>
 *     <li>受非破甲攻击（孢子、气浪、无元素远程）时按 {@value #NON_ARMOR_BREAK_DAMAGE_MULTIPLIER} 减伤并由护盾吸收；</li>
 *     <li>受高热净化（{@link Element#PURIFY_HEAT}）、声波眩晕（{@link Element#SONIC_STUN}）或近战攻击时获得破甲加成；</li>
 *     <li>护盾归零时切换为 {@link EnemyState#ARMOR_BROKEN}，触发短暂硬直与脆弱破绽易伤状态，
 *         回调 {@link ShieldBrokenEvent} 并向事件总线发布冻结契约 {@link GameEvent.BreakStrikeTriggered}；</li>
 *     <li>进入 {@value #CHARGE_TRIGGER_DISTANCE}px 范围后蓄势前摇 {@value #CHARGE_WINDUP_SECONDS}s，
 *         随后高速前冲扑咬，眩晕可打断前摇与冲锋。</li>
 * </ul>
 * </p>
 *
 * <p>完全确定性：不使用任何随机数与系统时钟，全部计时由调用方传入的固定步长 {@code dt} 推进。</p>
 */
public final class RustHoundArmorBehavior {

    public static final int RUST_HOUND_DEF_ID = 4;
    public static final String BEHAVIOR_KEY = "ARMOR_CHARGE";

    public static final int DEFAULT_MAX_SHIELD_HP = 120;
    public static final double NON_ARMOR_BREAK_DAMAGE_MULTIPLIER = 0.45;
    public static final double HEAT_SHIELD_MULTIPLIER = 1.60;
    public static final double SONIC_SHIELD_MULTIPLIER = 1.40;
    public static final double MELEE_SHIELD_MULTIPLIER = 1.30;
    public static final double ENCHANTED_MELEE_SHIELD_MULTIPLIER = 1.80;
    public static final int STATUS_SHATTER_DAMAGE = 35;

    public static final double VULNERABLE_DURATION_SECONDS = 4.5;
    public static final double VULNERABLE_DAMAGE_MULTIPLIER = 1.35;
    public static final double SHIELD_BREAK_STAGGER_SECONDS = 0.65;

    public static final double CHARGE_TRIGGER_DISTANCE = 260.0;
    public static final double CHARGE_WINDUP_SECONDS = 0.55;
    public static final double CHARGE_DURATION_SECONDS = 0.65;
    public static final double CHARGE_SPEED_MULTIPLIER = 2.35;
    public static final double CHARGE_COOLDOWN_SECONDS = 4.2;
    public static final double BITE_REACH = 42.0;
    public static final double SLOW_SPEED_MULTIPLIER = 0.5;

    /**
     * 护盾被击破时的强类型事件记录（在不修改冻结 {@link GameEvent} API 的前提下保留完整破盾明细）。
     */
    public record ShieldBrokenEvent(
            int enemyId,
            double x,
            double y,
            Element breakerElement,
            int shieldDamage,
            int overflowDamage
    ) {
    }

    /**
     * 一次伤害经护盾与脆弱破绽结算后的结果。
     */
    public record DamageResolution(
            int shieldDamage,
            int hpDamage,
            boolean shieldBroken,
            boolean damageReduced,
            boolean vulnerableBonusApplied
    ) {
    }

    /**
     * 单帧移动与前冲扑咬行为结果。
     */
    public record MovementResult(
            double dx,
            double dy,
            boolean windingUp,
            boolean charging,
            boolean biteTriggered
    ) {
        public MovementResult {
            if (!Double.isFinite(dx) || !Double.isFinite(dy)) {
                throw new IllegalArgumentException("锈犬移动位移必须是有限数值");
            }
        }
    }

    private enum ChargePhase {
        IDLE,
        WINDUP,
        CHARGING
    }

    private static final class HoundState {
        int maxShieldHp;
        int shieldHp;
        double vulnerableRemaining;
        ChargePhase chargePhase = ChargePhase.IDLE;
        double chargeTimer;
        double chargeCooldownRemaining;
        double chargeDirX = -1.0;
        double chargeDirY;

        HoundState(int maxShieldHp, boolean shielded) {
            this.maxShieldHp = Math.max(0, maxShieldHp);
            this.shieldHp = shielded ? this.maxShieldHp : 0;
        }
    }

    private final int configuredMaxShieldHp;
    private final Map<Integer, HoundState> states = new HashMap<>();
    private final List<ShieldBrokenEvent> pendingBreakEvents = new ArrayList<>();
    private Consumer<ShieldBrokenEvent> shieldBrokenListener;
    private int totalShieldBreaks;

    public RustHoundArmorBehavior() {
        this(DEFAULT_MAX_SHIELD_HP);
    }

    public RustHoundArmorBehavior(int maxShieldHp) {
        if (maxShieldHp <= 0) {
            throw new IllegalArgumentException("锈犬最大护盾值必须大于 0");
        }
        this.configuredMaxShieldHp = maxShieldHp;
    }

    public static boolean isRustHound(EnemyEntity enemy) {
        return enemy != null
                && enemy.getEnemyDefId() == RUST_HOUND_DEF_ID
                && BEHAVIOR_KEY.equals(enemy.getBehavior());
    }

    /**
     * 注册一只新生成的锈犬实例并初始化其护盾与前冲状态。
     */
    public void register(EnemyEntity enemy) {
        Objects.requireNonNull(enemy, "enemy must not be null");
        if (!isRustHound(enemy)) {
            return;
        }
        HoundState state = new HoundState(configuredMaxShieldHp, enemy.isShielded());
        states.put(enemy.getId(), state);
        if (enemy.isAlive() && enemy.isShielded()) {
            enemy.setState(EnemyState.SHIELDED);
        }
    }

    public void remove(int enemyId) {
        states.remove(enemyId);
    }

    public void clear() {
        states.clear();
        pendingBreakEvents.clear();
    }

    public void setShieldBrokenListener(Consumer<ShieldBrokenEvent> listener) {
        this.shieldBrokenListener = listener;
    }

    public List<ShieldBrokenEvent> drainShieldBrokenEvents() {
        if (pendingBreakEvents.isEmpty()) {
            return List.of();
        }
        List<ShieldBrokenEvent> drained = List.copyOf(pendingBreakEvents);
        pendingBreakEvents.clear();
        return drained;
    }

    public int getTotalShieldBreaks() {
        return totalShieldBreaks;
    }

    public int getShieldHp(int enemyId) {
        HoundState state = states.get(enemyId);
        return state == null ? 0 : state.shieldHp;
    }

    public int getMaxShieldHp(int enemyId) {
        HoundState state = states.get(enemyId);
        return state == null ? configuredMaxShieldHp : state.maxShieldHp;
    }

    public boolean isVulnerable(int enemyId) {
        HoundState state = states.get(enemyId);
        return state != null && state.vulnerableRemaining > 0.0;
    }

    public double getVulnerableRemaining(int enemyId) {
        HoundState state = states.get(enemyId);
        return state == null ? 0.0 : state.vulnerableRemaining;
    }

    public boolean isWindingUp(int enemyId) {
        HoundState state = states.get(enemyId);
        return state != null && state.chargePhase == ChargePhase.WINDUP;
    }

    public boolean isCharging(int enemyId) {
        HoundState state = states.get(enemyId);
        return state != null && state.chargePhase == ChargePhase.CHARGING;
    }

    public double getWindupProgress(int enemyId) {
        HoundState state = states.get(enemyId);
        if (state == null || state.chargePhase != ChargePhase.WINDUP) {
            return 0.0;
        }
        double elapsed = CHARGE_WINDUP_SECONDS - state.chargeTimer;
        return Math.max(0.0, Math.min(1.0, elapsed / CHARGE_WINDUP_SECONDS));
    }

    public double getChargeDirX(int enemyId) {
        HoundState state = states.get(enemyId);
        return state == null ? -1.0 : state.chargeDirX;
    }

    private HoundState ensureState(EnemyEntity enemy) {
        return states.computeIfAbsent(
                enemy.getId(),
                ignored -> new HoundState(configuredMaxShieldHp, enemy.isShielded())
        );
    }

    /**
     * 结算对锈犬的伤害：护盾存在时先承伤（非破甲减伤），护盾击破时进入破绽脆弱状态；
     * 护盾破除且处于脆弱期间本体受额外易伤加成。
     */
    public DamageResolution resolveDamage(
            EnemyEntity enemy,
            int baseAmount,
            Element element,
            boolean fromMelee,
            EventBus eventBus
    ) {
        Objects.requireNonNull(enemy, "enemy must not be null");
        if (baseAmount < 0) {
            throw new IllegalArgumentException("伤害值不能为负数");
        }
        if (!enemy.isAlive() || baseAmount == 0 || !isRustHound(enemy)) {
            return new DamageResolution(0, baseAmount, false, false, false);
        }

        HoundState state = ensureState(enemy);

        if (enemy.isShielded() && state.shieldHp > 0) {
            double multiplier;
            boolean reduced = false;
            if (element == Element.PURIFY_HEAT) {
                multiplier = fromMelee ? ENCHANTED_MELEE_SHIELD_MULTIPLIER : HEAT_SHIELD_MULTIPLIER;
            } else if (element == Element.SONIC_STUN) {
                multiplier = fromMelee ? ENCHANTED_MELEE_SHIELD_MULTIPLIER : SONIC_SHIELD_MULTIPLIER;
            } else if (fromMelee) {
                multiplier = element != null ? ENCHANTED_MELEE_SHIELD_MULTIPLIER : MELEE_SHIELD_MULTIPLIER;
            } else {
                multiplier = NON_ARMOR_BREAK_DAMAGE_MULTIPLIER;
                reduced = true;
            }

            int scaledIncoming = Math.max(1, (int) Math.round(baseAmount * multiplier));
            int shieldDamage = Math.min(state.shieldHp, scaledIncoming);
            state.shieldHp -= shieldDamage;

            if (state.shieldHp <= 0) {
                int rawOverflow = Math.max(0, scaledIncoming - shieldDamage);
                int hpDamage = rawOverflow > 0
                        ? Math.max(1, (int) Math.round(rawOverflow * VULNERABLE_DAMAGE_MULTIPLIER))
                        : 0;
                triggerShieldBreak(enemy, state, element, shieldDamage, hpDamage, eventBus);
                return new DamageResolution(shieldDamage, hpDamage, true, reduced, hpDamage > 0);
            }

            // 护盾未破：仅吸收护盾值，本体不掉血
            return new DamageResolution(shieldDamage, 0, false, reduced, false);
        }

        // 无护盾状态：若处于破绽脆弱窗口，本体受额外易伤倍率
        if (state.vulnerableRemaining > 0.0) {
            int amplified = safeRoundMultiply(baseAmount, VULNERABLE_DAMAGE_MULTIPLIER);
            return new DamageResolution(0, amplified, false, false, true);
        }

        return new DamageResolution(0, baseAmount, false, false, false);
    }

    /**
     * 处理纯状态请求对锈犬护盾施加的破甲压力（高热/声波状态可削减护盾并触发击破）。
     *
     * @return 是否触发了护盾破除
     */
    public boolean applyStatusPressure(
            EnemyEntity enemy,
            Element element,
            double seconds,
            EventBus eventBus
    ) {
        Objects.requireNonNull(enemy, "enemy must not be null");
        if (!Double.isFinite(seconds) || seconds < 0.0) {
            throw new IllegalArgumentException("状态持续时间必须是非负有限数值");
        }
        if (!enemy.isAlive() || !isRustHound(enemy)) {
            return false;
        }
        HoundState state = ensureState(enemy);
        if (!enemy.isShielded() || state.shieldHp <= 0) {
            return false;
        }
        if (element != Element.PURIFY_HEAT && element != Element.SONIC_STUN) {
            return false;
        }

        int shieldDamage = Math.min(state.shieldHp, STATUS_SHATTER_DAMAGE);
        state.shieldHp -= shieldDamage;
        if (state.shieldHp <= 0) {
            triggerShieldBreak(enemy, state, element, shieldDamage, 0, eventBus);
            return true;
        }
        return false;
    }

    private void triggerShieldBreak(
            EnemyEntity enemy,
            HoundState state,
            Element breakerElement,
            int shieldDamage,
            int overflowDamage,
            EventBus eventBus
    ) {
        state.shieldHp = 0;
        state.vulnerableRemaining = VULNERABLE_DURATION_SECONDS;
        state.chargePhase = ChargePhase.IDLE;
        state.chargeTimer = 0.0;
        state.chargeCooldownRemaining = Math.max(state.chargeCooldownRemaining, 1.8);

        enemy.setShielded(false);
        enemy.setState(EnemyState.ARMOR_BROKEN);
        enemy.applyStun(SHIELD_BREAK_STAGGER_SECONDS);

        totalShieldBreaks++;
        ShieldBrokenEvent event = new ShieldBrokenEvent(
                enemy.getId(),
                enemy.getX(),
                enemy.getY(),
                breakerElement,
                shieldDamage,
                overflowDamage
        );
        pendingBreakEvents.add(event);
        if (shieldBrokenListener != null) {
            shieldBrokenListener.accept(event);
        }
        if (eventBus != null) {
            eventBus.publish(new GameEvent.BreakStrikeTriggered(
                    enemy.getId(),
                    enemy.getX(),
                    enemy.getY(),
                    Math.max(1, shieldDamage + overflowDamage)
            ));
        }
    }

    /**
     * 更新锈犬的前冲扑咬状态机与单帧位移。
     */
    public MovementResult updateAndMove(
            EnemyEntity enemy,
            double targetX,
            double targetY,
            double minX,
            double dt
    ) {
        Objects.requireNonNull(enemy, "enemy must not be null");
        validateFinite(targetX, "targetX");
        validateFinite(targetY, "targetY");
        validateFinite(minX, "minX");
        if (!Double.isFinite(dt) || dt < 0.0) {
            throw new IllegalArgumentException("dt 必须是非负有限数值");
        }
        if (!isRustHound(enemy) || !enemy.isAlive() || dt == 0.0) {
            return new MovementResult(0.0, 0.0, false, false, false);
        }

        HoundState state = ensureState(enemy);
        state.vulnerableRemaining = Math.max(0.0, state.vulnerableRemaining - dt);
        state.chargeCooldownRemaining = Math.max(0.0, state.chargeCooldownRemaining - dt);

        // 眩晕时打断前摇/冲锋，原地僵直
        if (enemy.isStunned()) {
            if (state.chargePhase != ChargePhase.IDLE) {
                state.chargePhase = ChargePhase.IDLE;
                state.chargeTimer = 0.0;
                restorePostChargeState(enemy);
            }
            return new MovementResult(0.0, 0.0, false, false, false);
        }

        double diffX = targetX - enemy.getX();
        double diffY = targetY - enemy.getY();
        double distance = Math.hypot(diffX, diffY);
        double speedFactor = enemy.isSlowed() ? SLOW_SPEED_MULTIPLIER : 1.0;

        if (state.chargePhase == ChargePhase.WINDUP) {
            state.chargeTimer -= dt;
            if (state.chargeTimer <= 1e-9) {
                state.chargePhase = ChargePhase.CHARGING;
                state.chargeTimer = CHARGE_DURATION_SECONDS;
                enemy.setState(EnemyState.ATTACKING);
            }
            return new MovementResult(0.0, 0.0, state.chargePhase == ChargePhase.WINDUP,
                    state.chargePhase == ChargePhase.CHARGING, false);
        }

        if (state.chargePhase == ChargePhase.CHARGING) {
            double moveDist = enemy.getSpeed() * CHARGE_SPEED_MULTIPLIER * speedFactor * dt;
            double dx = state.chargeDirX * moveDist;
            double dy = state.chargeDirY * moveDist;
            double clampedDx = clampDxToMinX(enemy.getX(), dx, minX);
            enemy.move(clampedDx, dy);

            state.chargeTimer -= dt;
            double postDist = Math.hypot(targetX - enemy.getX(), targetY - enemy.getY());
            boolean reachedTarget = postDist <= BITE_REACH || enemy.getX() <= minX + 1e-6;
            if (reachedTarget || state.chargeTimer <= 1e-9) {
                state.chargePhase = ChargePhase.IDLE;
                state.chargeTimer = 0.0;
                state.chargeCooldownRemaining = CHARGE_COOLDOWN_SECONDS;
                restorePostChargeState(enemy);
                return new MovementResult(clampedDx, dy, false, false, reachedTarget);
            }
            return new MovementResult(clampedDx, dy, false, true, false);
        }

        // 空闲状态：满足距离与冷却条件时进入前冲扑咬蓄势
        if (state.chargeCooldownRemaining <= 0.0
                && distance <= CHARGE_TRIGGER_DISTANCE
                && distance > BITE_REACH
                && enemy.getX() > minX + 1.0) {
            state.chargePhase = ChargePhase.WINDUP;
            state.chargeTimer = CHARGE_WINDUP_SECONDS;
            state.chargeDirX = diffX / distance;
            state.chargeDirY = 0.0;
            enemy.setState(EnemyState.WINDUP);
            return new MovementResult(0.0, 0.0, true, false, false);
        }

        // 常规推进（沿 X 方向向防线移动并钳制不越过信标防线）
        if (enemy.getX() <= minX + 1e-6 || distance <= 1e-9) {
            return new MovementResult(0.0, 0.0, false, false, false);
        }
        double travel = Math.min(enemy.getSpeed() * speedFactor * dt, enemy.getX() - minX);
        double dirX = diffX < 0.0 ? -1.0 : 1.0;
        double dx = clampDxToMinX(enemy.getX(), dirX * travel, minX);
        enemy.move(dx, 0.0);
        return new MovementResult(dx, 0.0, false, false, false);
    }

    private static void restorePostChargeState(EnemyEntity enemy) {
        if (!enemy.isAlive()) {
            return;
        }
        if (enemy.isShielded()) {
            enemy.setState(EnemyState.SHIELDED);
        } else {
            enemy.setState(EnemyState.ARMOR_BROKEN);
        }
    }

    private static double clampDxToMinX(double currentX, double dx, double minX) {
        if (currentX + dx < minX) {
            return minX - currentX;
        }
        return dx;
    }

    private static int safeRoundMultiply(int value, double factor) {
        double raw = value * factor;
        if (raw >= Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        return Math.max(1, (int) Math.round(raw));
    }

    private static void validateFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
    }
}
