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
    public static final double COMBO_WINDOW = 0.85;
    public static final double COMBO_STEP_1_LUNGE = 18.0;
    public static final double COMBO_STEP_2_LUNGE = 24.0;
    public static final double COMBO_STEP_3_LUNGE = 42.0;
    public static final double DASH_THRUST_LUNGE = 36.0;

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
    private static final double CONTACT_HALF_WIDTH = 14.0;
    private static final double CONTACT_HALF_HEIGHT = 24.0;

    public enum AttackType {
        COMBO_1,
        COMBO_2,
        COMBO_3,
        DASH_THRUST,
        AIR_CLEAVE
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
            AttackType attackType
    ) {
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
    private int totalAttacksPerformed;
    private int totalHitsLanded;
    private int totalBreakStrikes;

    private Element enchantElement;
    private double enchantRemaining;

    private boolean autoAssistEnabled;
    private Predicate<Integer> vulnerableChecker = ignored -> false;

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
        comboWindowRemaining = Math.max(0.0, comboWindowRemaining - dt);
        jumpBufferRemaining = Math.max(0.0, jumpBufferRemaining - dt);
        dashBufferRemaining = Math.max(0.0, dashBufferRemaining - dt);
        attackBufferRemaining = Math.max(0.0, attackBufferRemaining - dt);

        if (comboWindowRemaining <= 0.0) {
            comboStep = 0;
        }

        if (downed) {
            reviveRemaining -= dt;
            if (reviveRemaining <= 1e-9) {
                downed = false;
                reviveRemaining = 0.0;
                hp = MAX_HP / 2;
                hurtInvulnRemaining = 1.2;
            }
            return;
        }

        List<EnemyView> sortedEnemies = sortAliveViews(currentEnemies);
        if (autoAssistEnabled) {
            applyDeterministicAutoAssist(sortedEnemies);
        }

        // 1. 冲刺触发与位移（带无敌帧与残影提示）
        if (dashBufferRemaining > 0.0 && dashCooldownRemaining <= 0.0 && dashRemaining <= 0.0) {
            dashBufferRemaining = 0.0;
            dashRemaining = DASH_DURATION;
            dashInvulnRemaining = DASH_INVULN_DURATION;
            dashCooldownRemaining = DASH_COOLDOWN;
            afterimageTimer = 0.0;
            pendingDashCues.add(new DashCue(x, y, facing));
        }

        if (dashRemaining > 0.0) {
            dashRemaining = Math.max(0.0, dashRemaining - dt);
            x += facing * DASH_SPEED * dt;
            afterimageTimer += dt;
            if (afterimageTimer >= AFTERIMAGE_INTERVAL) {
                afterimageTimer -= AFTERIMAGE_INTERVAL;
                pendingDashCues.add(new DashCue(x, y, facing));
            }
        } else if (moveDir != 0) {
            x += moveDir * MOVE_SPEED * dt;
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
            } else if (airJumpsRemaining > 0) {
                jumpBufferRemaining = 0.0;
                airJumpsRemaining--;
                vy = DOUBLE_JUMP_VELOCITY;
                pendingDashCues.add(new DashCue(x, y, facing));
            }
        }

        vy += GRAVITY * dt;
        y += vy * dt;
        if (y >= GROUND_Y) {
            y = GROUND_Y;
            vy = 0.0;
            airJumpsRemaining = MAX_AIR_JUMPS;
        }

        // 3. 攻击判定（冲刺穿刺斩 / 空中劈砍 / 地面三段连斩）
        if (attackBufferRemaining > 0.0 && attackCooldownRemaining <= 0.0) {
            attackBufferRemaining = 0.0;
            performAttack(sortedEnemies);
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

    private void performAttack(List<EnemyView> sortedEnemies) {
        boolean airborneNow = y < GROUND_Y - 10.0;
        AttackType attackType;
        double lungeDistance;
        double reach;
        double verticalTol;
        int visualComboStep;
        int stepBaseDamage;

        if (dashRemaining > 0.0) {
            attackType = AttackType.DASH_THRUST;
            lungeDistance = DASH_THRUST_LUNGE;
            reach = DASH_THRUST_RANGE;
            verticalTol = GROUND_VERTICAL_TOLERANCE;
            visualComboStep = 3;
            stepBaseDamage = (int) Math.round(baseWeaponDamage * 1.25);
            comboStep = 0;
            comboWindowRemaining = 0.0;
        } else if (airborneNow) {
            attackType = AttackType.AIR_CLEAVE;
            lungeDistance = 12.0;
            reach = baseAttackRange + 16.0;
            verticalTol = AIR_CLEAVE_VERTICAL_TOLERANCE;
            visualComboStep = 2;
            stepBaseDamage = (int) Math.round(baseWeaponDamage * 1.15);
            // 空中劈砍给予小幅滞空感
            vy = Math.min(vy, 60.0);
        } else {
            if (comboWindowRemaining <= 0.0 || comboStep >= 3) {
                comboStep = 1;
            } else {
                comboStep++;
            }
            visualComboStep = comboStep;
            comboWindowRemaining = COMBO_WINDOW;
            switch (comboStep) {
                case 1 -> {
                    attackType = AttackType.COMBO_1;
                    lungeDistance = COMBO_STEP_1_LUNGE;
                    reach = baseAttackRange;
                    stepBaseDamage = (int) Math.round(baseWeaponDamage * 0.85);
                }
                case 2 -> {
                    attackType = AttackType.COMBO_2;
                    lungeDistance = COMBO_STEP_2_LUNGE;
                    reach = baseAttackRange + 8.0;
                    stepBaseDamage = baseWeaponDamage;
                }
                default -> {
                    attackType = AttackType.COMBO_3;
                    lungeDistance = COMBO_STEP_3_LUNGE;
                    reach = baseAttackRange + COMBO_3_RANGE_BONUS;
                    stepBaseDamage = (int) Math.round(baseWeaponDamage * 1.50);
                }
            }
            verticalTol = GROUND_VERTICAL_TOLERANCE;
        }

        attackCooldownRemaining = ATTACK_COOLDOWN;
        lastAttackType = attackType;
        totalAttacksPerformed++;

        // 前冲步位移（严格钳制在战场边界内）
        x = clampX(x + facing * lungeDistance);

        Element activeEnchant = enchantRemaining > 0.0 ? enchantElement : null;
        pendingSlashCues.add(new SlashCue(x, y - 8.0, facing, visualComboStep, activeEnchant, attackType));

        if (sortedEnemies.isEmpty()) {
            return;
        }

        for (EnemyView enemy : sortedEnemies) {
            double signedDx = (enemy.x() - x) * facing;
            double absDy = Math.abs(enemy.y() - y);
            if (signedDx < -32.0 || signedDx > reach + enemy.radius()) {
                continue;
            }
            if (absDy > enemy.radius() + verticalTol) {
                continue;
            }

            int damage = stepBaseDamage;
            if (activeEnchant != null) {
                damage = (int) Math.round(damage * ENCHANT_DAMAGE_MULTIPLIER);
                if (activeEnchant == Element.PURIFY_HEAT) {
                    damage += HEAT_ENCHANT_BONUS;
                }
            }

            boolean isBreakStrike = enemy.isControlled() || vulnerableChecker.test(enemy.id());
            if (isBreakStrike) {
                damage = (int) Math.round(damage * BREAK_STRIKE_MULTIPLIER);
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
                    activeEnchant,
                    true
            ));

            // 再触发三段重斩击退或武器附魔元素状态请求
            if (activeEnchant == Element.SPORE_SLOW) {
                eventBus.publish(new GameEvent.StatusRequest(
                        enemy.id(),
                        Element.SPORE_SLOW,
                        SPORE_ENCHANT_SLOW_SECONDS
                ));
            } else if (activeEnchant == Element.SONIC_STUN) {
                eventBus.publish(new GameEvent.StatusRequest(
                        enemy.id(),
                        Element.SONIC_STUN,
                        SONIC_ENCHANT_STUN_SECONDS
                ));
            } else if (activeEnchant == Element.GALE_KNOCKBACK || attackType == AttackType.COMBO_3) {
                eventBus.publish(new GameEvent.StatusRequest(
                        enemy.id(),
                        Element.GALE_KNOCKBACK,
                        1.0
                ));
            }

            totalHitsLanded++;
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
     * 结算对阿锈的直接伤害（含孢鼠自爆溅射）。冲刺无敌或倒地期间免疫。
     */
    public boolean applyDamage(int damage, double sourceX) {
        if (!active || downed || isInvincible() || damage <= 0) {
            return false;
        }
        hp = Math.max(0, hp - damage);
        hurtInvulnRemaining = HURT_INVULN_SECONDS;
        double pushDir = sourceX >= x ? -1.0 : 1.0;
        x = clampX(x + pushDir * 34.0);
        if (hp <= 0) {
            downed = true;
            reviveRemaining = REVIVE_SECONDS;
            moveDir = 0;
            dashRemaining = 0.0;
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
                MAX_HP,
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
            juiceManager.spawnMeleeSlash(s.x(), s.y(), s.facing(), s.comboStep(), s.enchant());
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

    public GameMode getGameplayMode() {
        return gameplayMode;
    }
}
