package com.nwpu.dome.combat;

import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.ConfigRepository.WeaponDef;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.PlayerView;
import com.nwpu.dome.api.WorldView;
import com.nwpu.dome.engine.GameJuiceManager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.function.Predicate;

/**
 * 下层近战先锋「阿锈」正式控制器（M3）。
 *
 * <p>核心特性：
 * <ul>
 *     <li>{@link GameMode#UPPER_ONLY} 模式下自动休眠，返回 {@link PlayerView#inactive()}；
 *         {@link GameMode#DUAL_SYNC} / {@link GameMode#AI_ASSIST_UPPER} 等模式下完整激活。</li>
 *     <li>机动系统：土狼时间（{@value #COYOTE_TIME_SECONDS}s）+ {@value #INPUT_BUFFER_SECONDS}s 预输入缓冲 + 二段跳
 *         + 带无敌帧与残影提示的冲刺。</li>
 *     <li>战斗系统：三段地面连斩（含前冲步位移 {@code +18 / +24 / +42 px}）、冲刺穿刺斩（{@code +36px}）、
 *         空中劈砍（垂直覆盖 {@code y=340} 闪蛾）、四元素附魔增伤与状态触发、
 *         命中控场/破绽目标触发 {@value #BREAK_STRIKE_MULTIPLIER}x 暴击与 {@link GameEvent.BreakStrikeTriggered}、
 *         近战击杀通过 {@code fromMelee=true} 回传蓝尘额外奖励。</li>
 *     <li>可选自动托管：{@link #setAutoAssistEnabled(boolean)} 开启后按纯确定性规则自动追怪走砍，零随机波动。</li>
 *     <li>纯表现提示队列：{@link #drainSlashCues()} 与 {@link #drainDashCues()} 供渲染层无耦合消费。</li>
 * </ul>
 * </p>
 */
public final class LowerPlayerController {

    public static final int LOWER_WEAPON_DEF_ID = 2;

    public static final double INITIAL_X = 360.0;
    public static final double GROUND_Y = 510.0;
    public static final double MIN_X = 185.0;
    public static final double MAX_X = 1225.0;
    public static final int MAX_HP = 100;

    public static final double MOVE_SPEED = 320.0;
    public static final double GRAVITY = 1480.0;
    public static final double JUMP_VELOCITY = -520.0;
    public static final double DOUBLE_JUMP_VELOCITY = -470.0;
    public static final double COYOTE_TIME_SECONDS = 0.10;
    public static final double INPUT_BUFFER_SECONDS = 0.12;
    public static final int MAX_AIR_JUMPS = 1;

    public static final double DASH_SPEED = 700.0;
    public static final double DASH_DURATION = 0.18;
    public static final double DASH_INVULN_DURATION = 0.22;
    public static final double DASH_COOLDOWN = 0.58;
    public static final double AFTERIMAGE_INTERVAL = 0.045;

    public static final double ATTACK_COOLDOWN = 0.22;
    public static final double COMBO_WINDOW = 0.45;
    public static final double COMBO_CHAIN_RESET_SECONDS = 0.45;
    public static final double COMBO_1_WINDUP = 0.06;
    public static final double COMBO_1_ACTIVE = 0.08;
    public static final double COMBO_1_RECOVERY = 0.16;
    public static final double COMBO_2_WINDUP = 0.07;
    public static final double COMBO_2_ACTIVE = 0.08;
    public static final double COMBO_2_RECOVERY = 0.17;
    public static final double COMBO_3_WINDUP = 0.15;
    public static final double COMBO_3_ACTIVE = 0.11;
    public static final double COMBO_3_RECOVERY = 0.28;
    public static final double COMBO_1_DAMAGE_MULT = 1.00;
    public static final double COMBO_2_DAMAGE_MULT = 1.15;
    public static final double COMBO_3_DAMAGE_MULT = 1.60;
    public static final double COMBO_3_RANGE_MULT = 1.25;
    public static final double COMBO_STEP_1_LUNGE = 18.0;
    public static final double COMBO_STEP_2_LUNGE = 24.0;
    public static final double COMBO_STEP_3_LUNGE = 42.0;
    public static final double DASH_THRUST_LUNGE = 36.0;
    public static final double QUICK_ATTACK_ACTIVE = 0.08;
    public static final double QUICK_ATTACK_RECOVERY = 0.18;

    public static final int DEFAULT_BASE_DAMAGE = 32;
    public static final double DEFAULT_ATTACK_RANGE = 112.0;
    public static final double DASH_THRUST_RANGE = 168.0;
    public static final double COMBO_3_RANGE_BONUS = 28.0;
    public static final double GROUND_VERTICAL_TOLERANCE = 86.0;
    public static final double AIR_CLEAVE_VERTICAL_TOLERANCE = 126.0;

    public static final double ENCHANT_DAMAGE_MULTIPLIER = 1.45;
    public static final double BREAK_STRIKE_MULTIPLIER = 1.60;
    public static final int HEAT_ENCHANT_BONUS = 14;
    public static final double SPORE_ENCHANT_SLOW_SECONDS = 2.5;
    public static final double SONIC_ENCHANT_STUN_SECONDS = 1.5;

    public static final double HURT_INVULN_SECONDS = 0.90;
    public static final double REVIVE_SECONDS = 3.0;
    public static final int DEFAULT_MAX_REVIVES = 2;
    public static final double ENHANCED_REVIVE_FIRST_SEC = 5.0;
    public static final double ENHANCED_REVIVE_SECOND_SEC = 8.0;
    public static final int REVIVE_BEACON_PENALTY = 15;
    public static final int EMERGENCY_REVIVE_DUST_COST = 35;

    public static final double ARC_WAVE_BASE_COOLDOWN = 3.5;
    public static final double PARRY_BASE_COOLDOWN = 5.5;
    public static final double PARRY_WINDOW_SECONDS = 0.45;
    public static final double ENHANCED_BASE_DAMAGE_SCALE = 0.67;
    public static final double ENHANCED_ATTACK_COOLDOWN = 0.30;
    public static final double ENHANCED_BREAK_MULTIPLIER = 2.50;
    public static final int PERFECT_DODGE_BASE_DUST = 10;
    public static final int PARRY_BASE_DUST = 12;

    /** 预留负槽位指令常量（复用冻结 {@link Command.CastCard} 实现下层主动技能确定性回放）。 */
    public static final int SLOT_RESERVED_PARRY = -101;
    public static final int SLOT_RESERVED_ARC_WAVE = -102;

    public static final int ASH_PURIFY_MAX = 35;
    public static final int ASH_SYMBIOSIS_MIN = 70;
    public static final double ASH_PURIFY_SPEED_SCALE = 1.08;
    public static final double ASH_PURIFY_DASH_CD_SCALE = 0.85;
    public static final double ASH_SYMBIOSIS_INVULN_BONUS = 0.10;

    private static final double CONTACT_HALF_WIDTH = 14.0;
    private static final double CONTACT_HALF_HEIGHT = 24.0;

    /** 阿锈主动技能电弧剑气生成回调。 */
    @FunctionalInterface
    public interface ArcWaveSpawner {
        void spawn(double x, double y, double dirX, double dirY, int damage, Element element);
    }

    /** 普攻命中敌人时的微击退与独立硬直回调。 */
    @FunctionalInterface
    public interface HitFeedbackHandler {
        void onMeleeHit(int enemyId, int facing, double knockbackPx, double staggerSeconds);
    }

    /** 供 HUD 冷却坞渲染的只读快照。 */
    public record LowerHudStatus(
            double arcWaveCd,
            double arcWaveMaxCd,
            double parryCd,
            double parryMaxCd,
            boolean parrying,
            double dashCd,
            int revivesRemaining,
            int maxRevives,
            boolean revivesExhausted,
            boolean guaranteedBreakReady,
            double perfectDodgeFlash,
            String enchantFormName,
            double enchantRemaining,
            boolean downed,
            double reviveCountdown
    ) {
    }

    public enum AttackType {
        COMBO_1,
        COMBO_2,
        COMBO_3,
        DASH_THRUST,
        AIR_CLEAVE
    }

    /** 普攻三段节奏相位（全部由逻辑 Tick 推进）。 */
    public enum AttackPhase {
        NONE,
        WINDUP,
        ACTIVE,
        RECOVERY
    }

    /** 近战命中反馈提示（供表现层区分轻斩/重劈顿帧、震屏、VFX 缩放与音效 pitch）。 */
    public record HitImpactCue(double x, double y, int comboStep, boolean heavyFinisher, boolean breakStrike) {
    }

    /**
     * 近战刀光表现提示（纯表现层读取，不参与逻辑哈希）。
     */
    public record SlashCue(
            double x,
            double y,
            int facing,
            int comboStep,
            Element enchant,
            AttackType attackType,
            int ashPolarity
    ) {
        public SlashCue(double x, double y, int facing, int comboStep, Element enchant, AttackType attackType) {
            this(x, y, facing, comboStep, enchant, attackType, 0);
        }
    }

    /**
     * 冲刺残影表现提示（纯表现层读取，不参与逻辑哈希）。
     */
    public record DashCue(double x, double y, int facing) {
    }

    private final EventBus eventBus;
    private final GameMode gameplayMode;
    private final boolean active;
    private final int baseWeaponDamage;
    private final double baseAttackRange;

    private double x = INITIAL_X;
    private double y = GROUND_Y;
    private double vy;
    private int moveDir;
    private int facing = 1;
    private int hp = MAX_HP;
    private boolean downed;
    private double reviveRemaining;
    private double hurtInvulnRemaining;

    private double dashRemaining;
    private double dashInvulnRemaining;
    private double dashCooldownRemaining;
    private double afterimageTimer;

    private double coyoteRemaining;
    private int airJumpsRemaining = MAX_AIR_JUMPS;

    private double jumpBufferRemaining;
    private double dashBufferRemaining;
    private double attackBufferRemaining;

    private double attackCooldownRemaining;
    private int comboStep;
    private double comboWindowRemaining;
    private AttackType lastAttackType;
    private AttackPhase attackPhase = AttackPhase.NONE;
    private AttackType activeAttackType;
    private int activeAttackComboStep;
    private double attackStepElapsed;
    private double activeWindupDuration;
    private double activeHitDuration;
    private double activeRecoveryDuration;
    private double activeAttackLunge;
    private double activeAttackReach;
    private double activeAttackVerticalTol;
    private int activeAttackBaseDamage;
    private Element activeAttackEnchant;
    private boolean activeSwingExecuted;
    private final Set<Integer> activeSwingHitEnemyIds = new HashSet<>();
    private final List<HitImpactCue> pendingHitImpactCues = new ArrayList<>(8);
    private int totalAttacksPerformed;
    private int totalHitsLanded;
    private int totalBreakStrikes;
    private int totalDashesPerformed;
    private int totalJumpsPerformed;
    private int totalArcWavesFired;
    private int minHpFloor;
    private double parryCooldownOverride = -1.0;

    private Element enchantElement;
    private double enchantRemaining;

    private boolean autoAssistEnabled;
    private boolean enhancedMode;
    private int maxHp = MAX_HP;
    private int maxRevives = DEFAULT_MAX_REVIVES;
    private int revivesUsed;
    private double arcWaveCooldownRemaining;
    private double parryCooldownRemaining;
    private double parryActiveRemaining;
    private boolean guaranteedBreakNextHit;
    private double perfectDodgeFlashRemaining;

    // 词条加成系数
    private double meleeDamageMultiplier = 1.0;
    private double attackCooldownScale = 1.0;
    private double breakMultiplierBonus = 0.0;
    private double skillCooldownScale = 1.0;
    private double parryCooldownScale = 1.0;
    private double hurtInvulnScale = 1.0;
    private int perfectDodgeBonusDust = 0;
    private boolean arcFinisherEnabled = false;
    private int currentAshMark = 50;
    private ArenaHazardZone hazardZone;

    private Predicate<Integer> vulnerableChecker = ignored -> false;
    private IntConsumer revivePenaltyHandler = ignored -> { };
    private IntConsumer blueDustRewardHandler = ignored -> { };
    private ArcWaveSpawner arcWaveSpawner = (x, y, dx, dy, dmg, el) -> { };
    private HitFeedbackHandler hitFeedbackHandler = (id, dir, kb, st) -> { };

    private final Set<Integer> pendingBreakStrikeIds = new HashSet<>();
    private final List<SlashCue> pendingSlashCues = new ArrayList<>(8);
    private final List<DashCue> pendingDashCues = new ArrayList<>(8);

    public LowerPlayerController(
            EventBus eventBus,
            ConfigRepository configRepository,
            GameMode gameplayMode
    ) {
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus must not be null");
        this.gameplayMode = gameplayMode == null ? GameMode.DUAL_SYNC : gameplayMode;
        this.active = this.gameplayMode != GameMode.UPPER_ONLY;

        WeaponDef weapon = findWeaponDef(configRepository, LOWER_WEAPON_DEF_ID);
        this.baseWeaponDamage = weapon != null && weapon.damage() > 0
                ? weapon.damage()
                : DEFAULT_BASE_DAMAGE;
        this.baseAttackRange = weapon != null && weapon.attackRange() > 0.0
                ? Math.max(DEFAULT_ATTACK_RANGE, weapon.attackRange())
                : DEFAULT_ATTACK_RANGE;

        this.eventBus.subscribe(GameEvent.WeaponEnchanted.class, this::onWeaponEnchanted);
    }

    private static WeaponDef findWeaponDef(ConfigRepository configRepository, int weaponId) {
        if (configRepository == null || configRepository.loadWeapons() == null) {
            return null;
        }
        for (WeaponDef def : configRepository.loadWeapons()) {
            if (def != null && def.id() == weaponId) {
                return def;
            }
        }
        return null;
    }

    private void onWeaponEnchanted(GameEvent.WeaponEnchanted event) {
        if (event == null || !active) {
            return;
        }
        this.enchantElement = event.element();
        this.enchantRemaining = Math.max(0.0, event.seconds());
    }

    /**
     * 注入额外破绽易伤判定（如锈犬破甲后的脆弱状态），与 {@link EnemyView#isControlled()} 并集判定。
     */
    public void setVulnerableChecker(Predicate<Integer> checker) {
        this.vulnerableChecker = checker == null ? ignored -> false : checker;
    }

    /** 启用进阶战斗手感模式（低普攻/高破绽/有限复苏/双技能/附魔变形）。 */
    public void setEnhancedMode(boolean enabled) {
        this.enhancedMode = enabled;
    }

    public boolean isEnhancedMode() {
        return enhancedMode;
    }

    public void setRevivePenaltyHandler(IntConsumer handler) {
        this.revivePenaltyHandler = handler == null ? ignored -> { } : handler;
    }

    public void setBlueDustRewardHandler(IntConsumer handler) {
        this.blueDustRewardHandler = handler == null ? ignored -> { } : handler;
    }

    public void setArcWaveSpawner(ArcWaveSpawner spawner) {
        this.arcWaveSpawner = spawner == null ? (x, y, dx, dy, dmg, el) -> { } : spawner;
    }

    public void setHitFeedbackHandler(HitFeedbackHandler handler) {
        this.hitFeedbackHandler = handler == null ? (id, dir, kb, st) -> { } : handler;
    }

    /** 同步波间增幅词条数值修正。 */
    public void applyAugmentModifiers(TacticalAugmentSystem augments) {
        if (augments == null) {
            return;
        }
        this.meleeDamageMultiplier = augments.getMeleeDamageMultiplier();
        this.attackCooldownScale = augments.getAttackCooldownScale();
        this.breakMultiplierBonus = augments.getBreakMultiplierBonus();
        this.skillCooldownScale = augments.getSkillCooldownScale();
        this.parryCooldownScale = augments.getParryCooldownScale();
        this.hurtInvulnScale = augments.getHurtInvulnScale();
        this.perfectDodgeBonusDust = augments.getPerfectDodgeBonusDust();
        this.arcFinisherEnabled = augments.hasArcFinisher();
        int targetMax = MAX_HP + augments.getMaxHpBonus();
        if (targetMax > this.maxHp) {
            int delta = targetMax - this.maxHp;
            this.maxHp = targetMax;
            if (!downed) {
                this.hp = Math.min(this.maxHp, this.hp + delta);
            }
        }
    }

    /** 注入三关环境差异化区域组件（1-1 上升气流 / 1-2 玻璃滑面）。 */
    public void setHazardZone(ArenaHazardZone hazardZone) {
        this.hazardZone = hazardZone;
    }

    /** 返回当前灰纹极性：-1（0-35 白垩净化）/ 0（36-69 平衡）/ +1（70-100 苔庭共生）。 */
    public int getAshPolarity() {
        if (!enhancedMode) {
            return 0;
        }
        if (currentAshMark <= ASH_PURIFY_MAX) {
            return -1;
        }
        if (currentAshMark >= ASH_SYMBIOSIS_MIN) {
            return 1;
        }
        return 0;
    }

    public int getCurrentAshMark() {
        return currentAshMark;
    }

    /** 灰纹双极联动：0-35 白垩净化移速 +8%。 */
    public double getEffectiveMoveSpeed(int ashMark) {
        if (enhancedMode && ashMark <= ASH_PURIFY_MAX) {
            return MOVE_SPEED * ASH_PURIFY_SPEED_SCALE;
        }
        return MOVE_SPEED;
    }

    /** 灰纹双极联动：0-35 白垩净化冲刺 CD -15%。 */
    public double getEffectiveDashCooldown(int ashMark) {
        double base = DASH_COOLDOWN * skillCooldownScale;
        if (enhancedMode && ashMark <= ASH_PURIFY_MAX) {
            return base * ASH_PURIFY_DASH_CD_SCALE;
        }
        return base;
    }

    /** 灰纹双极联动：70-100 苔庭共生受击无敌帧 +0.10s。 */
    public double getEffectiveHurtInvulnSeconds(int ashMark) {
        double base = HURT_INVULN_SECONDS * hurtInvulnScale;
        if (enhancedMode && ashMark >= ASH_SYMBIOSIS_MIN) {
            return base + ASH_SYMBIOSIS_INVULN_BONUS;
        }
        return base;
    }

    /** 恢复阿锈生命值。 */
    public void heal(int amount) {
        if (!active || downed || amount <= 0) {
            return;
        }
        this.hp = Math.min(this.maxHp, this.hp + amount);
    }

    /** 将阿锈生命回满（例如余烬护盾词条）。 */
    public void healToFull() {
        if (!active || downed) {
            return;
        }
        this.hp = this.maxHp;
    }

    /** 演练模式锁血下限（默认 0 不影响实战；演练设 40 永不倒地）。 */
    public void setMinHpFloor(int minHpFloor) {
        this.minHpFloor = Math.max(0, Math.min(this.maxHp, minHpFloor));
        if (this.minHpFloor > 0 && active) {
            if (downed) {
                downed = false;
                reviveRemaining = 0.0;
            }
            if (hp < this.minHpFloor) {
                hp = this.minHpFloor;
            }
        }
    }

    /** 演练模式自定义铁壁弹反冷却上限（<=0 时恢复默认实战冷却）。 */
    public void setParryCooldownOverride(double seconds) {
        this.parryCooldownOverride = (Double.isFinite(seconds) && seconds > 0.0) ? seconds : -1.0;
        if (this.parryCooldownOverride > 0.0 && parryCooldownRemaining > this.parryCooldownOverride) {
            parryCooldownRemaining = this.parryCooldownOverride;
        }
    }

    /**
     * 主动技能 1：【电弧剑气】（穿透中远程波，可风筝打闪蛾/点爆孢鼠/引爆异常连锁）。
     */
    public boolean tryTriggerArcWave(double targetX, double targetY) {
        if (!active || downed || arcWaveCooldownRemaining > 0.0) {
            return false;
        }
        double dirX = targetX - x;
        double dirY = targetY - (y - 8.0);
        if (Math.hypot(dirX, dirY) < 4.0) {
            dirX = facing;
            dirY = 0.0;
        }
        facing = dirX >= 0.0 ? 1 : -1;
        arcWaveCooldownRemaining = ARC_WAVE_BASE_COOLDOWN * skillCooldownScale;
        Element activeEnchant = enchantRemaining > 0.0 ? enchantElement : Element.SONIC_STUN;
        int waveDmg = (int) Math.round(Math.max(24, baseWeaponDamage * 1.10) * meleeDamageMultiplier);
        arcWaveSpawner.spawn(x + facing * 18.0, y - 10.0, dirX, dirY, waveDmg, activeEnchant);
        pendingSlashCues.add(new SlashCue(x, y - 8.0, facing, 3, activeEnchant, AttackType.DASH_THRUST, getAshPolarity()));
        totalArcWavesFired++;
        return true;
    }

    /**
     * 主动技能 2：【铁壁弹反】（0.45s 架势，格挡近战反晕 2.0s，格挡弹幕 3 倍伤反弹）。
     */
    public boolean tryTriggerParryGuard() {
        if (!active || downed || parryCooldownRemaining > 0.0) {
            return false;
        }
        cancelActiveAttack();
        parryActiveRemaining = PARRY_WINDOW_SECONDS;
        double baseCd = PARRY_BASE_COOLDOWN * parryCooldownScale;
        parryCooldownRemaining = parryCooldownOverride > 0.0 ? Math.min(baseCd, parryCooldownOverride) : baseCd;
        return true;
    }

    /** 立即取消当前普攻前摇/判定/收刀后摇（供 [Shift] 冲刺、[C] 弹反与倒地调用）。 */
    private void cancelActiveAttack() {
        attackPhase = AttackPhase.NONE;
        activeAttackType = null;
        activeAttackComboStep = 0;
        attackStepElapsed = 0.0;
        activeWindupDuration = 0.0;
        activeHitDuration = 0.0;
        activeRecoveryDuration = 0.0;
        activeAttackLunge = 0.0;
        activeAttackReach = 0.0;
        activeAttackVerticalTol = 0.0;
        activeAttackBaseDamage = 0;
        activeAttackEnchant = null;
        activeSwingExecuted = false;
        activeSwingHitEnemyIds.clear();
        attackCooldownRemaining = 0.0;
    }

    /** 弹反成功奖励：立刻返还 50% 冷却并奖励蓝尘。 */
    public void onParrySucceeded(int dustBonus) {
        parryCooldownRemaining *= 0.50;
        parryActiveRemaining = Math.max(parryActiveRemaining, 0.14);
        perfectDodgeFlashRemaining = 0.35;
        guaranteedBreakNextHit = true;
        int totalDust = Math.max(0, dustBonus);
        if (totalDust > 0) {
            blueDustRewardHandler.accept(totalDust);
        }
    }

    /** 冲刺极限闪避成功：触发冷青残影闪光、下次攻击必出破绽暴击、并返还蓝尘。 */
    public void triggerPerfectDodge() {
        if (!active || downed) {
            return;
        }
        guaranteedBreakNextHit = true;
        perfectDodgeFlashRemaining = 0.45;
        int reward = PERFECT_DODGE_BASE_DUST + perfectDodgeBonusDust;
        blueDustRewardHandler.accept(reward);
        pendingDashCues.add(new DashCue(x, y, facing));
    }

    /** 上层消耗蓝尘紧急拉起阿锈（无视复苏次数耗尽）。 */
    public boolean forceEmergencyRevive() {
        if (!active || !downed) {
            return false;
        }
        downed = false;
        reviveRemaining = 0.0;
        hp = Math.max(1, maxHp / 2);
        hurtInvulnRemaining = 1.5;
        return true;
    }

    public boolean isParrying() {
        return active && !downed && parryActiveRemaining > 0.0;
    }

    /** 返回当前铁壁弹反态已持续秒数（供渲染层按 0..0.45s 精确切播 3 帧弹反动作表）。 */
    public double getParryElapsed() {
        if (!isParrying()) {
            return 0.0;
        }
        return Math.max(0.0, PARRY_WINDOW_SECONDS - parryActiveRemaining);
    }

    public boolean isRevivesExhausted() {
        return enhancedMode && revivesUsed >= maxRevives;
    }

    public int getRevivesRemaining() {
        return Math.max(0, maxRevives - revivesUsed);
    }

    public boolean isGuaranteedBreakNextHit() {
        return guaranteedBreakNextHit;
    }

    public double getPerfectDodgeFlashRemaining() {
        return perfectDodgeFlashRemaining;
    }

    /** 返回当前附魔赋予的武器形态中文名（无附魔时为空字符串）。 */
    public String getEnchantFormName() {
        if (enchantRemaining <= 0.0 || enchantElement == null) {
            return "";
        }
        return switch (enchantElement) {
            case PURIFY_HEAT -> "烈焰宽刃";
            case SONIC_STUN -> "音波共振刃";
            case GALE_KNOCKBACK -> "旋风突刺枪";
            case SPORE_SLOW -> "菌丝吸血刃";
        };
    }

    public LowerHudStatus snapshotHudStatus() {
        double maxParryCd = parryCooldownOverride > 0.0
                ? Math.min(PARRY_BASE_COOLDOWN * parryCooldownScale, parryCooldownOverride)
                : PARRY_BASE_COOLDOWN * parryCooldownScale;
        return new LowerHudStatus(
                arcWaveCooldownRemaining,
                ARC_WAVE_BASE_COOLDOWN * skillCooldownScale,
                parryCooldownRemaining,
                maxParryCd,
                isParrying(),
                dashCooldownRemaining,
                getRevivesRemaining(),
                maxRevives,
                isRevivesExhausted(),
                guaranteedBreakNextHit,
                perfectDodgeFlashRemaining,
                getEnchantFormName(),
                Math.max(0.0, enchantRemaining),
                downed,
                Math.max(0.0, reviveRemaining)
        );
    }

    /**
     * 开启/关闭阿锈自动追怪走砍 AI 辅助（纯确定性，不破坏回放一致）。
     */
    public void setAutoAssistEnabled(boolean enabled) {
        this.autoAssistEnabled = enabled;
        if (!enabled) {
            this.moveDir = 0;
        }
    }

    public boolean isAutoAssistEnabled() {
        return autoAssistEnabled;
    }

    /**
     * 处理来自玩家或指令源的输入指令。
     */
    public void handle(Command command) {
        if (command == null || !active) {
            return;
        }
        switch (command) {
            case Command.Move move -> {
                int clamped = Integer.compare(move.dir(), 0);
                moveDir = clamped;
                if (clamped != 0 && !downed) {
                    facing = clamped;
                }
            }
            case Command.Jump ignored -> jumpBufferRemaining = INPUT_BUFFER_SECONDS;
            case Command.Dash ignored -> dashBufferRemaining = INPUT_BUFFER_SECONDS;
            case Command.Attack ignored -> attackBufferRemaining = INPUT_BUFFER_SECONDS;
            case Command.ToggleAiAssist assist -> setAutoAssistEnabled(assist.lowerAi());
            case Command.CastCard cast -> {
                if (cast.slotIndex() == SLOT_RESERVED_PARRY) {
                    tryTriggerParryGuard();
                } else if (cast.slotIndex() == SLOT_RESERVED_ARC_WAVE) {
                    tryTriggerArcWave(cast.targetX(), cast.targetY());
                }
            }
            default -> {
                // 上层卡牌/策略指令由 UpperStrategySystem 处理
            }
        }
    }

    /**
     * 推进阿锈物理、输入缓冲、自动走砍 AI、三段连斩与冲刺状态。
     */
    public void update(double dt, WorldView world, List<EnemyView> currentEnemies) {
        if (!Double.isFinite(dt) || dt < 0.0) {
            throw new IllegalArgumentException("dt must be finite and non-negative");
        }
        if (!active || dt == 0.0) {
            return;
        }
        if (world != null) {
            this.currentAshMark = world.ashMark();
        }

        if (enchantRemaining > 0.0) {
            enchantRemaining = Math.max(0.0, enchantRemaining - dt);
            if (enchantRemaining <= 1e-9) {
                enchantRemaining = 0.0;
                enchantElement = null;
            }
        }

        hurtInvulnRemaining = Math.max(0.0, hurtInvulnRemaining - dt);
        dashInvulnRemaining = Math.max(0.0, dashInvulnRemaining - dt);
        dashCooldownRemaining = Math.max(0.0, dashCooldownRemaining - dt);
        attackCooldownRemaining = Math.max(0.0, attackCooldownRemaining - dt);
        arcWaveCooldownRemaining = Math.max(0.0, arcWaveCooldownRemaining - dt);
        parryCooldownRemaining = Math.max(0.0, parryCooldownRemaining - dt);
        parryActiveRemaining = Math.max(0.0, parryActiveRemaining - dt);
        perfectDodgeFlashRemaining = Math.max(0.0, perfectDodgeFlashRemaining - dt);
        if (attackPhase == AttackPhase.NONE) {
            comboWindowRemaining = Math.max(0.0, comboWindowRemaining - dt);
        }
        jumpBufferRemaining = Math.max(0.0, jumpBufferRemaining - dt);
        dashBufferRemaining = Math.max(0.0, dashBufferRemaining - dt);
        attackBufferRemaining = Math.max(0.0, attackBufferRemaining - dt);

        if (attackPhase == AttackPhase.NONE && comboWindowRemaining <= 0.0) {
            comboStep = 0;
        }

        if (downed) {
            if (enhancedMode && revivesUsed >= maxRevives) {
                reviveRemaining = 0.0;
                return;
            }
            reviveRemaining -= dt;
            if (reviveRemaining <= 1e-9) {
                downed = false;
                reviveRemaining = 0.0;
                hp = Math.max(1, maxHp / 2);
                hurtInvulnRemaining = 1.2 * hurtInvulnScale;
                if (enhancedMode) {
                    revivesUsed++;
                    revivePenaltyHandler.accept(REVIVE_BEACON_PENALTY);
                }
            }
            return;
        }

        List<EnemyView> sortedEnemies = sortAliveViews(currentEnemies);
        if (autoAssistEnabled) {
            applyDeterministicAutoAssist(sortedEnemies);
        }

        // 1. 冲刺触发与位移（带无敌帧、灰纹白垩冷却缩短与玻璃滑面加速；可随时取消普攻前摇/后摇）
        if (dashBufferRemaining > 0.0 && dashCooldownRemaining <= 0.0 && dashRemaining <= 0.0) {
            cancelActiveAttack();
            dashBufferRemaining = 0.0;
            dashRemaining = DASH_DURATION;
            dashInvulnRemaining = DASH_INVULN_DURATION;
            dashCooldownRemaining = getEffectiveDashCooldown(currentAshMark);
            afterimageTimer = 0.0;
            totalDashesPerformed++;
            pendingDashCues.add(new DashCue(x, y, facing));
        }

        if (dashRemaining > 0.0) {
            dashRemaining = Math.max(0.0, dashRemaining - dt);
            double dashScale = hazardZone != null ? hazardZone.dashSpeedScaleAt(x) : 1.0;
            x += facing * DASH_SPEED * dashScale * dt;
            afterimageTimer += dt;
            if (afterimageTimer >= AFTERIMAGE_INTERVAL) {
                afterimageTimer -= AFTERIMAGE_INTERVAL;
                pendingDashCues.add(new DashCue(x, y, facing));
            }
        } else if (moveDir != 0) {
            double moveScale = 1.0;
            if (isOnGround()) {
                if (attackPhase == AttackPhase.WINDUP || attackPhase == AttackPhase.ACTIVE) {
                    moveScale = 0.20;
                } else if (attackPhase == AttackPhase.RECOVERY) {
                    moveScale = 0.45;
                }
            }
            x += moveDir * getEffectiveMoveSpeed(currentAshMark) * moveScale * dt;
        }
        x = clampX(x);

        // 2. 跳跃与重力（土狼时间 + 0.12s 预输入缓冲 + 二段跳）
        boolean onGround = isOnGround();
        if (onGround && vy >= 0.0) {
            coyoteRemaining = COYOTE_TIME_SECONDS;
            airJumpsRemaining = MAX_AIR_JUMPS;
        } else {
            coyoteRemaining = Math.max(0.0, coyoteRemaining - dt);
        }

        if (jumpBufferRemaining > 0.0) {
            if (coyoteRemaining > 0.0) {
                jumpBufferRemaining = 0.0;
                coyoteRemaining = 0.0;
                vy = JUMP_VELOCITY;
                totalJumpsPerformed++;
            } else if (airJumpsRemaining > 0) {
                jumpBufferRemaining = 0.0;
                airJumpsRemaining--;
                vy = DOUBLE_JUMP_VELOCITY;
                totalJumpsPerformed++;
                pendingDashCues.add(new DashCue(x, y, facing));
            }
        }

        double gravityScale = hazardZone != null ? hazardZone.gravityScaleAt(x) : 1.0;
        vy += GRAVITY * gravityScale * dt;
        y += vy * dt;
        if (y >= GROUND_Y) {
            y = GROUND_Y;
            vy = 0.0;
            airJumpsRemaining = MAX_AIR_JUMPS;
        }

        // 3. 攻击状态机（轻—轻—重 + 收刀停顿，全部基于逻辑 Tick）
        if (attackPhase != AttackPhase.NONE) {
            advanceAttackPhase(dt, sortedEnemies);
        }
        if (attackPhase == AttackPhase.NONE && attackBufferRemaining > 0.0 && attackCooldownRemaining <= 0.0) {
            attackBufferRemaining = 0.0;
            startAttack(sortedEnemies);
        }
    }

    private void applyDeterministicAutoAssist(List<EnemyView> sortedEnemies) {
        if (sortedEnemies.isEmpty()) {
            moveDir = 0;
            return;
        }

        // 优先锁定受控/破绽敌人；其次选离信标最近（X 最小）的敌人；同分按 id 升序
        EnemyView target = null;
        for (EnemyView enemy : sortedEnemies) {
            if (target == null) {
                target = enemy;
                continue;
            }
            boolean ePriority = enemy.isControlled() || vulnerableChecker.test(enemy.id());
            boolean tPriority = target.isControlled() || vulnerableChecker.test(target.id());
            if (ePriority && !tPriority) {
                target = enemy;
            } else if (ePriority == tPriority) {
                if (enemy.x() < target.x() - 1e-6) {
                    target = enemy;
                } else if (Math.abs(enemy.x() - target.x()) <= 1e-6 && enemy.id() < target.id()) {
                    target = enemy;
                }
            }
        }

        double dx = target.x() - x;
        double absDx = Math.abs(dx);
        facing = dx >= 0.0 ? 1 : -1;

        double desiredRange = Math.max(70.0, baseAttackRange * 0.78);
        if (absDx > desiredRange) {
            moveDir = facing;
            if (absDx > 240.0 && dashCooldownRemaining <= 0.0 && dashRemaining <= 0.0) {
                dashBufferRemaining = INPUT_BUFFER_SECONDS;
            }
        } else {
            moveDir = 0;
            // 若目标是空中怪且高度较高，自动起跳/二段跳配合空中劈砍
            if (target.airborne() && target.y() < GROUND_Y - 95.0) {
                if (isOnGround() || airJumpsRemaining > 0) {
                    jumpBufferRemaining = INPUT_BUFFER_SECONDS;
                }
            }
            if (attackCooldownRemaining <= 0.0) {
                attackBufferRemaining = INPUT_BUFFER_SECONDS;
            }
        }
    }

    private void startAttack(List<EnemyView> sortedEnemies) {
        boolean airborneNow = y < GROUND_Y - 10.0;
        AttackType attackType;
        double lungeDistance;
        double reach;
        double verticalTol;
        int visualComboStep;
        double dmgMult;
        double windup;
        double activeDur;
        double recovery;

        if (dashRemaining > 0.0) {
            attackType = AttackType.DASH_THRUST;
            lungeDistance = DASH_THRUST_LUNGE;
            reach = Math.max(baseAttackRange, DASH_THRUST_RANGE);
            verticalTol = GROUND_VERTICAL_TOLERANCE;
            visualComboStep = 3;
            dmgMult = 1.25;
            windup = 0.0;
            activeDur = QUICK_ATTACK_ACTIVE;
            recovery = QUICK_ATTACK_RECOVERY;
            comboStep = 0;
            comboWindowRemaining = 0.0;
        } else if (airborneNow) {
            attackType = AttackType.AIR_CLEAVE;
            lungeDistance = 12.0;
            reach = baseAttackRange + 16.0;
            verticalTol = AIR_CLEAVE_VERTICAL_TOLERANCE;
            visualComboStep = 2;
            dmgMult = 1.15;
            windup = 0.0;
            activeDur = QUICK_ATTACK_ACTIVE;
            recovery = QUICK_ATTACK_RECOVERY;
            // 空中劈砍给予小幅滞空感
            vy = Math.min(vy, 60.0);
        } else {
            if (comboWindowRemaining <= 0.0 || comboStep >= 3) {
                comboStep = 1;
            } else {
                comboStep++;
            }
            visualComboStep = comboStep;
            verticalTol = GROUND_VERTICAL_TOLERANCE;
            switch (comboStep) {
                case 1 -> {
                    attackType = AttackType.COMBO_1;
                    lungeDistance = COMBO_STEP_1_LUNGE;
                    reach = baseAttackRange;
                    dmgMult = COMBO_1_DAMAGE_MULT;
                    windup = COMBO_1_WINDUP;
                    activeDur = COMBO_1_ACTIVE;
                    recovery = COMBO_1_RECOVERY;
                }
                case 2 -> {
                    attackType = AttackType.COMBO_2;
                    lungeDistance = COMBO_STEP_2_LUNGE;
                    reach = baseAttackRange + 8.0;
                    dmgMult = COMBO_2_DAMAGE_MULT;
                    windup = COMBO_2_WINDUP;
                    activeDur = COMBO_2_ACTIVE;
                    recovery = COMBO_2_RECOVERY;
                }
                default -> {
                    attackType = AttackType.COMBO_3;
                    lungeDistance = COMBO_STEP_3_LUNGE;
                    reach = baseAttackRange * COMBO_3_RANGE_MULT;
                    dmgMult = COMBO_3_DAMAGE_MULT;
                    windup = COMBO_3_WINDUP;
                    activeDur = COMBO_3_ACTIVE;
                    recovery = COMBO_3_RECOVERY;
                }
            }
        }

        double speedScale = Math.max(0.55, Math.min(1.5, attackCooldownScale));
        Element activeEnchant = enchantRemaining > 0.0 ? enchantElement : null;
        if (activeEnchant == Element.PURIFY_HEAT) {
            reach += 32.0;
        } else if (activeEnchant == Element.GALE_KNOCKBACK) {
            reach += 48.0;
        }

        double effectiveBase = enhancedMode ? baseWeaponDamage * ENHANCED_BASE_DAMAGE_SCALE : baseWeaponDamage;
        int stepBaseDamage = (int) Math.round(Math.round(effectiveBase * dmgMult) * meleeDamageMultiplier);

        this.activeAttackType = attackType;
        this.activeAttackComboStep = visualComboStep;
        this.activeWindupDuration = windup * speedScale;
        this.activeHitDuration = activeDur * speedScale;
        this.activeRecoveryDuration = recovery * speedScale;
        this.activeAttackLunge = lungeDistance;
        this.activeAttackReach = reach;
        this.activeAttackVerticalTol = verticalTol;
        this.activeAttackBaseDamage = stepBaseDamage;
        this.activeAttackEnchant = activeEnchant;
        this.attackStepElapsed = 0.0;
        this.activeSwingExecuted = false;
        this.activeSwingHitEnemyIds.clear();
        this.attackCooldownRemaining = activeWindupDuration + activeHitDuration + activeRecoveryDuration;
        this.lastAttackType = attackType;
        this.totalAttacksPerformed++;

        if (activeWindupDuration <= 1e-9) {
            this.attackPhase = AttackPhase.ACTIVE;
            executeSwingOnsetAndHitbox(sortedEnemies);
        } else {
            this.attackPhase = AttackPhase.WINDUP;
        }
    }

    private void advanceAttackPhase(double dt, List<EnemyView> sortedEnemies) {
        attackStepElapsed += dt;
        if (attackPhase == AttackPhase.WINDUP && attackStepElapsed + 1e-9 >= activeWindupDuration) {
            attackPhase = AttackPhase.ACTIVE;
            executeSwingOnsetAndHitbox(sortedEnemies);
        }
        if (attackPhase == AttackPhase.ACTIVE) {
            checkActiveSwingHits(sortedEnemies);
            if (attackStepElapsed + 1e-9 >= activeWindupDuration + activeHitDuration) {
                attackPhase = AttackPhase.RECOVERY;
            }
        }
        if (attackPhase == AttackPhase.RECOVERY
                && attackStepElapsed + 1e-9 >= activeWindupDuration + activeHitDuration + activeRecoveryDuration) {
            AttackType finished = activeAttackType;
            attackPhase = AttackPhase.NONE;
            activeAttackType = null;
            activeAttackComboStep = 0;
            attackStepElapsed = 0.0;
            activeWindupDuration = 0.0;
            activeHitDuration = 0.0;
            activeRecoveryDuration = 0.0;
            activeAttackLunge = 0.0;
            activeAttackReach = 0.0;
            activeAttackVerticalTol = 0.0;
            activeAttackBaseDamage = 0;
            activeAttackEnchant = null;
            activeSwingExecuted = false;
            activeSwingHitEnemyIds.clear();
            attackCooldownRemaining = 0.0;
            if (finished == AttackType.COMBO_1 || finished == AttackType.COMBO_2) {
                comboWindowRemaining = COMBO_CHAIN_RESET_SECONDS;
            } else {
                comboStep = 0;
                comboWindowRemaining = 0.0;
            }
        }
    }

    private void executeSwingOnsetAndHitbox(List<EnemyView> sortedEnemies) {
        if (activeSwingExecuted) {
            return;
        }
        activeSwingExecuted = true;

        // 前冲步位移（严格钳制在战场边界内）
        x = clampX(x + facing * activeAttackLunge);

        pendingSlashCues.add(new SlashCue(
                x, y - 8.0, facing, activeAttackComboStep, activeAttackEnchant, activeAttackType, getAshPolarity()));

        // 附魔形态【音波共振刃】或词条【三段电弧】自动发射穿透电弧波
        if (activeAttackEnchant == Element.SONIC_STUN) {
            arcWaveSpawner.spawn(x + facing * 18.0, y - 10.0, facing, 0.0,
                    Math.max(16, (int) Math.round(activeAttackBaseDamage * 0.85)), Element.SONIC_STUN);
        } else if (arcFinisherEnabled && activeAttackType == AttackType.COMBO_3) {
            arcWaveSpawner.spawn(x + facing * 18.0, y - 10.0, facing, 0.0,
                    Math.max(22, (int) Math.round(activeAttackBaseDamage * 0.90)),
                    activeAttackEnchant != null ? activeAttackEnchant : Element.SONIC_STUN);
        }

        checkActiveSwingHits(sortedEnemies);
    }

    private void checkActiveSwingHits(List<EnemyView> sortedEnemies) {
        if (sortedEnemies == null || sortedEnemies.isEmpty() || activeAttackType == null) {
            return;
        }
        boolean consumedGuaranteedBreak = false;
        double breakMult = (enhancedMode ? ENHANCED_BREAK_MULTIPLIER : BREAK_STRIKE_MULTIPLIER) + breakMultiplierBonus;

        for (EnemyView enemy : sortedEnemies) {
            if (!activeSwingHitEnemyIds.add(enemy.id())) {
                continue;
            }
            double signedDx = (enemy.x() - x) * facing;
            double absDy = Math.abs(enemy.y() - y);
            if (signedDx < -32.0 || signedDx > activeAttackReach + enemy.radius()
                    || absDy > enemy.radius() + activeAttackVerticalTol) {
                activeSwingHitEnemyIds.remove(enemy.id());
                continue;
            }

            int damage = activeAttackBaseDamage;
            if (activeAttackEnchant != null) {
                damage = (int) Math.round(damage * ENCHANT_DAMAGE_MULTIPLIER);
                if (activeAttackEnchant == Element.PURIFY_HEAT) {
                    damage += enhancedMode ? 18 : HEAT_ENCHANT_BONUS;
                } else if (activeAttackEnchant == Element.SPORE_SLOW) {
                    heal(6);
                }
            }

            boolean isBreakStrike = guaranteedBreakNextHit
                    || enemy.isControlled()
                    || vulnerableChecker.test(enemy.id());
            if (isBreakStrike) {
                consumedGuaranteedBreak = true;
                damage = (int) Math.round(damage * breakMult);
                totalBreakStrikes++;
                pendingBreakStrikeIds.add(enemy.id());
                eventBus.publish(new GameEvent.BreakStrikeTriggered(
                        enemy.id(),
                        enemy.x(),
                        enemy.y(),
                        damage
                ));
            }

            // 先发伤害（含 fromMelee=true，确保近战击杀额外蓝尘回传）
            eventBus.publish(new GameEvent.DamageRequest(
                    enemy.id(),
                    damage,
                    activeAttackEnchant,
                    true
            ));

            // 进阶模式一二段带微击退硬直，三段重劈带显著击退与硬直
            if (activeAttackType == AttackType.COMBO_3) {
                hitFeedbackHandler.onMeleeHit(enemy.id(), facing, 58.0, 0.36);
            } else if (enhancedMode && (activeAttackType == AttackType.COMBO_1 || activeAttackType == AttackType.COMBO_2)) {
                double kb = activeAttackType == AttackType.COMBO_1 ? 16.0 : 22.0;
                hitFeedbackHandler.onMeleeHit(enemy.id(), facing, kb, 0.24);
            }

            // 再触发三段重斩击退或武器附魔元素状态请求
            if (activeAttackEnchant == Element.SPORE_SLOW) {
                eventBus.publish(new GameEvent.StatusRequest(
                        enemy.id(),
                        Element.SPORE_SLOW,
                        SPORE_ENCHANT_SLOW_SECONDS
                ));
            } else if (activeAttackEnchant == Element.SONIC_STUN) {
                eventBus.publish(new GameEvent.StatusRequest(
                        enemy.id(),
                        Element.SONIC_STUN,
                        SONIC_ENCHANT_STUN_SECONDS
                ));
            } else if (activeAttackEnchant == Element.GALE_KNOCKBACK || activeAttackType == AttackType.COMBO_3) {
                eventBus.publish(new GameEvent.StatusRequest(
                        enemy.id(),
                        Element.GALE_KNOCKBACK,
                        1.0
                ));
            }

            pendingHitImpactCues.add(new HitImpactCue(
                    enemy.x(),
                    enemy.y(),
                    activeAttackComboStep,
                    activeAttackType == AttackType.COMBO_3,
                    isBreakStrike
            ));
            totalHitsLanded++;
        }
        if (consumedGuaranteedBreak) {
            guaranteedBreakNextHit = false;
        }
    }

    /**
     * 检查与存活敌人的贴身接触伤害（冲刺无敌帧或受伤无敌帧内免疫）。
     *
     * @return 是否实际承受了接触伤害
     */
    public boolean checkEnemyContact(List<EnemyEntity> sortedAliveEnemies) {
        if (!active || downed || isInvincible() || sortedAliveEnemies == null || sortedAliveEnemies.isEmpty()) {
            return false;
        }
        for (EnemyEntity enemy : sortedAliveEnemies) {
            if (enemy == null || !enemy.isAlive() || enemy.isStunned()) {
                continue;
            }
            if (enemy.getState() == EnemyState.EXPLODING) {
                continue;
            }
            double radius = WaveSpawner.radiusFor(enemy.getEnemyDefId());
            if (Math.abs(enemy.getX() - x) <= radius + CONTACT_HALF_WIDTH
                    && Math.abs(enemy.getY() - y) <= radius + CONTACT_HALF_HEIGHT) {
                return applyDamage(Math.max(6, enemy.getDamage()), enemy.getX());
            }
        }
        return false;
    }

    /**
     * 结算对阿锈的直接伤害（含孢鼠自爆溅射）。冲刺无敌、弹反架势或倒地期间免疫。
     */
    public boolean applyDamage(int damage, double sourceX) {
        if (!active || downed || isInvincible() || isParrying() || damage <= 0) {
            return false;
        }
        hp = Math.max(minHpFloor, hp - damage);
        hurtInvulnRemaining = getEffectiveHurtInvulnSeconds(currentAshMark);
        double pushDir = sourceX >= x ? -1.0 : 1.0;
        x = clampX(x + pushDir * 34.0);
        if (hp <= 0) {
            cancelActiveAttack();
            downed = true;
            moveDir = 0;
            dashRemaining = 0.0;
            if (enhancedMode) {
                if (revivesUsed >= maxRevives) {
                    reviveRemaining = 0.0;
                } else {
                    reviveRemaining = (revivesUsed == 0)
                            ? ENHANCED_REVIVE_FIRST_SEC
                            : ENHANCED_REVIVE_SECOND_SEC;
                }
            } else {
                reviveRemaining = REVIVE_SECONDS;
            }
        }
        return true;
    }

    /**
     * 供 {@link EnemyCombatSystem.CombatHooks} 判定当前近战伤害是否已由阿锈发布过 {@link GameEvent.BreakStrikeTriggered}。
     */
    public boolean consumePendingBreakStrike(int enemyId) {
        return pendingBreakStrikeIds.remove(enemyId);
    }

    /**
     * 生成供 {@link WorldView#lower()} 使用的只读快照。
     */
    public PlayerView snapshot() {
        if (!active) {
            return PlayerView.inactive();
        }
        return new PlayerView(
                true,
                x,
                y,
                facing,
                hp,
                maxHp,
                downed,
                enchantRemaining > 0.0 ? enchantElement : null,
                Math.max(0.0, enchantRemaining)
        );
    }

    public List<SlashCue> drainSlashCues() {
        if (pendingSlashCues.isEmpty()) {
            return List.of();
        }
        List<SlashCue> copy = List.copyOf(pendingSlashCues);
        pendingSlashCues.clear();
        return copy;
    }

    public List<DashCue> drainDashCues() {
        if (pendingDashCues.isEmpty()) {
            return List.of();
        }
        List<DashCue> copy = List.copyOf(pendingDashCues);
        pendingDashCues.clear();
        return copy;
    }

    /**
     * 将累积的刀光与冲刺残影表现提示交给 M1 {@link GameJuiceManager} 绘制。
     */
    public void drainVisualCues(GameJuiceManager juiceManager) {
        List<SlashCue> slashes = drainSlashCues();
        List<DashCue> dashes = drainDashCues();
        if (juiceManager == null) {
            return;
        }
        for (SlashCue s : slashes) {
            juiceManager.spawnMeleeSlash(s.x(), s.y(), s.facing(), s.comboStep(), s.enchant(), s.ashPolarity());
        }
        for (DashCue d : dashes) {
            juiceManager.spawnDashAfterimage(d.x(), d.y(), d.facing());
        }
    }

    private static List<EnemyView> sortAliveViews(List<EnemyView> views) {
        if (views == null || views.isEmpty()) {
            return List.of();
        }
        List<EnemyView> alive = new ArrayList<>(views.size());
        for (EnemyView view : views) {
            if (view != null && view.hp() > 0) {
                alive.add(view);
            }
        }
        alive.sort(Comparator.comparingInt(EnemyView::id));
        return alive;
    }

    private static double clampX(double value) {
        return Math.max(MIN_X, Math.min(MAX_X, value));
    }

    public boolean isActive() {
        return active;
    }

    public boolean isInvincible() {
        return dashInvulnRemaining > 0.0 || hurtInvulnRemaining > 0.0;
    }

    public boolean isDashing() {
        return dashRemaining > 0.0;
    }

    public boolean isOnGround() {
        return y >= GROUND_Y - 0.01;
    }

    public boolean isDowned() {
        return downed;
    }

    public double getX() {
        return x;
    }

    public double getY() {
        return y;
    }

    public double getVy() {
        return vy;
    }

    public int getHp() {
        return hp;
    }

    public int getMaxHp() {
        return maxHp;
    }

    public int getFacing() {
        return facing;
    }

    public int getAirJumpsRemaining() {
        return airJumpsRemaining;
    }

    public int getComboStep() {
        return comboStep;
    }

    public AttackType getLastAttackType() {
        return lastAttackType;
    }

    public int getBaseWeaponDamage() {
        return baseWeaponDamage;
    }

    public Element getEnchantElement() {
        return enchantRemaining > 0.0 ? enchantElement : null;
    }

    public double getEnchantRemaining() {
        return enchantRemaining;
    }

    public int getTotalAttacksPerformed() {
        return totalAttacksPerformed;
    }

    public int getTotalHitsLanded() {
        return totalHitsLanded;
    }

    public int getTotalBreakStrikes() {
        return totalBreakStrikes;
    }

    public int getTotalDashesPerformed() {
        return totalDashesPerformed;
    }

    public int getTotalJumpsPerformed() {
        return totalJumpsPerformed;
    }

    public int getTotalArcWavesFired() {
        return totalArcWavesFired;
    }

    public AttackPhase getAttackPhase() {
        return attackPhase;
    }

    public AttackType getActiveAttackType() {
        return activeAttackType;
    }

    public int getActiveAttackComboStep() {
        return activeAttackComboStep;
    }

    public double getAttackStepElapsed() {
        return attackStepElapsed;
    }

    public double getAttackStepTotalDuration() {
        return activeWindupDuration + activeHitDuration + activeRecoveryDuration;
    }

    public double getAttackWindupDuration() {
        return activeWindupDuration;
    }

    public double getAttackActiveDuration() {
        return activeHitDuration;
    }

    public double getAttackRecoveryDuration() {
        return activeRecoveryDuration;
    }

    public List<HitImpactCue> drainHitImpactCues() {
        if (pendingHitImpactCues.isEmpty()) {
            return List.of();
        }
        List<HitImpactCue> copy = List.copyOf(pendingHitImpactCues);
        pendingHitImpactCues.clear();
        return copy;
    }

    public GameMode getGameplayMode() {
        return gameplayMode;
    }
}
