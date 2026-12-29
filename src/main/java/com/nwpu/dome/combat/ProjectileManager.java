package com.nwpu.dome.combat;

import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.WorldView;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.ObjectPool;
import com.nwpu.dome.engine.VfxFlipbookEngine;
import com.nwpu.dome.ui.UiKit;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.BlendMode;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 对象池化弹幕与落石轰炸管理器（M3，v0.3 收敛版）。
 *
 * <p>弹幕语义冻结为 3 套高辨识度确定性模型，敌方警示红统一锁为 {@code #E5324B}：</p>
 * <ul>
 *     <li><b>圆弹 {@link ShapeCategory#ROUND_ARC}（可弹反/可被剑气与上层卡牌消除）</b>：
 *         灰螨低抛酸液、锈犬高抛重炮、潮喉三连巨石等，统一配随剩余时间向内收缩的地面落点红圈预警；</li>
 *     <li><b>尖弹 {@link ShapeCategory#SHARP_LINE}（不可弹反，只能跳/极闪）</b>：
 *         闪蛾专属高速菱形光针，发射前先画 {@code 0.55s} 细红预瞄锁定线再射出；</li>
 *     <li><b>贴地波 {@link ShapeCategory#GROUND_WAVE}（逼跳/极闪）</b>：
 *         潮喉与 1-3 沙潮专属锯齿岩刺贴地波。</li>
 * </ul>
 *
 * <p>每消除或反弹 1 颗敌方圆弹，触发 {@link HitCallbacks#onProjectileNeutralized(double, double, boolean)}
 * （由 {@link CombatArenaSystem} 发放 {@code +3} 蓝尘并生成磁吸飞球）。</p>
 *
 * <p>渲染热路径全量使用纯 {@link BlendMode#SRC_OVER}，零 {@code setEffect}、零 {@code BlendMode.ADD/SCREEN}、
 * 零 {@code Math.random()} / {@code System.nanoTime()}、零每帧大对象分配；序列帧弹幕
 * （{@code vfx_arc_wave / vfx_proj_fire / vfx_proj_acid}）均为真实透明 RGBA PNG，零黑方块。</p>
 */
public final class ProjectileManager {

    public static final double GROUND_WAVE_Y = 498.0;
    public static final double PARRY_SHIELD_RADIUS = 115.0;
    public static final double DEFAULT_MOTH_AIM_SECONDS = 0.55;
    public static final double LINE_NEEDLE_SPEED = 460.0;
    private static final double DEFAULT_ARC_GRAVITY = 520.0;
    private static final double MIN_X = -60.0;
    private static final double MAX_X = 1340.0;
    private static final double MIN_Y = -60.0;
    private static final double MAX_Y = 620.0;
    private static final double PLAYER_HIT_HALF_W = 16.0;
    private static final double PLAYER_HIT_HALF_H = 26.0;
    private static final double BEACON_HIT_X = BeaconManager.BEACON_X + 26.0;
    private static final int MAX_CHAIN_EXPLOSIONS_PER_SHOT = 1;

    /** 弹幕形状与反制二元分类。 */
    public enum ShapeCategory {
        /** 圆弹：可被阿锈弹反 / 电弧剑气切碎 / 气浪反弹 / 声波与大招消除。 */
        ROUND_ARC,
        /** 尖弹：不可弹反或切碎，只能跳跃或冲刺极闪。 */
        SHARP_LINE,
        /** 贴地锯齿波：逼跳或冲刺极闪。 */
        GROUND_WAVE,
        /** 友方弹幕。 */
        FRIENDLY
    }

    public enum Kind {
        ENEMY_NEEDLE(true, ShapeCategory.SHARP_LINE),
        ENEMY_ACID(true, ShapeCategory.ROUND_ARC),
        ENEMY_SCORCH(true, ShapeCategory.ROUND_ARC),
        ENEMY_RING_ORB(true, ShapeCategory.ROUND_ARC),
        BOSS_ASH_FAN(true, ShapeCategory.ROUND_ARC),
        BOSS_GROUND_WAVE(true, ShapeCategory.GROUND_WAVE),
        PLAYER_ARC_WAVE(false, ShapeCategory.FRIENDLY),
        REFLECTED_ORB(false, ShapeCategory.FRIENDLY);

        public final boolean hostile;
        public final ShapeCategory category;

        Kind(boolean hostile, ShapeCategory category) {
            this.hostile = hostile;
            this.category = category;
        }

        public boolean isParryable() {
            return hostile && category == ShapeCategory.ROUND_ARC;
        }
    }

    /** 供指挥官 AI 确定性读取的敌方弹幕威胁只读快照。 */
    public record ThreatSnapshot(double x, double y, boolean parryable, boolean groundWave) {
    }

    /** 弹幕命中阿锈或被消弹/弹反时的结果回调接口。 */
    public interface HitCallbacks {
        void onParryReflected(double x, double y);

        void onPerfectDodge(double x, double y);

        boolean onPlayerHit(int damage, double sourceX);

        void onMeteorDetonated(double x, double y, double radius, int damage);

        /** 每消除或反弹 1 颗敌方弹幕时触发（用于爆 +3 蓝尘与碎晶飞球）。 */
        default void onProjectileNeutralized(double x, double y, boolean reflected) {
        }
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
        final Set<Integer> hitEnemyIds = new HashSet<>(8);
        Element element;
        double age;
        double life = 4.0;
        boolean triggeredChain;
        double arcGravity;
        boolean hasLandingWarning;
        double landX;
        double landY;
        double totalFlightSec;
        double warningRadius = 28.0;

        void reset() {
            kind = Kind.ENEMY_NEEDLE;
            x = 0.0;
            y = 0.0;
            vx = 0.0;
            vy = 0.0;
            radius = 7.0;
            damage = 8;
            remainingHits = 1;
            hitEnemyIds.clear();
            element = null;
            age = 0.0;
            life = 4.0;
            triggeredChain = false;
            arcGravity = 0.0;
            hasLandingWarning = false;
            landX = 0.0;
            landY = 0.0;
            totalFlightSec = 0.0;
            warningRadius = 28.0;
        }

        public Kind getKind() {
            return kind;
        }

        public ShapeCategory getCategory() {
            return kind.category;
        }

        public boolean isParryable() {
            return kind.isParryable();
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

        public boolean hasLandingWarning() {
            return hasLandingWarning;
        }
    }

    /** 闪蛾 0.55s 细红预瞄锁定线（对象池复用）。 */
    public static final class AimTelegraph {
        double startX;
        double startY;
        double targetX;
        double targetY;
        int damage = 9;
        double elapsed;
        double duration = DEFAULT_MOTH_AIM_SECONDS;

        void reset() {
            startX = 0.0;
            startY = 0.0;
            targetX = 0.0;
            targetY = 0.0;
            damage = 9;
            elapsed = 0.0;
            duration = DEFAULT_MOTH_AIM_SECONDS;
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

    // ===== 全局冻结色彩语义：敌方警示红 #E5324B 绝不用于己方特效（三层靶心：墨 / 奶白 / 亮红） =====
    public static final Color COLOR_HOSTILE_RED = Color.web("#E5324B");
    private static final Color COLOR_BULLSEYE_INK = Color.web("#0E2029");
    private static final Color COLOR_BULLSEYE_CREAM = Color.web("#FFF6E8");
    private static final Color COLOR_HOSTILE_FILL = Color.rgb(229, 50, 75, 0.16);
    private static final Color COLOR_GROUND_SCORCH = Color.rgb(40, 8, 14, 0.44);
    private static final Color COLOR_WARNING_RIM = Color.rgb(229, 50, 75, 0.64);
    private static final Color COLOR_HOSTILE_RING_SOFT = Color.rgb(229, 50, 75, 0.76);
    private static final Color COLOR_HOSTILE_GLOW = Color.rgb(229, 50, 75, 0.36);
    private static final Color COLOR_HOSTILE_LINE_CORE = Color.rgb(255, 224, 228, 0.96);
    private static final Color COLOR_WAVE_SPIKE_DARK = Color.rgb(168, 22, 46, 0.95);
    private static final Color COLOR_ACID_GREEN = Color.web("#92E05E");
    private static final Color COLOR_ACID_RIM = Color.web("#2B4D18");
    private static final Color COLOR_SCORCH_ORANGE = Color.web("#FF8833");
    private static final Color COLOR_SCORCH_CORE = Color.web("#FFE5B8");
    private static final Color COLOR_ROCK_DARK = Color.web("#2A1816");
    private static final Color COLOR_ROCK_VEIN = Color.web("#FF5B3A");
    private static final Color COLOR_ARC_WAVE = Color.web("#5EEAD4");
    private static final Color COLOR_REFLECTED = Color.web("#FFD166");
    private static final Color COLOR_CORE_WHITE = Color.rgb(255, 255, 255, 0.94);

    // 复用顶点数组（零每帧堆分配）
    private final double[] diamondX = new double[4];
    private final double[] diamondY = new double[4];
    private final double[] spikeX = new double[3];
    private final double[] spikeY = new double[3];

    private final EventBus eventBus;
    private AssetManager assetManager;
    private final ObjectPool<Projectile> projectilePool = new ObjectPool<>(
            Projectile::new, Projectile::reset, 48, 256
    );
    private final ObjectPool<MeteorStrike> meteorPool = new ObjectPool<>(
            MeteorStrike::new, MeteorStrike::reset, 8, 32
    );
    private final ObjectPool<AimTelegraph> aimPool = new ObjectPool<>(
            AimTelegraph::new, AimTelegraph::reset, 8, 32
    );
    private final List<Projectile> activeProjectiles = new ArrayList<>(64);
    private final List<MeteorStrike> activeMeteors = new ArrayList<>(8);
    private final List<AimTelegraph> activeAims = new ArrayList<>(8);

    private int totalParryReflected;
    private int totalPerfectDodges;
    private int totalChainExplosions;
    private int totalNeutralized;

    public ProjectileManager(EventBus eventBus) {
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus must not be null");
    }

    /** 注入资源管理器以启用软光彗尾、羽化月牙剑气与有机烟尘贴图（缺图时安全回退矢量）。 */
    public void setAssetManager(AssetManager assetManager) {
        this.assetManager = assetManager;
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
        p.arcGravity = (p.kind == Kind.ENEMY_ACID) ? DEFAULT_ARC_GRAVITY : 0.0;
        activeProjectiles.add(p);
        return p;
    }

    /** 精确抛物线弹生成（落点与飞行时长确定，带收缩地面红圈预警）。 */
    public Projectile spawnArcProjectile(Kind kind,
                                         double startX, double startY,
                                         double landX, double landY,
                                         double flightSec, double gravity,
                                         double radius, double warningRadius,
                                         int damage, Element element) {
        double clampedLandX = Math.max(195.0, Math.min(1210.0, landX));
        double t = Math.max(0.55, flightSec);
        double g = Math.max(180.0, gravity);
        double vx = (clampedLandX - startX) / t;
        double vy = (landY - startY - 0.5 * g * t * t) / t;

        Projectile p = spawn(kind, startX, startY, vx, vy, radius, damage, 1, element, t + 0.35);
        p.arcGravity = g;
        p.hasLandingWarning = true;
        p.landX = clampedLandX;
        p.landY = landY;
        p.totalFlightSec = t;
        p.warningRadius = Math.max(20.0, warningRadius);
        return p;
    }

    /** 灰螨低抛酸液弹（圆弹，带收缩红圈预警）。 */
    public void spawnArcAcid(double x, double y, double targetX, double groundY, int damage, double extraFlightSec) {
        double flight = 1.05 + Math.max(0.0, extraFlightSec);
        spawnArcProjectile(Kind.ENEMY_ACID, x, y - 8.0, targetX, groundY, flight, 560.0,
                8.5, 28.0, damage, Element.SPORE_SLOW);
    }

    /** 锈犬高抛重炮（圆弹，带收缩红圈预警）。 */
    public void spawnArcShell(double x, double y, double targetX, double groundY, int damage, double extraFlightSec) {
        double flight = 1.35 + Math.max(0.0, extraFlightSec);
        spawnArcProjectile(Kind.ENEMY_SCORCH, x - 14.0, y - 16.0, targetX, groundY, flight, 760.0,
                11.0, 38.0, damage, Element.PURIFY_HEAT);
    }

    /** 演练场慢速醒目红圈可弹反圆弹（轨迹平缓清晰，留足 [C] 弹反反应窗口）。 */
    public Projectile spawnTutorialParryOrb(double x, double y, double targetX, double groundY, int damage) {
        double dist = Math.abs(targetX - x);
        double flight = dist < 180.0 ? 1.15 : 1.65;
        return spawnArcProjectile(Kind.ENEMY_SCORCH, x - 14.0, y - 18.0, targetX, groundY, flight, 260.0,
                12.0, 42.0, Math.max(4, damage), Element.PURIFY_HEAT);
    }

    /** 潮喉三连抛物线巨石（圆弹，带收缩红圈预警）。 */
    public void spawnBossBoulderVolley(double x, double y, double targetX, double groundY, int damage, double extraFlightSec) {
        double[] offsets = {-110.0, 0.0, 110.0};
        for (int i = 0; i < offsets.length; i++) {
            double flight = 1.30 + i * 0.22 + Math.max(0.0, extraFlightSec);
            spawnArcProjectile(Kind.BOSS_ASH_FAN, x - 24.0, y - 22.0,
                    targetX + offsets[i], groundY, flight, 690.0,
                    11.5, 42.0, damage, Element.PURIFY_HEAT);
        }
    }

    /** 闪蛾 0.55s 细红预瞄锁定线（计时结束自动高速发射不可弹反的菱形光针）。 */
    public void spawnLineAimTelegraph(double x, double y, double targetX, double targetY, int damage, double aimSeconds) {
        AimTelegraph aim = aimPool.acquire();
        aim.startX = x;
        aim.startY = y;
        aim.targetX = targetX;
        aim.targetY = targetY;
        aim.damage = Math.max(1, damage);
        aim.duration = Math.max(0.25, aimSeconds);
        activeAims.add(aim);
    }

    /** 兼容旧版：闪蛾三连斜射孢子针。 */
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

    /** 1-3 精英浮蛾王：6 向环形孢子弹幕（圆弹，可弹反/可消弹）。 */
    public void spawnRingBarrage(double x, double y, int count, int damage) {
        int n = Math.max(4, count);
        double speed = 195.0;
        for (int i = 0; i < n; i++) {
            double ang = (Math.PI * 2.0 * i) / n;
            spawn(Kind.ENEMY_RING_ORB, x, y, Math.cos(ang) * speed, Math.sin(ang) * speed,
                    8.0, damage, 1, Element.SPORE_SLOW, 5.0);
        }
    }

    /** 潮喉扇形灰烬弹幕（5 发或 7 发圆弹）。 */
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

    /** 潮喉贴地锯齿冲击波（不可弹反，必须跳跃或极闪躲避）。 */
    public void spawnBossGroundWave(double x, double speed, int damage) {
        spawn(Kind.BOSS_GROUND_WAVE, x, GROUND_WAVE_Y, -Math.abs(speed), 0.0,
                16.0, damage, 1, Element.GALE_KNOCKBACK, 4.2);
    }

    /** 阿锈主动技能【电弧剑气】或音波附魔斩（穿透最多 3 个敌人，沿途斩碎普通圆弹）。 */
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

    /** 07 气浪牌：反弹指定半径内的所有敌方圆弹，每颗触发消弹蓝尘回调。 */
    public int reflectRoundInRadius(double cx, double cy, double radius,
                                    List<EnemyEntity> sortedAliveEnemies, HitCallbacks callbacks) {
        int count = 0;
        double r2 = radius * radius;
        for (int i = 0; i < activeProjectiles.size(); i++) {
            Projectile p = activeProjectiles.get(i);
            if (!p.isParryable()) {
                continue;
            }
            double dx = p.x - cx;
            double dy = p.y - cy;
            if (dx * dx + dy * dy <= r2) {
                double ox = p.x;
                double oy = p.y;
                reflectProjectile(p, sortedAliveEnemies);
                totalParryReflected++;
                totalNeutralized++;
                count++;
                if (callbacks != null) {
                    callbacks.onParryReflected(ox, oy);
                    callbacks.onProjectileNeutralized(ox, oy, true);
                }
            }
        }
        return count;
    }

    /** 07 声波牌 / [T] 声波打断：震碎消除指定半径内的所有敌方圆弹，每颗触发消弹蓝尘回调。 */
    public int clearRoundInRadius(double cx, double cy, double radius, HitCallbacks callbacks) {
        int count = 0;
        double r2 = radius * radius;
        for (int i = activeProjectiles.size() - 1; i >= 0; i--) {
            Projectile p = activeProjectiles.get(i);
            if (!p.isParryable()) {
                continue;
            }
            double dx = p.x - cx;
            double dy = p.y - cy;
            if (dx * dx + dy * dy <= r2) {
                double ox = p.x;
                double oy = p.y;
                swapRemoveProjectile(i);
                totalNeutralized++;
                count++;
                if (callbacks != null) {
                    callbacks.onProjectileNeutralized(ox, oy, false);
                }
            }
        }
        return count;
    }

    /** 共鸣大招 [R]：全屏清除全部敌方弹幕（含尖弹、贴地波）与预瞄锁定线。 */
    public int clearAllHostile(HitCallbacks callbacks) {
        int count = 0;
        for (int i = activeProjectiles.size() - 1; i >= 0; i--) {
            Projectile p = activeProjectiles.get(i);
            if (!p.kind.hostile) {
                continue;
            }
            double ox = p.x;
            double oy = p.y;
            swapRemoveProjectile(i);
            totalNeutralized++;
            count++;
            if (callbacks != null) {
                callbacks.onProjectileNeutralized(ox, oy, false);
            }
        }
        for (int i = activeAims.size() - 1; i >= 0; i--) {
            swapRemoveAim(i);
        }
        return count;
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

        // 1. 闪蛾细红预瞄锁定线倒计时 -> 自动发射高速尖弹
        for (int i = activeAims.size() - 1; i >= 0; i--) {
            AimTelegraph aim = activeAims.get(i);
            aim.elapsed += dt;
            if (aim.elapsed >= aim.duration) {
                double sx = aim.startX;
                double sy = aim.startY;
                double dx = aim.targetX - sx;
                double dy = aim.targetY - sy;
                int dmg = aim.damage;
                swapRemoveAim(i);
                double len = Math.max(1.0, Math.hypot(dx, dy));
                spawn(Kind.ENEMY_NEEDLE, sx, sy,
                        (dx / len) * LINE_NEEDLE_SPEED, (dy / len) * LINE_NEEDLE_SPEED,
                        6.5, dmg, 1, Element.SPORE_SLOW, 4.0);
            }
        }

        // 2. 更新落石红圈预警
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

        // 3. 阿锈 115px 铁壁弹反护盾自动反弹范围内圆弹（尖弹/贴地波不可弹反）
        if (player != null && player.isActive() && !player.isDowned() && player.isParrying()) {
            double px = player.getX();
            double py = player.getY() - 12.0;
            for (int i = 0; i < activeProjectiles.size(); i++) {
                Projectile p = activeProjectiles.get(i);
                if (!p.isParryable()) {
                    continue;
                }
                double dx = p.x - px;
                double dy = p.y - py;
                double r = PARRY_SHIELD_RADIUS + p.radius;
                if (dx * dx + dy * dy <= r * r) {
                    double ox = p.x;
                    double oy = p.y;
                    reflectProjectile(p, sortedAliveEnemies);
                    totalParryReflected++;
                    totalNeutralized++;
                    if (callbacks != null) {
                        callbacks.onParryReflected(ox, oy);
                        callbacks.onProjectileNeutralized(ox, oy, true);
                    }
                }
            }
        }

        // 4. 更新所有活跃弹幕
        for (int i = activeProjectiles.size() - 1; i >= 0; i--) {
            Projectile p = activeProjectiles.get(i);
            p.age += dt;
            if (p.age >= p.life) {
                swapRemoveProjectile(i);
                continue;
            }
            if (p.arcGravity > 0.0) {
                p.vy += p.arcGravity * dt;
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
                if (handleFriendlyCollision(p, sortedAliveEnemies, callbacks)) {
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
        // A. 检测与下层阿锈交互（圆弹可弹反 > 冲刺极闪 > 正常受伤；尖弹/贴地波不可弹反）
        if (player != null && player.isActive() && !player.isDowned()) {
            double dx = Math.abs(p.x - player.getX());
            double dy = Math.abs(p.y - (player.getY() - 10.0));
            if (dx <= PLAYER_HIT_HALF_W + p.radius && dy <= PLAYER_HIT_HALF_H + p.radius) {
                if (player.isParrying() && p.isParryable()) {
                    double ox = p.x;
                    double oy = p.y;
                    reflectProjectile(p, sortedAliveEnemies);
                    totalParryReflected++;
                    totalNeutralized++;
                    if (callbacks != null) {
                        callbacks.onParryReflected(ox, oy);
                        callbacks.onProjectileNeutralized(ox, oy, true);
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

        // B. 检测抵达前哨信标（优先消耗 1 层 10s 自动恢复的被动防流弹护盾）
        if (p.x <= BEACON_HIT_X && beaconManager != null) {
            if (beaconManager.tryAbsorbProjectile()) {
                return true;
            }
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
        p.arcGravity = 0.0;
        p.hasLandingWarning = false;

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

    private boolean handleFriendlyCollision(Projectile p,
                                            List<EnemyEntity> sortedAliveEnemies,
                                            HitCallbacks callbacks) {
        // 阿锈电弧剑气沿途斩碎敌方圆弹（每颗触发消弹 +3 蓝尘）
        if (p.kind == Kind.PLAYER_ARC_WAVE) {
            for (int j = activeProjectiles.size() - 1; j >= 0; j--) {
                Projectile other = activeProjectiles.get(j);
                if (!other.isParryable()) {
                    continue;
                }
                double dx = p.x - other.x;
                double dy = p.y - other.y;
                double hitR = p.radius + other.radius + 10.0;
                if (dx * dx + dy * dy <= hitR * hitR) {
                    double ox = other.x;
                    double oy = other.y;
                    swapRemoveProjectile(j);
                    totalNeutralized++;
                    if (callbacks != null) {
                        callbacks.onProjectileNeutralized(ox, oy, false);
                    }
                }
            }
        }

        if (sortedAliveEnemies == null || sortedAliveEnemies.isEmpty()) {
            return false;
        }
        for (int i = 0; i < sortedAliveEnemies.size(); i++) {
            EnemyEntity enemy = sortedAliveEnemies.get(i);
            if (enemy == null || !enemy.isAlive() || p.hitEnemyIds.contains(enemy.getId())) {
                continue;
            }
            double er = WaveSpawner.radiusFor(enemy.getEnemyDefId());
            double dx = p.x - enemy.getX();
            double dy = p.y - enemy.getY();
            double hitR = p.radius + er;
            if (dx * dx + dy * dy <= hitR * hitR) {
                p.hitEnemyIds.add(enemy.getId());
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
            if (d2 < bestD2 - 1e-6
                    || (Math.abs(d2 - bestD2) <= 1e-6 && (best == null || e.getId() < best.getId()))) {
                bestD2 = d2;
                best = e;
            }
        }
        return best;
    }

    public List<ThreatSnapshot> snapshotHostileThreats() {
        if (activeProjectiles.isEmpty()) {
            return List.of();
        }
        List<ThreatSnapshot> out = new ArrayList<>(activeProjectiles.size());
        for (int i = 0; i < activeProjectiles.size(); i++) {
            Projectile p = activeProjectiles.get(i);
            if (p.kind.hostile) {
                out.add(new ThreatSnapshot(p.x, p.y, p.isParryable(), p.kind == Kind.BOSS_GROUND_WAVE));
            }
        }
        return out.isEmpty() ? List.of() : List.copyOf(out);
    }

    public void render(GraphicsContext g) {
        if (g == null || (activeProjectiles.isEmpty() && activeMeteors.isEmpty() && activeAims.isEmpty())) {
            return;
        }
        renderLandingMarks(g);
        renderProjectiles(g);
    }

    /**
     * 地面落点预警层（必须绘制在角色与敌人之前，使用 {@link UiKit#landingMark}）。
     */
    public void renderLandingMarks(GraphicsContext g) {
        if (g == null || (activeProjectiles.isEmpty() && activeMeteors.isEmpty() && activeAims.isEmpty())) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);

        // 1. 闪蛾 0.55s 细红预瞄锁定线
        for (int i = 0; i < activeAims.size(); i++) {
            AimTelegraph aim = activeAims.get(i);
            double progress = Math.max(0.0, Math.min(1.0, aim.elapsed / aim.duration));
            g.setStroke(UiKit.RED);
            g.setLineWidth(1.2 + progress * 1.4);
            g.setGlobalAlpha(0.45 + 0.50 * progress);
            g.strokeLine(aim.startX, aim.startY, aim.targetX, aim.targetY);
            double markR = 6.0 + (1.0 - progress) * 8.0;
            g.strokeOval(aim.targetX - markR, aim.targetY - markR, markR * 2.0, markR * 2.0);
        }
        g.setGlobalAlpha(1.0);

        // 2. 落石预警红圈（三层墨/奶白/红高对比地面预警）
        for (int i = 0; i < activeMeteors.size(); i++) {
            MeteorStrike m = activeMeteors.get(i);
            double progress = Math.max(0.0, Math.min(1.0, m.elapsed / m.duration));
            UiKit.landingMark(g, m.x, m.y, m.radius, progress);
        }

        // 3. 抛物线圆弹地面收缩落点预警
        for (int i = 0; i < activeProjectiles.size(); i++) {
            Projectile p = activeProjectiles.get(i);
            if (!p.hasLandingWarning || p.totalFlightSec <= 0.0) {
                continue;
            }
            double progress = Math.max(0.0, Math.min(1.0, p.age / p.totalFlightSec));
            UiKit.landingMark(g, p.landX, p.landY, p.warningRadius, progress);
        }
        g.restore();
    }

    /**
     * 空中/贴地弹幕本体层（敌方圆弹与孢子球统一使用 {@link UiKit#enemyShot} 三环语言）。
     */
    public void renderProjectiles(GraphicsContext g) {
        if (g == null || activeProjectiles.isEmpty()) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);

        Image softGlow = assetManager != null ? assetManager.getSoftGlowOrb() : null;
        Image cometTex = assetManager != null ? assetManager.getCometStreakTex() : null;
        Image crescentTex = assetManager != null ? assetManager.getCrescentSlashTex() : null;
        Image cloudTex = assetManager != null ? assetManager.getPainterlyCloudPuff() : null;
        Image[] arcWaveFrames = assetManager != null
                ? assetManager.getAutoFlipbookFrames(VfxFlipbookEngine.VFX_ARC_WAVE).orElse(null)
                : null;

        for (int i = 0; i < activeProjectiles.size(); i++) {
            Projectile p = activeProjectiles.get(i);
            double angleDeg = Math.toDegrees(Math.atan2(p.vy, p.vx));
            if (p.kind == Kind.BOSS_GROUND_WAVE) {
                renderSawtoothGroundWave(g, p, cloudTex, softGlow);
            } else if (p.kind == Kind.ENEMY_NEEDLE) {
                renderSharpNeedle(g, p, angleDeg, cometTex, softGlow);
            } else if (p.kind == Kind.PLAYER_ARC_WAVE) {
                renderPlayerArcWave(g, p, angleDeg, arcWaveFrames, crescentTex, softGlow);
            } else if (p.kind == Kind.REFLECTED_ORB) {
                renderReflectedOrb(g, p, angleDeg, cometTex, softGlow);
            } else if (p.kind == Kind.ENEMY_ACID || p.kind == Kind.ENEMY_RING_ORB) {
                renderUnifiedEnemyRoundShot(g, p, angleDeg, cometTex, Color.web("#F2A65A"));
            } else {
                // ENEMY_SCORCH / BOSS_ASH_FAN：统一三环敌弹语义，中心琥珀点表高热
                renderUnifiedEnemyRoundShot(g, p, angleDeg, cometTex, UiKit.AMBER);
            }
        }
        g.restore();
    }

    private void renderUnifiedEnemyRoundShot(GraphicsContext g, Projectile p, double angleDeg,
                                             Image cometTex, Color elementCore) {
        double shotR = Math.max(7.5, Math.min(13.0, p.radius));
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        g.translate(p.x, p.y);
        g.rotate(angleDeg);
        // 1. 柔和渐层彗星尾焰（暗猩红 -> 熔金 -> 淡骨白，纯 SRC_OVER）
        if (cometTex != null) {
            g.setGlobalAlpha(0.42);
            g.drawImage(cometTex, -shotR * 4.4, -shotR * 1.15, shotR * 5.0, shotR * 2.3);
        }
        g.setGlobalAlpha(0.30);
        g.setFill(Color.web("#7B1726"));
        g.fillOval(-shotR * 3.4, -shotR * 0.72, shotR * 3.8, shotR * 1.44);
        g.setGlobalAlpha(0.46);
        g.setFill(Color.web("#E5324B"));
        g.fillOval(-shotR * 2.3, -shotR * 0.50, shotR * 2.8, shotR * 1.0);
        g.setGlobalAlpha(0.62);
        g.setFill(Color.web("#F2A65A"));
        g.fillOval(-shotR * 1.45, -shotR * 0.34, shotR * 1.85, shotR * 0.68);
        // 2. 2 颗确定性微粒火星尾尘
        double flicker = Math.sin(p.age * 28.0 + p.x * 0.05);
        g.setGlobalAlpha(0.75);
        g.setFill(Color.web("#FFF0E5"));
        g.fillOval(-shotR * 2.6 - flicker * 3.0, shotR * 0.45 + flicker * 2.0, 2.8, 2.8);
        g.setFill(Color.web("#F2A65A"));
        g.fillOval(-shotR * 3.3 + flicker * 2.0, -shotR * 0.42 - flicker * 2.5, 2.4, 2.4);
        // 3. 外圈暗红光晕 + 黑曜晶核外壳 + 猩红/熔金能量层 + 骨白高亮内核（彻底淘汰黑白红靶心圆）
        g.setGlobalAlpha(0.28);
        g.setFill(Color.web("#E5324B"));
        g.fillOval(-shotR * 1.65, -shotR * 1.65, shotR * 3.3, shotR * 3.3);
        g.setGlobalAlpha(0.96);
        g.setFill(Color.web("#1C0E14"));
        g.fillOval(-shotR - 1.5, -shotR - 1.5, (shotR + 1.5) * 2.0, (shotR + 1.5) * 2.0);
        g.setFill(Color.web("#E5324B"));
        g.fillOval(-shotR, -shotR, shotR * 2.0, shotR * 2.0);
        g.setFill(elementCore != null ? elementCore : Color.web("#F2A65A"));
        g.setGlobalAlpha(0.84);
        g.fillOval(-shotR * 0.68, -shotR * 0.68, shotR * 1.36, shotR * 1.36);
        g.setGlobalAlpha(1.0);
        g.setFill(Color.web("#FFF0E5"));
        g.fillOval(-shotR * 0.34, -shotR * 0.34, shotR * 0.68, shotR * 0.68);
        g.restore();
    }

    private void renderPlayerArcWave(GraphicsContext g, Projectile p, double angleDeg,
                                     Image[] arcWaveFrames, Image crescentTex, Image softGlow) {
        g.save();
        g.translate(p.x, p.y);
        g.rotate(angleDeg);
        if (arcWaveFrames != null && arcWaveFrames.length > 0) {
            int idx = Math.floorMod((int) (p.age * 16.0), arcWaveFrames.length);
            int trailIdx = Math.floorMod(idx - 1, arcWaveFrames.length);
            double sz = 92.0;
            double half = sz * 0.5;
            // 后置残影 + 主月牙序列帧（真实透明 RGBA，纯 SRC_OVER 零黑框，凸面天然朝右与 0° 对齐）
            g.setGlobalAlpha(0.35);
            g.drawImage(arcWaveFrames[trailIdx], -16.0 - half, -half, sz, sz);
            g.setGlobalAlpha(0.98);
            g.drawImage(arcWaveFrames[idx], -half, -half, sz, sz);
            g.restore();
            return;
        }
        if (crescentTex != null) {
            // 3 节衰减月牙残影尾迹
            for (int trail = 2; trail >= 0; trail--) {
                double size = 72.0 - trail * 10.0;
                double offX = -trail * 13.0;
                g.setGlobalAlpha(trail == 0 ? 0.96 : (0.42 - trail * 0.14));
                g.drawImage(crescentTex, offX - size * 0.5, -size * 0.5, size, size);
            }
            if (softGlow != null) {
                g.setGlobalAlpha(0.55);
                g.drawImage(softGlow, -22.0, -34.0, 56.0, 68.0);
            }
        } else {
            g.setStroke(COLOR_ARC_WAVE);
            g.setLineWidth(6.0);
            g.strokeArc(-34.0, -28.0, 52.0, 56.0, -70.0, 140.0, javafx.scene.shape.ArcType.OPEN);
            g.setStroke(COLOR_CORE_WHITE);
            g.setLineWidth(2.4);
            g.strokeArc(-30.0, -24.0, 46.0, 48.0, -64.0, 128.0, javafx.scene.shape.ArcType.OPEN);
        }
        // 青色锋刃外晕
        g.setGlobalAlpha(0.55);
        g.setStroke(COLOR_ARC_WAVE);
        g.setLineWidth(2.6);
        g.strokeArc(-28.0, -30.0, 52.0, 60.0, -68.0, 136.0, javafx.scene.shape.ArcType.OPEN);
        g.restore();
    }

    private void renderReflectedOrb(GraphicsContext g, Projectile p, double angleDeg,
                                    Image cometTex, Image softGlow) {
        double r = p.radius;
        g.save();
        g.translate(p.x, p.y);
        g.rotate(angleDeg);
        if (cometTex != null) {
            g.setGlobalAlpha(0.84);
            g.drawImage(cometTex, -56.0, -18.0, 68.0, 36.0);
        }
        if (softGlow != null) {
            g.setGlobalAlpha(0.70);
            g.drawImage(softGlow, -r * 2.6, -r * 2.6, r * 5.2, r * 5.2);
        }
        g.setGlobalAlpha(1.0);
        g.setFill(COLOR_REFLECTED);
        g.fillOval(-r, -r, r * 2.0, r * 2.0);
        g.setFill(COLOR_CORE_WHITE);
        g.fillOval(-r * 0.45, -r * 0.45, r * 0.9, r * 0.9);
        g.restore();
    }

    private void renderAcidDropProjectile(GraphicsContext g, Projectile p, double angleDeg,
                                          Image[] projAcidFrames, Image cometTex, Image softGlow) {
        if (projAcidFrames != null && projAcidFrames.length > 0) {
            renderAcidFlipbookOrb(g, p, angleDeg, projAcidFrames, cometTex);
            return;
        }
        double r = p.radius;
        g.save();
        g.translate(p.x, p.y);
        g.rotate(angleDeg);
        if (cometTex != null) {
            g.setGlobalAlpha(0.45);
            g.drawImage(cometTex, -44.0, -12.0, 52.0, 24.0);
            g.setGlobalAlpha(1.0);
        }
        // 深墨轮廓酸液水滴 + 警示红边
        g.setFill(COLOR_ACID_RIM);
        g.fillOval(-r - 2.5, -r - 2.0, (r + 2.5) * 2.0, (r + 2.0) * 2.0);
        g.setStroke(COLOR_HOSTILE_RED);
        g.setLineWidth(1.8);
        g.strokeOval(-r - 1.2, -r - 1.2, (r + 1.2) * 2.4, (r + 1.2) * 2.4);
        g.setFill(COLOR_ACID_GREEN);
        g.fillOval(-r, -r * 0.92, r * 2.0, r * 1.84);
        if (softGlow != null) {
            g.setGlobalAlpha(0.40);
            g.drawImage(softGlow, -r * 1.8, -r * 1.8, r * 3.6, r * 3.6);
            g.setGlobalAlpha(1.0);
        }
        g.setFill(COLOR_CORE_WHITE);
        g.fillOval(-r * 0.25, -r * 0.45, r * 0.48, r * 0.48);
        g.restore();
    }

    private void renderRingSporeOrb(GraphicsContext g, Projectile p, double angleDeg,
                                    Image[] projAcidFrames, Image cometTex, Image softGlow) {
        if (projAcidFrames != null && projAcidFrames.length > 0) {
            renderAcidFlipbookOrb(g, p, angleDeg, projAcidFrames, cometTex);
            return;
        }
        double r = p.radius;
        g.save();
        g.translate(p.x, p.y);
        if (softGlow != null) {
            g.setGlobalAlpha(0.45);
            g.drawImage(softGlow, -r * 2.4, -r * 2.4, r * 4.8, r * 4.8);
            g.setGlobalAlpha(1.0);
        }
        g.setFill(COLOR_BULLSEYE_INK);
        g.fillOval(-r - 2.5, -r - 2.5, (r + 2.5) * 2.0, (r + 2.5) * 2.0);
        g.setFill(COLOR_HOSTILE_RED);
        g.fillOval(-r, -r, r * 2.0, r * 2.0);
        g.setFill(COLOR_HOSTILE_LINE_CORE);
        g.fillOval(-r * 0.45, -r * 0.45, r * 0.9, r * 0.9);
        g.restore();
    }

    private void renderAcidFlipbookOrb(GraphicsContext g, Projectile p, double angleDeg,
                                       Image[] projAcidFrames, Image cometTex) {
        int idx = Math.floorMod((int) (p.age * 12.0), projAcidFrames.length);
        double sz = 56.0;
        double half = sz * 0.5;
        double warnR = p.radius + 5.5;
        g.save();
        g.translate(p.x, p.y);
        // 1. 后置淡化彗星尾迹（纯 SRC_OVER 沿速度方向朝后拖曳）
        if (cometTex != null) {
            g.save();
            g.rotate(angleDeg);
            g.setGlobalAlpha(0.30);
            g.drawImage(cometTex, -40.0, -9.0, 46.0, 18.0);
            g.restore();
        }
        // 2. 轻微敌弹警示红环（确保弹幕高可读性）
        g.setStroke(COLOR_HOSTILE_RING_SOFT);
        g.setLineWidth(1.6);
        g.strokeOval(-warnR, -warnR, warnR * 2.0, warnR * 2.0);
        // 3. 手绘毒液漩涡球 56×56 序列帧（真实透明 RGBA，纯 SRC_OVER 零黑框，素材朝左故旋转 angleDeg - 180）
        g.save();
        g.rotate(angleDeg - 180.0);
        g.setGlobalAlpha(0.96);
        g.drawImage(projAcidFrames[idx], -half, -half, sz, sz);
        g.restore();
        g.restore();
    }

    private void renderScorchMeteorProjectile(GraphicsContext g, Projectile p, double angleDeg,
                                              Image[] projFireFrames, Image cometTex, Image softGlow) {
        double r = p.radius;
        if (projFireFrames != null && projFireFrames.length > 0) {
            int idx = Math.floorMod((int) (p.age * 14.0), projFireFrames.length);
            double sz = (p.kind == Kind.BOSS_ASH_FAN) ? 96.0 : 78.0;
            double half = sz * 0.5;
            g.save();
            g.translate(p.x, p.y);
            // 极小高对比敌弹核心与警示细边（保证火海中的清晰碰撞中心可读性）
            double coreR = Math.max(4.5, r * 0.58);
            g.setFill(COLOR_BULLSEYE_INK);
            g.fillOval(-coreR - 1.5, -coreR - 1.5, (coreR + 1.5) * 2.0, (coreR + 1.5) * 2.0);
            g.setStroke(COLOR_HOSTILE_RED);
            g.setLineWidth(1.6);
            g.strokeOval(-coreR - 0.5, -coreR - 0.5, (coreR + 0.5) * 2.0, (coreR + 0.5) * 2.0);
            // 手绘陨火彗星序列帧：素材本身朝左（180°）且火球头心位于单帧左起 ~25% 处，
            // 纯 SRC_OVER 渲染真实透明 RGBA，旋转 angleDeg - 180 并右偏 0.25*sz 使火头严丝合缝锚定碰撞中心
            g.save();
            g.rotate(angleDeg - 180.0);
            g.setGlobalAlpha(0.96);
            g.drawImage(projFireFrames[idx], -sz * 0.25, -half, sz, sz);
            g.restore();
            // 极小高亮内核锚定中心
            double innerCore = Math.max(2.6, r * 0.30);
            g.setFill(COLOR_SCORCH_CORE);
            g.fillOval(-innerCore, -innerCore, innerCore * 2.0, innerCore * 2.0);
            g.restore();
            return;
        }
        g.save();
        g.translate(p.x, p.y);
        g.rotate(angleDeg);
        // 灼热暗红拉丝火尾（纯 SRC_OVER）
        if (cometTex != null) {
            g.setGlobalAlpha(0.70);
            g.drawImage(cometTex, -r * 5.2, -r * 1.65, r * 6.0, r * 3.3);
            g.setGlobalAlpha(0.48);
            g.drawImage(softGlow != null ? softGlow : cometTex, -r * 2.3, -r * 2.3, r * 4.6, r * 4.6);
            g.setGlobalAlpha(1.0);
        }
        // 深色火山岩核 + 熔岩警示裂纹
        g.setFill(COLOR_ROCK_DARK);
        g.fillOval(-r - 2.0, -r - 2.0, (r + 2.0) * 2.0, (r + 2.0) * 2.0);
        g.setStroke(COLOR_HOSTILE_RED);
        g.setLineWidth(2.4);
        g.strokeOval(-r - 0.5, -r - 0.5, (r + 0.5) * 2.0, (r + 0.5) * 2.0);
        g.setFill(COLOR_SCORCH_ORANGE);
        g.fillOval(-r * 0.72, -r * 0.72, r * 1.44, r * 1.44);
        g.setStroke(COLOR_ROCK_VEIN);
        g.setLineWidth(1.6);
        g.strokeLine(-r * 0.55, -r * 0.2, r * 0.45, r * 0.35);
        g.strokeLine(-r * 0.2, r * 0.5, r * 0.35, -r * 0.45);
        g.setFill(COLOR_SCORCH_CORE);
        g.fillOval(-r * 0.28, -r * 0.28, r * 0.56, r * 0.56);
        g.restore();
    }

    private static void strokeBullseyeEllipse(GraphicsContext g, double cx, double cy, double rx, double ry,
                                              double inkW, double creamW, double redW) {
        // 柔化地面灼烧预警：暗红半透明地面灼烧压底 + 轻盈细红边，告别厚重红白三层“靶心贴纸”
        g.setFill(COLOR_GROUND_SCORCH);
        g.fillOval(cx - rx, cy - ry, rx * 2.0, ry * 2.0);
        g.setFill(COLOR_HOSTILE_FILL);
        g.fillOval(cx - rx * 0.86, cy - ry * 0.86, rx * 1.72, ry * 1.72);
        g.setStroke(COLOR_WARNING_RIM);
        g.setLineWidth(Math.max(1.0, Math.min(1.5, inkW)));
        g.strokeOval(cx - rx, cy - ry, rx * 2.0, ry * 2.0);
    }

    private void renderSharpNeedle(GraphicsContext g, Projectile p, double angleDeg,
                                   Image cometTex, Image softGlow) {
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        g.translate(p.x, p.y);
        g.rotate(angleDeg);
        if (cometTex != null) {
            g.setGlobalAlpha(0.56);
            g.drawImage(cometTex, -56.0, -10.0, 70.0, 20.0);
        }
        if (softGlow != null) {
            g.setGlobalAlpha(0.45);
            g.drawImage(softGlow, -8.0, -14.0, 28.0, 28.0);
        }
        // 多层暗红晶簇矛尖 + 熔金中层 + 骨白内核（纯 SRC_OVER，去除丑陋粗黑三角边）
        g.setGlobalAlpha(0.42);
        g.setFill(Color.web("#E5324B"));
        g.fillOval(-26.0, -5.5, 44.0, 11.0);
        diamondX[0] = 19.0;
        diamondY[0] = 0.0;
        diamondX[1] = 3.0;
        diamondY[1] = -4.8;
        diamondX[2] = -20.0;
        diamondY[2] = 0.0;
        diamondX[3] = 3.0;
        diamondY[3] = 4.8;
        g.setGlobalAlpha(0.95);
        g.setFill(Color.web("#E5324B"));
        g.fillPolygon(diamondX, diamondY, 4);
        diamondX[0] = 14.0;
        diamondY[0] = 0.0;
        diamondX[1] = 2.0;
        diamondY[1] = -2.6;
        diamondX[2] = -12.0;
        diamondY[2] = 0.0;
        diamondX[3] = 2.0;
        diamondY[3] = 2.6;
        g.setFill(Color.web("#F2A65A"));
        g.fillPolygon(diamondX, diamondY, 4);
        g.setStroke(Color.web("#FFF0E5"));
        g.setLineWidth(1.8);
        g.strokeLine(-8.0, 0.0, 16.0, 0.0);
        g.setGlobalAlpha(0.8);
        g.setFill(Color.web("#FFF0E5"));
        g.fillOval(-30.0, -1.6, 3.2, 3.2);
        g.fillOval(-38.0, 2.2, 2.4, 2.4);
        g.restore();
    }

    private void renderSawtoothGroundWave(GraphicsContext g, Projectile p,
                                          Image cloudTex, Image softGlow) {
        double groundBottomY = com.nwpu.dome.engine.SpriteRenderer.GROUND_Y + 2.0;
        double dir = p.vx > 0.0 ? -1.0 : 1.0; // vfx_boss_sand_wave.png 天然朝左
        double flicker = Math.sin(p.age * 20.0 + p.x * 0.05);
        Image sandWaveTex = assetManager != null
                ? assetManager.getImage(VfxFlipbookEngine.VFX_BOSS_SAND_WAVE).orElse(null)
                : null;

        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        g.translate(p.x, groundBottomY);
        g.scale(dir, 1.0);

        if (sandWaveTex != null) {
            // 尾后轻微贴地沙尘烟痕（零椭圆胶囊）
            if (cloudTex != null) {
                g.setGlobalAlpha(0.22);
                g.drawImage(cloudTex, 10.0, -56.0, 112.0, 56.0);
            }
            double w = 178.0;
            double aspect = sandWaveTex.getWidth() > 0 ? (sandWaveTex.getHeight() / sandWaveTex.getWidth()) : 0.34;
            double h = Math.max(58.0, w * aspect) * (1.0 + 0.045 * Math.sin(p.age * 16.0));
            g.setGlobalAlpha(0.97);
            g.drawImage(sandWaveTex, -w * 0.42, -h, w, h);
            // 5 颗细碎锐利沙砾飞溅
            for (int i = 0; i < 5; i++) {
                double sx = 34.0 + i * 20.0 + flicker * (2.0 + (i % 2) * 3.0);
                double sy = -14.0 - (i % 3) * 14.0 - Math.abs(flicker) * 6.0;
                double d = 2.6 + (i % 2) * 1.4;
                g.setFill(i % 2 == 0 ? Color.web("#8E2A32") : (i == 1 ? Color.web("#F2A65A") : Color.web("#2B1418")));
                g.setGlobalAlpha(0.86);
                g.fillPolygon(new double[]{sx, sx + d, sx + 0.5, sx - d},
                        new double[]{sy - d, sy, sy + d, sy + 0.5}, 4);
            }
            g.restore();
            return;
        }

        // 缺图兜底：锐利锯齿暗红沙浪折线多边形 + 墨色粗笔触 + 碎沙（严禁椭圆胶囊）
        double[] waveX = {-62, -46, -34, -22, -10, 4, 18, 32, 48, 72, 62, -62};
        double[] waveY = {0, -18, -46 + flicker * 2, -26, -54 - flicker * 2, -24, -40, -18, -28, 0, 0, 0};
        g.setGlobalAlpha(0.95);
        g.setFill(Color.web("#7B1726"));
        g.fillPolygon(waveX, waveY, waveX.length);
        g.setStroke(Color.web("#0E090C"));
        g.setLineWidth(2.6);
        g.strokePolygon(waveX, waveY, waveX.length);
        double[] crestX = {-44, -34, -20, -10, 4, 18};
        double[] crestY = {-16, -42 + flicker * 2, -22, -50 - flicker * 2, -20, -34};
        g.setStroke(Color.web("#E5324B"));
        g.setLineWidth(2.2);
        g.strokePolyline(crestX, crestY, crestX.length);
        g.setStroke(Color.web("#F2A65A"));
        g.setLineWidth(1.2);
        g.strokePolyline(crestX, crestY, crestX.length);
        g.restore();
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

    private void swapRemoveAim(int index) {
        int last = activeAims.size() - 1;
        AimTelegraph removed = activeAims.get(index);
        if (index != last) {
            activeAims.set(index, activeAims.get(last));
        }
        activeAims.remove(last);
        aimPool.release(removed);
    }

    public void clear() {
        for (int i = activeProjectiles.size() - 1; i >= 0; i--) {
            projectilePool.release(activeProjectiles.remove(i));
        }
        for (int i = activeMeteors.size() - 1; i >= 0; i--) {
            meteorPool.release(activeMeteors.remove(i));
        }
        for (int i = activeAims.size() - 1; i >= 0; i--) {
            aimPool.release(activeAims.remove(i));
        }
    }

    public int getActiveCount() {
        return activeProjectiles.size();
    }

    public int getActiveMeteorCount() {
        return activeMeteors.size();
    }

    public int getActiveAimCount() {
        return activeAims.size();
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

    public int getTotalNeutralized() {
        return totalNeutralized;
    }
}
