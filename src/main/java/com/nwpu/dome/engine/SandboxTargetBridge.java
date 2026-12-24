package com.nwpu.dome.engine;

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
    private double stunRemaining = 0.0;
    private double slowRemaining = 0.0;
    private boolean bossCharging = false;
    private double bossChargeTimer = 0.0;
    private double bossChargeRemaining = 0.0;

    // ===== 下层先锋附魔快照 =====
    private Element enchantElement = null;
    private double enchantRemaining = 0.0;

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
        spawnBeam(BEACON_MUZZLE_X, BEACON_MUZZLE_Y, enemyX, enemyY, e.element());
        spawnText(enemyX, enemyY - currentEnemyRadius - 14.0, "-" + dmg, colorForElement(e.element()), false);
        applyDamage(dmg, e.element(), e.fromMelee());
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
        this.enemyX = startX;
        this.enemyY = BOSS_Y;
        this.alive = true;
        this.respawnRemaining = 0.0;
        clearTransientStatuses();
    }

    private void clearTransientStatuses() {
        this.hitFlashRemaining = 0.0;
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
        stunRemaining = Math.max(0.0, stunRemaining - dt);
        slowRemaining = Math.max(0.0, slowRemaining - dt);
        if (enchantRemaining > 0.0) {
            enchantRemaining = Math.max(0.0, enchantRemaining - dt);
            if (enchantRemaining <= 0.0) {
                enchantElement = null;
            }
        }

        if (!alive) {
            respawnRemaining -= dt;
            if (respawnRemaining <= 0.0) {
                currentEnemyId++;
                if (boss) {
                    configureAsBoss(bossPhase, RESPAWN_X);
                } else {
                    configureAsMite(RESPAWN_X);
                }
            }
        } else {
            if (stunRemaining <= 0.0) {
                double speed = moveSpeed;
                if (slowRemaining > 0.0) {
                    speed *= SLOW_MULTIPLIER;
                }
                enemyX -= speed * dt;
                if (enemyX <= MIN_X) {
                    enemyX = RESPAWN_X;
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
                    }
                }
            }
        }

        updateBeams(dt);
        updateRings(dt);
        updateTexts(dt);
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

        // 1. 轻度受击高亮反馈环（纯 Canvas 绘制，无 setEffect）
        if (alive && hitFlashRemaining > 0.0) {
            double flashRatio = Math.min(1.0, hitFlashRemaining / HIT_FLASH_DURATION);
            double r = currentEnemyRadius + 6.0;
            g.setGlobalAlpha(0.55 * flashRatio);
            g.setFill(COLOR_HIT_FLASH);
            g.fillOval(enemyX - r, enemyY - r, r * 2.0, r * 2.0);
        }

        // 2. 信标自动射线特效（外层柔光描边 + 内层亮芯）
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

        // 3. AOE 扩散光环特效
        for (int i = 0; i < activeRings.size(); i++) {
            AoeRing ring = activeRings.get(i);
            double lifeRatio = Math.max(0.0, Math.min(1.0, ring.remaining / ring.duration));
            double progress = 1.0 - lifeRatio;
            double radius = ring.maxRadius * (0.18 + 0.82 * progress);
            double diameter = radius * 2.0;

            g.setGlobalAlpha(0.18 * lifeRatio);
            g.setFill(ring.color);
            g.fillOval(ring.x - radius, ring.y - radius, diameter, diameter);

            g.setGlobalAlpha(0.88 * lifeRatio);
            g.setStroke(ring.color);
            g.setLineWidth(1.5 + 3.0 * lifeRatio);
            g.strokeOval(ring.x - radius, ring.y - radius, diameter, diameter);
        }

        // 4. Boss 蓄力喷吐警告条（仅位于 Boss 头顶，不占用左下/右下区域）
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
                LOWER_PLAYER_X,
                LOWER_PLAYER_Y,
                1,
                100,
                100,
                false,
                enchantRemaining > 0.0 ? enchantElement : null,
                Math.max(0.0, enchantRemaining)
        );
    }

    public double getLastHitFlashRemaining() {
        return hitFlashRemaining;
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
