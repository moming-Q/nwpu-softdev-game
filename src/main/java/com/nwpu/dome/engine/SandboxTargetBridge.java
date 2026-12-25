package com.nwpu.dome.engine;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.GameSystem;
import com.nwpu.dome.api.PlayerView;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.WorldView;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;

/**
 * M1 × M2 联调专用占位靶场桥接器（实现 {@link GameSystem}）。
 *
 * <p><b>职责：</b>
 * 在 M3 {@code CombatArenaSystem} 正式合入前，承接 M2 {@code UpperStrategySystem}
 * 通过 {@link EventBus} 发布的全部战斗请求（单体射线伤害、范围卡牌效果、控场状态、下层武器附魔、Boss 阶段切换），
 * 提供一只可移动、可受击、可被控场/击退/打断蓄力、死亡后自动重生并回传真实
 * {@link GameEvent.EnemyKilled}（补充蓝尘与得分）的联调靶怪，并在 Canvas 上绘制射线、AOE 扩散光环、
 * Boss 蓄力警示条与对象池伤害飘字。</p>
 *
 * <p><b>设计原因：</b>
 * <ul>
 *   <li><b>零侵入热插拔：</b>不修改任何 {@code api.*}、{@code strategy.*}、{@code combat.*} 或 {@code system.*} 文件，
 *       等 M3 {@code CombatArenaSystem} 合入后，仅需在 {@code DomeApplication} 中 1 行替换即可退役；</li>
 *   <li><b>渲染零特效开销：</b>严格禁止调用 {@code GraphicsContext.setEffect(...)}，所有 {@link Color}、{@link Font}
 *       均静态预缓存；</li>
 *   <li><b>对象池零抖动：</b>信标射线、AOE 扩散环与伤害飘字统一经由 {@link ObjectPool} 复用，
 *       过期回收采用交换删除（Swap-Remove）保证 O(1) 时间复杂度。</li>
 * </ul></p>
 *
 * <p><b>答辩怎么讲：</b>
 * “这是一个可热插拔的 M1 侧联调靶场。在 M3 战斗实体系统并行开发期间，它让 M2 的抽卡、合成、四元素 AOE、
 * 自动射线炮台、附魔与声波打断 Boss 全部先跑通闭环；等 M3 合入时只需在装配层换掉 1 行构造代码，
 * 业务模块之间零耦合、零返工。”</p>
 */
public final class SandboxTargetBridge implements GameSystem {

    // ===== 场地与数值常量 =====
    private static final double BEACON_MUZZLE_X = 96.0;
    private static final double BEACON_MUZZLE_Y = 396.0;

    private static final double NORMAL_START_X = 1080.0;
    private static final double RESPAWN_X = 1180.0;
    private static final double MIN_X = 240.0;
    private static final double KNOCKBACK_STEP = 120.0;
    private static final double KNOCKBACK_MAX_X = 1210.0;
    private static final double NORMAL_Y = 508.0;
    private static final double BOSS_Y = 474.0;

    private static final double MITE_SPEED = 48.0;
    private static final double BOSS_SPEED = 24.0;
    private static final double SLOW_MULTIPLIER = 0.5;

    private static final double HIT_FLASH_DURATION = 0.14;
    private static final double RESPAWN_DELAY = 0.8;
    private static final double BOSS_CHARGE_INTERVAL = 8.0;
    private static final double BOSS_CHARGE_DURATION = 3.0;
    private static final int INTERRUPT_BREAK_DAMAGE = 20;

    private static final double BEAM_DURATION = 0.18;
    private static final double RING_DURATION = 0.45;
    private static final double RING_VISUAL_MAX_RADIUS = 260.0;
    private static final double TEXT_DURATION = 0.85;
    private static final double TEXT_EMPHASIS_DURATION = 1.05;

    private static final double LOWER_PLAYER_X = 360.0;
    private static final double LOWER_PLAYER_Y = 510.0;
    private static final double LOWER_MIN_X = 185.0;
    private static final double LOWER_MAX_X = 1225.0;
    private static final double LOWER_MOVE_SPEED = 315.0;
    private static final double LOWER_JUMP_VELOCITY = -520.0;
    private static final double LOWER_GRAVITY = 1450.0;
    private static final double LOWER_DASH_SPEED = 680.0;
    private static final double LOWER_DASH_DURATION = 0.18;
    private static final double LOWER_DASH_COOLDOWN = 0.58;
    private static final double LOWER_AFTERIMAGE_INTERVAL = 0.045;
    private static final double LOWER_ATTACK_COOLDOWN = 0.22;
    private static final double LOWER_COMBO_WINDOW = 0.80;
    private static final double LOWER_INPUT_BUFFER = 0.12;
    private static final double LOWER_MELEE_RANGE = 132.0;
    private static final double LOWER_MELEE_VERTICAL_TOL = 82.0;
    private static final int LOWER_MAX_HP = 100;
    private static final double LOWER_HURT_INVULN = 0.90;
    private static final double LOWER_REVIVE_SECONDS = 3.0;
    private static final double ENEMY_BEACON_ATTACK_INTERVAL = 1.40;
    private static final int BOSS_UNINTERRUPTED_BLAST_DAMAGE = 25;

    private static final double LUNGE_STEP_1 = 18.0;
    private static final double LUNGE_STEP_2 = 24.0;
    private static final double LUNGE_STEP_3 = 42.0;
    private static final double LUNGE_DASH_PIERCE = 54.0;
    private static final double LUNGE_AIR_CLEAVE = 14.0;
    private static final double AIR_HANG_DURATION = 0.09;
    private static final double AIR_CLEAVE_DROP_VY = 260.0;

    /** 下层近战攻击招式类型（供手感校验与动作统计使用）。 */
    public enum AttackStyle {
        NONE, GROUND_COMBO_1, GROUND_COMBO_2, GROUND_COMBO_3, DASH_PIERCE, AIR_CLEAVE
    }

    private static final double CHARGE_BAR_WIDTH = 186.0;
    private static final double CHARGE_BAR_HEIGHT = 9.0;
    private static final String BOSS_CHARGE_TEXT = "蓄力喷吐中！按 [T] 声波打断";
    private static final String INTERRUPT_TEXT = "打断!";

    // ===== 预缓存颜色与字体（零每帧堆分配） =====
    private static final Color COLOR_DEFAULT = Color.web("#7dd3fc");
    private static final Color COLOR_HEAT = Color.web("#ff9f43");
    private static final Color COLOR_SPORE = Color.web("#2ee59d");
    private static final Color COLOR_SONIC = Color.web("#38bdf8");
    private static final Color COLOR_GALE = Color.web("#e0fbff");
    private static final Color COLOR_GOLD = Color.web("#ffd166");
    private static final Color COLOR_CORE_WHITE = Color.rgb(255, 255, 255, 0.92);
    private static final Color COLOR_HIT_FLASH = Color.rgb(255, 255, 255, 0.45);
    private static final Color COLOR_BAR_BG = Color.rgb(12, 16, 22, 0.84);
    private static final Color COLOR_BAR_BORDER = Color.rgb(255, 209, 102, 0.78);
    private static final Color COLOR_BAR_FILL_START = Color.web("#ff9f43");
    private static final Color COLOR_BAR_FILL_URGENT = Color.web("#ff4d6d");
    private static final Color COLOR_TEXT_SHADOW = Color.rgb(8, 12, 18, 0.82);

    private static final Font FONT_DAMAGE = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 16);
    private static final Font FONT_EMPHASIS = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 20);
    private static final Font FONT_BOSS_WARN = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 13);

    // ===== 构造依赖 =====
    private final EventBus eventBus;
    private final ConfigRepository configRepository;
    private final int levelId;
    private final GameMode gameplayMode;

    // ===== 靶怪运行状态 =====
    private int currentEnemyId = 1;
    private int currentEnemyDefId;
    private String currentEnemyName;
    private double enemyX;
    private double enemyY;
    private double currentEnemyRadius;
    private double moveSpeed = MITE_SPEED;
    private int hp;
    private int maxHp;
    private int blueDustReward;
    private int scoreReward;
    private boolean boss;
    private int bossPhase;
    private boolean alive = true;
    private double respawnRemaining = 0.0;
    private int killCount = 0;

    // ===== 受击、控场与 Boss 蓄力状态 =====
    private double hitFlashRemaining = 0.0;
    private double hitStaggerRemaining = 0.0;
    private double stunRemaining = 0.0;
    private double slowRemaining = 0.0;
    private boolean bossCharging = false;
    private double bossChargeTimer = 0.0;
    private double bossChargeRemaining = 0.0;

    // ===== 下层先锋阿锈动作、物理、连段与附魔状态 =====
    private double lowerX = LOWER_PLAYER_X;
    private double lowerY = LOWER_PLAYER_Y;
    private double lowerVy = 0.0;
    private int lowerMoveDir = 0;
    private int lowerFacing = 1;
    private int lowerHp = LOWER_MAX_HP;
    private boolean lowerDowned = false;
    private double lowerReviveRemaining = 0.0;
    private double lowerHurtInvuln = 0.0;
    private double lowerDashRemaining = 0.0;
    private double lowerDashCooldown = 0.0;
    private double lowerAfterimageTimer = 0.0;
    private double lowerAttackCooldown = 0.0;
    private int lowerComboStep = 0;
    private double lowerComboWindowRemaining = 0.0;
    private double lowerAirHangRemaining = 0.0;
    private boolean lowerAirCleavePending = false;
    private AttackStyle lastAttackStyle = AttackStyle.NONE;
    private double jumpBufferRemaining = 0.0;
    private double dashBufferRemaining = 0.0;
    private double attackBufferRemaining = 0.0;
    private double coyoteRemaining = 0.0;
    private double enemyBeaconAttackCooldown = 0.0;
    private int enemyContactDamage = 10;

    private Element enchantElement = null;
    private double enchantRemaining = 0.0;

    // 供渲染层每帧消费的纯表现提示队列（不参与任何逻辑或确定性哈希）
    private record SlashCue(double x, double y, int facing, int comboStep, Element enchant) {}
    private record DashCue(double x, double y, int facing) {}
    private record HitCue(double x, double y, int slashDir, Element element, boolean crit, int sparkCount) {}
    private final List<SlashCue> pendingSlashCues = new ArrayList<>(8);
    private final List<DashCue> pendingDashCues = new ArrayList<>(8);
    private final List<HitCue> pendingHitCues = new ArrayList<>(8);

    // ===== 对象池与活跃特效列表 =====
    private final ObjectPool<BeamEffect> beamPool = new ObjectPool<>(BeamEffect::new, BeamEffect::reset, 8, 64);
    private final ObjectPool<AoeRing> ringPool = new ObjectPool<>(AoeRing::new, AoeRing::reset, 8, 48);
    private final ObjectPool<FloatingText> textPool = new ObjectPool<>(FloatingText::new, FloatingText::reset, 16, 128);

    private final List<BeamEffect> activeBeams = new ArrayList<>(16);
    private final List<AoeRing> activeRings = new ArrayList<>(16);
    private final List<FloatingText> activeTexts = new ArrayList<>(32);

    /**
     * 构造 M1 × M2 联调占位靶场并自动订阅 {@link EventBus} 相关事件。
     *
     * @param eventBus         同步事件总线
     * @param configRepository 配置仓库（预留给后续读取参数）
     * @param levelId          当前关卡 ID（第 3 关默认生成 Boss《潮喉》联调靶）
     * @param gameplayMode     当前玩法模式（{@link GameMode#UPPER_ONLY} 时下层快照返回 inactive）
     */
    public SandboxTargetBridge(EventBus eventBus,
                               ConfigRepository configRepository,
                               int levelId,
                               GameMode gameplayMode) {
        this.eventBus = eventBus;
        this.configRepository = configRepository;
        this.levelId = levelId;
        this.gameplayMode = gameplayMode == null ? GameMode.DUAL_SYNC : gameplayMode;

        if (levelId == 3) {
            configureAsBoss(1, NORMAL_START_X);
        } else {
            configureAsMite(NORMAL_START_X);
        }

        if (eventBus != null) {
            subscribeEvents(eventBus);
        }
    }

    private void subscribeEvents(EventBus bus) {
        bus.subscribe(GameEvent.DamageRequest.class, this::onDamageRequest);
        bus.subscribe(GameEvent.AreaEffectRequest.class, this::onAreaEffectRequest);
        bus.subscribe(GameEvent.StatusRequest.class, this::onStatusRequest);
        bus.subscribe(GameEvent.WeaponEnchanted.class, this::onWeaponEnchanted);
        bus.subscribe(GameEvent.WaveOrBossChanged.class, this::onWaveOrBossChanged);
    }

    private void onDamageRequest(GameEvent.DamageRequest e) {
        if (!alive || e.targetEnemyId() != currentEnemyId) {
            return;
        }
        int dmg = Math.max(0, e.baseAmount());
        hitFlashRemaining = HIT_FLASH_DURATION;
        if (!e.fromMelee()) {
            spawnBeam(BEACON_MUZZLE_X, BEACON_MUZZLE_Y, enemyX, enemyY, e.element());
        }
        spawnText(enemyX, enemyY - currentEnemyRadius - 14.0, "-" + dmg, colorForElement(e.element()), e.fromMelee() && dmg >= 40);
        applyDamage(dmg, e.element(), e.fromMelee());
    }

    @Override
    public void handle(Command command, WorldView world) {
        if (command == null || gameplayMode == GameMode.UPPER_ONLY) {
            return;
        }
        switch (command) {
            case Command.Move move -> {
                int clamped = Integer.compare(move.dir(), 0);
                lowerMoveDir = clamped;
                if (clamped != 0 && !lowerDowned) {
                    lowerFacing = clamped;
                }
            }
            case Command.Jump ignored -> jumpBufferRemaining = LOWER_INPUT_BUFFER;
            case Command.Dash ignored -> dashBufferRemaining = LOWER_INPUT_BUFFER;
            case Command.Attack ignored -> attackBufferRemaining = LOWER_INPUT_BUFFER;
            default -> {
                // 上层卡牌/策略指令由 UpperStrategySystem 处理
            }
        }
    }

    /** 将本帧累积的阿锈近战刀光与冲刺残影表现提示交给 GameJuiceManager 绘制。 */
    public void drainVisualCues(GameJuiceManager juiceManager) {
        drainVisualCues(juiceManager, null);
    }

    /** 将本帧累积的刀光、残影、定向火星、十字星芒及刀风音效同步派发至表现层。 */
    public void drainVisualCues(GameJuiceManager juiceManager, AudioEngine audioEngine) {
        if (juiceManager == null) {
            pendingSlashCues.clear();
            pendingDashCues.clear();
            pendingHitCues.clear();
            return;
        }
        for (int i = 0; i < pendingSlashCues.size(); i++) {
            SlashCue s = pendingSlashCues.get(i);
            juiceManager.spawnMeleeSlash(s.x(), s.y(), s.facing(), s.comboStep(), s.enchant());
            if (audioEngine != null) {
                audioEngine.playSfx(AssetKeys.SFX_MELEE_SLASH);
            }
        }
        pendingSlashCues.clear();
        for (int i = 0; i < pendingDashCues.size(); i++) {
            DashCue d = pendingDashCues.get(i);
            juiceManager.spawnDashAfterimage(d.x(), d.y(), d.facing());
        }
        pendingDashCues.clear();
        for (int i = 0; i < pendingHitCues.size(); i++) {
            HitCue h = pendingHitCues.get(i);
            Color c = colorForElement(h.element());
            juiceManager.spawnHitSparks(h.x(), h.y(), h.slashDir(), h.crit() ? COLOR_GOLD : c, h.sparkCount());
            juiceManager.spawnHitCrossFlash(h.x(), h.y(), h.crit() ? 58.0 : 40.0, h.crit() ? COLOR_GOLD : c, h.crit());
        }
        pendingHitCues.clear();
    }

    private void onAreaEffectRequest(GameEvent.AreaEffectRequest e) {
        double visualRadius = Math.min(Math.max(0.0, e.radius()), RING_VISUAL_MAX_RADIUS);
        spawnRing(e.centerX(), e.centerY(), visualRadius, e.element());

        if (!alive) {
            return;
        }
        double dx = enemyX - e.centerX();
        double dy = enemyY - e.centerY();
        double hitRadius = Math.max(0.0, e.radius()) + currentEnemyRadius;
        if (dx * dx + dy * dy > hitRadius * hitRadius) {
            return;
        }

        Element elem = e.element();
        double statusSec = Math.max(0.0, e.statusSeconds());
        int dmg = Math.max(0, e.baseAmount());
        boolean interrupted = false;

        if (elem == Element.PURIFY_HEAT) {
            dmg = Math.max(1, (int) Math.round(e.baseAmount() * 1.2));
        } else if (elem == Element.SPORE_SLOW) {
            slowRemaining = Math.max(slowRemaining, statusSec);
        } else if (elem == Element.SONIC_STUN) {
            stunRemaining = Math.max(stunRemaining, statusSec);
            if (boss && bossCharging) {
                cancelBossCharge();
                interrupted = true;
            }
        } else if (elem == Element.GALE_KNOCKBACK) {
            enemyX = Math.min(KNOCKBACK_MAX_X, enemyX + KNOCKBACK_STEP);
        }

        hitFlashRemaining = HIT_FLASH_DURATION;
        if (interrupted) {
            spawnText(enemyX, enemyY - currentEnemyRadius - 38.0, INTERRUPT_TEXT, COLOR_GOLD, true);
        }
        if (dmg > 0) {
            spawnText(enemyX, enemyY - currentEnemyRadius - 14.0, "-" + dmg, colorForElement(elem), false);
            applyDamage(dmg, elem, false);
        }
        if (interrupted && alive) {
            spawnText(enemyX + 26.0, enemyY - currentEnemyRadius - 20.0,
                    "-" + INTERRUPT_BREAK_DAMAGE, COLOR_GOLD, true);
            applyDamage(INTERRUPT_BREAK_DAMAGE, elem, false);
        }
    }

    private void onStatusRequest(GameEvent.StatusRequest e) {
        if (!alive || e.targetEnemyId() != currentEnemyId || e.element() == null) {
            return;
        }
        double sec = Math.max(0.0, e.seconds());
        switch (e.element()) {
            case SPORE_SLOW -> slowRemaining = Math.max(slowRemaining, sec);
            case SONIC_STUN -> {
                stunRemaining = Math.max(stunRemaining, sec);
                if (boss && bossCharging) {
                    cancelBossCharge();
                    spawnText(enemyX, enemyY - currentEnemyRadius - 38.0, INTERRUPT_TEXT, COLOR_GOLD, true);
                }
            }
            case GALE_KNOCKBACK -> enemyX = Math.min(KNOCKBACK_MAX_X, enemyX + KNOCKBACK_STEP);
            case PURIFY_HEAT -> {
                // 联调靶场对纯灼烧状态请求暂不叠加额外 DoT
            }
        }
    }

    private void onWeaponEnchanted(GameEvent.WeaponEnchanted e) {
        this.enchantElement = e.element();
        this.enchantRemaining = Math.max(0.0, e.seconds());
    }

    private void onWaveOrBossChanged(GameEvent.WaveOrBossChanged e) {
        if (e.bossPhaseChanged() && e.bossPhase() > 0 && !boss) {
            currentEnemyId++;
            configureAsBoss(e.bossPhase(), NORMAL_START_X);
        }
    }

    /**
     * 唯一扣血与击杀结算入口（严格防止重复击杀）。
     */
    private void applyDamage(int amount, Element element, boolean fromMelee) {
        if (!alive) {
            return;
        }
        int safeAmount = Math.max(0, amount);
        hp -= safeAmount;
        if (boss && alive && hp > 0) {
            double hpRatio = (double) hp / Math.max(1, maxHp);
            int targetPhase = hpRatio <= 0.35 ? 3 : (hpRatio <= 0.70 ? 2 : 1);
            if (targetPhase > bossPhase) {
                bossPhase = targetPhase;
                moveSpeed = BOSS_SPEED * (1.0 + (bossPhase - 1) * 0.25);
                if (eventBus != null) {
                    eventBus.publish(new GameEvent.WaveOrBossChanged(3, "潮喉进入阶段 " + bossPhase, true, bossPhase));
                }
            }
        }
        if (alive && hp <= 0) {
            hp = 0;
            alive = false;
            respawnRemaining = RESPAWN_DELAY;
            killCount++;
            stunRemaining = 0.0;
            slowRemaining = 0.0;
            cancelBossCharge();
            if (eventBus != null) {
                eventBus.publish(new GameEvent.EnemyKilled(
                        currentEnemyId,
                        currentEnemyDefId,
                        enemyX,
                        enemyY,
                        blueDustReward,
                        scoreReward,
                        fromMelee
                ));
            }
        }
    }

    private ConfigRepository.EnemyDef findEnemyDef(int targetId) {
        if (configRepository == null) {
            return null;
        }
        List<ConfigRepository.EnemyDef> defs = configRepository.loadEnemies();
        if (defs == null) {
            return null;
        }
        for (ConfigRepository.EnemyDef def : defs) {
            if (def != null && def.id() == targetId) {
                return def;
            }
        }
        return null;
    }

    private void configureAsMite(double startX) {
        ConfigRepository.EnemyDef def = findEnemyDef(1);
        this.currentEnemyDefId = 1;
        this.currentEnemyName = (def != null && def.name() != null && !def.name().isBlank() ? def.name() : "灰螨") + "(联调靶)";
        this.maxHp = def != null ? Math.max(1, def.hp()) : 60;
        this.hp = this.maxHp;
        this.currentEnemyRadius = 20.0;
        this.moveSpeed = def != null ? Math.max(10.0, def.speed()) : MITE_SPEED;
        this.boss = false;
        this.bossPhase = 0;
        this.blueDustReward = def != null ? Math.max(1, def.blueDustReward()) : 12;
        this.scoreReward = def != null ? Math.max(0, def.scoreReward()) : 100;
        this.enemyContactDamage = def != null ? Math.max(1, def.damage()) : 10;
        this.enemyBeaconAttackCooldown = 0.0;
        this.enemyX = startX;
        this.enemyY = NORMAL_Y;
        this.alive = true;
        this.respawnRemaining = 0.0;
        clearTransientStatuses();
    }

    private void configureAsBoss(int phase, double startX) {
        ConfigRepository.EnemyDef def = findEnemyDef(5);
        this.currentEnemyDefId = 5;
        this.currentEnemyName = (def != null && def.name() != null && !def.name().isBlank() ? def.name() : "潮喉") + "(联调靶)";
        this.maxHp = def != null ? Math.max(1, def.hp()) : 420;
        this.hp = this.maxHp;
        this.currentEnemyRadius = 46.0;
        this.moveSpeed = def != null ? Math.max(10.0, def.speed()) : BOSS_SPEED;
        this.boss = true;
        this.bossPhase = Math.max(1, phase);
        this.blueDustReward = def != null ? Math.max(1, def.blueDustReward()) : 50;
        this.scoreReward = def != null ? Math.max(0, def.scoreReward()) : 2000;
        this.enemyContactDamage = def != null ? Math.max(5, def.damage()) : 18;
        this.enemyBeaconAttackCooldown = 0.0;
        this.enemyX = startX;
        this.enemyY = BOSS_Y;
        this.alive = true;
        this.respawnRemaining = 0.0;
        clearTransientStatuses();
    }

    private void clearTransientStatuses() {
        this.hitFlashRemaining = 0.0;
        this.hitStaggerRemaining = 0.0;
        this.stunRemaining = 0.0;
        this.slowRemaining = 0.0;
        cancelBossCharge();
    }

    private void cancelBossCharge() {
        this.bossCharging = false;
        this.bossChargeTimer = 0.0;
        this.bossChargeRemaining = 0.0;
    }

    @Override
    public void update(double dt, WorldView world) {
        if (dt <= 0.0) {
            return;
        }

        hitFlashRemaining = Math.max(0.0, hitFlashRemaining - dt);
        hitStaggerRemaining = Math.max(0.0, hitStaggerRemaining - dt);
        stunRemaining = Math.max(0.0, stunRemaining - dt);
        slowRemaining = Math.max(0.0, slowRemaining - dt);
        if (enchantRemaining > 0.0) {
            enchantRemaining = Math.max(0.0, enchantRemaining - dt);
            if (enchantRemaining <= 0.0) {
                enchantElement = null;
            }
        }

        if (gameplayMode != GameMode.UPPER_ONLY) {
            updateLowerPlayer(dt, world);
        }

        if (!alive) {
            respawnRemaining -= dt;
            if (respawnRemaining <= 0.0) {
                currentEnemyId++;
                if (boss) {
                    configureAsBoss(1, RESPAWN_X);
                } else {
                    configureAsMite(RESPAWN_X);
                }
            }
        } else {
            if (stunRemaining <= 0.0 && hitStaggerRemaining <= 0.0) {
                double speed = moveSpeed;
                if (slowRemaining > 0.0) {
                    speed *= SLOW_MULTIPLIER;
                }
                if (enemyX > MIN_X) {
                    enemyX = Math.max(MIN_X, enemyX - speed * dt);
                } else {
                    // 抵达前哨信标防线后持续攻城，不再凭空瞬移回右边界
                    enemyBeaconAttackCooldown -= dt;
                    if (enemyBeaconAttackCooldown <= 0.0) {
                        enemyBeaconAttackCooldown = ENEMY_BEACON_ATTACK_INTERVAL;
                        damageBeacon(world, enemyContactDamage);
                        enemyX = Math.min(KNOCKBACK_MAX_X, MIN_X + 20.0);
                    }
                }
            }

            if (boss) {
                if (!bossCharging) {
                    bossChargeTimer += dt;
                    if (bossChargeTimer >= BOSS_CHARGE_INTERVAL) {
                        bossCharging = true;
                        bossChargeRemaining = BOSS_CHARGE_DURATION;
                        bossChargeTimer = 0.0;
                    }
                } else {
                    bossChargeRemaining -= dt;
                    if (bossChargeRemaining <= 0.0) {
                        cancelBossCharge();
                        damageBeacon(world, BOSS_UNINTERRUPTED_BLAST_DAMAGE);
                        spawnText(BEACON_MUZZLE_X + 36.0, BEACON_MUZZLE_Y - 24.0,
                                "-" + BOSS_UNINTERRUPTED_BLAST_DAMAGE, COLOR_BAR_FILL_URGENT, true);
                    }
                }
            }
        }

        updateBeams(dt);
        updateRings(dt);
        updateTexts(dt);
    }

    private void damageBeacon(WorldView world, int dmg) {
        if (eventBus == null || dmg <= 0) {
            return;
        }
        int currentHp = world != null ? world.beaconHp() : 100;
        int remaining = Math.max(0, currentHp - dmg);
        eventBus.publish(new GameEvent.BeaconDamaged(dmg, remaining));
    }

    private void updateLowerPlayer(double dt, WorldView world) {
        lowerHurtInvuln = Math.max(0.0, lowerHurtInvuln - dt);
        lowerDashCooldown = Math.max(0.0, lowerDashCooldown - dt);
        lowerAttackCooldown = Math.max(0.0, lowerAttackCooldown - dt);
        lowerComboWindowRemaining = Math.max(0.0, lowerComboWindowRemaining - dt);
        jumpBufferRemaining = Math.max(0.0, jumpBufferRemaining - dt);
        dashBufferRemaining = Math.max(0.0, dashBufferRemaining - dt);
        attackBufferRemaining = Math.max(0.0, attackBufferRemaining - dt);

        if (lowerDowned) {
            lowerReviveRemaining -= dt;
            if (lowerReviveRemaining <= 0.0) {
                lowerDowned = false;
                lowerHp = LOWER_MAX_HP / 2;
                lowerHurtInvuln = 1.2;
                spawnText(lowerX, lowerY - 38.0, "重整起立!", COLOR_SPORE, true);
            }
            return;
        }

        // 1. 冲刺触发与位移（带无敌帧 + 残影提示）
        if (dashBufferRemaining > 0.0 && lowerDashCooldown <= 0.0 && lowerDashRemaining <= 0.0) {
            dashBufferRemaining = 0.0;
            lowerDashRemaining = LOWER_DASH_DURATION;
            lowerDashCooldown = LOWER_DASH_COOLDOWN;
            lowerAfterimageTimer = 0.0;
            pendingDashCues.add(new DashCue(lowerX, lowerY, lowerFacing));
        }

        if (lowerDashRemaining > 0.0) {
            lowerDashRemaining = Math.max(0.0, lowerDashRemaining - dt);
            lowerX += lowerFacing * LOWER_DASH_SPEED * dt;
            lowerAfterimageTimer += dt;
            if (lowerAfterimageTimer >= LOWER_AFTERIMAGE_INTERVAL) {
                lowerAfterimageTimer -= LOWER_AFTERIMAGE_INTERVAL;
                pendingDashCues.add(new DashCue(lowerX, lowerY, lowerFacing));
            }
        } else if (lowerMoveDir != 0) {
            lowerX += lowerMoveDir * LOWER_MOVE_SPEED * dt;
        }
        lowerX = Math.max(LOWER_MIN_X, Math.min(LOWER_MAX_X, lowerX));

        // 2. 跳跃与重力（土狼时间 + 0.12s 预输入缓冲 + 空中劈砍滞空下劈）
        boolean onGround = lowerY >= LOWER_PLAYER_Y - 0.01 && lowerVy >= 0.0;
        if (onGround) {
            coyoteRemaining = 0.08;
        } else {
            coyoteRemaining = Math.max(0.0, coyoteRemaining - dt);
        }
        if (jumpBufferRemaining > 0.0 && coyoteRemaining > 0.0) {
            jumpBufferRemaining = 0.0;
            coyoteRemaining = 0.0;
            lowerAirHangRemaining = 0.0;
            lowerAirCleavePending = false;
            lowerVy = LOWER_JUMP_VELOCITY;
        }
        if (lowerAirHangRemaining > 0.0) {
            lowerAirHangRemaining = Math.max(0.0, lowerAirHangRemaining - dt);
            lowerVy += LOWER_GRAVITY * 0.20 * dt;
            if (lowerVy > 35.0) {
                lowerVy = 35.0;
            }
            if (lowerAirHangRemaining <= 0.0 && lowerAirCleavePending) {
                lowerAirCleavePending = false;
                lowerVy = Math.max(lowerVy, AIR_CLEAVE_DROP_VY);
            }
        } else {
            lowerVy += LOWER_GRAVITY * dt;
        }
        lowerY += lowerVy * dt;
        if (lowerY >= LOWER_PLAYER_Y) {
            lowerY = LOWER_PLAYER_Y;
            lowerVy = 0.0;
            lowerAirHangRemaining = 0.0;
            lowerAirCleavePending = false;
        }

        // 3. 三段近战斩击（带附魔增伤、破绽「破！」暴击与近战击杀 +2 蓝尘）
        if (attackBufferRemaining > 0.0 && lowerAttackCooldown <= 0.0) {
            attackBufferRemaining = 0.0;
            performLowerMeleeAttack();
        }

        // 4. 敌我贴身碰撞判定（冲刺期间无敌可穿怪反打）
        if (alive && lowerDashRemaining <= 0.0 && lowerHurtInvuln <= 0.0) {
            double dx = Math.abs(enemyX - lowerX);
            double dy = Math.abs(enemyY - lowerY);
            if (dx <= currentEnemyRadius + 14.0 && dy <= currentEnemyRadius + 24.0) {
                int dmg = Math.max(6, enemyContactDamage);
                lowerHp = Math.max(0, lowerHp - dmg);
                lowerHurtInvuln = LOWER_HURT_INVULN;
                lowerX = Math.max(LOWER_MIN_X, lowerX - (enemyX >= lowerX ? 34.0 : -34.0));
                spawnText(lowerX, lowerY - 36.0, "-" + dmg, COLOR_BAR_FILL_URGENT, false);
                if (lowerHp <= 0) {
                    lowerDowned = true;
                    lowerReviveRemaining = LOWER_REVIVE_SECONDS;
                    lowerMoveDir = 0;
                    spawnText(lowerX, lowerY - 46.0, "倒地! 3s后重整", COLOR_GOLD, true);
                }
            }
        }
    }

    private void performLowerMeleeAttack() {
        double startX = lowerX;
        boolean dashPierce = lowerDashRemaining > 0.0;
        boolean airCleave = !dashPierce && lowerY < LOWER_PLAYER_Y - 6.0;

        double lunge;
        int baseDmg;
        double reach;
        double verticalTol = LOWER_MELEE_VERTICAL_TOL;
        double knockback;
        double staggerSec;
        int sparkCount;
        int slashVisualStep;

        if (dashPierce) {
            lastAttackStyle = AttackStyle.DASH_PIERCE;
            lowerComboStep = 2;
            slashVisualStep = 3;
            lunge = LUNGE_DASH_PIERCE;
            baseDmg = 42;
            reach = LOWER_MELEE_RANGE * 1.32;
            knockback = boss ? 24.0 : 62.0;
            staggerSec = boss ? 0.16 : 0.32;
            sparkCount = 12;
            lowerDashRemaining = Math.max(lowerDashRemaining, 0.08);
            pendingDashCues.add(new DashCue(lowerX, lowerY, lowerFacing));
            pendingDashCues.add(new DashCue(lowerX + lowerFacing * 24.0, lowerY, lowerFacing));
        } else if (airCleave) {
            lastAttackStyle = AttackStyle.AIR_CLEAVE;
            lowerComboStep = 2;
            slashVisualStep = 2;
            lunge = LUNGE_AIR_CLEAVE;
            baseDmg = 34;
            reach = LOWER_MELEE_RANGE * 1.12;
            verticalTol = LOWER_MELEE_VERTICAL_TOL + 48.0;
            knockback = boss ? 12.0 : 30.0;
            staggerSec = boss ? 0.12 : 0.26;
            sparkCount = 10;
            lowerAirHangRemaining = AIR_HANG_DURATION;
            lowerAirCleavePending = true;
            lowerVy = Math.min(lowerVy, 18.0);
        } else {
            if (lowerComboWindowRemaining <= 0.0 || lowerComboStep >= 3) {
                lowerComboStep = 1;
            } else {
                lowerComboStep++;
            }
            slashVisualStep = lowerComboStep;
            switch (lowerComboStep) {
                case 1 -> {
                    lastAttackStyle = AttackStyle.GROUND_COMBO_1;
                    lunge = LUNGE_STEP_1;
                    baseDmg = 24;
                    reach = LOWER_MELEE_RANGE;
                    knockback = boss ? 8.0 : 18.0;
                    staggerSec = boss ? 0.10 : 0.22;
                    sparkCount = 8;
                }
                case 2 -> {
                    lastAttackStyle = AttackStyle.GROUND_COMBO_2;
                    lunge = LUNGE_STEP_2;
                    baseDmg = 30;
                    reach = LOWER_MELEE_RANGE;
                    knockback = boss ? 10.0 : 24.0;
                    staggerSec = boss ? 0.12 : 0.24;
                    sparkCount = 10;
                }
                default -> {
                    lastAttackStyle = AttackStyle.GROUND_COMBO_3;
                    lunge = LUNGE_STEP_3;
                    baseDmg = 48;
                    reach = LOWER_MELEE_RANGE * 1.18;
                    knockback = boss ? 28.0 : 75.0;
                    staggerSec = boss ? 0.16 : 0.34;
                    sparkCount = 14;
                }
            }
        }

        lowerX = Math.max(LOWER_MIN_X, Math.min(LOWER_MAX_X, lowerX + lunge * lowerFacing));
        lowerAttackCooldown = LOWER_ATTACK_COOLDOWN;
        lowerComboWindowRemaining = LOWER_COMBO_WINDOW;

        Element activeEnchant = enchantRemaining > 0.0 ? enchantElement : null;
        pendingSlashCues.add(new SlashCue(lowerX, lowerY - 8.0, lowerFacing, slashVisualStep, activeEnchant));

        if (!alive) {
            return;
        }
        double sweepOrigin = lowerFacing >= 0 ? Math.min(startX, lowerX) : Math.max(startX, lowerX);
        double signedDx = (enemyX - sweepOrigin) * lowerFacing;
        double absDy = Math.abs(enemyY - lowerY);
        if (signedDx < -30.0 || signedDx > reach + lunge + currentEnemyRadius
                || absDy > currentEnemyRadius + verticalTol) {
            return;
        }

        if (activeEnchant != null) {
            baseDmg = (int) Math.round(baseDmg * 1.45);
        }
        boolean breakStrike = stunRemaining > 0.0 || slowRemaining > 0.0;
        int finalDmg = breakStrike ? (int) Math.round(baseDmg * 1.6) : baseDmg;

        // 敌人微击退与独立受击硬直（不污染眩晕状态）
        enemyX = Math.max(MIN_X, Math.min(KNOCKBACK_MAX_X, enemyX + knockback * lowerFacing));
        hitStaggerRemaining = Math.max(hitStaggerRemaining, staggerSec);
        if (dashPierce) {
            spawnText(enemyX, enemyY - currentEnemyRadius - 36.0, "穿刺斩!", COLOR_GOLD, true);
        }
        if (activeEnchant != null) {
            switch (activeEnchant) {
                case SPORE_SLOW -> slowRemaining = Math.max(slowRemaining, 2.5);
                case SONIC_STUN -> {
                    stunRemaining = Math.max(stunRemaining, 1.5);
                    if (boss && bossCharging) {
                        cancelBossCharge();
                        spawnText(enemyX, enemyY - currentEnemyRadius - 38.0, INTERRUPT_TEXT, COLOR_GOLD, true);
                    }
                }
                case GALE_KNOCKBACK -> enemyX = Math.min(KNOCKBACK_MAX_X, enemyX + 110.0);
                case PURIFY_HEAT -> finalDmg += 14;
            }
        }

        boolean critHit = breakStrike || dashPierce || lastAttackStyle == AttackStyle.GROUND_COMBO_3;
        pendingHitCues.add(new HitCue(enemyX, enemyY, lowerFacing, activeEnchant, critHit, sparkCount));

        if (breakStrike && eventBus != null) {
            hitFlashRemaining = HIT_FLASH_DURATION;
            eventBus.publish(new GameEvent.BreakStrikeTriggered(currentEnemyId, enemyX, enemyY, finalDmg));
            applyDamage(finalDmg, activeEnchant, true);
        } else if (eventBus != null) {
            eventBus.publish(new GameEvent.DamageRequest(currentEnemyId, finalDmg, activeEnchant, true));
        } else {
            hitFlashRemaining = HIT_FLASH_DURATION;
            applyDamage(finalDmg, activeEnchant, true);
        }
    }

    private void updateBeams(double dt) {
        int i = 0;
        while (i < activeBeams.size()) {
            BeamEffect beam = activeBeams.get(i);
            beam.remaining -= dt;
            if (beam.remaining <= 0.0) {
                beamPool.release(beam);
                swapRemove(activeBeams, i);
            } else {
                i++;
            }
        }
    }

    private void updateRings(double dt) {
        int i = 0;
        while (i < activeRings.size()) {
            AoeRing ring = activeRings.get(i);
            ring.remaining -= dt;
            if (ring.remaining <= 0.0) {
                ringPool.release(ring);
                swapRemove(activeRings, i);
            } else {
                i++;
            }
        }
    }

    private void updateTexts(double dt) {
        int i = 0;
        while (i < activeTexts.size()) {
            FloatingText ft = activeTexts.get(i);
            ft.remaining -= dt;
            ft.y -= ft.vy * dt;
            if (ft.remaining <= 0.0) {
                textPool.release(ft);
                swapRemove(activeTexts, i);
            } else {
                i++;
            }
        }
    }

    private static <T> void swapRemove(List<T> list, int index) {
        int last = list.size() - 1;
        if (index < last) {
            list.set(index, list.get(last));
        }
        list.remove(last);
    }

    @Override
    public void render(GraphicsContext g, WorldView world) {
        g.save();

        // 1. 信标自动射线特效（外层柔光描边 + 内层亮芯；AOE 几何特效与受击闪白统一由 GameJuiceManager / SpriteRenderer 负责，避免双层重影）
        for (int i = 0; i < activeBeams.size(); i++) {
            BeamEffect beam = activeBeams.get(i);
            double ratio = Math.max(0.0, Math.min(1.0, beam.remaining / beam.duration));
            g.setGlobalAlpha(0.55 * ratio);
            g.setStroke(beam.color);
            g.setLineWidth(2.0 + 5.0 * ratio);
            g.strokeLine(beam.x1, beam.y1, beam.x2, beam.y2);

            g.setGlobalAlpha(0.95 * ratio);
            g.setStroke(COLOR_CORE_WHITE);
            g.setLineWidth(1.6);
            g.strokeLine(beam.x1, beam.y1, beam.x2, beam.y2);
        }

        // 2. Boss 蓄力喷吐警告条（仅位于 Boss 头顶，不占用左下/右下区域）
        if (alive && boss && bossCharging) {
            double progress = Math.max(0.0,
                    Math.min(1.0, 1.0 - bossChargeRemaining / BOSS_CHARGE_DURATION));
            double barX = enemyX - CHARGE_BAR_WIDTH * 0.5;
            double barY = enemyY - currentEnemyRadius - 32.0;

            g.setGlobalAlpha(1.0);
            g.setFill(COLOR_BAR_BG);
            g.fillRoundRect(barX, barY, CHARGE_BAR_WIDTH, CHARGE_BAR_HEIGHT, 4.0, 4.0);

            g.setFill(progress > 0.65 ? COLOR_BAR_FILL_URGENT : COLOR_BAR_FILL_START);
            g.fillRoundRect(barX + 1.0, barY + 1.0,
                    Math.max(0.0, (CHARGE_BAR_WIDTH - 2.0) * progress), CHARGE_BAR_HEIGHT - 2.0, 3.0, 3.0);

            g.setStroke(COLOR_BAR_BORDER);
            g.setLineWidth(1.2);
            g.strokeRoundRect(barX, barY, CHARGE_BAR_WIDTH, CHARGE_BAR_HEIGHT, 4.0, 4.0);

            g.setFont(FONT_BOSS_WARN);
            g.setTextAlign(TextAlignment.CENTER);
            g.setFill(COLOR_TEXT_SHADOW);
            g.fillText(BOSS_CHARGE_TEXT, enemyX + 1.0, barY - 6.0);
            g.setFill(COLOR_GOLD);
            g.fillText(BOSS_CHARGE_TEXT, enemyX, barY - 7.0);
        }

        // 5. 对象池伤害/打断飘字
        g.setTextAlign(TextAlignment.CENTER);
        for (int i = 0; i < activeTexts.size(); i++) {
            FloatingText ft = activeTexts.get(i);
            double lifeRatio = Math.max(0.0, Math.min(1.0, ft.remaining / ft.duration));
            double alpha = lifeRatio < 0.6 ? lifeRatio / 0.6 : 1.0;

            g.setGlobalAlpha(alpha);
            g.setFont(ft.emphasis ? FONT_EMPHASIS : FONT_DAMAGE);
            g.setFill(COLOR_TEXT_SHADOW);
            g.fillText(ft.text, ft.x + 1.0, ft.y + 1.0);
            g.setFill(ft.color);
            g.fillText(ft.text, ft.x, ft.y);
        }

        g.setGlobalAlpha(1.0);
        g.restore();
    }

    // ===== 特效借用辅助 =====

    private void spawnBeam(double x1, double y1, double x2, double y2, Element element) {
        BeamEffect beam = beamPool.acquire();
        beam.x1 = x1;
        beam.y1 = y1;
        beam.x2 = x2;
        beam.y2 = y2;
        beam.color = colorForElement(element);
        beam.duration = BEAM_DURATION;
        beam.remaining = BEAM_DURATION;
        activeBeams.add(beam);
    }

    private void spawnRing(double x, double y, double maxRadius, Element element) {
        AoeRing ring = ringPool.acquire();
        ring.x = x;
        ring.y = y;
        ring.maxRadius = Math.max(12.0, maxRadius);
        ring.color = colorForElement(element);
        ring.duration = RING_DURATION;
        ring.remaining = RING_DURATION;
        activeRings.add(ring);
    }

    private void spawnText(double x, double y, String text, Color color, boolean emphasis) {
        FloatingText ft = textPool.acquire();
        ft.x = x;
        ft.y = y;
        ft.vy = emphasis ? 46.0 : 38.0;
        ft.text = text;
        ft.color = color;
        ft.emphasis = emphasis;
        ft.duration = emphasis ? TEXT_EMPHASIS_DURATION : TEXT_DURATION;
        ft.remaining = ft.duration;
        activeTexts.add(ft);
    }

    private static Color colorForElement(Element element) {
        if (element == null) {
            return COLOR_DEFAULT;
        }
        return switch (element) {
            case PURIFY_HEAT -> COLOR_HEAT;
            case SPORE_SLOW -> COLOR_SPORE;
            case SONIC_STUN -> COLOR_SONIC;
            case GALE_KNOCKBACK -> COLOR_GALE;
        };
    }

    // ===== 对外只读快照与状态查询 =====

    /**
     * 返回当前联调靶怪只读快照；死亡等待重生期间返回空列表。
     */
    public List<EnemyView> snapshotEnemies() {
        if (!alive) {
            return List.of();
        }
        return List.of(new EnemyView(
                currentEnemyId,
                currentEnemyDefId,
                currentEnemyName,
                enemyX,
                enemyY,
                currentEnemyRadius,
                hp,
                maxHp,
                false,
                false,
                0,
                stunRemaining > 0.0,
                slowRemaining > 0.0,
                boss,
                bossPhase
        ));
    }

    /**
     * 返回下层近战先锋只读快照；单上层模式返回 {@link PlayerView#inactive()}。
     */
    public PlayerView snapshotLowerPlayer() {
        if (gameplayMode == GameMode.UPPER_ONLY) {
            return PlayerView.inactive();
        }
        return new PlayerView(
                true,
                lowerX,
                lowerY,
                lowerFacing,
                lowerHp,
                LOWER_MAX_HP,
                lowerDowned,
                enchantRemaining > 0.0 ? enchantElement : null,
                Math.max(0.0, enchantRemaining)
        );
    }

    public double getLastHitFlashRemaining() {
        return hitFlashRemaining;
    }

    public double getEnemyHitStaggerRemaining() {
        return hitStaggerRemaining;
    }

    public AttackStyle getLastAttackStyle() {
        return lastAttackStyle;
    }

    public int getLowerComboStep() {
        return lowerComboStep;
    }

    public boolean isBossCharging() {
        return bossCharging;
    }

    public boolean isBoss() {
        return boss;
    }

    public int getKillCount() {
        return killCount;
    }

    public int getLevelId() {
        return levelId;
    }

    public ConfigRepository getConfigRepository() {
        return configRepository;
    }

    // ===== 对象池复用特效结构 =====

    private static final class BeamEffect {
        double x1;
        double y1;
        double x2;
        double y2;
        Color color = COLOR_DEFAULT;
        double duration = BEAM_DURATION;
        double remaining = 0.0;

        void reset() {
            x1 = 0.0;
            y1 = 0.0;
            x2 = 0.0;
            y2 = 0.0;
            color = COLOR_DEFAULT;
            duration = BEAM_DURATION;
            remaining = 0.0;
        }
    }

    private static final class AoeRing {
        double x;
        double y;
        double maxRadius;
        Color color = COLOR_DEFAULT;
        double duration = RING_DURATION;
        double remaining = 0.0;

        void reset() {
            x = 0.0;
            y = 0.0;
            maxRadius = 0.0;
            color = COLOR_DEFAULT;
            duration = RING_DURATION;
            remaining = 0.0;
        }
    }

    private static final class FloatingText {
        double x;
        double y;
        double vy;
        String text = "";
        Color color = COLOR_DEFAULT;
        boolean emphasis = false;
        double duration = TEXT_DURATION;
        double remaining = 0.0;

        void reset() {
            x = 0.0;
            y = 0.0;
            vy = 0.0;
            text = "";
            color = COLOR_DEFAULT;
            emphasis = false;
            duration = TEXT_DURATION;
            remaining = 0.0;
        }
    }
}
