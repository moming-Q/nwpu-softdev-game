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
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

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
    private static final Font FONT_WARN_TINY = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 11);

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

    private final Map<Integer, Double> rushExplosionFuses = new HashMap<>();
    private final List<DustExplosionEffect> dustExplosions = new ArrayList<>();
    private final List<DustExplosionEffect> rushExplosionEffects = new ArrayList<>();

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

        this.enemyCombatSystem.setCombatHooks(new ArenaCombatHooks());

        this.eventBus.subscribe(GameEvent.EnemyKilled.class, this::onEnemyKilled);
        this.eventBus.subscribe(GameEvent.WaveOrBossChanged.class, this::onExternalWaveOrBossChanged);
        this.eventBus.subscribe(GameEvent.MatchEnded.class, this::onMatchEnded);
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
        }

        @Override
        public void onEnemyDied(EnemyEntity enemy, boolean byMelee) {
            int id = enemy.getId();
            rushExplosionFuses.remove(id);
            rustHoundArmorBehavior.remove(id);
            beaconManager.clearEnemyCooldown(id);
            if (bossController.isBoss(enemy)) {
                bossController.clear();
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
        if (RustHoundArmorBehavior.isRustHound(enemy)) {
            rustHoundArmorBehavior.register(enemy);
        } else if (enemy.isBoss() && !bossController.isBossAlive()) {
            bossController.bindBoss(enemy, waveSpawner.getCurrentWave());
        }
    }

    /**
     * 注入外部结算单构建器（例如 M1 的 {@code MatchStatsCollector::buildMatchResult}）。
     */
    public void setMatchResultFactory(Function<Boolean, MatchResult> factory) {
        this.matchResultFactory = factory;
    }

    @Override
    public void handle(Command command, WorldView world) {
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

        // 1. 数据驱动波次生成与新实体注册（锈犬护盾、潮喉 Boss）
        List<EnemyEntity> newlySpawned = waveSpawner.update(dt, enemyCombatSystem);
        for (EnemyEntity enemy : newlySpawned) {
            registerSpawnedEntity(enemy);
        }

        // 2. 更新敌人控制计时与通用状态机
        enemyCombatSystem.update(dt, world);

        // 3. 按 ID 升序更新 4 种普通怪差异化行为与 Boss 三阶段 AI
        updateSwarmMovement(dt);
        updateFlashMothBehavior(dt);
        updateRushExploders(dt, world);
        updateRustHounds(dt);
        updateBoss(dt, world);
        enemyCombatSystem.refreshSpatialIndex();

        // 4. 更新下层近战先锋阿锈与贴身接触判定
        lowerPlayerController.update(dt, world, enemyCombatSystem.snapshotEnemies());
        List<EnemyEntity> aliveSorted = enemyCombatSystem.getAliveEnemiesSorted();
        lowerPlayerController.checkEnemyContact(aliveSorted);

        // 5. 更新信标防线攻城伤害
        beaconManager.updateSiege(dt, aliveSorted, world);

        // 6. 更新纯表现粒子（灰螨尘爆 / 孢鼠自爆）
        updateEffects(dustExplosions, dt);
        updateEffects(rushExplosionEffects, dt);

        // 7. 自然胜负判定（信标归零判败；全波次清空且 Boss 阵亡判胜）
        if (beaconManager.isDefeated()) {
            defeated = true;
            publishMatchEndedIfNeeded(false, world);
        } else if (waveSpawner.isAllWavesCleared(enemyCombatSystem.getAliveEnemyCount())
                && !bossController.isBossAlive()) {
            victory = true;
            publishMatchEndedIfNeeded(true, world);
        }
    }

    private void updateSwarmMovement(double dt) {
        if (dt == 0.0) {
            return;
        }
        List<EnemyEntity> alive = enemyCombatSystem.getAliveEnemiesSorted();
        List<MovementIntent> intents = new ArrayList<>();

        for (EnemyEntity enemy : alive) {
            if (!"SWARM_DUST".equals(enemy.getBehavior()) || enemy.isStunned()) {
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
            double nextX = Math.max(DEFENSE_LINE_X, enemy.getX() + intent.movement().dx());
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
                if (!enemy.isStunned() && enemy.getX() > DEFENSE_LINE_X) {
                    double effectiveDt = enemy.isSlowed() ? dt * 0.5 : dt;
                    FlashMothFlightBehavior.Movement move = flashMothFlightBehavior.calculate(
                            enemy, DEFENSE_LINE_X, WaveSpawner.AIR_MOTH_Y, effectiveDt
                    );
                    double nextX = Math.max(DEFENSE_LINE_X, enemy.getX() + move.dx());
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

            double effectiveDt = rat.isSlowed() ? dt * 0.5 : dt;
            RushExplodeBehavior.Movement movement = rushExplodeBehavior.moveToward(
                    rat, BEACON_X, BEACON_Y, effectiveDt
            );
            if (movement.shouldExplode() && enemyCombatSystem.beginExplosion(rat.getId())) {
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
            rustHoundArmorBehavior.updateAndMove(
                    hound, DEFENSE_LINE_X, WaveSpawner.GROUND_HOUND_Y, DEFENSE_LINE_X, dt
            );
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
        g.save();

        // 1. 信标受击警示弧
        if (beaconManager.getHitWarningRemaining() > 0.0) {
            double alpha = Math.min(1.0, beaconManager.getHitWarningRemaining() / BeaconManager.HIT_WARNING_DURATION);
            g.setGlobalAlpha(alpha * 0.72);
            g.setStroke(COLOR_BEACON_ALERT);
            g.setLineWidth(4.0);
            g.strokeOval(BEACON_X - 54.0, BEACON_Y - 94.0, 108.0, 108.0);
        }

        // 2. 孢鼠自爆引信警告圈 & 锈犬前冲蓄势预警线
        g.setGlobalAlpha(1.0);
        for (EnemyEntity enemy : enemyCombatSystem.getAliveEnemiesSorted()) {
            if (enemy.getState() == EnemyState.EXPLODING && rushExplosionFuses.containsKey(enemy.getId())) {
                double remaining = rushExplosionFuses.get(enemy.getId());
                double progress = Math.max(0.0, Math.min(1.0, 1.0 - remaining / RushExplodeBehavior.TEMP_FUSE_SECONDS));
                double r = RushExplodeBehavior.TEMP_EXPLOSION_RADIUS * (0.35 + 0.65 * progress);
                g.setFill(COLOR_RAT_FUSE_FILL);
                g.fillOval(enemy.getX() - r, enemy.getY() - r, r * 2.0, r * 2.0);
                g.setStroke(COLOR_RAT_FUSE_STROKE);
                g.setLineWidth(2.0);
                g.strokeOval(enemy.getX() - r, enemy.getY() - r, r * 2.0, r * 2.0);
            } else if (RustHoundArmorBehavior.isRustHound(enemy)
                    && rustHoundArmorBehavior.isWindingUp(enemy.getId())) {
                double dir = rustHoundArmorBehavior.getChargeDirX(enemy.getId());
                double prog = rustHoundArmorBehavior.getWindupProgress(enemy.getId());
                double lineLen = 90.0 + 70.0 * prog;
                g.setStroke(COLOR_HOUND_WARN);
                g.setLineWidth(2.5);
                g.strokeLine(enemy.getX(), enemy.getY(), enemy.getX() + dir * lineLen, enemy.getY());
                g.setFont(FONT_WARN_TINY);
                g.setTextAlign(TextAlignment.CENTER);
                g.setFill(COLOR_WARN_TEXT);
                g.fillText("冲锋!", enemy.getX(), enemy.getY() - 34.0);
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

    public List<LowerPlayerController.SlashCue> drainSlashCues() {
        return lowerPlayerController.drainSlashCues();
    }

    public List<LowerPlayerController.DashCue> drainDashCues() {
        return lowerPlayerController.drainDashCues();
    }

    public void drainVisualCues(GameJuiceManager juiceManager) {
        lowerPlayerController.drainVisualCues(juiceManager);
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
