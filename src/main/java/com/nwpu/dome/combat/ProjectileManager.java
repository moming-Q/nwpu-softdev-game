package com.nwpu.dome.combat;

import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.WorldView;
import com.nwpu.dome.engine.ObjectPool;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.BlendMode;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 对象池化弹幕与落石轰炸管理器（M3）。
 *
 * <p>职责：
 * <ul>
 *     <li>统一管理敌方弹幕（闪蛾孢子针、精英酸液抛物线、火球、环形孢子、潮喉扇形灰烬弹与可跳跃躲避的贴地冲击波）；</li>
 *     <li>统一管理友方弹幕（阿锈电弧剑气、音波附魔斩、三段电弧词条、铁壁弹反 3 倍伤反弹弹）；</li>
 *     <li>支持弹反反转、冲刺极闪判定、元素异常连锁引爆与 Boss 二阶段 1.0s 红圈落石预警；</li>
 *     <li>渲染全量使用 {@link BlendMode#SRC_OVER} 与预缓存常量，零 {@code setEffect}、零 {@code BlendMode.ADD}。</li>
 * </ul>
 * </p>
 */
public final class ProjectileManager {

    public static final double GROUND_WAVE_Y = 498.0;
    private static final double GRAVITY_ACID = 520.0;
    private static final double MIN_X = -60.0;
    private static final double MAX_X = 1340.0;
    private static final double MIN_Y = -60.0;
    private static final double MAX_Y = 620.0;
    private static final double PLAYER_HIT_HALF_W = 16.0;
    private static final double PLAYER_HIT_HALF_H = 26.0;
    private static final double BEACON_HIT_X = BeaconManager.BEACON_X + 26.0;
    private static final int MAX_CHAIN_EXPLOSIONS_PER_SHOT = 1;

    public enum Kind {
        ENEMY_NEEDLE(true),
        ENEMY_ACID(true),
        ENEMY_SCORCH(true),
        ENEMY_RING_ORB(true),
        BOSS_ASH_FAN(true),
        BOSS_GROUND_WAVE(true),
        PLAYER_ARC_WAVE(false),
        REFLECTED_ORB(false);

        public final boolean hostile;

        Kind(boolean hostile) {
            this.hostile = hostile;
        }
    }

    /** 弹幕命中阿锈时的结果回调接口（由 {@link CombatArenaSystem} 接线）。 */
    public interface HitCallbacks {
        void onParryReflected(double x, double y);

        void onPerfectDodge(double x, double y);

        boolean onPlayerHit(int damage, double sourceX);

        void onMeteorDetonated(double x, double y, double radius, int damage);
    }

    public static final class Projectile {
        Kind kind = Kind.ENEMY_NEEDLE;
        double x;
        double y;
        double vx;
        double vy;
        double radius = 7.0;
        int damage = 8;
        int remainingHits = 1;
        int lastHitEnemyId = -1;
        Element element;
        double age;
        double life = 4.0;
        boolean triggeredChain;

        void reset() {
            kind = Kind.ENEMY_NEEDLE;
            x = 0.0;
            y = 0.0;
            vx = 0.0;
            vy = 0.0;
            radius = 7.0;
            damage = 8;
            remainingHits = 1;
            lastHitEnemyId = -1;
            element = null;
            age = 0.0;
            life = 4.0;
            triggeredChain = false;
        }

        public Kind getKind() {
            return kind;
        }

        public double getX() {
            return x;
        }

        public double getY() {
            return y;
        }

        public boolean isHostile() {
            return kind.hostile;
        }
    }

    public static final class MeteorStrike {
        double x;
        double y;
        double radius = 64.0;
        int damage = 22;
        double elapsed;
        double duration = 1.0;

        void reset() {
            x = 0.0;
            y = 0.0;
            radius = 64.0;
            damage = 22;
            elapsed = 0.0;
            duration = 1.0;
        }
    }

    // 预缓存颜色常量（零每帧堆分配）
    private static final Color COLOR_NEEDLE = Color.web("#66F2FF");
    private static final Color COLOR_ACID = Color.web("#84CC16");
    private static final Color COLOR_SCORCH = Color.web("#FB923C");
    private static final Color COLOR_RING = Color.web("#C084FC");
    private static final Color COLOR_ASH_FAN = Color.web("#FF6B6B");
    private static final Color COLOR_GROUND_WAVE = Color.web("#FF4D6D");
    private static final Color COLOR_ARC_WAVE = Color.web("#5EEAD4");
    private static final Color COLOR_REFLECTED = Color.web("#FFD166");
    private static final Color COLOR_CORE_WHITE = Color.rgb(255, 255, 255, 0.94);
    private static final Color COLOR_METEOR_FILL = Color.rgb(239, 68, 68, 0.22);
    private static final Color COLOR_METEOR_STROKE = Color.rgb(255, 107, 107, 0.90);

    private final EventBus eventBus;
    private final ObjectPool<Projectile> projectilePool = new ObjectPool<>(
            Projectile::new, Projectile::reset, 48, 256
    );
    private final ObjectPool<MeteorStrike> meteorPool = new ObjectPool<>(
            MeteorStrike::new, MeteorStrike::reset, 8, 32
    );
    private final List<Projectile> activeProjectiles = new ArrayList<>(64);
    private final List<MeteorStrike> activeMeteors = new ArrayList<>(8);

    private int totalParryReflected;
    private int totalPerfectDodges;
    private int totalChainExplosions;

    public ProjectileManager(EventBus eventBus) {
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus must not be null");
    }

    public Projectile spawn(Kind kind,
                            double x, double y,
                            double vx, double vy,
                            double radius, int damage,
                            int maxHits, Element element, double lifeSec) {
        Projectile p = projectilePool.acquire();
        p.kind = kind == null ? Kind.ENEMY_NEEDLE : kind;
        p.x = x;
        p.y = y;
        p.vx = vx;
        p.vy = vy;
        p.radius = Math.max(4.0, radius);
        p.damage = Math.max(1, damage);
        p.remainingHits = Math.max(1, maxHits);
        p.element = element;
        p.life = Math.max(0.2, lifeSec);
        activeProjectiles.add(p);
        return p;
    }

    /** 闪蛾三连斜射孢子针。 */
    public void spawnMothTripleNeedle(double x, double y, double targetX, double targetY, int damage) {
        double baseAngle = Math.atan2(targetY - y, targetX - x);
        double speed = 265.0;
        for (int i = -1; i <= 1; i++) {
            double ang = baseAngle + i * 0.22;
            spawn(Kind.ENEMY_NEEDLE, x, y, Math.cos(ang) * speed, Math.sin(ang) * speed,
                    6.5, damage, 1, Element.SPORE_SLOW, 4.5);
        }
    }

    /** 1-1 精英裂甲母螨：3 发抛物线酸液弹。 */
    public void spawnAcidVolley(double x, double y, int damage) {
        double[] vxs = {-175.0, -245.0, -320.0};
        double[] vys = {-260.0, -310.0, -240.0};
        for (int i = 0; i < vxs.length; i++) {
            spawn(Kind.ENEMY_ACID, x, y - 10.0, vxs[i], vys[i], 8.5, damage, 1, Element.SPORE_SLOW, 3.8);
        }
    }

    /** 1-2 精英熔核重锈犬：双连水平火球。 */
    public void spawnScorchDouble(double x, double y, int damage) {
        spawn(Kind.ENEMY_SCORCH, x - 18.0, y - 10.0, -340.0, 0.0, 9.5, damage, 1, Element.PURIFY_HEAT, 3.6);
        spawn(Kind.ENEMY_SCORCH, x - 48.0, y - 16.0, -390.0, 0.0, 8.5, damage, 1, Element.PURIFY_HEAT, 3.6);
    }

    /** 1-3 精英浮蛾王：6 向环形孢子弹幕。 */
    public void spawnRingBarrage(double x, double y, int count, int damage) {
        int n = Math.max(4, count);
        double speed = 195.0;
        for (int i = 0; i < n; i++) {
            double ang = (Math.PI * 2.0 * i) / n;
            spawn(Kind.ENEMY_RING_ORB, x, y, Math.cos(ang) * speed, Math.sin(ang) * speed,
                    8.0, damage, 1, Element.SPORE_SLOW, 5.0);
        }
    }

    /** 潮喉扇形灰烬弹幕（5 发或 7 发）。 */
    public void spawnBossAshFan(double x, double y, double targetX, double targetY, int count, int damage) {
        int n = Math.max(3, count);
        double baseAngle = Math.atan2(targetY - y, targetX - x);
        double totalSpread = n >= 7 ? 0.96 : 0.72;
        double speed = n >= 7 ? 310.0 : 275.0;
        for (int i = 0; i < n; i++) {
            double offset = -totalSpread * 0.5 + (totalSpread * i) / (n - 1);
            double ang = baseAngle + offset;
            spawn(Kind.BOSS_ASH_FAN, x, y, Math.cos(ang) * speed, Math.sin(ang) * speed,
                    9.0, damage, 1, Element.PURIFY_HEAT, 4.8);
        }
    }

    /** 潮喉贴地冲击波（必须跳跃或极闪躲避）。 */
    public void spawnBossGroundWave(double x, double speed, int damage) {
        spawn(Kind.BOSS_GROUND_WAVE, x, GROUND_WAVE_Y, -Math.abs(speed), 0.0,
                16.0, damage, 1, Element.GALE_KNOCKBACK, 4.2);
    }

    /** 阿锈主动技能【电弧剑气】或音波附魔斩（穿透最多 3 个敌人）。 */
    public void spawnPlayerArcWave(double x, double y, double dirX, double dirY, int damage, Element element) {
        double len = Math.hypot(dirX, dirY);
        double nx = len < 1e-4 ? 1.0 : (dirX / len);
        double ny = len < 1e-4 ? 0.0 : (dirY / len);
        double speed = 590.0;
        spawn(Kind.PLAYER_ARC_WAVE, x, y, nx * speed, ny * speed,
                15.0, damage, 3, element != null ? element : Element.SONIC_STUN, 1.35);
    }

    /** 潮喉二阶段落石红圈预警。 */
    public void spawnMeteorStrike(double x, double y, double radius, int damage, double durationSec) {
        MeteorStrike m = meteorPool.acquire();
        m.x = Math.max(190.0, Math.min(1210.0, x));
        m.y = y;
        m.radius = Math.max(36.0, radius);
        m.damage = Math.max(5, damage);
        m.elapsed = 0.0;
        m.duration = Math.max(0.4, durationSec);
        activeMeteors.add(m);
    }

    public void update(double dt,
                       LowerPlayerController player,
                       List<EnemyEntity> sortedAliveEnemies,
                       BeaconManager beaconManager,
                       WorldView world,
                       HitCallbacks callbacks) {
        if (dt <= 0.0) {
            return;
        }

        // 1. 更新落石红圈预警
        for (int i = activeMeteors.size() - 1; i >= 0; i--) {
            MeteorStrike m = activeMeteors.get(i);
            m.elapsed += dt;
            if (m.elapsed >= m.duration) {
                double mx = m.x;
                double my = m.y;
                double mr = m.radius;
                int md = m.damage;
                swapRemoveMeteor(i);
                if (callbacks != null) {
                    callbacks.onMeteorDetonated(mx, my, mr, md);
                }
            }
        }

        // 2. 更新所有活跃弹幕
        for (int i = activeProjectiles.size() - 1; i >= 0; i--) {
            Projectile p = activeProjectiles.get(i);
            p.age += dt;
            if (p.age >= p.life) {
                swapRemoveProjectile(i);
                continue;
            }
            if (p.kind == Kind.ENEMY_ACID) {
                p.vy += GRAVITY_ACID * dt;
            }
            p.x += p.vx * dt;
            p.y += p.vy * dt;

            if (p.x < MIN_X || p.x > MAX_X || p.y < MIN_Y || p.y > MAX_Y) {
                swapRemoveProjectile(i);
                continue;
            }

            if (p.kind.hostile) {
                if (handleHostileCollision(p, player, sortedAliveEnemies, beaconManager, world, callbacks)) {
                    swapRemoveProjectile(i);
                }
            } else {
                if (handleFriendlyCollision(p, sortedAliveEnemies)) {
                    swapRemoveProjectile(i);
                }
            }
        }
    }

    private boolean handleHostileCollision(Projectile p,
                                           LowerPlayerController player,
                                           List<EnemyEntity> sortedAliveEnemies,
                                           BeaconManager beaconManager,
                                           WorldView world,
                                           HitCallbacks callbacks) {
        // A. 检测与下层阿锈交互（弹反反转 > 冲刺极闪 > 正常受伤）
        if (player != null && player.isActive() && !player.isDowned()) {
            double dx = Math.abs(p.x - player.getX());
            double dy = Math.abs(p.y - (player.getY() - 10.0));
            if (dx <= PLAYER_HIT_HALF_W + p.radius && dy <= PLAYER_HIT_HALF_H + p.radius) {
                if (player.isParrying()) {
                    reflectProjectile(p, sortedAliveEnemies);
                    totalParryReflected++;
                    if (callbacks != null) {
                        callbacks.onParryReflected(p.x, p.y);
                    }
                    return false;
                }
                if (player.isDashing()) {
                    totalPerfectDodges++;
                    if (callbacks != null) {
                        callbacks.onPerfectDodge(p.x, p.y);
                    }
                    return true;
                }
                if (callbacks != null) {
                    callbacks.onPlayerHit(p.damage, p.x);
                } else {
                    player.applyDamage(p.damage, p.x);
                }
                return true;
            }
        }

        // B. 检测抵达前哨信标（芯片伤害）
        if (p.x <= BEACON_HIT_X && beaconManager != null) {
            int chip = Math.max(2, p.damage / 3);
            beaconManager.applyDamage(chip, world);
            return true;
        }
        return false;
    }

    private void reflectProjectile(Projectile p, List<EnemyEntity> sortedAliveEnemies) {
        p.kind = Kind.REFLECTED_ORB;
        p.damage = Math.max(65, p.damage * 3);
        p.remainingHits = 1;
        p.age = 0.0;
        p.life = 3.0;
        p.element = Element.PURIFY_HEAT;

        double speed = Math.max(540.0, Math.hypot(p.vx, p.vy) * 1.8);
        EnemyEntity target = findNearestEnemy(p.x, p.y, sortedAliveEnemies);
        if (target != null) {
            double dx = target.getX() - p.x;
            double dy = target.getY() - p.y;
            double len = Math.max(1.0, Math.hypot(dx, dy));
            p.vx = (dx / len) * speed;
            p.vy = (dy / len) * speed;
        } else {
            p.vx = Math.abs(speed);
            p.vy = 0.0;
        }
    }

    private boolean handleFriendlyCollision(Projectile p, List<EnemyEntity> sortedAliveEnemies) {
        if (sortedAliveEnemies == null || sortedAliveEnemies.isEmpty()) {
            return false;
        }
        for (int i = 0; i < sortedAliveEnemies.size(); i++) {
            EnemyEntity enemy = sortedAliveEnemies.get(i);
            if (enemy == null || !enemy.isAlive() || enemy.getId() == p.lastHitEnemyId) {
                continue;
            }
            double er = WaveSpawner.radiusFor(enemy.getEnemyDefId());
            double dx = p.x - enemy.getX();
            double dy = p.y - enemy.getY();
            double hitR = p.radius + er;
            if (dx * dx + dy * dy <= hitR * hitR) {
                p.lastHitEnemyId = enemy.getId();
                p.remainingHits--;
                eventBus.publish(new GameEvent.DamageRequest(
                        enemy.getId(), p.damage, p.element, true));

                // 电弧剑气命中异常或带盾目标 -> 引爆元素连锁范围伤
                if (p.kind == Kind.PLAYER_ARC_WAVE
                        && !p.triggeredChain
                        && (enemy.isStunned() || enemy.isSlowed() || enemy.isShielded())
                        && MAX_CHAIN_EXPLOSIONS_PER_SHOT > 0) {
                    p.triggeredChain = true;
                    totalChainExplosions++;
                    eventBus.publish(new GameEvent.AreaEffectRequest(
                            enemy.getX(), enemy.getY(), 95.0, 28,
                            p.element != null ? p.element : Element.SONIC_STUN,
                            EcologyFaction.NEUTRAL, 0.8));
                }
                if (p.remainingHits <= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static EnemyEntity findNearestEnemy(double x, double y, List<EnemyEntity> enemies) {
        if (enemies == null || enemies.isEmpty()) {
            return null;
        }
        EnemyEntity best = null;
        double bestD2 = Double.POSITIVE_INFINITY;
        for (EnemyEntity e : enemies) {
            if (e == null || !e.isAlive()) {
                continue;
            }
            double dx = e.getX() - x;
            double dy = e.getY() - y;
            double d2 = dx * dx + dy * dy;
            if (d2 < bestD2) {
                bestD2 = d2;
                best = e;
            }
        }
        return best;
    }

    public void render(GraphicsContext g) {
        if (g == null || (activeProjectiles.isEmpty() && activeMeteors.isEmpty())) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);

        // 1. 落石预警红圈
        for (int i = 0; i < activeMeteors.size(); i++) {
            MeteorStrike m = activeMeteors.get(i);
            double progress = Math.max(0.0, Math.min(1.0, m.elapsed / m.duration));
            g.setFill(COLOR_METEOR_FILL);
            g.fillOval(m.x - m.radius, m.y - m.radius * 0.42, m.radius * 2.0, m.radius * 0.84);
            g.setStroke(COLOR_METEOR_STROKE);
            g.setLineWidth(2.2);
            g.strokeOval(m.x - m.radius, m.y - m.radius * 0.42, m.radius * 2.0, m.radius * 0.84);
            double inner = m.radius * (1.0 - progress);
            g.setLineWidth(1.6);
            g.strokeOval(m.x - inner, m.y - inner * 0.42, inner * 2.0, inner * 0.84);
        }

        // 2. 所有弹幕实体
        for (int i = 0; i < activeProjectiles.size(); i++) {
            Projectile p = activeProjectiles.get(i);
            Color c = colorForKind(p.kind);
            if (p.kind == Kind.BOSS_GROUND_WAVE) {
                double w = p.radius * 2.2;
                double h = 34.0;
                g.setFill(c);
                g.fillRoundRect(p.x - w * 0.5, p.y - h, w, h, 8.0, 8.0);
                g.setFill(COLOR_CORE_WHITE);
                g.fillRoundRect(p.x - w * 0.28, p.y - h * 0.78, w * 0.56, h * 0.56, 5.0, 5.0);
            } else if (p.kind == Kind.PLAYER_ARC_WAVE) {
                double dir = p.vx >= 0.0 ? 1.0 : -1.0;
                g.setStroke(c);
                g.setLineWidth(7.0);
                g.strokeLine(p.x - dir * 18.0, p.y - 16.0, p.x + dir * 10.0, p.y);
                g.strokeLine(p.x + dir * 10.0, p.y, p.x - dir * 18.0, p.y + 16.0);
                g.setStroke(COLOR_CORE_WHITE);
                g.setLineWidth(2.6);
                g.strokeLine(p.x - dir * 12.0, p.y - 11.0, p.x + dir * 10.0, p.y);
                g.strokeLine(p.x + dir * 10.0, p.y, p.x - dir * 12.0, p.y + 11.0);
            } else {
                double r = p.radius;
                g.setGlobalAlpha(0.38);
                g.setFill(c);
                g.fillOval(p.x - r * 1.65, p.y - r * 1.65, r * 3.3, r * 3.3);
                g.setGlobalAlpha(1.0);
                g.fillOval(p.x - r, p.y - r, r * 2.0, r * 2.0);
                g.setFill(COLOR_CORE_WHITE);
                g.fillOval(p.x - r * 0.45, p.y - r * 0.45, r * 0.9, r * 0.9);
            }
        }
        g.restore();
    }

    private static Color colorForKind(Kind kind) {
        return switch (kind) {
            case ENEMY_NEEDLE -> COLOR_NEEDLE;
            case ENEMY_ACID -> COLOR_ACID;
            case ENEMY_SCORCH -> COLOR_SCORCH;
            case ENEMY_RING_ORB -> COLOR_RING;
            case BOSS_ASH_FAN -> COLOR_ASH_FAN;
            case BOSS_GROUND_WAVE -> COLOR_GROUND_WAVE;
            case PLAYER_ARC_WAVE -> COLOR_ARC_WAVE;
            case REFLECTED_ORB -> COLOR_REFLECTED;
        };
    }

    private void swapRemoveProjectile(int index) {
        int last = activeProjectiles.size() - 1;
        Projectile removed = activeProjectiles.get(index);
        if (index != last) {
            activeProjectiles.set(index, activeProjectiles.get(last));
        }
        activeProjectiles.remove(last);
        projectilePool.release(removed);
    }

    private void swapRemoveMeteor(int index) {
        int last = activeMeteors.size() - 1;
        MeteorStrike removed = activeMeteors.get(index);
        if (index != last) {
            activeMeteors.set(index, activeMeteors.get(last));
        }
        activeMeteors.remove(last);
        meteorPool.release(removed);
    }

    public void clear() {
        for (int i = activeProjectiles.size() - 1; i >= 0; i--) {
            projectilePool.release(activeProjectiles.remove(i));
        }
        for (int i = activeMeteors.size() - 1; i >= 0; i--) {
            meteorPool.release(activeMeteors.remove(i));
        }
    }

    public int getActiveCount() {
        return activeProjectiles.size();
    }

    public int getActiveMeteorCount() {
        return activeMeteors.size();
    }

    public List<Projectile> getActiveProjectilesSnapshot() {
        return List.copyOf(activeProjectiles);
    }

    public ObjectPool<Projectile> getProjectilePool() {
        return projectilePool;
    }

    public int getTotalParryReflected() {
        return totalParryReflected;
    }

    public int getTotalPerfectDodges() {
        return totalPerfectDodges;
    }

    public int getTotalChainExplosions() {
        return totalChainExplosions;
    }
}
