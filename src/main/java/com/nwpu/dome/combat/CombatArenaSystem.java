package com.nwpu.dome.combat;

import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.GameSystem;
import com.nwpu.dome.api.MatchResult;
import com.nwpu.dome.api.PlayerView;
import com.nwpu.dome.api.WorldView;
import com.nwpu.dome.engine.GameJuiceManager;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.IntConsumer;

/**
 * M3 统一战斗总控系统（实现 {@link GameSystem}，可一键替换 {@code SandboxTargetBridge}）。
 *
 * <p>完整组合：
 * <ul>
 *     <li>{@link EnemyCombatSystem}（实体生命周期、空间哈希、事件总线结算）</li>
 *     <li>4 种普通怪差异化行为：灰螨群聚爆尘 / 闪蛾空中飞行与击落 / 孢鼠冲锋引信自爆 / 锈犬重甲护盾前冲扑咬</li>
 *     <li>{@link WaveSpawner}（数据驱动 1-1 / 1-2 / 1-3 波次与 F6 演示跳波联动）</li>
 *     <li>{@link BeaconManager}（前哨信标周期攻城、F7 无敌开关联动与归零战败）</li>
 *     <li>{@link TideThroatBossController}（1-3 沙渊霸主《潮喉》三阶段 AI 与声波打断）</li>
 *     <li>{@link LowerPlayerController}（下层近战先锋阿锈：三段斩/冲刺穿刺/空中劈砍/附魔/破绽 1.6x/自动 AI）</li>
 * </ul>
 * </p>
 *
 * <p>渲染层职责边界：不重复绘制怪物本体、血条或 AOE 圆圈（统一交由 M1 {@code SpriteRenderer} 与
 * {@code GameJuiceManager}），仅绘制必要的战斗态势（爆尘/自爆粒子、引信警示圈、锈犬前冲预警线、
 * Boss 蓄力喷吐警告条、信标受击警示弧）。严禁使用 {@code setEffect} 或 {@code BlendMode.ADD}。</p>
 */
public final class CombatArenaSystem implements GameSystem {

    public static final long DEFAULT_SEED = 20261223L;

    private static final double BEACON_X = BeaconManager.BEACON_X;
    private static final double BEACON_Y = BeaconManager.BEACON_Y;
    private static final double DEFENSE_LINE_X = BeaconManager.DEFENSE_LINE_X;

    private static final double SWARM_QUERY_RADIUS = 160.0;
    private static final double SWARM_COHESION_WEIGHT = 0.35;
    private static final double SWARM_SEPARATION_WEIGHT = 1.25;
    private static final double SWARM_TARGET_WEIGHT = 1.0;
    private static final double SWARM_SEPARATION_DISTANCE = 54.0;
    private static final double MITE_GROUND_MIN_Y = 468.0;
    private static final double MITE_GROUND_MAX_Y = 532.0;

    private static final double MOTH_GROUNDED_Y = 498.0;
    private static final double MOTH_FALL_SPEED = 320.0;
    private static final double MOTH_RISE_SPEED = 220.0;

    private static final double GALE_KNOCKBACK_NORMAL = 110.0;
    private static final double GALE_KNOCKBACK_HEAVY = 45.0;
    private static final double KNOCKBACK_MAX_X = 1210.0;

    // ===== 预缓存 Canvas 颜色与字体（零每帧堆分配，零 setEffect，零 BlendMode.ADD） =====
    private static final Color COLOR_DUST_RGB = Color.rgb(184, 156, 99, 1.0);
    private static final Color COLOR_RAT_FUSE_STROKE = Color.rgb(255, 130, 56, 0.85);
    private static final Color COLOR_RAT_FUSE_FILL = Color.rgb(255, 92, 32, 0.18);
    private static final Color COLOR_HOUND_WARN = Color.rgb(255, 140, 66, 0.78);
    private static final Color COLOR_BEACON_ALERT = Color.rgb(255, 77, 109, 0.72);
    private static final Color COLOR_WARN_TEXT = Color.web("#ffd166");
    private static final Color COLOR_ELITE_AURA = Color.rgb(255, 196, 61, 0.78);
    private static final Color COLOR_ELITE_TAG = Color.web("#ffd166");
    private static final Color COLOR_WINDUP_RED = Color.web("#FF3B57");
    private static final Color COLOR_WINDUP_FILL = Color.rgb(255, 59, 87, 0.24);
    private static final Color COLOR_WINDUP_CORE = Color.web("#FFE08A");
    private static final Color COLOR_WINDUP_INK = Color.rgb(8, 10, 14, 0.94);
    private static final Color COLOR_PARRY_ARC = Color.rgb(255, 224, 102, 0.88);
    private static final Color COLOR_PARRY_FILL = Color.rgb(255, 224, 102, 0.10);
    private static final Color COLOR_BEACON_SHIELD = Color.rgb(102, 224, 208, 0.72);
    private static final Color COLOR_DODGE_CYAN = Color.rgb(94, 234, 212, 0.85);
    private static final Font FONT_WARN_TINY = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 11);
    public static final double ENEMY_WINDUP_SECONDS = 0.45;
    public static final double ASH_SYMBIOSIS_WARN_BONUS = 0.35;
    public static final double ATTACK_TOKEN_HOLD_SECONDS = 1.40;
    public static final int PROJECTILE_NEUTRALIZE_DUST_REWARD = 3;
    private static final double ENEMY_WINDUP_RANGE_PAD = 26.0;
    private static final double CAPTAIN_X = 212.0;
    private static final double CAPTAIN_HAND_Y = 384.0;
    private static final Color COLOR_RESONANCE_GOLD = Color.web("#FFD166");
    private static final Color COLOR_RESONANCE_CYAN = Color.web("#5EEAD4");

    /** 消弹/弹反视觉提示（由 M1 {@code GameJuiceManager} 消费）。 */
    public record NeutralizeCue(double x, double y, boolean reflected) {
    }

    /** Boss《潮喉》砸地起浪/熔炉喷射起手视觉提示（由 M1 {@code GameJuiceManager} 消费）。 */
    public record BossAttackCue(double x, double y, boolean groundSlam) {
    }

    /** 预留负槽位指令：波间增幅三选一确定性回放指令（严格大于 -100，UPPER_ONLY 下不被过滤）。 */
    public static final int SLOT_RESERVED_SELECT_AUGMENT = -50;
    /** 预留负槽位指令：波间增幅三选一“换一批”确定性回放指令（每次弹窗仅可触发一次）。 */
    public static final int SLOT_RESERVED_REROLL_AUGMENT = -51;

    private static final double BOSS_ATTACK_ANIM_DURATION = 0.55;

    private record MovementIntent(EnemyEntity enemy, SwarmMovementBehavior.Movement movement) {
    }

    private final EventBus eventBus;
    private final ConfigRepository configRepository;
    private final int levelId;
    private final GameMode gameplayMode;
    private final long seed;

    private final EnemyCombatSystem enemyCombatSystem;
    private final SwarmMovementBehavior swarmMovementBehavior = new SwarmMovementBehavior();
    private final FlashMothFlightBehavior flashMothFlightBehavior = new FlashMothFlightBehavior();
    private final RushExplodeBehavior rushExplodeBehavior = new RushExplodeBehavior();
    private final RustHoundArmorBehavior rustHoundArmorBehavior = new RustHoundArmorBehavior();
    private final WaveSpawner waveSpawner;
    private final BeaconManager beaconManager;
    private final TideThroatBossController bossController;
    private final LowerPlayerController lowerPlayerController;
    private final ProjectileManager projectileManager;
    private final TacticalAugmentSystem augmentSystem;
    private final ArenaHazardZone hazardZone;

    private final Map<Integer, Double> rushExplosionFuses = new TreeMap<>();
    private final Map<Integer, Double> enemyWindupTimers = new TreeMap<>();
    private final Map<Integer, Double> enemyFireCooldowns = new TreeMap<>();
    private final Map<Integer, Double> activeAttackTokens = new TreeMap<>();
    private final int maxAttackTokens;
    private final Set<Integer> eliteEnemyIds = new TreeSet<>();
    private final Set<Integer> spawnedEliteWaves = new TreeSet<>();
    private final Set<Integer> offeredAugmentWaves = new TreeSet<>();
    /** 第 1 波激活时 getCurrentWave() 仍返回 1，需单独记一次“首波刚激活”以免漏掉首轮三选一。 */
    private boolean firstWaveActivationHandled;
    private final List<DustExplosionEffect> dustExplosions = new ArrayList<>();
    private final List<DustExplosionEffect> rushExplosionEffects = new ArrayList<>();
    private final List<NeutralizeCue> pendingNeutralizeCues = new ArrayList<>();
    private final List<BossAttackCue> pendingBossAttackCues = new ArrayList<>();
    private final List<String> pendingBannerCues = new ArrayList<>();
    private int pendingParryClangCount;

    private boolean enhancedCombatMode;
    private boolean endlessMode;
    private boolean tutorialMode;
    /** 防 TWIN_BEACON 溅射事件同步递归引爆 Boss（v0.7.4 根治秒杀 Bug）。 */
    private boolean twinBeaconSplashActive;
    private final Map<Integer, Double> twinBeaconLastSplashAt = new TreeMap<>();
    private final Set<Integer> tutorialOrbLobberIds = new TreeSet<>();
    private final Map<Integer, Double> tutorialOrbCooldowns = new TreeMap<>();
    private static final double TUTORIAL_ORB_INTERVAL_SECONDS = 2.2;
    private static final int TUTORIAL_LOWER_HP_FLOOR = 40;
    private WorldView lastWorld;
    private boolean lastBeaconInvincible;
    private int lastAshMark = 50;
    private int totalProjectilesNeutralized;
    private double bossFanCooldown = 3.2;
    private double bossGroundWaveCooldown = 5.4;
    private double bossMeteorCooldown = 4.6;
    private double bossAttackAnimRemaining;
    private com.nwpu.dome.engine.AssetManager assetManager;
    /** 精英阵亡爆牌回调（每波最多触发一次，返回是否实际加入手牌）。 */
    @FunctionalInterface
    public interface EliteCardDropHandler {
        int onEliteDropped(double x, double y);
    }

    private IntConsumer blueDustGrantHandler = ignored -> { };
    private IntConsumer ultimatePointGrantHandler = ignored -> { };
    private EliteCardDropHandler eliteCardDropHandler = (x, y) -> 0;
    private final Set<Integer> eliteCardDroppedWaves = new TreeSet<>();
    private final ProjectileManager.HitCallbacks activeHitCallbacks;

    private final Map<Integer, int[]> fallbackEnemyStats = new LinkedHashMap<>();
    private int totalScore;
    private int totalKillCount;
    private double elapsedSeconds;
    private boolean victory;
    private boolean defeated;
    private boolean matchEndedPublished;
    private MatchResult finalMatchResult;
    private Function<Boolean, MatchResult> matchResultFactory;

    public CombatArenaSystem(
            EventBus eventBus,
            ConfigRepository configRepository,
            int levelId,
            GameMode gameplayMode
    ) {
        this(eventBus, configRepository, levelId, gameplayMode, DEFAULT_SEED);
    }

    public CombatArenaSystem(
            EventBus eventBus,
            ConfigRepository configRepository,
            int levelId,
            GameMode gameplayMode,
            long seed
    ) {
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus must not be null");
        this.configRepository = Objects.requireNonNull(configRepository, "configRepository must not be null");
        this.gameplayMode = gameplayMode == null ? GameMode.DUAL_SYNC : gameplayMode;
        this.seed = seed;

        this.enemyCombatSystem = new EnemyCombatSystem(eventBus, configRepository);
        this.waveSpawner = new WaveSpawner(configRepository, eventBus, levelId);
        this.levelId = this.waveSpawner.getLevelId();
        this.beaconManager = new BeaconManager(eventBus, this.waveSpawner.getBeaconHp());
        this.bossController = new TideThroatBossController(eventBus);
        this.lowerPlayerController = new LowerPlayerController(eventBus, configRepository, this.gameplayMode);
        this.lowerPlayerController.setVulnerableChecker(this::isEnemyArmorBrokenVulnerable);
        this.projectileManager = new ProjectileManager(eventBus);
        this.augmentSystem = new TacticalAugmentSystem(seed);
        this.hazardZone = new ArenaHazardZone(this.levelId, configRepository);
        this.lowerPlayerController.setHazardZone(this.hazardZone);
        // 攻击令牌确定性上限：指挥官/单人模式=2，双层同控=3
        this.maxAttackTokens = (this.gameplayMode == GameMode.AI_ASSIST_LOWER
                || this.gameplayMode == GameMode.UPPER_ONLY) ? 2 : 3;
        this.activeHitCallbacks = new ProjectileManager.HitCallbacks() {
            @Override
            public void onParryReflected(double x, double y) {
                lowerPlayerController.onParrySucceeded(LowerPlayerController.PARRY_BASE_DUST);
                pendingParryClangCount++;
            }

            @Override
            public void onPerfectDodge(double x, double y) {
                lowerPlayerController.triggerPerfectDodge();
            }

            @Override
            public boolean onPlayerHit(int damage, double sourceX) {
                return lowerPlayerController.applyDamage(damage, sourceX);
            }

            @Override
            public void onMeteorDetonated(double x, double y, double radius, int damage) {
                if (!lowerPlayerController.isActive() || lowerPlayerController.isDowned()) {
                    return;
                }
                if (Math.abs(lowerPlayerController.getX() - x) <= radius) {
                    if (lowerPlayerController.isDashing()) {
                        lowerPlayerController.triggerPerfectDodge();
                    } else {
                        lowerPlayerController.applyDamage(damage, x);
                    }
                }
            }

            @Override
            public void onProjectileNeutralized(double x, double y, boolean reflected) {
                totalProjectilesNeutralized++;
                blueDustGrantHandler.accept(PROJECTILE_NEUTRALIZE_DUST_REWARD);
                pendingNeutralizeCues.add(new NeutralizeCue(x, y, reflected));
            }
        };

        this.lowerPlayerController.setArcWaveSpawner(this.projectileManager::spawnPlayerArcWave);
        this.lowerPlayerController.setHitFeedbackHandler((enemyId, dir, kb, staggerSec) -> {
            EnemyEntity target = enemyCombatSystem.getEnemy(enemyId);
            if (target != null && target.isAlive()) {
                double minX = DEFENSE_LINE_X + WaveSpawner.radiusFor(target.getEnemyDefId());
                double nextX = Math.max(minX, Math.min(KNOCKBACK_MAX_X, target.getX() + kb * dir));
                target.setPosition(nextX, target.getY());
                target.applyHitStagger(staggerSec);
                enemyWindupTimers.remove(enemyId);
            }
        });
        this.lowerPlayerController.setBlueDustRewardHandler(amount -> blueDustGrantHandler.accept(amount));
        this.lowerPlayerController.setRevivePenaltyHandler(penalty -> {
            // F7 无敌开启时自动复苏跳过信标 -15 HP 扣血
            if (!lastBeaconInvincible) {
                beaconManager.applyDamage(penalty, lastWorld);
            }
            enemyWindupTimers.clear();
        });

        this.enemyCombatSystem.setCombatHooks(new ArenaCombatHooks());

        this.eventBus.subscribe(GameEvent.EnemyKilled.class, this::onEnemyKilled);
        this.eventBus.subscribe(GameEvent.AreaEffectRequest.class, this::onUpperAreaEffectClearBullets);
        this.eventBus.subscribe(GameEvent.WaveOrBossChanged.class, this::onExternalWaveOrBossChanged);
        this.eventBus.subscribe(GameEvent.MatchEnded.class, this::onMatchEnded);
    }

    private void onUpperAreaEffectClearBullets(GameEvent.AreaEffectRequest event) {
        if (!enhancedCombatMode || event == null) {
            return;
        }
        if (event.radius() >= 1500.0 && event.element() != Element.SONIC_STUN) {
            // 共鸣大招 [R]：全屏清弹
            projectileManager.clearAllHostile(activeHitCallbacks);
        } else if (event.element() == Element.GALE_KNOCKBACK) {
            // 07 气浪牌：反弹范围内圆弹
            projectileManager.reflectRoundInRadius(
                    event.centerX(), event.centerY(), event.radius(),
                    enemyCombatSystem.getAliveEnemiesSorted(), activeHitCallbacks);
        } else if (event.element() == Element.SONIC_STUN) {
            // 07 声波牌 / [T] 声波打断：震碎范围内圆弹
            projectileManager.clearRoundInRadius(
                    event.centerX(), event.centerY(), event.radius(), activeHitCallbacks);
        }
    }

    /**
     * 启用进阶实战模式：难度血量重塑、三关专属精英、0.45s 红光前摇攻击、
     * 弹幕系统、潮喉三阶段弹幕、信标防流弹护盾、有限复苏、阿锈双技能与波间三选一词条。
     */
    public void enableEnhancedCombatMode() {
        this.enhancedCombatMode = true;
        this.beaconManager.enableProjectileShield(true);
        this.lowerPlayerController.setEnhancedMode(true);
        this.lowerPlayerController.applyAugmentModifiers(this.augmentSystem);
    }

    public boolean isEnhancedCombatMode() {
        return enhancedCombatMode;
    }

    /** 开启无尽深渊无限波次模式（不影响原有 1-1/1-2/1-3 剧情关）。 */
    public void enableEndlessMode() {
        this.endlessMode = true;
        this.waveSpawner.enableEndlessMode(this.seed);
    }

    public boolean isEndlessMode() {
        return endlessMode;
    }

    public int getEndlessWaveReached() {
        return Math.max(1, waveSpawner.getCurrentWave());
    }

    /** 纯策略模式专属信标最大生命 1.35x 补强（绝不动双层同控）。 */
    public void applyPureStrategyBeaconBuff() {
        this.beaconManager.scaleMaxHp(1.35);
    }

    /** 供渲染层精准识别双联信标炮溅射事件，确保火炮从塔尖而非 07 手心发射。 */
    public boolean isDispatchingTwinBeaconSplash() {
        return twinBeaconSplashActive;
    }

    /**
     * 开启/关闭 0-0 前哨战术演练模式（零破坏 1-3 关实战）：
     * 演练模式下关闭自动波次推进与自然胜负判定，信标永久无敌，阿锈自动锁血 >= 40 HP，
     * 弹反冷却缩至 1.0s 便于反复练习。
     */
    public void setTutorialMode(boolean enabled) {
        this.tutorialMode = enabled;
        this.beaconManager.setInvincible(enabled);
        this.lowerPlayerController.setMinHpFloor(enabled ? TUTORIAL_LOWER_HP_FLOOR : 0);
        this.lowerPlayerController.setParryCooldownOverride(enabled ? 1.0 : -1.0);
        if (!enabled) {
            tutorialOrbLobberIds.clear();
            tutorialOrbCooldowns.clear();
        }
    }

    public boolean isTutorialMode() {
        return tutorialMode;
    }

    /** 演练模式下按需调整阿锈铁壁弹反冷却上限（<= 1.2s 方便 Step 3 反复练习）。 */
    public void setTutorialParryCooldown(double seconds) {
        if (tutorialMode) {
            this.lowerPlayerController.setParryCooldownOverride(seconds);
        }
    }

    /**
     * 演练场生成单只低攻靶怪（可指定是否每 2.2s 向阿锈方向抛射 1 颗慢速醒目红圈可弹反圆弹）。
     */
    public EnemyEntity spawnTutorialDummy(int defId, double x, int hp, boolean lobParryableOrbs) {
        double clampedX = Math.max(DEFENSE_LINE_X + 60.0, Math.min(KNOCKBACK_MAX_X, x));
        double y = WaveSpawner.spawnYFor(defId, 0);
        double radius = WaveSpawner.radiusFor(defId);
        EnemyEntity enemy = enemyCombatSystem.spawnEnemy(defId, clampedX, y, radius);
        String dummyName = lobParryableOrbs
                ? "【演练靶怪】抛弹灰螨"
                : (defId == WaveSpawner.RUST_HOUND_ID ? "【演练精英】重甲锈犬" : "【演练靶怪】灰螨");
        enemy.applyRuntimeOverrides(dummyName, Math.max(1, hp), 4, 8, 100);
        if (RustHoundArmorBehavior.isRustHound(enemy)) {
            rustHoundArmorBehavior.register(enemy);
        }
        if (lobParryableOrbs) {
            tutorialOrbLobberIds.add(enemy.getId());
            tutorialOrbCooldowns.put(enemy.getId(), 0.65);
        }
        return enemy;
    }

    /** 清空演练场全部靶怪与在途敌方弹幕。 */
    public void clearTutorialEnemies() {
        for (EnemyEntity enemy : enemyCombatSystem.getAliveEnemiesSorted()) {
            int id = enemy.getId();
            enemyCombatSystem.removeEnemy(id);
            rushExplosionFuses.remove(id);
            rustHoundArmorBehavior.remove(id);
            enemyWindupTimers.remove(id);
            enemyFireCooldowns.remove(id);
            twinBeaconLastSplashAt.remove(id);
            eliteEnemyIds.remove(id);
            activeAttackTokens.remove(id);
            beaconManager.clearEnemyCooldown(id);
        }
        tutorialOrbLobberIds.clear();
        tutorialOrbCooldowns.clear();
        projectileManager.clearAllHostile(null);
    }

    public int getAliveEnemyCount() {
        return enemyCombatSystem.getAliveEnemyCount();
    }

    public int getTotalParryReflected() {
        return projectileManager.getTotalParryReflected();
    }

    public int getTotalArcWavesFired() {
        return lowerPlayerController.getTotalArcWavesFired();
    }

    public int getTotalMeleeHitsLanded() {
        return lowerPlayerController.getTotalHitsLanded();
    }

    public int getTotalDashesPerformed() {
        return lowerPlayerController.getTotalDashesPerformed();
    }

    public int getTotalJumpsPerformed() {
        return lowerPlayerController.getTotalJumpsPerformed();
    }

    public void setBlueDustGrantHandler(IntConsumer handler) {
        this.blueDustGrantHandler = handler == null ? ignored -> { } : handler;
    }

    public void setUltimatePointGrantHandler(IntConsumer handler) {
        this.ultimatePointGrantHandler = handler == null ? ignored -> { } : handler;
    }

    private boolean isEnemyArmorBrokenVulnerable(int enemyId) {
        if (rustHoundArmorBehavior.isVulnerable(enemyId)) {
            return true;
        }
        return bossController.isBossAlive()
                && bossController.getBossId() == enemyId
                && bossController.isExposed();
    }

    private final class ArenaCombatHooks implements EnemyCombatSystem.CombatHooks {

        @Override
        public void onBeforeStatus(EnemyEntity enemy, Element element, double seconds) {
            if (enemy == null || !enemy.isAlive() || element == null) {
                return;
            }
            if (element == Element.SONIC_STUN) {
                if (bossController.isBoss(enemy) && bossController.isCharging()) {
                    bossController.tryInterruptCharge(enemy, enemyCombatSystem);
                } else if (RustHoundArmorBehavior.isRustHound(enemy) && enemy.isShielded()) {
                    rustHoundArmorBehavior.applyStatusPressure(enemy, element, seconds, eventBus);
                }
            } else if (element == Element.PURIFY_HEAT) {
                if (RustHoundArmorBehavior.isRustHound(enemy) && enemy.isShielded()) {
                    rustHoundArmorBehavior.applyStatusPressure(enemy, element, seconds, eventBus);
                }
            } else if (element == Element.GALE_KNOCKBACK) {
                double distance = (bossController.isBoss(enemy) || RustHoundArmorBehavior.isRustHound(enemy))
                        ? GALE_KNOCKBACK_HEAVY
                        : GALE_KNOCKBACK_NORMAL;
                double nextX = Math.min(KNOCKBACK_MAX_X, enemy.getX() + distance);
                enemy.setPosition(nextX, enemy.getY());
                beaconManager.clearEnemyCooldown(enemy.getId());
            }
        }

        @Override
        public boolean overridesDefaultStatus(EnemyEntity enemy, Element element) {
            // 高热净化对锈犬与 Boss 三阶段走真实护盾血量池，禁止默认逻辑瞬间清盾
            return element == Element.PURIFY_HEAT
                    && (RustHoundArmorBehavior.isRustHound(enemy) || bossController.isBoss(enemy));
        }

        @Override
        public DamageDecision resolveDamage(EnemyEntity enemy, int baseAmount, Element element, boolean fromMelee) {
            boolean meleeBreakAlreadyPublished = fromMelee
                    && lowerPlayerController.consumePendingBreakStrike(enemy.getId());

            if (RustHoundArmorBehavior.isRustHound(enemy)) {
                RustHoundArmorBehavior.DamageResolution res = rustHoundArmorBehavior.resolveDamage(
                        enemy, baseAmount, element, fromMelee, eventBus
                );
                return new DamageDecision(
                        res.hpDamage(),
                        res.shieldBroken() || meleeBreakAlreadyPublished,
                        res.shieldBroken() || meleeBreakAlreadyPublished
                );
            }

            if (bossController.isBoss(enemy)) {
                TideThroatBossController.BossDamageResolution res = bossController.resolveBossDamage(
                        enemy, baseAmount, element, fromMelee
                );
                return new DamageDecision(
                        res.hpDamage(),
                        res.shieldBroken() || meleeBreakAlreadyPublished,
                        res.shieldBroken() || meleeBreakAlreadyPublished
                );
            }

            if (fromMelee) {
                if (meleeBreakAlreadyPublished) {
                    return new DamageDecision(baseAmount, true, true);
                }
                boolean directBreak = enemy.isStunned() || enemy.isSlowed();
                if (directBreak) {
                    int doubled = baseAmount > Integer.MAX_VALUE / 2 ? Integer.MAX_VALUE : baseAmount * 2;
                    return new DamageDecision(doubled, true, false);
                }
            }

            return new DamageDecision(baseAmount, false, false);
        }

        @Override
        public void onAfterDamage(EnemyEntity enemy, int actualDamage, Element element, boolean fromMelee) {
            if (bossController.isBoss(enemy) && enemy.isAlive()) {
                bossController.evaluatePhaseTransitions(waveSpawner.getCurrentWave());
            }
            if (!twinBeaconSplashActive
                    && enhancedCombatMode
                    && !fromMelee
                    && augmentSystem.hasTwinBeacon()
                    && actualDamage > 0
                    && enemy != null) {
                double lastAt = twinBeaconLastSplashAt.getOrDefault(enemy.getId(), -10.0);
                if (elapsedSeconds - lastAt >= 0.35) {
                    twinBeaconLastSplashAt.put(enemy.getId(), elapsedSeconds);
                    twinBeaconSplashActive = true;
                    try {
                        eventBus.publish(new GameEvent.AreaEffectRequest(
                                enemy.getX(), enemy.getY(), 78.0, 14,
                                element != null ? element : Element.PURIFY_HEAT,
                                com.nwpu.dome.api.EcologyFaction.NEUTRAL, 0.0
                        ));
                    } finally {
                        twinBeaconSplashActive = false;
                    }
                }
            }
        }

        @Override
        public void onEnemyDied(EnemyEntity enemy, boolean byMelee) {
            int id = enemy.getId();
            rushExplosionFuses.remove(id);
            rustHoundArmorBehavior.remove(id);
            enemyWindupTimers.remove(id);
            enemyFireCooldowns.remove(id);
            twinBeaconLastSplashAt.remove(id);
            boolean wasElite = eliteEnemyIds.remove(id);
            tutorialOrbLobberIds.remove(id);
            tutorialOrbCooldowns.remove(id);
            activeAttackTokens.remove(id);
            beaconManager.clearEnemyCooldown(id);
            if (bossController.isBoss(enemy)) {
                bossController.clear();
            }
            if (wasElite && !tutorialMode) {
                int wave = Math.max(1, waveSpawner.getCurrentWave());
                if (eliteCardDroppedWaves.add(wave)) {
                    eliteCardDropHandler.onEliteDropped(enemy.getX(), enemy.getY());
                }
            }
            // 1-1 精英裂甲母螨阵亡分裂 2 只小灰螨
            if (enhancedCombatMode && wasElite && enemy.getEnemyDefId() == WaveSpawner.GRAY_MITE_ID) {
                for (int k = 0; k < 2; k++) {
                    double sx = Math.max(DEFENSE_LINE_X + 20.0, Math.min(1210.0, enemy.getX() + (k == 0 ? -24.0 : 28.0)));
                    EnemyEntity child = enemyCombatSystem.spawnEnemy(
                            WaveSpawner.GRAY_MITE_ID, sx, WaveSpawner.GROUND_MITE_Y, WaveSpawner.RADIUS_MITE);
                    registerSpawnedEntity(child);
                }
            }
        }

        @Override
        public int getShieldHp(EnemyEntity enemy) {
            if (RustHoundArmorBehavior.isRustHound(enemy)) {
                return rustHoundArmorBehavior.getShieldHp(enemy.getId());
            }
            if (bossController.isBoss(enemy)) {
                return bossController.getShieldHp();
            }
            return 0;
        }

        @Override
        public int getBossPhase(EnemyEntity enemy) {
            return bossController.isBoss(enemy) ? bossController.getBossPhase() : 0;
        }
    }

    private void onEnemyKilled(GameEvent.EnemyKilled event) {
        if (event == null) {
            return;
        }
        rushExplosionFuses.remove(event.enemyId());
        rustHoundArmorBehavior.remove(event.enemyId());
        beaconManager.clearEnemyCooldown(event.enemyId());

        if (event.enemyId() > 0 && event.enemyDefId() > 0) {
            totalScore += Math.max(0, event.scoreReward());
            totalKillCount++;
            int[] bucket = fallbackEnemyStats.computeIfAbsent(event.enemyDefId(), ignored -> new int[2]);
            bucket[0]++;
            if (event.byMelee()) {
                bucket[1]++;
            }
        }

        if (event.enemyDefId() == WaveSpawner.GRAY_MITE_ID) {
            dustExplosions.add(new DustExplosionEffect(event.x(), event.y()));
        }
        enemyWindupTimers.remove(event.enemyId());
        enemyFireCooldowns.remove(event.enemyId());
    }

    private void onExternalWaveOrBossChanged(GameEvent.WaveOrBossChanged event) {
        if (event == null || waveSpawner.isPublishingWaveEvent() || bossController.isPublishingPhaseEvent()) {
            return;
        }
        if (event.bossPhaseChanged() && event.bossPhase() > 0 && !bossController.isBossAlive()) {
            waveSpawner.requestDemoBossJump();
        }
    }

    private void onMatchEnded(GameEvent.MatchEnded event) {
        if (event == null) {
            return;
        }
        matchEndedPublished = true;
        if (finalMatchResult == null) {
            finalMatchResult = event.result();
        }
    }

    private void registerSpawnedEntity(EnemyEntity enemy) {
        if (enemy == null || !enemy.isAlive()) {
            return;
        }
        if (endlessMode) {
            int wave = Math.max(1, waveSpawner.getCurrentWave());
            double baseHp = enemy.isBoss() ? 3.60 : 1.55;
            double hpScale = baseHp * WaveSpawner.endlessHpMultiplier(wave);
            double dmgScale = WaveSpawner.endlessDamageMultiplier(wave);
            int scaledHp = Math.max(enemy.getMaxHp() + 1, (int) Math.round(enemy.getMaxHp() * hpScale));
            int scaledDmg = Math.max(1, (int) Math.round(enemy.getDamage() * dmgScale));
            enemy.applyRuntimeOverrides(null, scaledHp, scaledDmg,
                    enemy.getBlueDustReward(), enemy.getScoreReward());
        } else if (enhancedCombatMode) {
            double hpScale;
            if (enemy.isBoss()) {
                // v0.5: 1-3 Boss 血量提至 2.2x（相对 v0.4 的 2.15x 基线 = 4.73x 基础血量，告别 29 秒融化）
                hpScale = 2.15 * 2.2;
            } else {
                hpScale = switch (levelId) {
                    case 2 -> 1.85 * 1.25;
                    case 3 -> 2.15;
                    default -> 1.55 * 1.25;
                };
            }
            int scaledHp = Math.max(enemy.getMaxHp() + 1, (int) Math.round(enemy.getMaxHp() * hpScale));
            enemy.applyRuntimeOverrides(null, scaledHp, enemy.getDamage(),
                    enemy.getBlueDustReward(), enemy.getScoreReward());
        }
        if (!endlessMode) {
            // 标准战役 5~6 波难度曲线：越靠后的波次，怪物生命与伤害越高（不冻结玩家操作）
            int waveSeq = Math.max(1, waveSpawner.getCurrentWave());
            double hpMult = WaveSpawner.campaignWaveHpMultiplier(waveSeq);
            double dmgMult = WaveSpawner.campaignWaveDamageMultiplier(waveSeq);
            if (hpMult > 1.0001 || dmgMult > 1.0001) {
                int scaledHp = Math.max(enemy.getMaxHp() + 1,
                        (int) Math.round(enemy.getMaxHp() * hpMult));
                int scaledDmg = Math.max(1, (int) Math.round(enemy.getDamage() * dmgMult));
                enemy.applyRuntimeOverrides(null, scaledHp, scaledDmg,
                        enemy.getBlueDustReward(), enemy.getScoreReward());
            }
        }
        if (RustHoundArmorBehavior.isRustHound(enemy)) {
            rustHoundArmorBehavior.register(enemy);
        } else if (enemy.isBoss() && !bossController.isBossAlive()) {
            bossController.bindBoss(enemy, waveSpawner.getCurrentWave());
        }
    }

    /**
     * 战地增幅（海克斯三选一）节奏统一规则：
     * 标准战役仅第 1 / 3 / 5 波与 Boss 波各一次；无尽模式每波一次。
     */
    public static boolean shouldOfferAugmentAtWave(int waveSeq, boolean bossWave, boolean endlessMode) {
        if (endlessMode) {
            return true;
        }
        return waveSeq == 1 || waveSeq == 3 || waveSeq == 5 || bossWave;
    }

    private boolean isCampaignAugmentWave(int waveSeq) {
        return shouldOfferAugmentAtWave(waveSeq, waveSpawner.isBossWave(waveSeq), false);
    }

    private void spawnWaveEliteIfNeeded(int waveSeq) {
        if (!enhancedCombatMode || waveSeq < 2 || !spawnedEliteWaves.add(waveSeq)) {
            return;
        }
        if (endlessMode) {
            int eliteCount = waveSeq >= 11 ? 3 : (waveSeq >= 6 ? 2 : 1);
            double hpMult = WaveSpawner.endlessHpMultiplier(waveSeq);
            double dmgMult = WaveSpawner.endlessDamageMultiplier(waveSeq);
            String lastTitle = "";
            for (int ei = 0; ei < eliteCount; ei++) {
                int pick = (waveSeq + ei) % 3;
                EnemyEntity elite;
                double xShift = ei * 48.0;
                if (pick == 0) {
                    elite = enemyCombatSystem.spawnEnemy(
                            WaveSpawner.GRAY_MITE_ID, 1185.0 - xShift, WaveSpawner.GROUND_MITE_Y, WaveSpawner.RADIUS_MITE + 10.0);
                    elite.applyRuntimeOverrides("【精英】裂甲母螨",
                            (int) Math.round(elite.getMaxHp() * 3.38 * hpMult),
                            Math.max(1, (int) Math.round(12 * dmgMult)), 16, 480);
                    enemyFireCooldowns.put(elite.getId(), 2.8);
                } else if (pick == 1) {
                    elite = enemyCombatSystem.spawnEnemy(
                            WaveSpawner.RUST_HOUND_ID, 1190.0 - xShift, WaveSpawner.GROUND_HOUND_Y, WaveSpawner.RADIUS_HOUND + 8.0);
                    elite.applyRuntimeOverrides("【精英】熔核重锈犬",
                            (int) Math.round(elite.getMaxHp() * 3.12 * hpMult),
                            Math.max(1, (int) Math.round(18 * dmgMult)), 22, 680);
                    rustHoundArmorBehavior.register(elite);
                    enemyFireCooldowns.put(elite.getId(), 2.6);
                } else {
                    elite = enemyCombatSystem.spawnEnemy(
                            WaveSpawner.FLASH_MOTH_ID, 1140.0 - xShift, WaveSpawner.AIR_MOTH_Y - 12.0, WaveSpawner.RADIUS_MOTH + 10.0);
                    elite.applyRuntimeOverrides("【精英】共鸣浮蛾王",
                            (int) Math.round(elite.getMaxHp() * 2.6 * hpMult),
                            Math.max(1, (int) Math.round(15 * dmgMult)), 24, 720);
                    enemyFireCooldowns.put(elite.getId(), 2.4);
                }
                eliteEnemyIds.add(elite.getId());
                lastTitle = elite.getName();
            }
            pendingBannerCues.add("无尽精英压境 · " + lastTitle + (eliteCount > 1 ? (" 等" + eliteCount + "只") : ""));
            return;
        }
        EnemyEntity elite;
        if (levelId == 1) {
            elite = enemyCombatSystem.spawnEnemy(
                    WaveSpawner.GRAY_MITE_ID, 1185.0, WaveSpawner.GROUND_MITE_Y, WaveSpawner.RADIUS_MITE + 10.0);
            elite.applyRuntimeOverrides("【精英】裂甲母螨",
                    (int) Math.round(elite.getMaxHp() * 3.38), 12, 16, 480);
            enemyFireCooldowns.put(elite.getId(), 2.8);
        } else if (levelId == 2) {
            elite = enemyCombatSystem.spawnEnemy(
                    WaveSpawner.RUST_HOUND_ID, 1190.0, WaveSpawner.GROUND_HOUND_Y, WaveSpawner.RADIUS_HOUND + 8.0);
            elite.applyRuntimeOverrides("【精英】熔核重锈犬",
                    (int) Math.round(elite.getMaxHp() * 3.12), 18, 22, 680);
            rustHoundArmorBehavior.register(elite);
            enemyFireCooldowns.put(elite.getId(), 2.6);
        } else {
            elite = enemyCombatSystem.spawnEnemy(
                    WaveSpawner.FLASH_MOTH_ID, 1140.0, WaveSpawner.AIR_MOTH_Y - 12.0, WaveSpawner.RADIUS_MOTH + 10.0);
            elite.applyRuntimeOverrides("【精英】共鸣浮蛾王",
                    (int) Math.round(elite.getMaxHp() * 2.6), 15, 24, 720);
            enemyFireCooldowns.put(elite.getId(), 2.4);
        }
        eliteEnemyIds.add(elite.getId());
        pendingBannerCues.add("精英压境 · " + elite.getName());
    }

    /**
     * 注入外部结算单构建器（例如 M1 的 {@code MatchStatsCollector::buildMatchResult}）。
     */
    public void setMatchResultFactory(Function<Boolean, MatchResult> factory) {
        this.matchResultFactory = factory;
    }

    @Override
    public void handle(Command command, WorldView world) {
        if (command instanceof Command.CastCard cast && cast.slotIndex() == SLOT_RESERVED_SELECT_AUGMENT) {
            selectAugment((int) Math.round(cast.targetX()));
            return;
        }
        if (command instanceof Command.CastCard cast && cast.slotIndex() == SLOT_RESERVED_REROLL_AUGMENT) {
            rerollAugment();
            return;
        }
        enemyCombatSystem.handle(command, world);
        lowerPlayerController.handle(command);
    }

    @Override
    public void update(double dt, WorldView world) {
        if (!Double.isFinite(dt) || dt < 0.0) {
            throw new IllegalArgumentException("dt must be finite and non-negative");
        }

        if (victory || defeated) {
            updateEffects(dustExplosions, dt);
            updateEffects(rushExplosionEffects, dt);
            beaconManager.updateSiege(dt, List.of(), world);
            return;
        }

        elapsedSeconds += dt;
        bossAttackAnimRemaining = Math.max(0.0, bossAttackAnimRemaining - dt);
        this.lastWorld = world;
        this.lastBeaconInvincible = world instanceof com.nwpu.dome.engine.BattleWorld bw && bw.isBeaconInvincible();
        if (world != null) {
            this.lastAshMark = world.ashMark();
        }

        // 1. 数据驱动波次生成与新实体注册（演练模式下关闭自动波次、精英与波间词条）
        if (!tutorialMode) {
            int waveBefore = waveSpawner.getCurrentWave();
            List<EnemyEntity> newlySpawned = waveSpawner.update(dt, enemyCombatSystem);
            for (EnemyEntity enemy : newlySpawned) {
                registerSpawnedEntity(enemy);
            }
            int waveAfter = waveSpawner.getCurrentWave();
            boolean firstWaveActivatedNow = !firstWaveActivationHandled
                    && waveAfter == 1 && waveSpawner.isWaveStarted(1);
            if (enhancedCombatMode && (waveAfter != waveBefore || firstWaveActivatedNow)) {
                if (firstWaveActivatedNow) {
                    firstWaveActivationHandled = true;
                }
                spawnWaveEliteIfNeeded(waveAfter);
                if (endlessMode) {
                    if (waveBefore % 2 == 0) {
                        int healAmt = Math.max(1, (int) Math.round(beaconManager.getMaxHp() * 0.15));
                        int healed = beaconManager.heal(healAmt);
                        if (healed > 0) {
                            pendingBannerCues.add("深渊休整 · 信标回复 " + healed + " HP");
                        }
                    }
                    // 无尽模式：每波均可三选一
                    augmentSystem.offerChoices("第 " + waveAfter + " 波 · 无尽战地增幅");
                } else if (isCampaignAugmentWave(waveAfter) && offeredAugmentWaves.add(waveAfter)) {
                    // 标准战役：仅在 1 / 3 / 5 / Boss 波各给一次三选一
                    augmentSystem.offerChoices("第 " + waveAfter + " 波 · 战地增幅三选一");
                }
            }
        }

        // 2. 更新敌人控制计时、独立硬直与通用状态机
        enemyCombatSystem.update(dt, world);
        for (EnemyEntity enemy : enemyCombatSystem.getAliveEnemiesSorted()) {
            enemy.updateHitStagger(dt);
        }

        // 3. 按 ID 升序更新 4 种普通怪差异化行为、弹幕与 Boss 三阶段 AI
        updateSwarmMovement(dt);
        updateFlashMothBehavior(dt);
        updateRushExploders(dt, world);
        updateRustHounds(dt);
        updateBoss(dt, world);
        if (tutorialMode) {
            updateTutorialProjectiles(dt, world);
        } else if (enhancedCombatMode) {
            updateEnhancedProjectilesAndBarrages(dt, world);
        }
        enemyCombatSystem.refreshSpatialIndex();

        // 4. 更新下层近战先锋阿锈与攻击判定（进阶模式改用 0.45s 红光前摇，取消廉价碰伤）
        lowerPlayerController.update(dt, world, enemyCombatSystem.snapshotEnemies());
        List<EnemyEntity> aliveSorted = enemyCombatSystem.getAliveEnemiesSorted();
        if (enhancedCombatMode) {
            updateEnemyMeleeWindups(dt, aliveSorted, world);
        } else {
            lowerPlayerController.checkEnemyContact(aliveSorted);
        }

        // 5. 更新信标防线触塔即伤/即死判定（仅增强实战态生效，保留旧非增强集成测试兼容）与攻城伤害
        if (enhancedCombatMode && !tutorialMode) {
            resolveEnemyTowerContact(aliveSorted, world);
            aliveSorted = enemyCombatSystem.getAliveEnemiesSorted();
        }
        int siegeDmg = beaconManager.updateSiege(dt, aliveSorted, world);
        if (siegeDmg > 0 && bossController.isBossAlive()) {
            EnemyEntity boss = enemyCombatSystem.getEnemy(bossController.getBossId());
            if (boss != null && boss.isAlive()
                    && boss.getX() <= DEFENSE_LINE_X + WaveSpawner.RADIUS_BOSS + 6.0) {
                boss.setPosition(Math.min(KNOCKBACK_MAX_X, boss.getX() + 36.0), boss.getY());
            }
        }

        // 6. 更新纯表现粒子（灰螨尘爆 / 孢鼠自爆）
        updateEffects(dustExplosions, dt);
        updateEffects(rushExplosionEffects, dt);

        // 7. 自然胜负判定（演练模式下永不自动判胜判败，避免写库与打断教学）
        if (!tutorialMode) {
            if (beaconManager.isDefeated()) {
                defeated = true;
                publishMatchEndedIfNeeded(false, world);
            } else if (waveSpawner.isAllWavesCleared(enemyCombatSystem.getAliveEnemyCount())
                    && !bossController.isBossAlive()) {
                victory = true;
                publishMatchEndedIfNeeded(true, world);
            }
        }
    }

    private void updateTutorialProjectiles(double dt, WorldView world) {
        double targetX = lowerPlayerController.isActive() ? lowerPlayerController.getX() : 420.0;
        List<EnemyEntity> alive = enemyCombatSystem.getAliveEnemiesSorted();
        for (EnemyEntity enemy : alive) {
            if (!enemy.isAlive() || enemy.isStunned() || !tutorialOrbLobberIds.contains(enemy.getId())) {
                continue;
            }
            int id = enemy.getId();
            double cd = tutorialOrbCooldowns.getOrDefault(id, 0.65) - dt;
            if (cd <= 0.0) {
                projectileManager.spawnTutorialParryOrb(
                        enemy.getX(), enemy.getY(), targetX, WaveSpawner.GROUND_MITE_Y + 4.0, 6);
                tutorialOrbCooldowns.put(id, TUTORIAL_ORB_INTERVAL_SECONDS);
            } else {
                tutorialOrbCooldowns.put(id, cd);
            }
        }
        projectileManager.update(dt, lowerPlayerController, alive, beaconManager, world, activeHitCallbacks);
    }

    private void updateEnhancedProjectilesAndBarrages(double dt, WorldView world) {
        double targetX = lowerPlayerController.isActive() ? lowerPlayerController.getX() : BEACON_X;
        double targetY = lowerPlayerController.isActive() ? lowerPlayerController.getY() - 12.0 : BEACON_Y;
        int ashMark = world != null ? world.ashMark() : lastAshMark;
        double earlyWarnBonus = ashMark >= LowerPlayerController.ASH_SYMBIOSIS_MIN
                ? ASH_SYMBIOSIS_WARN_BONUS : 0.0;

        // 1-3 沙潮波：按配置周期从右向左扫过贴地波
        if (hazardZone.update(dt, ashMark)) {
            projectileManager.spawnBossGroundWave(1230.0, 360.0, 16);
            pendingBannerCues.add("沙潮波来袭 · 立即跳跃!");
        }

        List<EnemyEntity> alive = enemyCombatSystem.getAliveEnemiesSorted();
        updateAttackTokens(dt, alive);

        for (EnemyEntity enemy : alive) {
            if (enemy.isStunned()) {
                continue;
            }
            int id = enemy.getId();
            boolean isElite = eliteEnemyIds.contains(id);
            int defId = enemy.getEnemyDefId();
            boolean canRanged = isElite
                    || defId == WaveSpawner.FLASH_MOTH_ID
                    || defId == WaveSpawner.GRAY_MITE_ID
                    || defId == WaveSpawner.RUST_HOUND_ID;
            if (!canRanged) {
                continue;
            }
            double cd = enemyFireCooldowns.getOrDefault(id, 3.0) - dt;
            if (cd > 0.0) {
                enemyFireCooldowns.put(id, cd);
                continue;
            }
            // 确定性攻击令牌：未持有且无空牌时等待下一 tick
            if (!tryAcquireAttackToken(id)) {
                enemyFireCooldowns.put(id, 0.25);
                continue;
            }

            if (defId == WaveSpawner.FLASH_MOTH_ID && isElite) {
                projectileManager.spawnRingBarrage(enemy.getX(), enemy.getY(), 6, 12);
                enemyFireCooldowns.put(id, 4.6);
            } else if (defId == WaveSpawner.FLASH_MOTH_ID && enemy.isAirborne()) {
                // 闪蛾专属：0.55s（灰纹>=70 时 0.90s）细红预瞄锁定线 -> 高速菱形尖弹
                projectileManager.spawnLineAimTelegraph(
                        enemy.getX(), enemy.getY(), targetX, targetY, 9,
                        ProjectileManager.DEFAULT_MOTH_AIM_SECONDS + earlyWarnBonus);
                enemyFireCooldowns.put(id, 3.9);
            } else if (defId == WaveSpawner.GRAY_MITE_ID) {
                // 灰螨低抛酸液弹（圆弹，带收缩地面红圈）
                projectileManager.spawnArcAcid(enemy.getX(), enemy.getY(), targetX,
                        WaveSpawner.GROUND_MITE_Y + 4.0, isElite ? 11 : 7, earlyWarnBonus);
                enemyFireCooldowns.put(id, isElite ? 4.4 : 5.6);
            } else if (defId == WaveSpawner.RUST_HOUND_ID) {
                // 锈犬高抛重炮（圆弹，带收缩地面红圈）
                projectileManager.spawnArcShell(enemy.getX(), enemy.getY(), targetX,
                        WaveSpawner.GROUND_HOUND_Y + 6.0, isElite ? 15 : 11, earlyWarnBonus);
                enemyFireCooldowns.put(id, isElite ? 4.2 : 5.4);
            }
        }

        // Boss 潮喉三阶段立体弹幕（三连巨石抛物线 + 锯齿贴地波 + P2 陨石红圈），与挥剑/砸地动作及发射锚点强联动
        if (bossController.isBossAlive()) {
            EnemyEntity boss = enemyCombatSystem.getEnemy(bossController.getBossId());
            if (boss != null && !boss.isStunned()) {
                int phase = bossController.getBossPhase();
                bossFanCooldown -= dt;
                if (bossFanCooldown <= 0.0) {
                    double furnaceX = boss.getX() - 45.0;
                    double furnaceY = 365.0;
                    projectileManager.spawnBossBoulderVolley(furnaceX, furnaceY,
                            targetX, WaveSpawner.GROUND_MITE_Y + 4.0, phase >= 3 ? 14 : 11, earlyWarnBonus);
                    bossAttackAnimRemaining = BOSS_ATTACK_ANIM_DURATION;
                    pendingBossAttackCues.add(new BossAttackCue(furnaceX, furnaceY, false));
                    bossFanCooldown = phase >= 3 ? 2.9 : (phase == 2 ? 3.6 : 4.2);
                }
                bossGroundWaveCooldown -= dt;
                if (bossGroundWaveCooldown <= 0.0) {
                    double slamX = Math.max(DEFENSE_LINE_X + 10.0, boss.getX() - 130.0);
                    projectileManager.spawnBossGroundWave(slamX, 290.0 + phase * 35.0, 15);
                    if (phase >= 3) {
                        projectileManager.spawnBossGroundWave(
                                Math.max(DEFENSE_LINE_X + 10.0, boss.getX() - 175.0), 355.0, 14);
                    }
                    bossAttackAnimRemaining = BOSS_ATTACK_ANIM_DURATION;
                    pendingBossAttackCues.add(new BossAttackCue(slamX, 520.0, true));
                    bossGroundWaveCooldown = phase >= 3 ? 4.8 : 5.2;
                }
                if (phase >= 2) {
                    bossMeteorCooldown -= dt;
                    if (bossMeteorCooldown <= 0.0) {
                        projectileManager.spawnMeteorStrike(targetX, WaveSpawner.GROUND_MITE_Y + 6.0,
                                66.0, 20, 1.0 + earlyWarnBonus);
                        bossAttackAnimRemaining = BOSS_ATTACK_ANIM_DURATION;
                        pendingBossAttackCues.add(new BossAttackCue(boss.getX() - 45.0, 365.0, false));
                        bossMeteorCooldown = phase >= 3 ? 3.8 : 4.6;
                    }
                }
            }
        }

        projectileManager.update(dt, lowerPlayerController, alive, beaconManager, world, activeHitCallbacks);
    }

    private void updateAttackTokens(double dt, List<EnemyEntity> aliveSorted) {
        if (activeAttackTokens.isEmpty()) {
            return;
        }
        Set<Integer> aliveIds = new TreeSet<>();
        for (EnemyEntity e : aliveSorted) {
            if (e != null && e.isAlive() && !e.isStunned()) {
                aliveIds.add(e.getId());
            }
        }
        Iterator<Map.Entry<Integer, Double>> it = activeAttackTokens.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Double> entry = it.next();
            double left = entry.getValue() - dt;
            if (left <= 1e-9 || !aliveIds.contains(entry.getKey())) {
                it.remove();
            } else {
                entry.setValue(left);
            }
        }
    }

    /** 按确定性 ID 升序尝试申请远程攻击令牌（指挥官/单人上限 2，双层同控上限 3）。 */
    boolean tryAcquireAttackToken(int enemyId) {
        if (activeAttackTokens.containsKey(enemyId)) {
            return true;
        }
        if (activeAttackTokens.size() >= maxAttackTokens) {
            return false;
        }
        activeAttackTokens.put(enemyId, ATTACK_TOKEN_HOLD_SECONDS);
        return true;
    }

    public double getEffectiveWindupSeconds(WorldView world) {
        int ash = world != null ? world.ashMark() : lastAshMark;
        return ENEMY_WINDUP_SECONDS + (ash >= LowerPlayerController.ASH_SYMBIOSIS_MIN
                ? ASH_SYMBIOSIS_WARN_BONUS : 0.0);
    }

    public double getEffectiveMothAimSeconds(WorldView world) {
        int ash = world != null ? world.ashMark() : lastAshMark;
        return ProjectileManager.DEFAULT_MOTH_AIM_SECONDS + (ash >= LowerPlayerController.ASH_SYMBIOSIS_MIN
                ? ASH_SYMBIOSIS_WARN_BONUS : 0.0);
    }

    private void updateEnemyMeleeWindups(double dt, List<EnemyEntity> aliveSorted, WorldView world) {
        if (!lowerPlayerController.isActive() || lowerPlayerController.isDowned()) {
            enemyWindupTimers.clear();
            return;
        }
        double windupSec = getEffectiveWindupSeconds(world);
        double px = lowerPlayerController.getX();
        double py = lowerPlayerController.getY();
        for (EnemyEntity enemy : aliveSorted) {
            if (!enemy.isAlive() || enemy.isStunned() || enemy.isHitStaggered()
                    || enemy.getState() == EnemyState.EXPLODING) {
                enemyWindupTimers.remove(enemy.getId());
                continue;
            }
            double er = WaveSpawner.radiusFor(enemy.getEnemyDefId());
            boolean inRange = Math.abs(enemy.getX() - px) <= er + ENEMY_WINDUP_RANGE_PAD
                    && Math.abs(enemy.getY() - py) <= er + 30.0;
            if (!inRange) {
                enemyWindupTimers.remove(enemy.getId());
                continue;
            }
            double timer = enemyWindupTimers.getOrDefault(enemy.getId(), 0.0) + dt;
            if (timer >= windupSec) {
                enemyWindupTimers.remove(enemy.getId());
                if (lowerPlayerController.isParrying()) {
                    enemy.applyStun(2.0);
                    lowerPlayerController.onParrySucceeded(LowerPlayerController.PARRY_BASE_DUST);
                    pendingParryClangCount++;
                    eventBus.publish(new GameEvent.BreakStrikeTriggered(
                            enemy.getId(), enemy.getX(), enemy.getY(), 25));
                } else if (lowerPlayerController.isDashing()) {
                    lowerPlayerController.triggerPerfectDodge();
                } else {
                    lowerPlayerController.applyDamage(Math.max(6, enemy.getDamage()), enemy.getX());
                }
            } else {
                enemyWindupTimers.put(enemy.getId(), timer);
            }
        }
    }

    private void updateSwarmMovement(double dt) {
        if (dt == 0.0) {
            return;
        }
        List<EnemyEntity> alive = enemyCombatSystem.getAliveEnemiesSorted();
        List<MovementIntent> intents = new ArrayList<>();

        for (EnemyEntity enemy : alive) {
            if (!"SWARM_DUST".equals(enemy.getBehavior()) || enemy.isStunned() || enemy.isHitStaggered()) {
                continue;
            }
            if (tutorialMode && tutorialOrbLobberIds.contains(enemy.getId())) {
                continue;
            }
            List<EnemyEntity> nearby = new ArrayList<>(enemyCombatSystem.queryEnemies(
                    enemy.getX(), enemy.getY(), SWARM_QUERY_RADIUS
            ));
            nearby.sort(Comparator.comparingInt(EnemyEntity::getId));

            double speedScale = enemy.isSlowed() ? 0.5 : 1.0;
            SwarmMovementBehavior.Movement raw = swarmMovementBehavior.calculate(
                    enemy,
                    nearby,
                    DEFENSE_LINE_X,
                    WaveSpawner.GROUND_MITE_Y,
                    dt * speedScale,
                    SWARM_COHESION_WEIGHT,
                    SWARM_SEPARATION_WEIGHT,
                    SWARM_TARGET_WEIGHT,
                    SWARM_SEPARATION_DISTANCE
            );
            intents.add(new MovementIntent(enemy, raw));
        }

        for (MovementIntent intent : intents) {
            EnemyEntity enemy = intent.enemy();
            if (!enemy.isAlive() || enemy.isStunned()) {
                continue;
            }
            double minX = DEFENSE_LINE_X + WaveSpawner.radiusFor(enemy.getEnemyDefId());
            double nextX = Math.max(minX, enemy.getX() + intent.movement().dx());
            double nextY = Math.max(MITE_GROUND_MIN_Y,
                    Math.min(MITE_GROUND_MAX_Y, enemy.getY() + intent.movement().dy()));
            enemy.setPosition(nextX, nextY);
        }
    }

    private void updateFlashMothBehavior(double dt) {
        if (dt == 0.0) {
            return;
        }
        for (EnemyEntity enemy : enemyCombatSystem.getAliveEnemiesSorted()) {
            if (enemy.getEnemyDefId() != WaveSpawner.FLASH_MOTH_ID
                    || !"AIR_FLASH".equals(enemy.getBehavior())) {
                continue;
            }
            if (enemy.isAirborne()) {
                if (enemy.getY() > WaveSpawner.AIR_MOTH_Y + 0.5) {
                    double nextY = Math.max(WaveSpawner.AIR_MOTH_Y, enemy.getY() - MOTH_RISE_SPEED * dt);
                    enemy.setPosition(enemy.getX(), nextY);
                }
                if (!enemy.isStunned() && enemy.getX() > DEFENSE_LINE_X + WaveSpawner.RADIUS_MOTH) {
                    double effectiveDt = enemy.isSlowed() ? dt * 0.5 : dt;
                    FlashMothFlightBehavior.Movement move = flashMothFlightBehavior.calculate(
                            enemy, DEFENSE_LINE_X + WaveSpawner.RADIUS_MOTH, WaveSpawner.AIR_MOTH_Y, effectiveDt
                    );
                    double nextX = Math.max(DEFENSE_LINE_X + WaveSpawner.RADIUS_MOTH, enemy.getX() + move.dx());
                    double nextY = Math.min(MOTH_GROUNDED_Y, Math.max(WaveSpawner.AIR_MOTH_Y - 24.0, enemy.getY() + move.dy()));
                    enemy.setPosition(nextX, nextY);
                }
            } else if (enemy.getY() < MOTH_GROUNDED_Y) {
                double nextY = Math.min(MOTH_GROUNDED_Y, enemy.getY() + MOTH_FALL_SPEED * dt);
                enemy.setPosition(enemy.getX(), nextY);
            }
        }
    }

    private void updateRushExploders(double dt, WorldView world) {
        if (dt == 0.0) {
            return;
        }
        for (EnemyEntity rat : enemyCombatSystem.getAliveEnemiesSorted()) {
            if (rat.getEnemyDefId() != WaveSpawner.SPORE_RAT_ID
                    || !"RUSH_EXPLODE".equals(rat.getBehavior())) {
                continue;
            }

            if (rat.getState() == EnemyState.EXPLODING) {
                Double remaining = rushExplosionFuses.get(rat.getId());
                if (remaining == null) {
                    continue;
                }
                double nextRemaining = remaining - dt;
                if (nextRemaining <= 1e-9) {
                    rushExplosionFuses.remove(rat.getId());
                    detonateRat(rat, world);
                } else {
                    rushExplosionFuses.put(rat.getId(), nextRemaining);
                }
                continue;
            }

            if (rat.isStunned()) {
                continue;
            }

            double ratMinX = DEFENSE_LINE_X + WaveSpawner.RADIUS_RAT;
            double effectiveDt = rat.isSlowed() ? dt * 0.5 : dt;
            RushExplodeBehavior.Movement movement = rushExplodeBehavior.moveToward(
                    rat, ratMinX, WaveSpawner.GROUND_RAT_Y, effectiveDt
            );
            rat.setPosition(Math.max(ratMinX, rat.getX()), WaveSpawner.GROUND_RAT_Y);
            if ((movement.shouldExplode() || rat.getX() <= ratMinX + 2.0)
                    && enemyCombatSystem.beginExplosion(rat.getId())) {
                rushExplosionFuses.put(rat.getId(), RushExplodeBehavior.TEMP_FUSE_SECONDS);
            }
        }
    }

    private void detonateRat(EnemyEntity rat, WorldView world) {
        if (rat == null || !rat.isAlive()) {
            return;
        }
        double ex = rat.getX();
        double ey = rat.getY();
        int dmg = rat.getDamage();

        rushExplosionEffects.add(new DustExplosionEffect(ex, ey));

        if (rushExplodeBehavior.isWithinExplosionRadius(ex, ey, BEACON_X, BEACON_Y)) {
            beaconManager.applyDamage(dmg, world);
        }

        if (lowerPlayerController.isActive()
                && !lowerPlayerController.isDowned()
                && rushExplodeBehavior.isWithinExplosionRadius(
                        ex, ey, lowerPlayerController.getX(), lowerPlayerController.getY()
                )) {
            lowerPlayerController.applyDamage(dmg, ex);
        }

        enemyCombatSystem.destroyEnemy(rat.getId());
    }

    private void updateRustHounds(double dt) {
        if (dt == 0.0) {
            return;
        }
        for (EnemyEntity hound : enemyCombatSystem.getAliveEnemiesSorted()) {
            if (!RustHoundArmorBehavior.isRustHound(hound)) {
                continue;
            }
            double houndStopX = DEFENSE_LINE_X + WaveSpawner.RADIUS_HOUND;
            rustHoundArmorBehavior.updateAndMove(
                    hound, houndStopX, WaveSpawner.GROUND_HOUND_Y, houndStopX, dt
            );
            if (hound.getX() < houndStopX) {
                hound.setPosition(houndStopX, hound.getY());
            }
        }
    }

    /**
     * 防线最右端触碰判定：普通怪与精英怪一旦抵达防御塔视觉最右端，
     * 立即对防御塔扣血（触发红闪、左缘警报、警报音效）并直接进入死亡状态播放炭黑暗烟消散；
     * Boss 严禁穿塔亦不一碰自杀，由周期攻城重击后小幅回退。
     */
    private void resolveEnemyTowerContact(List<EnemyEntity> aliveSorted, WorldView world) {
        for (EnemyEntity enemy : aliveSorted) {
            if (enemy == null || !enemy.isAlive()) {
                continue;
            }
            double r = WaveSpawner.radiusFor(enemy.getEnemyDefId());
            double contactX = DEFENSE_LINE_X + r;
            if (enemy.isBoss()) {
                if (enemy.getX() < contactX) {
                    enemy.setPosition(contactX, enemy.getY());
                }
                continue;
            }
            if (enemy.getX() <= contactX + 2.0) {
                enemy.setPosition(contactX, enemy.getY());
                int hitDmg = Math.max(0, enemy.getDamage());
                if (RustHoundArmorBehavior.isRustHound(enemy) && enemy.isShielded()) {
                    hitDmg *= BeaconManager.SHIELDED_HOUND_SIEGE_MULTIPLIER;
                }
                int dealt = beaconManager.applyDamage(hitDmg, world);
                if (dealt <= 0 && (beaconManager.isInvincible() || lastBeaconInvincible)) {
                    // 无敌保护态下仅阻挡在防线最右端，不凭空蒸发敌人
                    continue;
                }
                if (enemy.getEnemyDefId() == WaveSpawner.SPORE_RAT_ID) {
                    rushExplosionEffects.add(new DustExplosionEffect(enemy.getX(), enemy.getY()));
                }
                enemyCombatSystem.destroyEnemy(enemy.getId());
            }
        }
    }

    private void updateBoss(double dt, WorldView world) {
        if (!bossController.isBossAlive()) {
            return;
        }
        bossController.update(
                dt,
                waveSpawner.getCurrentWave(),
                beaconManager,
                world,
                req -> {
                    EnemyEntity summoned = enemyCombatSystem.spawnEnemy(
                            req.enemyDefId(), req.x(), req.y(), req.radius()
                    );
                    registerSpawnedEntity(summoned);
                }
        );
    }

    private static void updateEffects(List<DustExplosionEffect> effects, double dt) {
        Iterator<DustExplosionEffect> iterator = effects.iterator();
        while (iterator.hasNext()) {
            DustExplosionEffect effect = iterator.next();
            effect.update(dt);
            if (effect.isFinished()) {
                iterator.remove();
            }
        }
    }

    private void publishMatchEndedIfNeeded(boolean isVictory, WorldView world) {
        if (matchEndedPublished) {
            return;
        }
        MatchResult result = matchResultFactory != null
                ? matchResultFactory.apply(isVictory)
                : buildFallbackMatchResult(isVictory, world);
        this.finalMatchResult = result;
        this.matchEndedPublished = true;
        eventBus.publish(new GameEvent.MatchEnded(result));
    }

    private MatchResult buildFallbackMatchResult(boolean isVictory, WorldView world) {
        int finalAsh = world == null ? 35 : Math.max(0, Math.min(100, world.ashMark()));
        int purifyThreshold = parseIntConfig("ash_mark.purify_ending", 30);
        int symbiosisThreshold = parseIntConfig("ash_mark.symbiosis_ending", 70);

        MatchResult.EndingBranch branch;
        if (!isVictory) {
            branch = MatchResult.EndingBranch.DEFEAT;
        } else if (finalAsh <= purifyThreshold) {
            branch = MatchResult.EndingBranch.PURIFY_DAWN;
        } else if (finalAsh >= symbiosisThreshold) {
            branch = MatchResult.EndingBranch.SYMBIOSIS_GATE;
        } else {
            branch = MatchResult.EndingBranch.BALANCED_RETURN;
        }

        Map<Integer, MatchResult.EnemyStatDelta> enemyStats = new LinkedHashMap<>();
        for (Map.Entry<Integer, int[]> entry : fallbackEnemyStats.entrySet()) {
            int[] counts = entry.getValue();
            enemyStats.put(entry.getKey(), new MatchResult.EnemyStatDelta(counts[0], 0, counts[1]));
        }

        return new MatchResult(
                levelId,
                seed,
                gameplayMode,
                isVictory,
                branch,
                totalScore,
                beaconManager.getHp(),
                finalAsh,
                elapsedSeconds,
                Map.of(),
                Map.copyOf(enemyStats)
        );
    }

    private int parseIntConfig(String key, int defaultValue) {
        String raw = configRepository.getConfigValue(key, Integer.toString(defaultValue));
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    /**
     * 仅绘制必要战斗态势：尘爆/自爆粒子、孢鼠引信警示圈、锈犬前冲预警线、Boss 蓄力警告条、信标受击警示弧。
     * 不与 M1 {@code SpriteRenderer} / {@code GameJuiceManager} 重复叠画怪物本体或 AOE 圆圈。
     */
    @Override
    public void render(GraphicsContext g, WorldView world) {
        if (g == null) {
            return;
        }
        renderGroundPass(g);
        renderEnemyUnderlayPass(g, world);
        renderForegroundPass(g, world);
    }

    /** 怪物底层预警渲染（攻击前摇/孢鼠自爆蓄力红环严格垫在怪物本体背后，1.30x 视觉框，Alpha <= 0.70）。 */
    public void renderEnemyUnderlayPass(GraphicsContext g, WorldView world) {
        if (g == null) {
            return;
        }
        javafx.scene.image.Image chargeRingImg = assetManager != null
                ? assetManager.getImage(com.nwpu.dome.engine.VfxFlipbookEngine.VFX_CHARGE_TELEGRAPH).orElse(null)
                : null;
        g.save();
        g.setGlobalBlendMode(javafx.scene.effect.BlendMode.SRC_OVER);
        for (EnemyEntity enemy : enemyCombatSystem.getAliveEnemiesSorted()) {
            if (enemy.isBoss()) {
                // Boss 蓄力环由 SpriteRenderer 在 Boss 本体底层统一单环绘制，绝不重复叠加形成“葫芦”
                continue;
            }
            boolean isElite = enemy.getName() != null && enemy.getName().contains("精英");
            double visSize = com.nwpu.dome.engine.SpriteRenderer.resolveEnemyDrawSize(enemy.getEnemyDefId())
                    * (isElite ? 1.12 : 1.0);
            boolean airborne = (enemy.getEnemyDefId() == 2);
            double centerY = com.nwpu.dome.engine.SpriteRenderer.computeEnemyVisualCenterY(
                    enemy.getEnemyDefId(), enemy.getY(), visSize, airborne, false);

            if (enemyWindupTimers.containsKey(enemy.getId())) {
                double windupDenom = getEffectiveWindupSeconds(world);
                double wp = Math.min(1.0, enemyWindupTimers.get(enemy.getId()) / windupDenom);
                double pulse = 0.5 + 0.5 * Math.sin(elapsedSeconds * 20.0);
                if (chargeRingImg != null) {
                    double rSz = visSize * 1.30 * (0.96 + 0.06 * pulse);
                    g.save();
                    g.translate(enemy.getX(), centerY);
                    g.rotate((elapsedSeconds * 92.0 + enemy.getId() * 37.0) % 360.0);
                    g.setGlobalAlpha(0.62 + 0.08 * pulse);
                    g.drawImage(chargeRingImg, -rSz * 0.5, -rSz * 0.5, rSz, rSz);
                    g.restore();
                } else {
                    double wr = visSize * 0.58 + wp * 10.0;
                    g.setFill(COLOR_WINDUP_FILL);
                    g.setGlobalAlpha(0.35 + 0.25 * wp);
                    g.fillOval(enemy.getX() - wr, centerY - wr, wr * 2.0, wr * 2.0);
                    g.setGlobalAlpha(0.68);
                    g.setStroke(COLOR_WINDUP_RED);
                    g.setLineWidth(3.4);
                    g.strokeOval(enemy.getX() - wr, centerY - wr, wr * 2.0, wr * 2.0);
                }
            }
            if (enemy.getState() == EnemyState.EXPLODING && rushExplosionFuses.containsKey(enemy.getId())) {
                double remaining = rushExplosionFuses.get(enemy.getId());
                double progress = Math.max(0.0, Math.min(1.0, 1.0 - remaining / RushExplodeBehavior.TEMP_FUSE_SECONDS));
                double fuseR = RushExplodeBehavior.TEMP_EXPLOSION_RADIUS * (0.35 + 0.65 * progress);
                if (chargeRingImg != null) {
                    double rSz = Math.max(visSize * 1.30, fuseR * 2.15);
                    g.save();
                    g.translate(enemy.getX(), centerY);
                    g.rotate((elapsedSeconds * 135.0) % 360.0);
                    g.setGlobalAlpha(0.62 + 0.08 * progress);
                    g.drawImage(chargeRingImg, -rSz * 0.5, -rSz * 0.5, rSz, rSz);
                    g.restore();
                } else {
                    g.setFill(COLOR_RAT_FUSE_FILL);
                    g.fillOval(enemy.getX() - fuseR, centerY - fuseR, fuseR * 2.0, fuseR * 2.0);
                    g.setStroke(COLOR_RAT_FUSE_STROKE);
                    g.setLineWidth(2.0);
                    g.strokeOval(enemy.getX() - fuseR, centerY - fuseR, fuseR * 2.0, fuseR * 2.0);
                }
            }
        }
        g.restore();
    }

    /** 地面底层渲染：三关环境区域 + 地面落点预警圈（必须画在角色与敌人之前）。 */
    public void renderGroundPass(GraphicsContext g) {
        if (g == null) {
            return;
        }
        g.save();
        hazardZone.render(g, lowerPlayerController.snapshot(), elapsedSeconds);
        projectileManager.renderLandingMarks(g);
        g.restore();
    }

    /** 前景战斗提示与弹幕本体层（绘制在角色与敌人之后）。 */
    public void renderForegroundPass(GraphicsContext g, WorldView world) {
        if (g == null) {
            return;
        }
        g.save();

        // 1. 信标受击警示弧与前哨防线屏障 x=240 受击裂纹 + 攻城火花（直观交代怪物在啃防线而非尸体）
        boolean enemyAtGate = false;
        for (EnemyEntity e : enemyCombatSystem.getAliveEnemiesSorted()) {
            if (e.getX() <= DEFENSE_LINE_X + 8.0) {
                enemyAtGate = true;
                break;
            }
        }
        if (beaconManager.getHitWarningRemaining() > 0.0 || enemyAtGate) {
            double warnStrength = beaconManager.getHitWarningRemaining() > 0.0
                    ? Math.min(1.0, beaconManager.getHitWarningRemaining() / BeaconManager.HIT_WARNING_DURATION)
                    : 0.42;
            double pulse = 0.72 + 0.28 * Math.sin(elapsedSeconds * 14.0);
            g.save();
            g.setGlobalBlendMode(javafx.scene.effect.BlendMode.SRC_OVER);
            g.setGlobalAlpha(warnStrength * 0.55 * pulse);
            g.setStroke(COLOR_WINDUP_RED);
            g.setLineWidth(6.0);
            g.strokeLine(DEFENSE_LINE_X, 392.0, DEFENSE_LINE_X, 534.0);
            g.setGlobalAlpha(warnStrength * 0.90);
            g.setStroke(COLOR_WARN_TEXT);
            g.setLineWidth(2.0);
            g.strokeLine(DEFENSE_LINE_X - 2.0, 396.0, DEFENSE_LINE_X + 5.0, 424.0);
            g.strokeLine(DEFENSE_LINE_X + 5.0, 424.0, DEFENSE_LINE_X - 4.0, 456.0);
            g.strokeLine(DEFENSE_LINE_X - 4.0, 456.0, DEFENSE_LINE_X + 6.0, 488.0);
            g.strokeLine(DEFENSE_LINE_X + 6.0, 488.0, DEFENSE_LINE_X - 2.0, 526.0);
            if (beaconManager.getHitWarningRemaining() > 0.0) {
                for (int sp = 0; sp < 4; sp++) {
                    double sy = 426.0 + sp * 26.0 + Math.sin(elapsedSeconds * 20.0 + sp * 2.1) * 6.0;
                    double sx = DEFENSE_LINE_X + 8.0 + (1.0 - warnStrength) * 28.0 + (sp % 2) * 8.0;
                    g.setFill(sp % 2 == 0 ? COLOR_WINDUP_RED : COLOR_WARN_TEXT);
                    g.fillOval(sx - 3.0, sy - 3.0, 6.0, 6.0);
                }
            }
            g.setGlobalBlendMode(javafx.scene.effect.BlendMode.SRC_OVER);
            g.restore();
        }
        if (beaconManager.getShieldRippleRemaining() > 0.0) {
            double p = 1.0 - beaconManager.getShieldRippleRemaining() / BeaconManager.SHIELD_RIPPLE_DURATION;
            javafx.scene.image.Image rippleImg = assetManager != null
                    ? assetManager.getImage(com.nwpu.dome.engine.VfxFlipbookEngine.VFX_BEACON_SHIELD_LOOP).orElse(null)
                    : null;
            double crownY = com.nwpu.dome.engine.SpriteRenderer.resolveBeaconTipY(
                    com.nwpu.dome.engine.SpriteRenderer.GROUND_Y);
            if (rippleImg != null) {
                double rSz = 104.0 + p * 84.0;
                g.save();
                g.translate(BEACON_X, crownY);
                g.rotate(p * 65.0);
                g.setGlobalAlpha((1.0 - p) * 0.90);
                g.drawImage(rippleImg, -rSz * 0.5, -rSz * 0.5, rSz, rSz);
                g.restore();
            } else {
                double rr = 48.0 + p * 44.0;
                g.setGlobalAlpha((1.0 - p) * 0.85);
                g.setStroke(COLOR_BEACON_SHIELD);
                g.setLineWidth(3.6);
                g.strokeOval(BEACON_X - rr, crownY - rr, rr * 2.0, rr * 2.0);
            }
        }

        // 2. 前景仅保留头顶清晰 "!" 警示与锈犬冲锋预警线（红环本体已移入 renderEnemyUnderlayPass 置于怪物背后）
        g.setGlobalAlpha(1.0);
        for (EnemyEntity enemy : enemyCombatSystem.getAliveEnemiesSorted()) {
            if (enemyWindupTimers.containsKey(enemy.getId()) && !enemy.isBoss()) {
                boolean isElite = enemy.getName() != null && enemy.getName().contains("精英");
                double visSize = com.nwpu.dome.engine.SpriteRenderer.resolveEnemyDrawSize(enemy.getEnemyDefId())
                        * (isElite ? 1.12 : 1.0);
                boolean airborne = (enemy.getEnemyDefId() == 2);
                double centerY = com.nwpu.dome.engine.SpriteRenderer.computeEnemyVisualCenterY(
                        enemy.getEnemyDefId(), enemy.getY(), visSize, airborne, false);
                double warnTopY = centerY - visSize * 0.52 - 8.0;
                g.setGlobalAlpha(1.0);
                g.setFont(FONT_WARN_TINY);
                g.setTextAlign(TextAlignment.CENTER);
                g.setStroke(COLOR_WINDUP_INK);
                g.setLineWidth(3.0);
                g.strokeText("!", enemy.getX(), warnTopY);
                g.setFill(COLOR_WINDUP_CORE);
                g.fillText("!", enemy.getX(), warnTopY);
            } else if (RustHoundArmorBehavior.isRustHound(enemy)
                    && rustHoundArmorBehavior.isWindingUp(enemy.getId())) {
                double dir = rustHoundArmorBehavior.getChargeDirX(enemy.getId());
                double prog = rustHoundArmorBehavior.getWindupProgress(enemy.getId());
                double lineLen = 90.0 + 70.0 * prog;
                double visSize = com.nwpu.dome.engine.SpriteRenderer.resolveEnemyDrawSize(enemy.getEnemyDefId());
                double centerY = com.nwpu.dome.engine.SpriteRenderer.computeEnemyVisualCenterY(
                        enemy.getEnemyDefId(), enemy.getY(), visSize, false, false);
                g.setStroke(COLOR_HOUND_WARN);
                g.setLineWidth(2.5);
                g.strokeLine(enemy.getX(), centerY, enemy.getX() + dir * lineLen, centerY);
                g.setFont(FONT_WARN_TINY);
                g.setTextAlign(TextAlignment.CENTER);
                g.setFill(COLOR_WARN_TEXT);
                g.fillText("冲锋!", enemy.getX(), centerY - visSize * 0.45);
            }
        }

        // 3. 灰螨死亡尘爆粒子
        for (DustExplosionEffect effect : dustExplosions) {
            for (DustExplosionEffect.Particle p : effect.getParticles()) {
                g.setGlobalAlpha(p.opacity());
                g.setFill(COLOR_DUST_RGB);
                g.fillOval(p.x() - p.radius(), p.y() - p.radius(), p.radius() * 2.0, p.radius() * 2.0);
            }
        }

        // 4. 孢鼠自爆暖橙粒子
        for (DustExplosionEffect effect : rushExplosionEffects) {
            for (DustExplosionEffect.Particle p : effect.getParticles()) {
                g.setGlobalAlpha(p.opacity());
                g.setFill(COLOR_RAT_FUSE_STROKE);
                g.fillOval(p.x() - p.radius(), p.y() - p.radius(), p.radius() * 2.0, p.radius() * 2.0);
            }
        }

        // 4.5 阿锈铁壁弹反护盾弧与极限闪避光环
        if (lowerPlayerController.isActive() && !lowerPlayerController.isDowned()) {
            double lx = lowerPlayerController.getX();
            double ly = lowerPlayerController.getY() - 16.0;
            if (lowerPlayerController.isParrying()) {
                double pr = ProjectileManager.PARRY_SHIELD_RADIUS;
                double parryElapsed = lowerPlayerController.getParryElapsed();
                double parryProg = Math.min(1.0, parryElapsed / LowerPlayerController.PARRY_WINDOW_SECONDS);
                javafx.scene.image.Image parryImg = assetManager != null
                        ? assetManager.getImage(com.nwpu.dome.engine.VfxFlipbookEngine.VFX_PARRY_FLASH).orElse(null)
                        : null;
                if (parryImg != null) {
                    double facing = lowerPlayerController.getFacing() >= 0 ? 1.0 : -1.0;
                    double expand = 0.78 + 0.34 * (1.0 - Math.pow(1.0 - Math.min(1.0, parryProg * 2.5), 3.0));
                    double sz = pr * 1.95 * expand;
                    double alpha = parryProg < 0.72 ? 0.94 : Math.max(0.0, 0.94 * (1.0 - (parryProg - 0.72) / 0.28));
                    g.save();
                    g.translate(lx + facing * 18.0, ly);
                    g.scale(facing, 1.0);
                    g.setGlobalAlpha(alpha);
                    g.drawImage(parryImg, -sz * 0.5, -sz * 0.5, sz, sz);
                    g.restore();
                } else {
                    g.setFill(COLOR_PARRY_FILL);
                    g.fillOval(lx - pr, ly - pr, pr * 2.0, pr * 2.0);
                    g.setStroke(COLOR_PARRY_ARC);
                    g.setLineWidth(3.4);
                    g.strokeOval(lx - pr, ly - pr, pr * 2.0, pr * 2.0);
                }
                g.setGlobalAlpha(1.0);
                g.setFont(FONT_WARN_TINY);
                g.setTextAlign(TextAlignment.CENTER);
                g.setStroke(COLOR_WINDUP_INK);
                g.setLineWidth(3.0);
                g.strokeText("铁壁弹反", lx, ly - pr * 0.85 - 6.0);
                g.setFill(COLOR_RESONANCE_GOLD);
                g.fillText("铁壁弹反", lx, ly - pr * 0.85 - 6.0);
            }
            if (lowerPlayerController.getPerfectDodgeFlashRemaining() > 0.0) {
                double da = Math.min(1.0, lowerPlayerController.getPerfectDodgeFlashRemaining() / 0.45);
                g.setGlobalAlpha(da * 0.85);
                g.setStroke(COLOR_DODGE_CYAN);
                g.setLineWidth(3.2);
                g.strokeOval(lx - 42.0, ly - 44.0, 84.0, 88.0);
                g.setGlobalAlpha(1.0);
            }
        }

        // 4.8 对象池弹幕本体（地面落点预警圈已在 renderGroundPass 提前绘制于角色之前）
        projectileManager.renderProjectiles(g);

        g.setGlobalAlpha(1.0);
        g.restore();

        // 5. Boss 蓄力喷吐警告条
        bossController.render(g);
    }

    @Override
    public void writeState(DataOutput out) throws IOException {
        Objects.requireNonNull(out, "out must not be null");
        out.writeInt(waveSpawner.getCurrentWave());
        out.writeInt(beaconManager.getHp());
        out.writeBoolean(victory);
        out.writeBoolean(defeated);
        out.writeDouble(lowerPlayerController.getX());
        out.writeDouble(lowerPlayerController.getY());
        out.writeInt(lowerPlayerController.getHp());
        out.writeInt(totalScore);
        out.writeInt(totalKillCount);
    }

    @Override
    public void readState(DataInput in) throws IOException {
        Objects.requireNonNull(in, "in must not be null");
        in.readInt();
        in.readInt();
        this.victory = in.readBoolean();
        this.defeated = in.readBoolean();
        in.readDouble();
        in.readDouble();
        in.readInt();
        this.totalScore = in.readInt();
        this.totalKillCount = in.readInt();
    }

    // ===== 与 EngineBattleStarter / BattleWorld 完美对接的快照与查询接口 =====

    public List<EnemyView> snapshotEnemies() {
        return enemyCombatSystem.snapshotEnemies();
    }

    public PlayerView snapshotLowerPlayer() {
        return lowerPlayerController.snapshot();
    }

    public int getCurrentWave() {
        return waveSpawner.getCurrentWave();
    }

    public int getTotalWaves() {
        return waveSpawner.getTotalWaves();
    }

    /** 下一波自动开场倒计时（秒）；当前已是最终波/无尽模式返回 -1。 */
    public double getSecondsUntilNextWave() {
        return waveSpawner.getSecondsUntilNextWave();
    }

    public int getBeaconHp() {
        return beaconManager.getHp();
    }

    public int getBeaconMaxHp() {
        return beaconManager.getMaxHp();
    }

    public boolean isVictory() {
        return victory;
    }

    public boolean isDefeated() {
        return defeated;
    }

    public boolean isBossCharging() {
        return bossController.isCharging();
    }

    public boolean isBossAttackAnimating() {
        return bossAttackAnimRemaining > 0.0;
    }

    public double getBossAttackAnimProgress() {
        if (bossAttackAnimRemaining <= 0.0) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, 1.0 - bossAttackAnimRemaining / BOSS_ATTACK_ANIM_DURATION));
    }

    public List<LowerPlayerController.SlashCue> drainSlashCues() {
        return lowerPlayerController.drainSlashCues();
    }

    public List<LowerPlayerController.DashCue> drainDashCues() {
        return lowerPlayerController.drainDashCues();
    }

    public void drainVisualCues(GameJuiceManager juiceManager) {
        drainVisualCues(juiceManager, null);
    }

    /** 纯表现层视觉线索消费重载：额外将弹幕弹反/消弹落点转发给档位 1 局部 2 帧微闪（零逻辑改动）。 */
    public void drainVisualCues(GameJuiceManager juiceManager, com.nwpu.dome.engine.ImpactFrameOverlay impactOverlay) {
        lowerPlayerController.drainVisualCues(juiceManager);
        if (!pendingNeutralizeCues.isEmpty()) {
            for (int i = 0; i < pendingNeutralizeCues.size(); i++) {
                NeutralizeCue cue = pendingNeutralizeCues.get(i);
                if (juiceManager != null) {
                    juiceManager.spawnDustOrbs(cue.x(), cue.y(), 1);
                    juiceManager.spawnHitSparks(cue.x(), cue.y(), 0,
                            cue.reflected() ? COLOR_RESONANCE_GOLD : COLOR_RESONANCE_CYAN, 6);
                    if (cue.reflected()) {
                        juiceManager.spawnResonanceBeam(cue.x(), cue.y(), CAPTAIN_X, CAPTAIN_HAND_Y, COLOR_RESONANCE_GOLD);
                        juiceManager.spawnBreakImpactFlipbook(cue.x(), cue.y());
                        juiceManager.spawnDamagePopup(cue.x(), cue.y() - 26.0, "弹反 3x!", COLOR_RESONANCE_GOLD, true);
                    } else {
                        juiceManager.spawnDamagePopup(cue.x(), cue.y() - 20.0, "+3尘", COLOR_RESONANCE_CYAN, false);
                    }
                }
                if (impactOverlay != null) {
                    impactOverlay.triggerLocalMicroFlash(cue.x(), cue.y());
                }
            }
            pendingNeutralizeCues.clear();
        }
        if (!pendingBossAttackCues.isEmpty()) {
            if (juiceManager != null) {
                for (int i = 0; i < pendingBossAttackCues.size(); i++) {
                    BossAttackCue cue = pendingBossAttackCues.get(i);
                    juiceManager.spawnBossAttackCue(cue.x(), cue.y(), cue.groundSlam());
                }
            }
            pendingBossAttackCues.clear();
        }
    }

    /** 消费待触发的铁壁弹反铿锵音效次数（供表现层播放 {@code AudioEngine.playParryClangSfx()}）。 */
    public int drainParryClangCueCount() {
        int count = pendingParryClangCount;
        pendingParryClangCount = 0;
        return count;
    }

    /** 消费紧凑战术横幅提示队列（如精英入场 / 沙潮来袭）。 */
    public List<String> drainBannerCues() {
        if (pendingBannerCues.isEmpty()) {
            return List.of();
        }
        List<String> out = List.copyOf(pendingBannerCues);
        pendingBannerCues.clear();
        return out;
    }

    public List<ProjectileManager.ThreatSnapshot> snapshotHostileProjectileThreats() {
        return projectileManager.snapshotHostileThreats();
    }

    public ArenaHazardZone getArenaHazardZone() {
        return hazardZone;
    }

    public int getMaxAttackTokens() {
        return maxAttackTokens;
    }

    public int getActiveAttackTokenCount() {
        return activeAttackTokens.size();
    }

    public boolean hasBeaconProjectileShield() {
        return beaconManager.hasProjectileShield();
    }

    public double getBeaconProjectileShieldCooldown() {
        return beaconManager.getProjectileShieldCooldown();
    }

    public int getTotalProjectilesNeutralized() {
        return totalProjectilesNeutralized;
    }

    public void setAutoAssistEnabled(boolean enabled) {
        lowerPlayerController.setAutoAssistEnabled(enabled);
    }

    public boolean isAutoAssistEnabled() {
        return lowerPlayerController.isAutoAssistEnabled();
    }

    public MatchResult getFinalMatchResult() {
        return finalMatchResult;
    }

    public int getTotalScore() {
        return totalScore;
    }

    public int getTotalKillCount() {
        return totalKillCount;
    }

    // ===== 进阶战斗技能、波间词条与 HUD 查询接口 =====

    public boolean triggerArcWave(double targetX, double targetY) {
        return lowerPlayerController.tryTriggerArcWave(targetX, targetY);
    }

    public boolean triggerParryGuard() {
        return lowerPlayerController.tryTriggerParryGuard();
    }

    /** 尝试消耗 35 蓝尘紧急拉起倒地阿锈（需传入扣蓝尘回调函数）。 */
    public boolean tryEmergencyRevive(BooleanSupplier spendDust) {
        if (!lowerPlayerController.isDowned()) {
            return false;
        }
        if (spendDust != null && !spendDust.getAsBoolean()) {
            return false;
        }
        return lowerPlayerController.forceEmergencyRevive();
    }

    public boolean hasPendingAugmentChoice() {
        return augmentSystem.hasPendingChoice();
    }

    public List<TacticalAugmentSystem.Augment> getPendingAugmentOptions() {
        return augmentSystem.getPendingOptions();
    }

    public String getAugmentTriggerTitle() {
        return augmentSystem.getTriggerTitle();
    }

    public List<TacticalAugmentSystem.Augment> getAcquiredAugments() {
        return augmentSystem.getAcquiredAugments();
    }

    /** 当前波间三选一是否仍可消耗唯一一次“换一批”机会。 */
    public boolean canRerollAugment() {
        return augmentSystem.canReroll();
    }

    public boolean isAugmentRerollUsed() {
        return augmentSystem.isRerollUsed();
    }

    /** 消耗唯一一次机会，重新生成 3 个与当前选项不同的增幅。 */
    public boolean rerollAugment() {
        return augmentSystem.rerollChoices();
    }

    /** 确认波间三选一词条并立刻施加瞬时与常驻效果。 */
    public TacticalAugmentSystem.Augment selectAugment(int index) {
        TacticalAugmentSystem.Augment chosen = augmentSystem.choose(index);
        if (chosen == null) {
            return null;
        }
        lowerPlayerController.applyAugmentModifiers(augmentSystem);
        if (chosen == TacticalAugmentSystem.Augment.IRON_BASTION) {
            lowerPlayerController.heal(35);
            beaconManager.heal(15);
        } else if (chosen == TacticalAugmentSystem.Augment.TACTICAL_SUPPLY) {
            blueDustGrantHandler.accept(32);
            ultimatePointGrantHandler.accept(1);
        } else if (chosen == TacticalAugmentSystem.Augment.EMBER_AEGIS) {
            lowerPlayerController.healToFull();
        }
        return chosen;
    }

    public LowerPlayerController.LowerHudStatus snapshotLowerHudStatus() {
        return lowerPlayerController.snapshotHudStatus();
    }

    public ProjectileManager getProjectileManager() {
        return projectileManager;
    }

    public TacticalAugmentSystem getAugmentSystem() {
        return augmentSystem;
    }

    public int getActiveEliteCount() {
        return eliteEnemyIds.size();
    }

    /** 只读查询 Boss《潮喉》当前蓄力进度（0.0..1.0，供渲染层单调推进抬剑帧）。 */
    public double getBossChargeProgress() {
        return bossController.getChargeProgress();
    }

    /** 只读查询 Boss《潮喉》已完成蓄力重砸次数（供渲染层触发高权重震屏与尘浪）。 */
    public int getBossCompletedBlastCount() {
        return bossController.getCompletedBlastCount();
    }

    public boolean isLowerParrying() {
        return lowerPlayerController.isParrying();
    }

    public double getLowerParryElapsed() {
        return lowerPlayerController.getParryElapsed();
    }

    public boolean isLowerDashing() {
        return lowerPlayerController.isDashing();
    }

    public void setEliteCardDropHandler(EliteCardDropHandler handler) {
        this.eliteCardDropHandler = handler == null ? (x, y) -> 0 : handler;
    }

    public int getEliteCardDropCount() {
        return eliteCardDroppedWaves.size();
    }

    public LowerPlayerController.AttackPhase getLowerAttackPhase() {
        return lowerPlayerController.getAttackPhase();
    }

    public LowerPlayerController.AttackType getLowerActiveAttackType() {
        return lowerPlayerController.getActiveAttackType();
    }

    public int getLowerActiveAttackComboStep() {
        return lowerPlayerController.getActiveAttackComboStep();
    }

    public double getLowerAttackStepElapsed() {
        return lowerPlayerController.getAttackStepElapsed();
    }

    public double getLowerAttackStepTotalDuration() {
        return lowerPlayerController.getAttackStepTotalDuration();
    }

    public List<LowerPlayerController.HitImpactCue> drainLowerHitImpactCues() {
        return lowerPlayerController.drainHitImpactCues();
    }

    public double getLowerVerticalVelocity() {
        return lowerPlayerController.getVy();
    }

    /** 注入资源管理器至弹幕、环境区与战斗前景特效渲染管线。 */
    public void setAssetManager(com.nwpu.dome.engine.AssetManager assetManager) {
        this.assetManager = assetManager;
        projectileManager.setAssetManager(assetManager);
        hazardZone.setAssetManager(assetManager);
    }

    // ===== 同包测试与组件只读访问 =====

    EnemyCombatSystem getEnemyCombatSystem() {
        return enemyCombatSystem;
    }

    WaveSpawner getWaveSpawner() {
        return waveSpawner;
    }

    BeaconManager getBeaconManager() {
        return beaconManager;
    }

    TideThroatBossController getBossController() {
        return bossController;
    }

    RustHoundArmorBehavior getRustHoundArmorBehavior() {
        return rustHoundArmorBehavior;
    }

    LowerPlayerController getLowerPlayerController() {
        return lowerPlayerController;
    }

    int activeDustExplosionCount() {
        return dustExplosions.size();
    }

    int activeRushExplosionCount() {
        return rushExplosionEffects.size();
    }
}
