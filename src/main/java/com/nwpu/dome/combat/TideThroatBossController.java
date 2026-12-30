package com.nwpu.dome.combat;

import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.WorldView;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 1-3 沙渊霸主《潮喉》（enemyDefId=5）三阶段 AI 控制器（M3）。
 *
 * <p>三阶段机制：
 * <ul>
 *     <li><b>阶段 1（100%–70%）：</b>每 {@value #PHASE_1_CHARGE_INTERVAL}s 蓄力喷吐（{@value #CHARGE_DURATION_SECONDS}s 可视化警告条），
 *         被 {@link Element#SONIC_STUN} / {@code [T]} 打断则取消蓄力、眩晕并受到 {@value #INTERRUPT_BREAK_DAMAGE} 破防额外伤害与易伤；
 *         若未被及时打断则轰击前哨信标 {@value #UNINTERRUPTED_BLAST_DAMAGE} 点伤害。</li>
 *     <li><b>阶段 2（70%–35%）：</b>发布 {@code WaveOrBossChanged(wave, "潮喉二阶段 · 灰潮翻涌", true, 2)}，
 *         移速提升至 {@value #PHASE_2_SPEED_MULTIPLIER}x，并周期召唤灰螨与空中闪蛾（y=340）援军。</li>
 *     <li><b>阶段 3（&lt;35%）：</b>发布 {@code WaveOrBossChanged(wave, "潮喉三阶段 · 深渊沸腾", true, 3)}，
 *         高频蓄力（{@value #PHASE_3_CHARGE_INTERVAL}s 间隔）、移速提升至 {@value #PHASE_3_SPEED_MULTIPLIER}x，
 *         并刷新 {@value #PHASE_3_SHIELD_HP} 点深渊护盾。</li>
 * </ul>
 * </p>
 *
 * <p>渲染层仅绘制纯 Canvas 警告条，所有 {@link Color} 与 {@link Font} 均静态预缓存，
 * 严禁调用 {@code setEffect} 或 {@code BlendMode.ADD}。</p>
 */
public final class TideThroatBossController {

    public static final int BOSS_DEF_ID = 5;
    public static final double BOSS_RADIUS = 46.0;
    public static final double BATTLEFIELD_WIDTH = 1280.0;
    public static final double BOSS_STAND_X_RATIO = 0.66;
    public static final double BOSS_STAND_X = BATTLEFIELD_WIDTH * BOSS_STAND_X_RATIO;
    /** Boss 持续逼近并触发触碰水晶即刻摧毁的防线 X 坐标（紧贴防御塔最右端）。 */
    public static final double BOSS_CONTACT_X = BeaconManager.DEFENSE_LINE_X + BOSS_RADIUS;

    public static final double PHASE_2_HP_RATIO = 0.70;
    public static final double PHASE_3_HP_RATIO = 0.35;

    public static final double PHASE_1_CHARGE_INTERVAL = 8.0;
    public static final double PHASE_2_CHARGE_INTERVAL = 7.0;
    public static final double PHASE_3_CHARGE_INTERVAL = 5.0;
    public static final double CHARGE_DURATION_SECONDS = 3.0;

    public static final int UNINTERRUPTED_BLAST_DAMAGE = 25;
    public static final int INTERRUPT_BREAK_DAMAGE = 60;
    public static final double INTERRUPT_STUN_SECONDS = 2.5;
    public static final double INTERRUPT_EXPOSED_SECONDS = 4.0;
    public static final double EXPOSED_DAMAGE_MULTIPLIER = 1.35;

    public static final double PHASE_2_SPEED_MULTIPLIER = 1.35;
    public static final double PHASE_3_SPEED_MULTIPLIER = 1.55;
    public static final double CHARGING_SPEED_FACTOR = 0.25;
    public static final double SLOW_SPEED_FACTOR = 0.50;
    /** v0.7.4 Boss 登场防误伤/霸体保护窗口（秒）。 */
    public static final double SPAWN_PROTECTION_SECONDS = 0.60;
    /** v0.7.4 Boss 单次受击最大血量占比上限（防止极端叠加/递归造成一帧秒杀）。 */
    public static final double MAX_SINGLE_HIT_HP_RATIO = 0.25;

    public static final int PHASE_3_SHIELD_HP = 260;
    public static final double SHIELD_BREAK_MULTIPLIER = 1.40;
    public static final double SHIELD_RESIST_MULTIPLIER = 0.60;

    public static final double PHASE_2_SUMMON_INTERVAL = 12.0;
    public static final int MAX_TOTAL_SUMMONS = 16;

    public static final String PHASE_2_TITLE = "潮喉二阶段 · 灰潮翻涌";
    public static final String PHASE_3_TITLE = "潮喉三阶段 · 深渊沸腾";
    public static final String CHARGE_WARNING_TEXT = "蓄力喷吐中！按 [T] 声波打断";
    public static final String INTERRUPT_BANNER_TEXT = "打断成功！破防易伤";

    // ===== 预缓存 Canvas 颜色与字体（零每帧堆分配，零 setEffect） =====
    private static final double CHARGE_BAR_WIDTH = 196.0;
    private static final double CHARGE_BAR_HEIGHT = 10.0;
    private static final Color COLOR_BAR_BG = Color.rgb(12, 16, 22, 0.86);
    private static final Color COLOR_BAR_BORDER = Color.rgb(255, 209, 102, 0.82);
    private static final Color COLOR_BAR_FILL_START = Color.web("#ff9f43");
    private static final Color COLOR_BAR_FILL_URGENT = Color.web("#ff4d6d");
    private static final Color COLOR_TEXT_GOLD = Color.web("#ffd166");
    private static final Color COLOR_TEXT_SHADOW = Color.rgb(8, 12, 18, 0.84);
    private static final Color COLOR_INTERRUPT_CYAN = Color.web("#5eead4");
    private static final Font FONT_BOSS_WARN = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 13);
    private static final Font FONT_INTERRUPT = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 15);

    /**
     * Boss 援军召唤请求记录。
     */
    public record SummonRequest(int enemyDefId, double x, double y, double radius) {
    }

    /**
     * Boss 承伤经三阶段护盾与破防易伤结算后的结果。
     */
    public record BossDamageResolution(int shieldDamage, int hpDamage, boolean shieldBroken) {
    }

    private final EventBus eventBus;
    private final Deque<SummonRequest> pendingSummons = new ArrayDeque<>();

    private EnemyEntity boss;
    private int bossPhase;
    private boolean charging;
    private double chargeCooldownTimer;
    private double chargeRemaining;
    private double exposedRemaining;
    private double spawnProtectionRemaining;
    private double summonTimer;
    private int shieldHp;
    private int interruptCount;
    private int completedBlastCount;
    private int totalSummonedCount;
    private double interruptFeedbackRemaining;
    private boolean publishingPhaseEvent;
    private int summonWaveCounter;

    public TideThroatBossController(EventBus eventBus) {
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus must not be null");
    }

    /**
     * 绑定新出场的 Boss 实体并初始化为 1 阶段状态。
     */
    public void bindBoss(EnemyEntity entity, int currentWave) {
        Objects.requireNonNull(entity, "boss entity must not be null");
        if (entity.getEnemyDefId() != BOSS_DEF_ID || !entity.isBoss()) {
            throw new IllegalArgumentException("绑定实体必须是潮喉 Boss（enemyDefId=5）");
        }
        this.boss = entity;
        this.bossPhase = 1;
        this.charging = false;
        this.chargeCooldownTimer = 0.0;
        this.chargeRemaining = 0.0;
        this.exposedRemaining = 0.0;
        this.spawnProtectionRemaining = SPAWN_PROTECTION_SECONDS;
        this.summonTimer = PHASE_2_SUMMON_INTERVAL;
        this.shieldHp = 0;
        this.totalSummonedCount = 0;
        this.interruptFeedbackRemaining = 0.0;
        this.pendingSummons.clear();
        this.boss.setShielded(false);
        this.boss.setState(EnemyState.APPROACHING);
    }

    /**
     * 解绑 Boss（例如 Boss 阵亡或对局重置）。
     */
    public void clear() {
        this.boss = null;
        this.bossPhase = 0;
        this.charging = false;
        this.chargeCooldownTimer = 0.0;
        this.chargeRemaining = 0.0;
        this.exposedRemaining = 0.0;
        this.spawnProtectionRemaining = 0.0;
        this.shieldHp = 0;
        this.interruptFeedbackRemaining = 0.0;
        this.pendingSummons.clear();
    }

    public boolean isBossAlive() {
        return boss != null && boss.isAlive();
    }

    public boolean isBoss(EnemyEntity enemy) {
        return enemy != null && boss != null && enemy.getId() == boss.getId();
    }

    public boolean isSpawnProtected() {
        return spawnProtectionRemaining > 0.0;
    }

    public boolean isPublishingPhaseEvent() {
        return publishingPhaseEvent;
    }

    /**
     * 根据当前血量比例评估并按顺序触发 1→2→3 阶段切换（单次爆发跨双阈值也不会漏掉任一阶段）。
     */
    public void evaluatePhaseTransitions(int currentWave) {
        if (!isBossAlive()) {
            return;
        }
        double hpRatio = (double) boss.getHp() / Math.max(1, boss.getMaxHp());

        if (bossPhase < 2 && hpRatio <= PHASE_2_HP_RATIO) {
            bossPhase = 2;
            summonTimer = PHASE_2_SUMMON_INTERVAL;
            enqueueReinforcements(3, 2);
            publishPhaseEvent(currentWave, PHASE_2_TITLE, 2);
        }

        if (bossPhase < 3 && hpRatio <= PHASE_3_HP_RATIO) {
            bossPhase = 3;
            shieldHp = PHASE_3_SHIELD_HP;
            boss.setShielded(true);
            boss.setState(EnemyState.SHIELDED);
            chargeCooldownTimer = Math.min(chargeCooldownTimer, PHASE_3_CHARGE_INTERVAL);
            enqueueReinforcements(2, 1);
            publishPhaseEvent(currentWave, PHASE_3_TITLE, 3);
        }
    }

    private void publishPhaseEvent(int currentWave, String title, int phase) {
        publishingPhaseEvent = true;
        try {
            eventBus.publish(new GameEvent.WaveOrBossChanged(
                    Math.max(1, currentWave),
                    title,
                    true,
                    phase
            ));
        } finally {
            publishingPhaseEvent = false;
        }
    }

    private void enqueueReinforcements(int miteCount, int mothCount) {
        double baseX = boss != null ? Math.min(1200.0, boss.getX() + 30.0) : WaveSpawner.SPAWN_X;
        for (int i = 0; i < miteCount && totalSummonedCount < MAX_TOTAL_SUMMONS; i++) {
            double y = WaveSpawner.spawnYFor(WaveSpawner.GRAY_MITE_ID, summonWaveCounter + i);
            double x = Math.min(1225.0, baseX + i * 26.0);
            pendingSummons.addLast(new SummonRequest(
                    WaveSpawner.GRAY_MITE_ID,
                    x,
                    y,
                    WaveSpawner.RADIUS_MITE
            ));
            totalSummonedCount++;
        }
        for (int i = 0; i < mothCount && totalSummonedCount < MAX_TOTAL_SUMMONS; i++) {
            double x = Math.min(1225.0, baseX - 20.0 + i * 48.0);
            pendingSummons.addLast(new SummonRequest(
                    WaveSpawner.FLASH_MOTH_ID,
                    x,
                    WaveSpawner.AIR_MOTH_Y,
                    WaveSpawner.RADIUS_MOTH
            ));
            totalSummonedCount++;
        }
        summonWaveCounter++;
    }

    /**
     * 每帧推进 Boss 阶段判定、援军召唤、移速逼近与蓄力喷吐计时。
     */
    public void update(
            double dt,
            int currentWave,
            BeaconManager beaconManager,
            WorldView world,
            Consumer<SummonRequest> summonSpawner
    ) {
        if (!Double.isFinite(dt) || dt < 0.0) {
            throw new IllegalArgumentException("dt must be finite and non-negative");
        }
        interruptFeedbackRemaining = Math.max(0.0, interruptFeedbackRemaining - dt);
        if (!isBossAlive()) {
            charging = false;
            chargeRemaining = 0.0;
            return;
        }

        evaluatePhaseTransitions(currentWave);

        // 派发待生成的援军请求
        if (summonSpawner != null) {
            while (!pendingSummons.isEmpty()) {
                summonSpawner.accept(pendingSummons.removeFirst());
            }
        }

        exposedRemaining = Math.max(0.0, exposedRemaining - dt);
        spawnProtectionRemaining = Math.max(0.0, spawnProtectionRemaining - dt);

        // 二、三阶段持续周期召唤灰螨与闪蛾援军
        if (bossPhase >= 2 && totalSummonedCount < MAX_TOTAL_SUMMONS) {
            summonTimer -= dt;
            if (summonTimer <= 1e-9) {
                summonTimer = PHASE_2_SUMMON_INTERVAL;
                enqueueReinforcements(2, 1);
                if (summonSpawner != null) {
                    while (!pendingSummons.isEmpty()) {
                        summonSpawner.accept(pendingSummons.removeFirst());
                    }
                }
            }
        }

        // 推进 Boss 持续逼近水晶防线（不再停驻中场，触碰水晶直接判定战败；眩晕静止，蓄力期减速 0.25x）
        if (!boss.isStunned() && dt > 0.0) {
            if (boss.getX() > BOSS_CONTACT_X) {
                double speed = boss.getSpeed() * speedMultiplierForPhase(bossPhase);
                if (boss.isSlowed()) {
                    speed *= SLOW_SPEED_FACTOR;
                }
                if (charging) {
                    speed *= CHARGING_SPEED_FACTOR;
                }
                double travel = Math.min(speed * dt, boss.getX() - BOSS_CONTACT_X);
                boss.move(-travel, 0.0);
            }
            if (boss.getX() <= BOSS_CONTACT_X + 2.0) {
                boss.setPosition(BOSS_CONTACT_X, boss.getY());
                if (beaconManager != null && !beaconManager.isDefeated()) {
                    beaconManager.applyDamage(beaconManager.getHp(), world);
                }
            }
        }

        // 蓄力喷吐状态机
        if (dt <= 0.0) {
            return;
        }
        if (!charging) {
            if (boss.isStunned()) {
                return;
            }
            chargeCooldownTimer += dt;
            double interval = chargeIntervalForPhase(bossPhase);
            if (chargeCooldownTimer + 1e-9 >= interval) {
                charging = true;
                chargeRemaining = CHARGE_DURATION_SECONDS;
                chargeCooldownTimer = 0.0;
                boss.setState(EnemyState.WINDUP);
            }
        } else {
            chargeRemaining -= dt;
            if (chargeRemaining <= 1e-9) {
                charging = false;
                chargeRemaining = 0.0;
                chargeCooldownTimer = 0.0;
                completedBlastCount++;
                restoreBossState();
                if (beaconManager != null) {
                    beaconManager.applyDamage(UNINTERRUPTED_BLAST_DAMAGE, world);
                }
            }
        }
    }

    /**
     * 尝试用声波眩晕（{@link Element#SONIC_STUN} / {@code [T]}）打断蓄力喷吐。
     *
     * @return 是否成功打断蓄力
     */
    public boolean tryInterruptCharge(EnemyEntity enemy, EnemyCombatSystem combatSystem) {
        if (!isBoss(enemy) || !enemy.isAlive() || !charging) {
            return false;
        }
        charging = false;
        chargeRemaining = 0.0;
        chargeCooldownTimer = 0.0;
        exposedRemaining = INTERRUPT_EXPOSED_SECONDS;
        interruptCount++;
        interruptFeedbackRemaining = 1.4;

        boss.applyStun(INTERRUPT_STUN_SECONDS);
        restoreBossState();

        eventBus.publish(new GameEvent.BreakStrikeTriggered(
                boss.getId(),
                boss.getX(),
                boss.getY(),
                INTERRUPT_BREAK_DAMAGE
        ));

        if (combatSystem != null) {
            combatSystem.applyDirectBonusDamage(
                    boss.getId(),
                    INTERRUPT_BREAK_DAMAGE,
                    Element.SONIC_STUN,
                    false
            );
        }
        return true;
    }

    /**
     * 结算 Boss 承伤：三阶段护盾存在时先承伤（高热/声波/近战破盾加成），易伤窗口内本体受额外倍率。
     */
    public BossDamageResolution resolveBossDamage(
            EnemyEntity enemy,
            int baseAmount,
            Element element,
            boolean fromMelee
    ) {
        if (!isBoss(enemy) || !enemy.isAlive() || baseAmount <= 0) {
            return new BossDamageResolution(0, Math.max(0, baseAmount), false);
        }
        if (spawnProtectionRemaining > 0.0) {
            return new BossDamageResolution(0, 0, false);
        }
        int singleHitCap = Math.max(1, (int) Math.round(boss.getMaxHp() * MAX_SINGLE_HIT_HP_RATIO));

        if (shieldHp > 0 && boss.isShielded()) {
            boolean breaker = element == Element.PURIFY_HEAT
                    || element == Element.SONIC_STUN
                    || fromMelee;
            double multiplier = breaker ? SHIELD_BREAK_MULTIPLIER : SHIELD_RESIST_MULTIPLIER;
            int incoming = Math.max(1, (int) Math.round(baseAmount * multiplier));
            int absorbed = Math.min(shieldHp, incoming);
            shieldHp -= absorbed;
            if (shieldHp <= 0) {
                shieldHp = 0;
                boss.setShielded(false);
                boss.setState(EnemyState.ARMOR_BROKEN);
                exposedRemaining = Math.max(exposedRemaining, INTERRUPT_EXPOSED_SECONDS);
                int overflow = Math.max(0, incoming - absorbed);
                int hpDamage = overflow > 0
                        ? Math.min(singleHitCap, Math.max(1, (int) Math.round(overflow * EXPOSED_DAMAGE_MULTIPLIER)))
                        : 0;
                eventBus.publish(new GameEvent.BreakStrikeTriggered(
                        boss.getId(),
                        boss.getX(),
                        boss.getY(),
                        absorbed + hpDamage
                ));
                return new BossDamageResolution(absorbed, hpDamage, true);
            }
            return new BossDamageResolution(absorbed, 0, false);
        }

        if (exposedRemaining > 0.0) {
            int bonus = Math.min(singleHitCap, Math.max(1, (int) Math.round(baseAmount * EXPOSED_DAMAGE_MULTIPLIER)));
            return new BossDamageResolution(0, bonus, false);
        }

        return new BossDamageResolution(0, Math.min(singleHitCap, baseAmount), false);
    }

    private void restoreBossState() {
        if (!isBossAlive()) {
            return;
        }
        if (shieldHp > 0 && boss.isShielded()) {
            boss.setState(EnemyState.SHIELDED);
        } else if (exposedRemaining > 0.0) {
            boss.setState(EnemyState.ARMOR_BROKEN);
        } else {
            boss.setState(EnemyState.APPROACHING);
        }
    }

    /**
     * 仅绘制“打断成功！破防易伤”悬浮反馈（蓄力预警已升级至顶部魂系 Boss 大血条正下方，避免横穿 416px 巨物胸口）。
     */
    public void render(GraphicsContext g) {
        if (g == null || !isBossAlive() || interruptFeedbackRemaining <= 0.0) {
            return;
        }

        double centerX = boss.getX();
        double textY = 148.0;

        g.save();
        double alpha = Math.min(1.0, interruptFeedbackRemaining / 0.6);
        g.setGlobalAlpha(alpha);
        g.setFont(FONT_INTERRUPT);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFill(COLOR_TEXT_SHADOW);
        g.fillText(INTERRUPT_BANNER_TEXT, centerX + 1.0, textY + 1.0);
        g.setFill(COLOR_INTERRUPT_CYAN);
        g.fillText(INTERRUPT_BANNER_TEXT, centerX, textY);
        g.restore();
    }

    public static double chargeIntervalForPhase(int phase) {
        if (phase >= 3) {
            return PHASE_3_CHARGE_INTERVAL;
        }
        if (phase == 2) {
            return PHASE_2_CHARGE_INTERVAL;
        }
        return PHASE_1_CHARGE_INTERVAL;
    }

    public static double speedMultiplierForPhase(int phase) {
        if (phase >= 3) {
            return PHASE_3_SPEED_MULTIPLIER;
        }
        if (phase == 2) {
            return PHASE_2_SPEED_MULTIPLIER;
        }
        return 1.0;
    }

    public int getBossId() {
        return boss == null ? -1 : boss.getId();
    }

    public int getBossPhase() {
        return bossPhase;
    }

    public boolean isCharging() {
        return charging;
    }

    public double getChargeRemaining() {
        return chargeRemaining;
    }

    public double getChargeProgress() {
        if (!charging) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, 1.0 - chargeRemaining / CHARGE_DURATION_SECONDS));
    }

    public double getChargeCooldownTimer() {
        return chargeCooldownTimer;
    }

    public int getShieldHp() {
        return shieldHp;
    }

    public boolean isExposed() {
        return exposedRemaining > 0.0;
    }

    public double getExposedRemaining() {
        return exposedRemaining;
    }

    public int getInterruptCount() {
        return interruptCount;
    }

    public int getCompletedBlastCount() {
        return completedBlastCount;
    }

    public int getTotalSummonedCount() {
        return totalSummonedCount;
    }
}
