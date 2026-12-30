package com.nwpu.dome.engine;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.BlendMode;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 《地穹之上》v0.6.5 三档闪黑冲击帧（Impact Frame）与 Boss《潮喉》斩断解体终结演出覆盖层。
 *
 * <p><b>三档分级设计（严格稀缺、100% 纯 {@link BlendMode#SRC_OVER}、对象池零 GC）：</b>
 * <ul>
 *     <li><b>档位 3（2.50s，最高优先级）：</b>1-3 Boss《潮喉》击杀「斩断解体处决」——
 *         残影穿身凝滞（0.00–0.28s）→ -28° 对角双层白斩 + {@code gc.clip()} 实时斜切两半错位（0.28–0.48s）→
 *         4 帧黑白极性冲击帧 + 20 条尖锥集中线（0.48–0.55s，绝对静默）→
 *         一刀两断滑落旋转 + 3 次错拍小殉爆（0.55–1.25s）→
 *         总爆裂 + 三色 24 块多边形装甲碎块（1.25–1.75s）→
 *         余烬飘落 + 魂系墨色横幅「潮 喉 · 讨 伐 完 了」（1.75–2.50s）；</li>
 *     <li><b>档位 2（第二优先级）：</b>共鸣大招「黑白双极共鸣」连打（下层阿锈在场时 2 帧闪黑 + 0.12s + 07 2 帧闪白；
 *         单上层或阿锈倒地时 07 3 帧镜像闪白光柱）+ Boss 转阶段/声波打断 2 帧极性小定格；</li>
 *     <li><b>档位 1（第三优先级）：</b>破绽重击 / 弹幕消弹成功时命中点局部 170px 极黑圆 + 纯白交叉斩击线，
 *         严格持续 2 帧（0.034s），其余画面与 HUD 保持不动，绝不打断连招手感。</li>
 * </ul>
 * </p>
 *
 * <p><b>工程红线保障：</b>
 * 全程 100% 纯 {@link BlendMode#SRC_OVER}，零 {@code setEffect}，热路径零每帧 {@code LinearGradient/Color/Font} 分配；
 * 仅驱动表现层计时器与画面，绝不干预 {@link BattleSession} 逻辑 tick 与回放哈希；
 * 处决完成/跳过回调内置 {@link AtomicBoolean} 单次门闩，确保单事务结算入库严格只执行一次。
 * </p>
 */
public final class ImpactFrameOverlay {

    public static final double LOGICAL_WIDTH = 1280.0;
    public static final double LOGICAL_HEIGHT = 720.0;

    /** 单步真实帧耗时钳制上限（0.05s，防止切屏恢复时直接跳穿闪帧）。 */
    public static final double MAX_DT_STEP = 0.05;

    // ===== 档位 3：Boss《潮喉》2.50s 斩断解体处决精确时间轴 =====
    public static final double BOSS_ANTICIPATION_END = 0.28;
    public static final double BOSS_SLASH_END = 0.48;
    public static final double BOSS_FLASH_F1_END = 0.498;
    public static final double BOSS_FLASH_END = 0.55;
    public static final double BOSS_CHAIN_BURST_1 = 0.60;
    public static final double BOSS_CHAIN_BURST_2 = 0.82;
    public static final double BOSS_CHAIN_BURST_3 = 1.05;
    public static final double BOSS_MEGA_EXPLODE_START = 1.25;
    public static final double BOSS_MEGA_WHITE_FLASH_END = 1.275;
    public static final double BOSS_BANNER_START = 1.75;
    public static final double BOSS_EXEC_TOTAL_DURATION = 2.50;
    /** 强定帧（Hitstop）时长：0.20s，随后进入 1.60s 0.15x 戏剧性极慢动作。 */
    public static final double BOSS_HITSTOP_SECONDS = 0.20;
    public static final double BOSS_SLOWMO_START = 0.20;
    public static final double BOSS_SLOWMO_END = 1.80;
    public static final double BOSS_SLOWMO_TIME_SCALE = 0.15;
    /** 防止战斗收尾误触跳过处决的保护门槛（0.85s 后允许 ESC/点击跳过，Space 永不跳过）。 */
    public static final double BOSS_USER_SKIP_GUARD_SECONDS = 0.85;

    /** Boss 斩线角度（-28° 对角线，从左下贯通至右上）与画布锚定尺寸。 */
    public static final double BOSS_CUT_ANGLE_DEG = -28.0;
    private static final double BOSS_CUT_RAD = Math.toRadians(BOSS_CUT_ANGLE_DEG);
    private static final double CUT_UX = Math.cos(BOSS_CUT_RAD);
    private static final double CUT_UY = Math.sin(BOSS_CUT_RAD);
    private static final double BOSS_DRAW_SIZE = 416.0;
    private static final double BOSS_FOOT_Y = 524.0;
    private static final double BOSS_CENTER_Y = BOSS_FOOT_Y - BOSS_DRAW_SIZE * 0.32;

    // ===== 档位 2：大招双极共鸣 / 07 单人闪白光柱 / Boss 破防短定格时间轴 =====
    /** 双极共鸣：阿锈 2 帧闪黑（0.036s）→ 0.12s 间隔 → 07 2 帧闪白（0.036s）→ 爆发回归。 */
    public static final double DUAL_BLACK_FLASH_END = 0.036;
    public static final double DUAL_GAP_END = 0.156;
    public static final double DUAL_WHITE_FLASH_END = 0.192;
    public static final double DUAL_TOTAL_DURATION = 0.72;

    /** 07 单人镜像闪白光柱：3 帧极白底（0.052s）→ 爆发回归。 */
    public static final double SOLO_WHITE_FLASH_END = 0.052;
    public static final double SOLO_TOTAL_DURATION = 0.55;

    /** Boss 转阶段 / 声波打断 2 帧极性小定格（F1 白底黑剪影 + F2 黑底白剪影，总闪帧 0.036s）。 */
    public static final double BOSS_BREAK_F1_END = 0.018;
    public static final double BOSS_BREAK_FLASH_END = 0.036;
    public static final double BOSS_BREAK_TOTAL_DURATION = 0.14;

    // ===== 档位 1：破绽重击 / 弹幕消弹局部微闪（严格 2 帧 = 0.034s，半径 170px） =====
    public static final double LOCAL_MICRO_FLASH_DURATION = 0.034;
    public static final double LOCAL_MICRO_FLASH_RADIUS = 170.0;

    /** 极性闪黑帧放射状集中线数量（严格 20 条，粗细剧烈变化）。 */
    public static final int RADIAL_LINE_COUNT = 20;
    /** 总爆裂一次性抛射的三色棱角装甲碎块数量。 */
    public static final int MEGA_SHARD_COUNT = 24;
    /** 每次错拍小殉爆弹飞的棱角碎块数量。 */
    public static final int CHAIN_SHARD_COUNT = 8;

    private static final int MAX_CAPTURED_ENEMIES = 8;
    private static final double SHARD_GRAVITY = 680.0;

    /** 冲击帧与处决演出统一状态机。 */
    public enum State {
        IDLE,
        ANTICIPATION,
        SLASH_LINE,
        IMPACT_FLASH,
        BURST_EXPLODE,
        BANNER_FADE
    }

    /** 三档分级演出模式。 */
    public enum Mode {
        NONE,
        BOSS_EXECUTION,
        DUAL_ULTIMATE_RESONANCE,
        SOLO_CAPTAIN_BEAM,
        BOSS_BREAK_FLASH,
        LOCAL_MICRO_FLASH
    }

    /** 表现层与音效/VFX/震屏解耦回调接口（无头单测可直接注入探针）。 */
    public interface EffectCallbacks {
        default void onSpawnFlipbook(String vfxKey, double x, double y, double size, double fps, double rotDeg) {
        }

        default void onAddTrauma(double trauma) {
        }

        default void onTriggerHitstop(double seconds) {
        }

        default void onSpawnShockwave(double x, double y, double maxRadius, Color color) {
        }

        default void onSpawnBreakStamp(double x, double y, boolean cyanAccent) {
        }

        default void onDuckBgm(double targetVolume, double durationSec) {
        }

        default void onRestoreBgm() {
        }

        default void onPlayImpactBoom() {
        }

        default void onPlaySwordSheathe() {
        }

        default void onPlayBreakCrack() {
        }
    }

    private static final EffectCallbacks NOOP_CALLBACKS = new EffectCallbacks() {
    };

    // ===== 静态预缓存色板、渐变与字体（热路径零分配） =====
    private static final Color COLOR_PURE_WHITE = Color.WHITE;
    private static final Color COLOR_STARK_WHITE = Color.web("#F5F9FA");
    private static final Color COLOR_PITCH_BLACK = Color.web("#05080C");
    private static final Color COLOR_SILHOUETTE_INK = Color.web("#080A0E");
    private static final Color COLOR_SLASH_CYAN = Color.web("#66E0D0");
    private static final Color COLOR_SEAM_AMBER = Color.web("#F3B05A");
    private static final Color COLOR_SHARD_IRON = Color.web("#14181E");
    private static final Color COLOR_SHARD_RUST = Color.web("#3A2319");
    private static final Color COLOR_SHARD_BRONZE = Color.web("#5C3622");
    private static final Color COLOR_SHARD_CORE_SLAG = Color.web("#2D6E68");
    private static final Color COLOR_SHARD_EMBER_RIM = Color.rgb(228, 128, 58, 0.44);
    private static final Color COLOR_SHARD_TEAL_RIM = Color.rgb(86, 196, 182, 0.36);
    private static final Color COLOR_EMBER_AMBER = Color.web("#F5A64A");
    private static final Color COLOR_EMBER_CYAN = Color.web("#66E0D0");
    private static final Color COLOR_BANNER_GOLD = Color.web("#C8A96E");
    private static final Color COLOR_BANNER_GOLD_BRIGHT = Color.web("#E2C285");
    private static final Color COLOR_BANNER_BONE = Color.web("#F2ECE0");
    private static final Color COLOR_SKIP_HINT = Color.web("#D6DCE2");
    private static final Color COLOR_VANGUARD_FALLBACK = Color.web("#2B3D4E");
    private static final Color COLOR_BOSS_FALLBACK = Color.web("#251B28");
    private static final Color COLOR_BOSS_FALLBACK_CORE = Color.web("#E87A3E");
    private static final Color COLOR_BREAK_STAMP_GOLD = Color.web("#FFD166");
    private static final Color COLOR_BREAK_EMPHASIS_HEAT = Color.web("#F3B05A");
    private static final Color COLOR_BREAK_EMPHASIS_SPORE = Color.web("#66E0D0");
    private static final Color COLOR_BREAK_EMPHASIS_SONIC = Color.web("#7DD3FC");
    private static final Color COLOR_BREAK_EMPHASIS_GALE = Color.web("#FFD166");

    private static final LinearGradient BANNER_INK_GRADIENT = new LinearGradient(
            0.0, 0.0, 1.0, 0.0, true, CycleMethod.NO_CYCLE,
            new Stop(0.00, Color.rgb(6, 8, 12, 0.0)),
            new Stop(0.14, Color.rgb(6, 8, 12, 0.84)),
            new Stop(0.50, Color.rgb(8, 11, 16, 0.92)),
            new Stop(0.86, Color.rgb(6, 8, 12, 0.84)),
            new Stop(1.00, Color.rgb(6, 8, 12, 0.0))
    );

    private static final LinearGradient BANNER_RULE_GRADIENT = new LinearGradient(
            0.0, 0.0, 1.0, 0.0, true, CycleMethod.NO_CYCLE,
            new Stop(0.00, Color.rgb(200, 169, 110, 0.0)),
            new Stop(0.22, Color.rgb(200, 169, 110, 0.85)),
            new Stop(0.50, Color.rgb(226, 194, 133, 0.98)),
            new Stop(0.78, Color.rgb(200, 169, 110, 0.85)),
            new Stop(1.00, Color.rgb(200, 169, 110, 0.0))
    );

    private static final Font FONT_BANNER_TITLE = Font.font("STSong", FontWeight.EXTRA_BOLD, 56);
    private static final Font FONT_BANNER_SUB = Font.font("Consolas", FontWeight.BOLD, 16);
    private static final Font FONT_SKIP_HINT = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 13);
    private static final Font FONT_BREAK_BIG = Font.font("Microsoft YaHei UI", FontWeight.EXTRA_BOLD, 68);

    // 预分配 20 条粗细剧烈变化的放射状尖锥集中线参数（零每帧堆分配）
    private static final double[] RADIAL_ANGLE_RAD = new double[RADIAL_LINE_COUNT];
    private static final double[] RADIAL_INNER_DIST = new double[RADIAL_LINE_COUNT];
    private static final double[] RADIAL_HALF_SPREAD = new double[RADIAL_LINE_COUNT];
    private static final boolean[] RADIAL_CYAN_TINT = new boolean[RADIAL_LINE_COUNT];

    // 预分配 16 颗蓄势汇聚光点初始角度与距离（零每帧分配）
    private static final int CONVERGE_MOTE_COUNT = 16;
    private static final double[] CONVERGE_ANGLES = new double[CONVERGE_MOTE_COUNT];
    private static final double[] CONVERGE_RADII = new double[CONVERGE_MOTE_COUNT];

    static {
        double[] spreadPatternDeg = {
                1.85, 0.42, 1.35, 0.30, 2.20, 0.55, 1.15, 0.28, 1.95, 0.48,
                1.65, 0.34, 2.35, 0.50, 1.10, 0.32, 1.80, 0.44, 1.45, 0.36
        };
        double[] innerDistPattern = {
                165, 225, 185, 260, 150, 240, 195, 275, 160, 230,
                175, 255, 145, 235, 200, 265, 170, 245, 190, 250
        };
        for (int i = 0; i < RADIAL_LINE_COUNT; i++) {
            double jitterDeg = ((i % 3) - 1) * 2.8;
            RADIAL_ANGLE_RAD[i] = Math.toRadians(i * (360.0 / RADIAL_LINE_COUNT) + jitterDeg);
            RADIAL_INNER_DIST[i] = innerDistPattern[i];
            RADIAL_HALF_SPREAD[i] = Math.toRadians(spreadPatternDeg[i]);
            RADIAL_CYAN_TINT[i] = (i % 4 == 0);
        }
        for (int i = 0; i < CONVERGE_MOTE_COUNT; i++) {
            CONVERGE_ANGLES[i] = i * (Math.PI * 2.0 / CONVERGE_MOTE_COUNT) + (i % 2) * 0.14;
            CONVERGE_RADII[i] = 175.0 + (i % 4) * 52.0;
        }
    }

    private final AssetManager assetManager;
    private final Random visualRandom;
    private EffectCallbacks callbacks = NOOP_CALLBACKS;

    private boolean enabled = true;
    private State state = State.IDLE;
    private Mode mode = Mode.NONE;
    private double elapsed = 0.0;
    private double modeTotalDuration = 0.0;

    // 主焦点 / Boss / 角色状态锚点
    private double focusX = 860.0;
    private double focusY = BOSS_CENTER_Y;
    private double bossX = 860.0;
    private double bossY = 478.0;
    private int bossPhase = 3;
    private double vanguardStartX = 620.0;
    private double vanguardEndX = 1070.0;
    private double vanguardY = 508.0;
    private double captainX = 228.0;
    private double captainY = 414.0;
    private double targetX = 760.0;
    private double targetY = 470.0;
    private double cameraZoom = 1.0;
    private Element breakSealElement = Element.GALE_KNOCKBACK;

    // Boss 处决单次触发事件门闩
    private boolean slashSnapPlayed = false;
    private boolean burstReturnFired = false;
    private int chainExplosionsFired = 0;
    private boolean megaExplosionFired = false;
    private boolean bannerAudioRestored = false;
    private boolean dualBurstFired = false;
    private boolean soloBurstFired = false;
    private boolean bossBreakBurstFired = false;

    // 处决完成回调（AtomicBoolean 单次触发保证，严防结算单事务重复写库）
    private Runnable onBossExecutionComplete = null;
    private final AtomicBoolean bossCompletionDispatched = new AtomicBoolean(false);

    // 复用敌群快照缓冲（供 07 白底黑剪影绘制，零每帧堆分配）
    private final CapturedEnemy[] capturedEnemies = new CapturedEnemy[MAX_CAPTURED_ENEMIES];
    private int capturedEnemyCount = 0;

    // 复用几何顶点数组（FX 线程串行使用，零每帧分配）
    private final double[] clipX = new double[4];
    private final double[] clipY = new double[4];
    private final double[] triX = new double[3];
    private final double[] triY = new double[3];
    private final double[] shardPolyX = new double[5];
    private final double[] shardPolyY = new double[5];
    private final double[] starPolyX = new double[8];
    private final double[] starPolyY = new double[8];

    // 对象池：棱角多边形装甲碎块 & 余烬火星（60FPS 零 GC）
    private final ObjectPool<ArmorShard> shardPool = new ObjectPool<>(
            ArmorShard::new, ArmorShard::reset, 32, 96
    );
    private final ObjectPool<EmberParticle> emberPool = new ObjectPool<>(
            EmberParticle::new, EmberParticle::reset, 32, 64
    );
    private final List<ArmorShard> activeShards = new ArrayList<>(48);
    private final List<EmberParticle> activeEmbers = new ArrayList<>(48);

    public ImpactFrameOverlay(AssetManager assetManager) {
        this(assetManager, new Random(0x1AFAC72026L));
    }

    public ImpactFrameOverlay(AssetManager assetManager, Random visualRandom) {
        this.assetManager = assetManager;
        this.visualRandom = visualRandom != null ? visualRandom : new Random(0x1AFAC72026L);
        for (int i = 0; i < MAX_CAPTURED_ENEMIES; i++) {
            capturedEnemies[i] = new CapturedEnemy();
        }
    }

    public void setCallbacks(EffectCallbacks callbacks) {
        this.callbacks = callbacks != null ? callbacks : NOOP_CALLBACKS;
    }

    /** 一键热开关：关闭后立即静默跳过所有冲击帧与 Boss 处决，绝不阻塞结算。 */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        if (!enabled && state != State.IDLE) {
            if (mode == Mode.BOSS_EXECUTION) {
                skipExecution();
            } else {
                cancelAndRestoreAudio();
            }
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean toggleEnabled() {
        setEnabled(!enabled);
        return enabled;
    }

    // ==================== 档位 3：Boss《潮喉》2.50s 斩断解体处决 ====================

    /**
     * 触发档位 3（最高优先级）Boss《潮喉》2.50s「斩断解体处决」。
     * 若 {@link #enabled} 为 {@code false}，立即执行一次 {@code onComplete} 并保持 {@link State#IDLE}。
     */
    public void triggerBossExecution(double bossX,
                                     double bossY,
                                     int bossPhase,
                                     double vanguardX,
                                     double vanguardY,
                                     Runnable onComplete) {
        this.bossCompletionDispatched.set(false);
        this.onBossExecutionComplete = onComplete;

        if (!enabled) {
            callbacks.onRestoreBgm();
            fireBossCompletionOnce();
            return;
        }

        clearPooledParticles();
        this.mode = Mode.BOSS_EXECUTION;
        this.state = State.ANTICIPATION;
        this.elapsed = 0.0;
        this.modeTotalDuration = BOSS_EXEC_TOTAL_DURATION;
        this.bossX = clamp(bossX, 340.0, 1020.0);
        this.bossY = bossY;
        this.bossPhase = Math.max(1, bossPhase);
        this.focusX = this.bossX;
        this.focusY = BOSS_CENTER_Y;
        this.vanguardStartX = clamp(Math.min(vanguardX, this.bossX - 180.0), 150.0, 760.0);
        this.vanguardEndX = clamp(this.bossX + 205.0, 520.0, 1170.0);
        this.vanguardY = clamp(vanguardY, 470.0, 518.0);
        this.cameraZoom = 1.0;

        this.slashSnapPlayed = false;
        this.burstReturnFired = false;
        this.chainExplosionsFired = 0;
        this.megaExplosionFired = false;
        this.bannerAudioRestored = false;

        // 0.00s：BGM 瞬间压至 0% 静默 + 0.20s 强定帧 + 清冽拔刀破风音
        callbacks.onDuckBgm(0.0, BOSS_BANNER_START);
        callbacks.onTriggerHitstop(BOSS_HITSTOP_SECONDS);
        callbacks.onPlaySwordSheathe();
    }

    /**
     * 挂载或替换当前活跃 Boss 处决完成回调（供 {@code MatchEnded} 晚于 {@code EnemyKilled} 到达时无缝挂接）。
     * 若当前并未处于 Boss 处决态（例如已关闭开关或处决已完成），立即触发一次回调防阻塞。
     */
    public void setOnBossExecutionComplete(Runnable onComplete) {
        if (onComplete == null) {
            return;
        }
        if (mode == Mode.BOSS_EXECUTION && state != State.IDLE && enabled) {
            this.onBossExecutionComplete = onComplete;
            this.bossCompletionDispatched.set(false);
        } else {
            callbacks.onRestoreBgm();
            onComplete.run();
        }
    }

    /**
     * 随时一键跳过 Boss 处决（响应 {@code Space / Enter / Esc / 鼠标点击}），
     * 立即复位状态、恢复 BGM 音量并严格只触发一次结算回调。
     */
    public void skipExecution() {
        if (mode == Mode.BOSS_EXECUTION && state != State.IDLE) {
            resetToIdle();
            callbacks.onRestoreBgm();
            fireBossCompletionOnce();
            return;
        }
        // 即使重复调用 skipExecution()，AtomicBoolean 也保证回调最多只执行 1 次
        if (onBossExecutionComplete != null) {
            callbacks.onRestoreBgm();
            fireBossCompletionOnce();
        }
    }

    /**
     * 安全中止所有冲击帧演出并恢复 BGM 音量（用于窗口关闭 / {@code BattleCanvasView.stop()}，不主动弹出结算）。
     */
    public void cancelAndRestoreAudio() {
        resetToIdle();
        this.onBossExecutionComplete = null;
        this.bossCompletionDispatched.set(true);
        callbacks.onRestoreBgm();
    }

    // ==================== 档位 2：大招黑白双极共鸣 / 07 单人闪白 / Boss 破防定格 ====================

    /**
     * 触发档位 2A：双层共鸣终结技「黑白双极连打」（阿锈 2 帧闪黑 → 0.12s → 07 2 帧闪白 → 爆发回归）。
     */
    public void triggerDualUltimateResonance(double captainX,
                                             double captainY,
                                             double vanguardX,
                                             double vanguardY,
                                             double targetX,
                                             double targetY,
                                             List<EnemyView> enemies) {
        if (!enabled || mode == Mode.BOSS_EXECUTION) {
            return;
        }
        clearPooledParticles();
        captureEnemies(enemies);
        this.mode = Mode.DUAL_ULTIMATE_RESONANCE;
        this.state = State.IMPACT_FLASH;
        this.elapsed = 0.0;
        this.modeTotalDuration = DUAL_TOTAL_DURATION;
        this.captainX = captainX;
        this.captainY = captainY;
        this.vanguardEndX = clamp(vanguardX, 240.0, 960.0);
        this.vanguardY = clamp(vanguardY, 450.0, 518.0);
        this.targetX = clamp(targetX, 280.0, 1080.0);
        this.targetY = clamp(targetY, 260.0, 520.0);
        this.focusX = this.targetX;
        this.focusY = this.targetY;
        this.cameraZoom = 1.05;
        this.dualBurstFired = false;
        callbacks.onDuckBgm(0.0, DUAL_WHITE_FLASH_END);
    }

    /**
     * 触发档位 2B：仅上层 07 在场时的「镜像闪白光柱」（3 帧极白底 + 黑剪影 + 粗黑十字光束切割线）。
     */
    public void triggerSoloCaptainBeam(double captainX,
                                       double captainY,
                                       double targetX,
                                       double targetY,
                                       List<EnemyView> enemies) {
        if (!enabled || mode == Mode.BOSS_EXECUTION) {
            return;
        }
        clearPooledParticles();
        captureEnemies(enemies);
        this.mode = Mode.SOLO_CAPTAIN_BEAM;
        this.state = State.IMPACT_FLASH;
        this.elapsed = 0.0;
        this.modeTotalDuration = SOLO_TOTAL_DURATION;
        this.captainX = captainX;
        this.captainY = captainY;
        this.targetX = clamp(targetX, 280.0, 1080.0);
        this.targetY = clamp(targetY, 260.0, 520.0);
        this.focusX = this.targetX;
        this.focusY = this.targetY;
        this.cameraZoom = 1.04;
        this.soloBurstFired = false;
        callbacks.onDuckBgm(0.0, SOLO_WHITE_FLASH_END);
    }

    /**
     * 记录最近一次破绽触发的元素，供大号「破！」无边纯色印章按赋能元素变色。
     */
    public void setBreakSealElement(Element element) {
        if (element != null) {
            this.breakSealElement = element;
        }
    }

    /**
     * 触发档位 2C：Boss 1-3 三阶段转阶段（P1→P2 / P2→P3）或声波强打断蓄力时的 2 帧极性小定格。
     */
    public void triggerBossBreakFlash(double bossX, double bossY, int bossPhase) {
        if (!enabled || mode == Mode.BOSS_EXECUTION
                || mode == Mode.DUAL_ULTIMATE_RESONANCE
                || mode == Mode.SOLO_CAPTAIN_BEAM) {
            return;
        }
        clearPooledParticles();
        this.mode = Mode.BOSS_BREAK_FLASH;
        this.state = State.IMPACT_FLASH;
        this.elapsed = 0.0;
        this.modeTotalDuration = BOSS_BREAK_TOTAL_DURATION;
        this.bossX = clamp(bossX, 340.0, 1040.0);
        this.bossY = bossY;
        this.bossPhase = Math.max(1, bossPhase);
        this.focusX = this.bossX;
        this.focusY = BOSS_CENTER_Y;
        this.cameraZoom = 1.04;
        this.bossBreakBurstFired = false;
    }

    // ==================== 档位 1：破绽重击 / 弹幕消弹 2 帧局部微闪 ====================

    /**
     * 触发档位 1：命中点半径 170px 极黑圆（alpha 0.88）+ 纯白交叉斩击线，严格持续 2 帧（0.034s）。
     * 优先级最低，不打断正在播放的档位 2/3 全屏演出，也绝不冻结逻辑或压暗 HUD。
     */
    public void triggerLocalMicroFlash(double hitX, double hitY) {
        if (!enabled) {
            return;
        }
        if (state != State.IDLE && mode != Mode.LOCAL_MICRO_FLASH) {
            return;
        }
        this.mode = Mode.LOCAL_MICRO_FLASH;
        this.state = State.IMPACT_FLASH;
        this.elapsed = 0.0;
        this.modeTotalDuration = LOCAL_MICRO_FLASH_DURATION;
        this.targetX = clamp(hitX, 60.0, LOGICAL_WIDTH - 60.0);
        this.targetY = clamp(hitY, 60.0, LOGICAL_HEIGHT - 60.0);
        this.cameraZoom = 1.0;
    }

    // ==================== 核心状态机推进（真实帧耗时驱动，单步钳制 0.05s） ====================

    public void update(double realDt) {
        if (state == State.IDLE || !Double.isFinite(realDt) || realDt <= 0.0) {
            return;
        }
        double dt = Math.min(realDt, MAX_DT_STEP);
        elapsed += dt;

        updatePooledParticles(dt);

        switch (mode) {
            case BOSS_EXECUTION -> updateBossExecution();
            case DUAL_ULTIMATE_RESONANCE -> updateDualUltimateResonance();
            case SOLO_CAPTAIN_BEAM -> updateSoloCaptainBeam();
            case BOSS_BREAK_FLASH -> updateBossBreakFlash();
            case LOCAL_MICRO_FLASH -> updateLocalMicroFlash();
            case NONE -> resetToIdle();
        }
    }

    private void updateBossExecution() {
        if (elapsed < BOSS_ANTICIPATION_END) {
            state = State.ANTICIPATION;
            double t = easeOutCubic(elapsed / BOSS_ANTICIPATION_END);
            cameraZoom = 1.0 + 0.06 * t;
        } else if (elapsed < BOSS_SLASH_END) {
            state = State.SLASH_LINE;
            if (!slashSnapPlayed) {
                slashSnapPlayed = true;
                callbacks.onPlaySwordSheathe();
            }
            double t = clamp01((elapsed - BOSS_ANTICIPATION_END) / (BOSS_SLASH_END - BOSS_ANTICIPATION_END));
            cameraZoom = 1.06 + 0.015 * t;
        } else if (elapsed < BOSS_FLASH_END) {
            // 严格 4 帧黑白极性冲击帧（0.48s - 0.55s，绝对静默 0 音效）
            state = State.IMPACT_FLASH;
            cameraZoom = 1.08;
        } else if (elapsed < BOSS_BANNER_START) {
            state = State.BURST_EXPLODE;

            if (!burstReturnFired) {
                burstReturnFired = true;
                callbacks.onPlayImpactBoom();
                callbacks.onAddTrauma(0.76);
                callbacks.onSpawnShockwave(bossX, BOSS_CENTER_Y, 340.0, COLOR_SLASH_CYAN);
            }

            // 镜头从 1.08 平滑回弹至 1.00
            double zoomT = clamp01((elapsed - BOSS_FLASH_END) / 0.35);
            cameraZoom = 1.08 - 0.08 * easeOutCubic(zoomT);

            // 3 次错拍小殉爆：0.60s / 0.82s / 1.05s
            if (chainExplosionsFired < 1 && elapsed >= BOSS_CHAIN_BURST_1) {
                chainExplosionsFired = 1;
                fireBossChainExplosion(bossX - 44.0, BOSS_CENTER_Y + 24.0, false);
            }
            if (chainExplosionsFired < 2 && elapsed >= BOSS_CHAIN_BURST_2) {
                chainExplosionsFired = 2;
                fireBossChainExplosion(bossX + 16.0, BOSS_CENTER_Y - 12.0, true);
            }
            if (chainExplosionsFired < 3 && elapsed >= BOSS_CHAIN_BURST_3) {
                chainExplosionsFired = 3;
                fireBossChainExplosion(bossX + 60.0, BOSS_CENTER_Y - 36.0, false);
            }

            // 1.25s 总爆裂：火柱 + 声波环 + 孢雾 + 24 块三色装甲碎块 + 顿帧 8 帧 + Trauma 1.0 + 终结轰鸣
            if (!megaExplosionFired && elapsed >= BOSS_MEGA_EXPLODE_START) {
                megaExplosionFired = true;
                callbacks.onSpawnFlipbook(VfxFlipbookEngine.VFX_HEAT_PILLAR, bossX, BOSS_FOOT_Y - 165.0, 460.0, 11.0, 0.0);
                callbacks.onSpawnFlipbook(VfxFlipbookEngine.VFX_SONIC_BLAST, bossX, BOSS_CENTER_Y, 440.0, 18.0, 0.0);
                callbacks.onSpawnFlipbook(VfxFlipbookEngine.VFX_SPORE_BURST, bossX, BOSS_CENTER_Y + 24.0, 390.0, 12.0, 0.0);
                callbacks.onSpawnShockwave(bossX, BOSS_CENTER_Y, 540.0, COLOR_SEAM_AMBER);
                callbacks.onSpawnShockwave(bossX, BOSS_CENTER_Y, 420.0, COLOR_SLASH_CYAN);
                callbacks.onAddTrauma(1.0);
                callbacks.onTriggerHitstop(8.0 / 60.0);
                callbacks.onPlayImpactBoom();
                spawnArmorShards(bossX, BOSS_CENTER_Y, MEGA_SHARD_COUNT, 1.25);
                spawnRisingEmbers(bossX, BOSS_CENTER_Y + 40.0, 44);
            }
        } else if (elapsed < BOSS_EXEC_TOTAL_DURATION) {
            state = State.BANNER_FADE;
            cameraZoom = 1.0;
            if (!bannerAudioRestored) {
                bannerAudioRestored = true;
                callbacks.onRestoreBgm();
                if (activeEmbers.size() < 20) {
                    spawnRisingEmbers(LOGICAL_WIDTH * 0.5, LOGICAL_HEIGHT * 0.62, 22);
                }
            }
        } else {
            resetToIdle();
            callbacks.onRestoreBgm();
            fireBossCompletionOnce();
        }
    }

    private void fireBossChainExplosion(double ex, double ey, boolean heavyBoom) {
        callbacks.onSpawnFlipbook(VfxFlipbookEngine.VFX_HIT_IMPACT, ex, ey, 185.0, 20.0, -24.0);
        callbacks.onSpawnFlipbook(VfxFlipbookEngine.VFX_BREAK_IMPACT, ex, ey, 205.0, 18.0, 0.0);
        callbacks.onSpawnShockwave(ex, ey, 165.0, heavyBoom ? COLOR_SEAM_AMBER : COLOR_SLASH_CYAN);
        callbacks.onAddTrauma(heavyBoom ? 0.42 : 0.34);
        if (heavyBoom) {
            callbacks.onPlayImpactBoom();
        } else {
            callbacks.onPlayBreakCrack();
        }
        spawnArmorShards(ex, ey, CHAIN_SHARD_COUNT, 0.85);
    }

    private void updateDualUltimateResonance() {
        if (elapsed < DUAL_BLACK_FLASH_END) {
            state = State.IMPACT_FLASH;
            cameraZoom = 1.05;
        } else if (elapsed < DUAL_GAP_END) {
            state = State.SLASH_LINE;
            cameraZoom = 1.06;
        } else if (elapsed < DUAL_WHITE_FLASH_END) {
            state = State.IMPACT_FLASH;
            cameraZoom = 1.07;
        } else if (elapsed < DUAL_TOTAL_DURATION) {
            state = State.BURST_EXPLODE;
            if (!dualBurstFired) {
                dualBurstFired = true;
                callbacks.onRestoreBgm();
                callbacks.onSpawnFlipbook(VfxFlipbookEngine.VFX_GALE_SLASH, targetX, targetY, 340.0, 20.0, -14.0);
                callbacks.onSpawnFlipbook(VfxFlipbookEngine.VFX_SONIC_BLAST, targetX, targetY, 360.0, 18.0, 0.0);
                callbacks.onSpawnShockwave(targetX, targetY, 480.0, COLOR_SLASH_CYAN);
                callbacks.onSpawnShockwave(targetX, targetY, 340.0, COLOR_BREAK_STAMP_GOLD);
                callbacks.onSpawnBreakStamp(targetX, targetY - 40.0, true);
                callbacks.onTriggerHitstop(6.0 / 60.0);
                callbacks.onAddTrauma(0.88);
                callbacks.onPlayImpactBoom();
                spawnArmorShards(targetX, targetY, 14, 1.0);
            }
            double zoomT = clamp01((elapsed - DUAL_WHITE_FLASH_END) / 0.25);
            cameraZoom = 1.07 - 0.07 * easeOutCubic(zoomT);
        } else {
            resetToIdle();
            callbacks.onRestoreBgm();
        }
    }

    private void updateSoloCaptainBeam() {
        if (elapsed < SOLO_WHITE_FLASH_END) {
            state = State.IMPACT_FLASH;
            cameraZoom = 1.05;
        } else if (elapsed < SOLO_TOTAL_DURATION) {
            state = State.BURST_EXPLODE;
            if (!soloBurstFired) {
                soloBurstFired = true;
                callbacks.onRestoreBgm();
                callbacks.onSpawnFlipbook(VfxFlipbookEngine.VFX_HEAT_PILLAR, targetX, targetY - 80.0, 400.0, 11.0, 0.0);
                callbacks.onSpawnFlipbook(VfxFlipbookEngine.VFX_SONIC_BLAST, targetX, targetY, 380.0, 18.0, 0.0);
                callbacks.onSpawnShockwave(targetX, targetY, 460.0, COLOR_SEAM_AMBER);
                callbacks.onSpawnBreakStamp(targetX, targetY - 36.0, false);
                callbacks.onTriggerHitstop(6.0 / 60.0);
                callbacks.onAddTrauma(0.82);
                callbacks.onPlayImpactBoom();
                spawnArmorShards(targetX, targetY, 12, 0.95);
            }
            double zoomT = clamp01((elapsed - SOLO_WHITE_FLASH_END) / 0.22);
            cameraZoom = 1.05 - 0.05 * easeOutCubic(zoomT);
        } else {
            resetToIdle();
            callbacks.onRestoreBgm();
        }
    }

    private void updateBossBreakFlash() {
        if (elapsed < BOSS_BREAK_FLASH_END) {
            state = State.IMPACT_FLASH;
            cameraZoom = 1.04;
        } else if (elapsed < BOSS_BREAK_TOTAL_DURATION) {
            state = State.BURST_EXPLODE;
            if (!bossBreakBurstFired) {
                bossBreakBurstFired = true;
                callbacks.onAddTrauma(0.45);
                callbacks.onSpawnShockwave(bossX, BOSS_CENTER_Y, 260.0, COLOR_SLASH_CYAN);
                callbacks.onPlayBreakCrack();
                spawnArmorShards(bossX, BOSS_CENTER_Y, 8, 0.8);
            }
            double zoomT = clamp01((elapsed - BOSS_BREAK_FLASH_END) / (BOSS_BREAK_TOTAL_DURATION - BOSS_BREAK_FLASH_END));
            cameraZoom = 1.04 - 0.04 * easeOutCubic(zoomT);
        } else {
            resetToIdle();
        }
    }

    private void updateLocalMicroFlash() {
        if (elapsed < LOCAL_MICRO_FLASH_DURATION) {
            state = State.IMPACT_FLASH;
            cameraZoom = 1.0;
        } else {
            resetToIdle();
        }
    }

    // ==================== 三阶段分层渲染（100% 纯 SRC_OVER，零 setEffect） ====================

    /**
     * 一次性完整绘制入口（供 {@code CodexPane}、单元测试与离屏截图核验使用）。
     */
    public void render(GraphicsContext g) {
        if (g == null || state == State.IDLE) {
            return;
        }
        renderWorldStage(g);
        renderWorldForeground(g);
        renderScreenPass(g);
    }

    /**
     * 世界舞台底层（在世界实体之上、{@code GameJuiceManager} 爆炸序列帧之下）：
     * 绘制处决压暗黑幕、阿锈穿身 4 青白残影与低姿收刀、以及 {@code gc.clip()} 实时斜切分离的 Boss 上下半身。
     */
    public void renderWorldStage(GraphicsContext g) {
        if (g == null || state == State.IDLE || mode != Mode.BOSS_EXECUTION) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);

        if (state == State.ANTICIPATION || state == State.SLASH_LINE) {
            double scrimAlpha = (state == State.ANTICIPATION)
                    ? 0.55 * easeOutCubic(elapsed / BOSS_ANTICIPATION_END)
                    : 0.55;
            g.setGlobalAlpha(scrimAlpha);
            g.setFill(COLOR_PITCH_BLACK);
            g.fillRect(-160.0, -160.0, LOGICAL_WIDTH + 320.0, LOGICAL_HEIGHT + 320.0);
            g.setGlobalAlpha(1.0);

            if (state == State.ANTICIPATION) {
                renderConvergingMotes(g, bossX, BOSS_CENTER_Y, elapsed / BOSS_ANTICIPATION_END);
                renderBossIntact(g, false, false, 1.0);
                renderVanguardDashThrough(g, elapsed / BOSS_ANTICIPATION_END);
            } else {
                // 0.28 - 0.48s：斩线贯通后 Boss 先沿对角线错位 6px 停顿
                double slashT = clamp01((elapsed - BOSS_ANTICIPATION_END) / (BOSS_SLASH_END - BOSS_ANTICIPATION_END));
                double offsetPx = (slashT > 0.30)
                        ? 6.0 * easeOutCubic(clamp01((slashT - 0.30) / 0.45))
                        : 0.0;
                renderBossBisected(g, offsetPx, 0.0, -offsetPx, 0.0, 0.0, 0.0, false, false, 1.0);
                renderVanguardCrouched(g, vanguardEndX, vanguardY, false, false, 1.0);
            }
        } else if (state == State.BURST_EXPLODE) {
            // 0.55 - 1.75s：色彩回归，Boss 上半身沿斩线向右上滑落旋转 +16°、下半身向左下沉降 -6°
            double slideT = clamp01((elapsed - BOSS_FLASH_END) / (BOSS_MEGA_EXPLODE_START - BOSS_FLASH_END));
            double slideEase = easeOutCubic(slideT);
            double upperSlide = 10.0 + 88.0 * slideEase;
            double upperDropY = 18.0 * slideT * slideT - 14.0 * slideEase;
            double upperRotDeg = 16.0 * slideEase;
            double lowerSlide = 10.0 + 26.0 * slideEase;
            double lowerSinkY = 16.0 * slideEase;
            double lowerRotDeg = -6.0 * slideEase;

            double bossAlpha = (elapsed < BOSS_MEGA_EXPLODE_START)
                    ? 1.0
                    : clamp01(1.0 - (elapsed - BOSS_MEGA_EXPLODE_START) / 0.30);

            // 深色聚光背景暗衬，让斜切一刀两断的 Boss 上下半身在沙暴废墟前轮廓分明
            double dimAlpha = (elapsed < BOSS_MEGA_EXPLODE_START) ? 0.48 : 0.44;
            g.setGlobalAlpha(dimAlpha);
            g.setFill(COLOR_PITCH_BLACK);
            g.fillRect(-160.0, -160.0, LOGICAL_WIDTH + 320.0, LOGICAL_HEIGHT + 320.0);
            g.setGlobalAlpha(1.0);

            if (bossAlpha > 0.01) {
                renderBossBisected(
                        g,
                        upperSlide, upperDropY,
                        -lowerSlide, lowerSinkY,
                        upperRotDeg, lowerRotDeg,
                        false, false, bossAlpha
                );
                // 斩口灼热青琥珀熔缝高光
                if (elapsed < BOSS_MEGA_EXPLODE_START) {
                    renderSeveredSeamGlow(g, bossX, BOSS_CENTER_Y, 1.0 - 0.30 * slideT);
                }
            }
            renderVanguardCrouched(g, vanguardEndX, vanguardY, false, false, 0.96);
        }

        g.restore();
    }

    /**
     * 世界前景层（在 {@code GameJuiceManager} 爆炸序列帧之上、HUD 之下）：
     * 绘制对角双层锐利斩线、全屏极性冲击帧（含纯黑/纯白剪影与 20 条集中线）、
     * 1 帧总爆裂白闪、对象池三色多边形碎块与档位 1 局部 170px 黑圆微闪。
     */
    public void renderWorldForeground(GraphicsContext g) {
        if (g == null || state == State.IDLE) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);

        switch (mode) {
            case BOSS_EXECUTION -> renderBossExecutionForeground(g);
            case DUAL_ULTIMATE_RESONANCE -> renderDualResonanceForeground(g);
            case SOLO_CAPTAIN_BEAM -> renderSoloCaptainForeground(g);
            case BOSS_BREAK_FLASH -> renderBossBreakForeground(g);
            case LOCAL_MICRO_FLASH -> renderLocalMicroFlash(g);
            case NONE -> {
            }
        }

        // 所有模式下存活的棱角装甲碎块都在前景翻飞
        renderArmorShards(g);

        g.restore();
    }

    /**
     * 屏幕空间层（不受相机震屏与缩放影响、位于 HUD 之下）：
     * 绘制余烬火星、魂系墨色横幅「潮 喉 · 讨 伐 完 了」、大号「破！」印章与右下角跳过提示。
     */
    public void renderScreenPass(GraphicsContext g) {
        if (g == null || state == State.IDLE) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);

        if (mode == Mode.BOSS_EXECUTION) {
            if (state == State.BANNER_FADE) {
                double t = clamp01((elapsed - BOSS_BANNER_START) / (BOSS_EXEC_TOTAL_DURATION - BOSS_BANNER_START));
                // 黑幕缓退
                double scrimAlpha = 0.44 * (1.0 - 0.38 * t);
                g.setGlobalAlpha(scrimAlpha);
                g.setFill(COLOR_PITCH_BLACK);
                g.fillRect(0.0, 0.0, LOGICAL_WIDTH, LOGICAL_HEIGHT);
                g.setGlobalAlpha(1.0);

                renderEmbers(g);
                renderBossVictoryBanner(g, t);
            } else {
                renderEmbers(g);
            }
            renderSkipHint(g);
        } else if (mode == Mode.DUAL_ULTIMATE_RESONANCE && state == State.BURST_EXPLODE) {
            renderBigBreakSeal(g, elapsed - DUAL_WHITE_FLASH_END, DUAL_TOTAL_DURATION - DUAL_WHITE_FLASH_END);
        }

        g.restore();
    }

    private void renderBossExecutionForeground(GraphicsContext g) {
        if (state == State.ANTICIPATION) {
            // 0.00 - 0.20s 强定帧白/金斩闪光刃提示，强化终结瞬间张力
            double flash = clamp01(1.0 - elapsed / BOSS_HITSTOP_SECONDS);
            if (flash > 0.05) {
                g.setGlobalAlpha(0.32 * flash);
                g.setFill(COLOR_BANNER_GOLD_BRIGHT);
                g.fillRect(-160.0, -160.0, LOGICAL_WIDTH + 320.0, LOGICAL_HEIGHT + 320.0);
                g.setGlobalAlpha(1.0);
            }
        } else if (state == State.SLASH_LINE) {
            double slashT = clamp01((elapsed - BOSS_ANTICIPATION_END) / (BOSS_SLASH_END - BOSS_ANTICIPATION_END));
            double extend = easeOutCubic(clamp01(slashT / 0.45));
            double taper = clamp01((slashT - 0.45) / 0.55);
            drawDualLayerDiagonalSlash(g, bossX, BOSS_CENTER_Y, extend, taper);
        } else if (state == State.IMPACT_FLASH) {
            boolean frame1White = elapsed < BOSS_FLASH_F1_END;
            boolean frame4CyanTint = elapsed >= BOSS_FLASH_END - 0.018;
            if (frame1White) {
                // F1（第 1 帧）：全屏纯白 #FFFFFF + Boss 极黑剪影（错位）+ 纯黑斩线（移除右下角畸形反白小人）
                g.setFill(COLOR_PURE_WHITE);
                g.fillRect(-160.0, -160.0, LOGICAL_WIDTH + 320.0, LOGICAL_HEIGHT + 320.0);
                renderBossBisected(g, 8.0, -4.0, -8.0, 4.0, 0.0, 0.0, false, true, 1.0);
                drawMonochromeSlashLine(g, bossX, BOSS_CENTER_Y, COLOR_PURE_WHITE, 16.0);
                drawMonochromeSlashLine(g, bossX, BOSS_CENTER_Y, COLOR_SILHOUETTE_INK, 6.0);
            } else {
                // F2–F4（第 2–4 帧）：全屏极黑 #05080C + Boss 极白剪影（错位分离）+ 20 条尖锥集中线 + 斩口交叉星芒
                g.setFill(COLOR_PITCH_BLACK);
                g.fillRect(-160.0, -160.0, LOGICAL_WIDTH + 320.0, LOGICAL_HEIGHT + 320.0);
                drawRadialConcentrationLines(g, bossX, BOSS_CENTER_Y, true, frame4CyanTint);
                renderBossBisected(g, 11.0, -6.0, -11.0, 6.0, 0.0, 0.0, true, false, 1.0);
                // 极黑切缝 + 锐白斩线，清晰展现胸口一刀两断的错位裂痕
                drawMonochromeSlashLine(g, bossX, BOSS_CENTER_Y, COLOR_PITCH_BLACK, 14.0);
                drawMonochromeSlashLine(g, bossX, BOSS_CENTER_Y,
                        frame4CyanTint ? COLOR_SLASH_CYAN : COLOR_PURE_WHITE, 5.5);
                drawCrossStarFlare(g, bossX, BOSS_CENTER_Y, frame4CyanTint ? 165.0 : 145.0, COLOR_PURE_WHITE);
            }
        } else if (state == State.BURST_EXPLODE) {
            // 1.25s 总爆裂 1 帧全屏白闪（alpha 0.85）
            if (elapsed >= BOSS_MEGA_EXPLODE_START && elapsed <= BOSS_MEGA_WHITE_FLASH_END) {
                g.setGlobalAlpha(0.85);
                g.setFill(COLOR_PURE_WHITE);
                g.fillRect(-160.0, -160.0, LOGICAL_WIDTH + 320.0, LOGICAL_HEIGHT + 320.0);
                g.setGlobalAlpha(1.0);
            }
        }
    }

    private void renderDualResonanceForeground(GraphicsContext g) {
        if (elapsed < DUAL_BLACK_FLASH_END) {
            // 2 帧闪黑（阿锈纯白剪影 + 放射白斩线 + 地面椭圆裂纹冲击环）
            g.setFill(COLOR_PITCH_BLACK);
            g.fillRect(-160.0, -160.0, LOGICAL_WIDTH + 320.0, LOGICAL_HEIGHT + 320.0);
            drawRadialConcentrationLines(g, targetX, targetY, true, false);
            renderVanguardCrouched(g, vanguardEndX, vanguardY, true, false, 1.0);
            drawMonochromeSlashLine(g, targetX, targetY, COLOR_PURE_WHITE, 14.0);
            // 地面椭圆裂纹冲击环
            g.setStroke(COLOR_PURE_WHITE);
            g.setLineWidth(4.0);
            g.strokeOval(targetX - 180.0, targetY + 18.0, 360.0, 56.0);
            g.setLineWidth(2.0);
            g.strokeOval(targetX - 118.0, targetY + 28.0, 236.0, 34.0);
            drawCrossStarFlare(g, targetX, targetY, 130.0, COLOR_PURE_WHITE);
        } else if (elapsed < DUAL_GAP_END) {
            // 0.12s 色彩呼吸间隔：残留青白电弧聚焦至 07 与目标点
            double gapT = clamp01((elapsed - DUAL_BLACK_FLASH_END) / (DUAL_GAP_END - DUAL_BLACK_FLASH_END));
            g.setGlobalAlpha(0.28 * (1.0 - gapT * 0.4));
            g.setFill(COLOR_PITCH_BLACK);
            g.fillRect(-160.0, -160.0, LOGICAL_WIDTH + 320.0, LOGICAL_HEIGHT + 320.0);
            g.setGlobalAlpha(0.90);
            g.setStroke(COLOR_SLASH_CYAN);
            g.setLineWidth(6.0 * (1.0 - gapT * 0.4));
            g.strokeLine(captainX + 20.0, captainY - 56.0, targetX, targetY);
            g.setStroke(COLOR_PURE_WHITE);
            g.setLineWidth(2.2);
            g.strokeLine(captainX + 20.0, captainY - 56.0, targetX, targetY);
            g.setGlobalAlpha(1.0);
        } else if (elapsed < DUAL_WHITE_FLASH_END) {
            // 2 帧闪白 #F5F9FA（07 与敌群纯黑剪影 + 粗黑十字光束切割线）
            renderCaptainWhitePolarityFrame(g);
        } else {
            // 6 帧极速黑幕消退（0.10s）
            double fadeT = clamp01((elapsed - DUAL_WHITE_FLASH_END) / 0.10);
            if (fadeT < 1.0) {
                g.setGlobalAlpha(0.45 * (1.0 - fadeT));
                g.setFill(COLOR_PITCH_BLACK);
                g.fillRect(-160.0, -160.0, LOGICAL_WIDTH + 320.0, LOGICAL_HEIGHT + 320.0);
                g.setGlobalAlpha(1.0);
            }
        }
    }

    private void renderSoloCaptainForeground(GraphicsContext g) {
        if (elapsed < SOLO_WHITE_FLASH_END) {
            // 3 帧极白底 #F5F9FA + 07 与敌群纯黑剪影 + 粗黑十字光束切割线
            renderCaptainWhitePolarityFrame(g);
        } else {
            double fadeT = clamp01((elapsed - SOLO_WHITE_FLASH_END) / 0.14);
            if (fadeT < 1.0) {
                g.setGlobalAlpha(0.55 * (1.0 - fadeT));
                g.setFill(COLOR_STARK_WHITE);
                g.fillRect(-160.0, -160.0, LOGICAL_WIDTH + 320.0, LOGICAL_HEIGHT + 320.0);
                g.setGlobalAlpha(1.0);
            }
        }
    }

    private void renderCaptainWhitePolarityFrame(GraphicsContext g) {
        g.setFill(COLOR_STARK_WHITE);
        g.fillRect(-160.0, -160.0, LOGICAL_WIDTH + 320.0, LOGICAL_HEIGHT + 320.0);

        // 20 条极黑放射集中线（白底反转）
        drawRadialConcentrationLines(g, targetX, targetY, false, false);

        // 07 纯黑剪影
        Image capBlack = assetManager != null
                ? assetManager.getBlackSilhouetteImage(AssetKeys.CHAR_UPPER_CAPTAIN).orElse(null)
                : null;
        if (capBlack != null) {
            g.drawImage(capBlack, captainX - 38.0, captainY - 96.0, 76.0, 96.0);
        } else {
            g.setFill(COLOR_SILHOUETTE_INK);
            g.fillRoundRect(captainX - 18.0, captainY - 68.0, 36.0, 68.0, 8.0, 8.0);
        }

        // 受击敌群纯黑剪影
        for (int i = 0; i < capturedEnemyCount; i++) {
            CapturedEnemy ce = capturedEnemies[i];
            Image enemyBlack = assetManager != null
                    ? assetManager.getBlackSilhouetteImage(SpriteRenderer.resolveEnemyAssetKey(ce.defId)).orElse(null)
                    : null;
            if (enemyBlack != null) {
                double size = SpriteRenderer.resolveEnemyDrawSize(ce.defId);
                double drawY = ce.boss ? (BOSS_FOOT_Y - size) : (ce.y - size * 0.6);
                g.drawImage(enemyBlack, ce.x - size * 0.5, drawY, size, size);
            } else {
                g.setFill(COLOR_SILHOUETTE_INK);
                g.fillOval(ce.x - ce.radius, ce.y - ce.radius, ce.radius * 2.0, ce.radius * 2.0);
            }
        }

        // 粗黑十字光束切割线（贯天竖光柱 + 横贯切线 + 交叉锋芒）
        g.setFill(COLOR_SILHOUETTE_INK);
        g.fillRect(targetX - 34.0, -160.0, 68.0, LOGICAL_HEIGHT + 320.0);
        g.fillRect(-160.0, targetY - 14.0, LOGICAL_WIDTH + 320.0, 28.0);
        g.setStroke(COLOR_PURE_WHITE);
        g.setLineWidth(4.0);
        g.strokeLine(targetX, -160.0, targetX, LOGICAL_HEIGHT + 160.0);
        g.strokeLine(-160.0, targetY, LOGICAL_WIDTH + 160.0, targetY);
        drawCrossStarFlare(g, targetX, targetY, 155.0, COLOR_SILHOUETTE_INK);
    }

    private void renderBossBreakForeground(GraphicsContext g) {
        if (elapsed < BOSS_BREAK_FLASH_END) {
            boolean frame1White = elapsed < BOSS_BREAK_F1_END;
            if (frame1White) {
                // F1：1 帧白底 + Boss 极黑剪影
                g.setFill(COLOR_PURE_WHITE);
                g.fillRect(-160.0, -160.0, LOGICAL_WIDTH + 320.0, LOGICAL_HEIGHT + 320.0);
                drawRadialConcentrationLines(g, bossX, BOSS_CENTER_Y, false, false);
                renderBossIntact(g, false, true, 1.0);
                drawCrossStarFlare(g, bossX, BOSS_CENTER_Y, 120.0, COLOR_SILHOUETTE_INK);
            } else {
                // F2：1 帧黑底 + Boss 极白剪影 + 20 条放射白集中线
                g.setFill(COLOR_PITCH_BLACK);
                g.fillRect(-160.0, -160.0, LOGICAL_WIDTH + 320.0, LOGICAL_HEIGHT + 320.0);
                drawRadialConcentrationLines(g, bossX, BOSS_CENTER_Y, true, true);
                renderBossIntact(g, true, false, 1.0);
                drawCrossStarFlare(g, bossX, BOSS_CENTER_Y, 130.0, COLOR_PURE_WHITE);
            }
        } else {
            double fadeT = clamp01((elapsed - BOSS_BREAK_FLASH_END) / (BOSS_BREAK_TOTAL_DURATION - BOSS_BREAK_FLASH_END));
            g.setGlobalAlpha(0.28 * (1.0 - fadeT));
            g.setFill(COLOR_PITCH_BLACK);
            g.fillRect(-160.0, -160.0, LOGICAL_WIDTH + 320.0, LOGICAL_HEIGHT + 320.0);
            g.setGlobalAlpha(1.0);
        }
    }

    private void renderLocalMicroFlash(GraphicsContext g) {
        // 档位 1：仅在命中点绘制半径 170px 极黑圆（alpha 0.88）+ 纯白交叉斩击线，其余画面 100% 保持不动
        double r = LOCAL_MICRO_FLASH_RADIUS;
        g.setGlobalAlpha(0.88);
        g.setFill(COLOR_PITCH_BLACK);
        g.fillOval(targetX - r, targetY - r, r * 2.0, r * 2.0);
        g.setGlobalAlpha(1.0);

        // 圆内纯白交叉斩击线
        g.save();
        g.beginPath();
        g.arc(targetX, targetY, r, r, 0.0, 360.0);
        g.closePath();
        g.clip();

        g.setStroke(COLOR_PURE_WHITE);
        g.setLineWidth(7.5);
        g.strokeLine(targetX - r * 0.92, targetY + r * 0.44, targetX + r * 0.92, targetY - r * 0.44);
        g.setLineWidth(4.2);
        g.strokeLine(targetX - r * 0.62, targetY - r * 0.68, targetX + r * 0.62, targetY + r * 0.68);
        drawCrossStarFlare(g, targetX, targetY, 64.0, COLOR_PURE_WHITE);
        g.restore();
    }

    // ==================== 核心几何与实时 gc.clip() 斜切绘制辅助 ====================

    /**
     * 使用 {@code gc.clip()} 实时对角闭合多边形将 Boss《潮喉》沿 -28° 切为上下两半并独立位移旋转（零离线拆图）。
     */
    private void renderBossBisected(GraphicsContext g,
                                    double upperSlideAlongCut,
                                    double upperExtraY,
                                    double lowerSlideAlongCut,
                                    double lowerExtraY,
                                    double upperRotateDeg,
                                    double lowerRotateDeg,
                                    boolean whiteSilhouette,
                                    boolean blackSilhouette,
                                    double alpha) {
        double cx = bossX;
        double cy = BOSS_CENTER_Y;

        // 上半身：先平移旋转，再沿 -28° 上半平面闭合多边形 clip，绘制完整原图/剪影
        g.save();
        g.setGlobalAlpha(alpha);
        g.translate(cx + CUT_UX * upperSlideAlongCut, cy + CUT_UY * upperSlideAlongCut + upperExtraY);
        if (Math.abs(upperRotateDeg) > 0.01) {
            g.rotate(upperRotateDeg);
        }
        g.translate(-cx, -cy);
        applyHalfPlaneClip(g, cx, cy, true);
        drawBossGraphic(g, whiteSilhouette, blackSilhouette);
        g.restore();

        // 下半身：反向沿 -28° 下半平面闭合多边形 clip，绘制完整原图/剪影
        g.save();
        g.setGlobalAlpha(alpha);
        g.translate(cx + CUT_UX * lowerSlideAlongCut, cy + CUT_UY * lowerSlideAlongCut + lowerExtraY);
        if (Math.abs(lowerRotateDeg) > 0.01) {
            g.rotate(lowerRotateDeg);
        }
        g.translate(-cx, -cy);
        applyHalfPlaneClip(g, cx, cy, false);
        drawBossGraphic(g, whiteSilhouette, blackSilhouette);
        g.restore();
    }

    private void applyHalfPlaneClip(GraphicsContext g, double cx, double cy, boolean upperHalf) {
        final double span = 960.0;
        double p1x = cx - CUT_UX * span;
        double p1y = cy - CUT_UY * span;
        double p2x = cx + CUT_UX * span;
        double p2y = cy + CUT_UY * span;

        // 垂直于 (CUT_UX, CUT_UY) 的法向量：(CUT_UY, -CUT_UX) 在屏幕坐标系中指向左上方（Y < 0）
        double nx = upperHalf ? CUT_UY : -CUT_UY;
        double ny = upperHalf ? -CUT_UX : CUT_UX;

        clipX[0] = p1x;
        clipY[0] = p1y;
        clipX[1] = p2x;
        clipY[1] = p2y;
        clipX[2] = p2x + nx * span;
        clipY[2] = p2y + ny * span;
        clipX[3] = p1x + nx * span;
        clipY[3] = p1y + ny * span;

        g.beginPath();
        g.moveTo(clipX[0], clipY[0]);
        g.lineTo(clipX[1], clipY[1]);
        g.lineTo(clipX[2], clipY[2]);
        g.lineTo(clipX[3], clipY[3]);
        g.closePath();
        g.clip();
    }

    private void renderBossIntact(GraphicsContext g, boolean whiteSilhouette, boolean blackSilhouette, double alpha) {
        g.save();
        g.setGlobalAlpha(alpha);
        drawBossGraphic(g, whiteSilhouette, blackSilhouette);
        g.restore();
    }

    private void drawBossGraphic(GraphicsContext g, boolean whiteSilhouette, boolean blackSilhouette) {
        Image img = resolveBossImage(whiteSilhouette, blackSilhouette);
        double left = bossX - BOSS_DRAW_SIZE * 0.5;
        double top = BOSS_FOOT_Y - BOSS_DRAW_SIZE;
        if (img != null) {
            g.drawImage(img, left, top, BOSS_DRAW_SIZE, BOSS_DRAW_SIZE);
        } else {
            // 无贴图或无头兜底巨兽剪影（依然受 gc.clip() 完美一刀两断！）
            Color body = whiteSilhouette ? COLOR_PURE_WHITE
                    : (blackSilhouette ? COLOR_SILHOUETTE_INK : COLOR_BOSS_FALLBACK);
            g.setFill(body);
            g.fillOval(bossX - 135.0, BOSS_CENTER_Y - 120.0, 270.0, 240.0);
            g.fillRect(bossX - 95.0, BOSS_CENTER_Y + 40.0, 190.0, 110.0);
            if (!whiteSilhouette && !blackSilhouette) {
                g.setFill(COLOR_BOSS_FALLBACK_CORE);
                g.fillOval(bossX - 36.0, BOSS_CENTER_Y - 26.0, 72.0, 72.0);
            }
        }
    }

    private Image resolveBossImage(boolean whiteSilhouette, boolean blackSilhouette) {
        if (assetManager == null) {
            return null;
        }
        if (whiteSilhouette) {
            return assetManager.getHitFlashImage(AssetKeys.BOSS_TIDE_THROAT).orElse(null);
        }
        if (blackSilhouette) {
            return assetManager.getBlackSilhouetteImage(AssetKeys.BOSS_TIDE_THROAT).orElse(null);
        }
        return assetManager.getImage(AssetKeys.BOSS_TIDE_THROAT).orElse(null);
    }

    /** 0.00–0.28s：阿锈从 Boss 左侧高速穿身至右侧，留 4 个等比单帧青白残影 + 正常比例斩击与收刀姿。 */
    private void renderVanguardDashThrough(GraphicsContext g, double progress01) {
        double p = easeOutCubic(clamp01(progress01));
        double curX = vanguardStartX + (vanguardEndX - vanguardStartX) * p;
        double runSize = SpriteRenderer.resolveLowerVanguardDrawSize(SpriteRenderer.VanguardAnimState.RUN);
        double atkSize = SpriteRenderer.resolveLowerVanguardDrawSize(SpriteRenderer.VanguardAnimState.ATTACK);

        // 高速穿身残影拖尾青白切线
        g.setGlobalAlpha(0.55 * (1.0 - p * 0.4));
        g.setStroke(COLOR_SLASH_CYAN);
        g.setLineWidth(5.0);
        g.strokeLine(vanguardStartX, vanguardY - 34.0, curX, vanguardY - 34.0);
        g.setStroke(COLOR_PURE_WHITE);
        g.setLineWidth(1.8);
        g.strokeLine(vanguardStartX + 18.0, vanguardY - 34.0, curX, vanguardY - 34.0);

        // 4 个等距渐隐单帧青白奔跑残影（零畸变、零双人切片）
        for (int i = 0; i < 4; i++) {
            double ghostFrac = (i + 1) / 5.0;
            if (p < ghostFrac * 0.55) {
                continue;
            }
            double gx = vanguardStartX + (vanguardEndX - vanguardStartX) * ghostFrac;
            double fade = (0.16 + 0.12 * i) * (1.0 - 0.35 * p);
            Image cyanGhost = resolveVanguardDashGhostImage(i);
            g.save();
            g.setGlobalAlpha(fade);
            if (cyanGhost != null) {
                g.translate(gx, vanguardY + 22.0);
                g.drawImage(cyanGhost, -runSize * 0.5, -runSize, runSize, runSize);
            } else {
                g.setFill(COLOR_SLASH_CYAN);
                g.fillRoundRect(gx - 18.0, vanguardY - 56.0, 36.0, 72.0, 8.0, 8.0);
            }
            g.restore();
        }
        g.setGlobalAlpha(1.0);

        // 穿身前半程播放正常比例彩色单帧连斩划过 Boss，末段切至落地侧回望收刀
        if (p < 0.78) {
            Image slashImg = resolveVanguardDashSlashImage();
            g.save();
            g.translate(curX, vanguardY + 22.0);
            if (slashImg != null) {
                double drawSz = (slashImg == resolveVanguardLandingImage())
                        ? SpriteRenderer.resolveLowerVanguardDrawSize(SpriteRenderer.VanguardAnimState.IDLE)
                        : atkSize;
                g.drawImage(slashImg, -drawSz * 0.5, -drawSz, drawSz, drawSz);
            } else {
                g.setFill(COLOR_VANGUARD_FALLBACK);
                g.fillRoundRect(-18.0, -68.0, 36.0, 68.0, 8.0, 8.0);
            }
            g.restore();
        } else {
            renderVanguardCrouched(g, curX, vanguardY, false, false, 1.0);
        }
    }

    private void renderVanguardCrouched(GraphicsContext g, double x, double y,
                                        boolean whiteSilhouette, boolean blackSilhouette, double alpha) {
        Image img = resolveVanguardLandingSilhouette(whiteSilhouette, blackSilhouette);
        double idleSize = SpriteRenderer.resolveLowerVanguardDrawSize(SpriteRenderer.VanguardAnimState.IDLE);
        g.save();
        g.setGlobalAlpha(alpha);
        g.translate(x, y + 22.0);
        // 朝左回望被斩断的 Boss，严格 1:1 正常身高比例（彻底去除 0.88 压扁与双人残次切片）
        g.scale(-1.0, 1.0);
        if (img != null) {
            g.drawImage(img, -idleSize * 0.5, -idleSize, idleSize, idleSize);
        } else {
            g.setFill(whiteSilhouette ? COLOR_PURE_WHITE
                    : (blackSilhouette ? COLOR_SILHOUETTE_INK : COLOR_VANGUARD_FALLBACK));
            g.fillRoundRect(-18.0, -68.0, 36.0, 68.0, 8.0, 8.0);
        }
        g.restore();
    }

    private Image resolveVanguardDashSlashImage() {
        if (assetManager == null) {
            return null;
        }
        Optional<Image[]> sheet = assetManager.getAutoFlipbookFrames(AssetManager.SHEET_VANGUARD_ATTACK);
        if (sheet.isPresent() && sheet.get().length > 0) {
            Image[] frames = sheet.get();
            return frames[Math.min(4, frames.length - 1)];
        }
        return resolveVanguardLandingImage();
    }

    private Image resolveVanguardDashGhostImage(int ghostIdx) {
        if (assetManager == null) {
            return null;
        }
        Optional<Image[]> sheet = assetManager.getAutoFlipbookCyanSilhouetteFrames(AssetManager.SHEET_VANGUARD_RUN);
        if (sheet.isPresent() && sheet.get().length > 0) {
            Image[] frames = sheet.get();
            return frames[Math.floorMod(ghostIdx, frames.length)];
        }
        return assetManager.getCyanSilhouetteImage(AssetKeys.CHAR_LOWER_VANGUARD).orElse(null);
    }

    private Image resolveVanguardLandingImage() {
        if (assetManager == null) {
            return null;
        }
        return assetManager.getImage(AssetKeys.CHAR_LOWER_VANGUARD).orElse(null);
    }

    private Image resolveVanguardLandingSilhouette(boolean whiteSilhouette, boolean blackSilhouette) {
        if (assetManager == null) {
            return null;
        }
        if (whiteSilhouette) {
            return assetManager.getHitFlashImage(AssetKeys.CHAR_LOWER_VANGUARD).orElse(null);
        }
        if (blackSilhouette) {
            return assetManager.getBlackSilhouetteImage(AssetKeys.CHAR_LOWER_VANGUARD).orElse(null);
        }
        return assetManager.getImage(AssetKeys.CHAR_LOWER_VANGUARD).orElse(null);
    }

    private void renderConvergingMotes(GraphicsContext g, double cx, double cy, double progress01) {
        double p = easeOutCubic(clamp01(progress01));
        for (int i = 0; i < CONVERGE_MOTE_COUNT; i++) {
            double dist = CONVERGE_RADII[i] * (1.0 - p * 0.86);
            double ang = CONVERGE_ANGLES[i] + p * 0.35;
            double mx = cx + Math.cos(ang) * dist;
            double my = cy + Math.sin(ang) * dist;
            double tx = cx + Math.cos(ang) * (dist + 34.0 * (1.0 - p * 0.5));
            double ty = cy + Math.sin(ang) * (dist + 34.0 * (1.0 - p * 0.5));
            g.setGlobalAlpha(0.85 * (1.0 - p * 0.35));
            g.setStroke(i % 2 == 0 ? COLOR_SLASH_CYAN : COLOR_PURE_WHITE);
            g.setLineWidth(i % 3 == 0 ? 3.2 : 1.8);
            g.strokeLine(tx, ty, mx, my);
        }
        g.setGlobalAlpha(1.0);
    }

    /** 0.28–0.48s：沿 -28° 对角线高速划出双层锐利斩线（外青 #66E0D0 10→3px + 内纯白 4→1px）。 */
    private void drawDualLayerDiagonalSlash(GraphicsContext g, double cx, double cy, double extend01, double taper01) {
        double halfLen = 460.0 * clamp01(extend01);
        double x1 = cx - CUT_UX * halfLen;
        double y1 = cy - CUT_UY * halfLen;
        double x2 = cx + CUT_UX * halfLen;
        double y2 = cy + CUT_UY * halfLen;

        double outerW = 10.0 - 7.0 * taper01;
        double innerW = 4.0 - 3.0 * taper01;

        g.setStroke(COLOR_SLASH_CYAN);
        g.setLineWidth(outerW);
        g.strokeLine(x1, y1, x2, y2);

        g.setStroke(COLOR_PURE_WHITE);
        g.setLineWidth(innerW);
        g.strokeLine(x1, y1, x2, y2);

        // 锋尖闪芒
        if (extend01 > 0.15) {
            drawCrossStarFlare(g, x2, y2, 44.0 * (1.0 - taper01 * 0.5), COLOR_PURE_WHITE);
        }
    }

    private void drawMonochromeSlashLine(GraphicsContext g, double cx, double cy, Color color, double width) {
        double halfLen = 780.0;
        g.setStroke(color);
        g.setLineWidth(width);
        g.strokeLine(cx - CUT_UX * halfLen, cy - CUT_UY * halfLen, cx + CUT_UX * halfLen, cy + CUT_UY * halfLen);
    }

    private void renderSeveredSeamGlow(GraphicsContext g, double cx, double cy, double alpha) {
        double halfLen = 195.0;
        g.setGlobalAlpha(alpha * 0.72);
        g.setStroke(COLOR_SEAM_AMBER);
        g.setLineWidth(9.0);
        g.strokeLine(cx - CUT_UX * halfLen, cy - CUT_UY * halfLen, cx + CUT_UX * halfLen, cy + CUT_UY * halfLen);
        g.setGlobalAlpha(alpha * 0.96);
        g.setStroke(COLOR_PURE_WHITE);
        g.setLineWidth(2.8);
        g.strokeLine(cx - CUT_UX * halfLen, cy - CUT_UY * halfLen, cx + CUT_UX * halfLen, cy + CUT_UY * halfLen);
        g.setGlobalAlpha(1.0);
    }

    /**
     * 绘制 20 条粗细剧烈变化的放射状尖锥集中线（Yutapon 作画风格，零堆分配复用三角顶点数组）。
     */
    private void drawRadialConcentrationLines(GraphicsContext g, double cx, double cy,
                                              boolean lightLines, boolean cyanAccent) {
        final double outerR = 1120.0;
        for (int i = 0; i < RADIAL_LINE_COUNT; i++) {
            double ang = RADIAL_ANGLE_RAD[i];
            double innerR = RADIAL_INNER_DIST[i];
            double halfSpread = RADIAL_HALF_SPREAD[i];

            triX[0] = cx + Math.cos(ang) * innerR;
            triY[0] = cy + Math.sin(ang) * innerR;
            triX[1] = cx + Math.cos(ang - halfSpread) * outerR;
            triY[1] = cy + Math.sin(ang - halfSpread) * outerR;
            triX[2] = cx + Math.cos(ang + halfSpread) * outerR;
            triY[2] = cy + Math.sin(ang + halfSpread) * outerR;

            if (lightLines) {
                g.setFill((cyanAccent && RADIAL_CYAN_TINT[i]) ? COLOR_SLASH_CYAN : COLOR_PURE_WHITE);
            } else {
                g.setFill(COLOR_SILHOUETTE_INK);
            }
            g.fillPolygon(triX, triY, 3);
        }
    }

    private void drawCrossStarFlare(GraphicsContext g, double cx, double cy, double armLen, Color color) {
        double thin = armLen * 0.085;
        double diag = armLen * 0.52;
        starPolyX[0] = cx;
        starPolyY[0] = cy - armLen;
        starPolyX[1] = cx + thin;
        starPolyY[1] = cy - thin;
        starPolyX[2] = cx + armLen * 1.15;
        starPolyY[2] = cy;
        starPolyX[3] = cx + thin;
        starPolyY[3] = cy + thin;
        starPolyX[4] = cx;
        starPolyY[4] = cy + armLen;
        starPolyX[5] = cx - thin;
        starPolyY[5] = cy + thin;
        starPolyX[6] = cx - armLen * 1.15;
        starPolyY[6] = cy;
        starPolyX[7] = cx - thin;
        starPolyY[7] = cy - thin;

        g.setFill(color);
        g.fillPolygon(starPolyX, starPolyY, 8);

        g.setStroke(color);
        g.setLineWidth(3.0);
        g.strokeLine(cx - diag, cy - diag * 0.55, cx + diag, cy + diag * 0.55);
        g.strokeLine(cx - diag, cy + diag * 0.55, cx + diag, cy - diag * 0.55);
    }

    /** 1.75–2.50s：屏幕中央魂系半透明墨色衬线横幅「潮 喉 · 讨 伐 完 了」。 */
    private void renderBossVictoryBanner(GraphicsContext g, double progress01) {
        double fadeIn = easeOutCubic(clamp01(progress01 / 0.24));
        double bandY = 286.0;
        double bandH = 142.0;
        double centerX = LOGICAL_WIDTH * 0.5;
        double ruleInset = 180.0 + (1.0 - fadeIn) * 140.0;

        g.save();
        g.setGlobalAlpha(fadeIn);

        // 水平墨韵渐变底带（静态预缓存 LinearGradient，零每帧分配）
        g.setFill(BANNER_INK_GRADIENT);
        g.fillRect(0.0, bandY, LOGICAL_WIDTH, bandH);

        // 上下双层鎏金细框线 + 中央菱形徽记
        g.setFill(BANNER_RULE_GRADIENT);
        g.fillRect(ruleInset, bandY + 4.0, LOGICAL_WIDTH - ruleInset * 2.0, 2.2);
        g.fillRect(ruleInset, bandY + bandH - 6.2, LOGICAL_WIDTH - ruleInset * 2.0, 2.2);

        g.setFill(COLOR_BANNER_GOLD_BRIGHT);
        drawSmallDiamond(g, centerX, bandY + 5.0, 6.5);
        drawSmallDiamond(g, centerX, bandY + bandH - 5.0, 6.5);

        // 魂系大字：潮 喉 · 讨 伐 完 了
        double scale = 1.06 - 0.06 * fadeIn;
        g.save();
        g.translate(centerX, bandY + 76.0);
        g.scale(scale, scale);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_BANNER_TITLE);
        g.setStroke(COLOR_PITCH_BLACK);
        g.setLineWidth(6.0);
        g.strokeText("潮 喉 · 讨 伐 完 了", 0.0, 0.0);
        g.setFill(COLOR_BANNER_GOLD_BRIGHT);
        g.fillText("潮 喉 · 讨 伐 完 了", 2.0, 2.0);
        g.setFill(COLOR_BANNER_BONE);
        g.fillText("潮 喉 · 讨 伐 完 了", 0.0, 0.0);
        g.restore();

        // 英文衬线副标：TIDE THROAT TERMINATED
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_BANNER_SUB);
        g.setFill(COLOR_BANNER_GOLD);
        g.fillText("T I D E   T H R O A T   T E R M I N A T E D", centerX, bandY + 114.0);

        g.restore();
    }

    private void renderBigBreakSeal(GraphicsContext g, double burstElapsed, double burstDuration) {
        if (burstElapsed < 0.0 || burstElapsed > burstDuration) {
            return;
        }
        double t = clamp01(burstElapsed / burstDuration);
        double pop = 1.42 - 0.42 * easeOutCubic(clamp01(t / 0.20));
        double alpha = t < 0.65 ? 1.0 : clamp01((1.0 - t) / 0.35);

        g.save();
        g.setGlobalAlpha(alpha);
        g.translate(targetX, Math.max(180.0, targetY - 82.0));
        g.rotate(-14.0);
        g.scale(pop, pop);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_BREAK_BIG);
        // 无边纯色填充：仅保留深墨投影，字面直接使用当前赋能元素色，不再叠描边外框
        Color sealColor = breakSealColor(breakSealElement);
        g.setFill(Color.rgb(0, 0, 0, 0.55));
        g.fillText("破！", 4.0, 5.0);
        g.setFill(sealColor);
        g.fillText("破！", 0.0, 0.0);
        g.restore();
    }

    private static Color breakSealColor(Element element) {
        if (element == null) {
            return COLOR_BREAK_STAMP_GOLD;
        }
        return switch (element) {
            case PURIFY_HEAT -> COLOR_BREAK_EMPHASIS_HEAT;
            case SPORE_SLOW -> COLOR_BREAK_EMPHASIS_SPORE;
            case SONIC_STUN -> COLOR_BREAK_EMPHASIS_SONIC;
            case GALE_KNOCKBACK -> COLOR_BREAK_EMPHASIS_GALE;
        };
    }

    private void renderSkipHint(GraphicsContext g) {
        g.save();
        double boxX = LOGICAL_WIDTH - 216.0;
        double boxY = 540.0;
        g.setGlobalAlpha(0.78);
        g.setFill(COLOR_PITCH_BLACK);
        g.fillRoundRect(boxX, boxY, 196.0, 28.0, 6.0, 6.0);
        g.setStroke(COLOR_BANNER_GOLD);
        g.setLineWidth(1.0);
        g.strokeRoundRect(boxX, boxY, 196.0, 28.0, 6.0, 6.0);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_SKIP_HINT);
        g.setFill(COLOR_SKIP_HINT);
        g.fillText("[Space / 点击] 跳过演出", boxX + 98.0, boxY + 19.0);
        g.restore();
    }

    private void drawSmallDiamond(GraphicsContext g, double cx, double cy, double r) {
        clipX[0] = cx;
        clipY[0] = cy - r;
        clipX[1] = cx + r;
        clipY[1] = cy;
        clipX[2] = cx;
        clipY[2] = cy + r;
        clipX[3] = cx - r;
        clipY[3] = cy;
        g.fillPolygon(clipX, clipY, 4);
    }

    // ==================== 对象池化三色棱角碎块 & 余烬粒子 ====================

    private void spawnArmorShards(double originX, double originY, int count, double powerScale) {
        for (int i = 0; i < count; i++) {
            ArmorShard s = shardPool.acquire();
            double angle = -Math.PI * 0.92 + visualRandom.nextDouble() * Math.PI * 1.15;
            double speed = (220.0 + visualRandom.nextDouble() * 440.0) * powerScale;
            s.x = originX + (visualRandom.nextDouble() - 0.5) * 82.0;
            s.y = originY + (visualRandom.nextDouble() - 0.5) * 82.0;
            s.vx = Math.cos(angle) * speed;
            s.vy = Math.sin(angle) * speed - 135.0 * powerScale;
            s.angleDeg = visualRandom.nextDouble() * 360.0;
            s.spinDegPerSec = (visualRandom.nextDouble() * 2.0 - 1.0) * 560.0;
            // 暗黑重铁焦渣色板：深铁炭(0) / 焦锈甲片(1) / 炙铜残片(2)，仅极少数暗青炉芯细渣(3)
            if (i % 7 == 0) {
                s.colorIndex = 3;
            } else {
                s.colorIndex = i % 3;
            }
            s.sides = (i % 3 == 0) ? 3 : 4; // 尖锐细长 3-4 边形裂片，告别扁平贴纸感
            double baseR = (6.5 + visualRandom.nextDouble() * 8.5) * powerScale;
            double stretchX = 1.45 + visualRandom.nextDouble() * 0.65;
            double squashY = 0.42 + visualRandom.nextDouble() * 0.26;
            for (int v = 0; v < s.sides; v++) {
                double va = v * (Math.PI * 2.0 / s.sides) + (visualRandom.nextDouble() - 0.5) * 0.42;
                double vr = baseR * (0.65 + visualRandom.nextDouble() * 0.50);
                s.localX[v] = Math.cos(va) * vr * stretchX;
                s.localY[v] = Math.sin(va) * vr * squashY;
            }
            s.age = 0.0;
            // 收敛生命周期至 0.42–0.74s，确保 1.75s 进入讨伐横幅后仅留干净余烬飘落
            s.life = 0.42 + visualRandom.nextDouble() * 0.32;
            activeShards.add(s);
        }
    }

    private void spawnRisingEmbers(double centerX, double centerY, int count) {
        for (int i = 0; i < count; i++) {
            EmberParticle e = emberPool.acquire();
            e.x = clamp(centerX + (visualRandom.nextDouble() - 0.5) * 860.0, 40.0, LOGICAL_WIDTH - 40.0);
            e.y = clamp(centerY + (visualRandom.nextDouble() - 0.5) * 260.0, 120.0, LOGICAL_HEIGHT - 30.0);
            e.vx = (visualRandom.nextDouble() - 0.5) * 44.0;
            e.vy = -(28.0 + visualRandom.nextDouble() * 68.0);
            e.radius = 2.0 + visualRandom.nextDouble() * 3.0;
            e.cyan = (i % 3 == 0);
            e.age = 0.0;
            e.life = 0.90 + visualRandom.nextDouble() * 0.75;
            activeEmbers.add(e);
        }
    }

    private void updatePooledParticles(double dt) {
        for (int i = activeShards.size() - 1; i >= 0; i--) {
            ArmorShard s = activeShards.get(i);
            s.age += dt;
            if (s.age >= s.life) {
                swapRemoveShard(i);
                continue;
            }
            s.vy += SHARD_GRAVITY * dt;
            s.x += s.vx * dt;
            s.y += s.vy * dt;
            s.angleDeg += s.spinDegPerSec * dt;
        }
        for (int i = activeEmbers.size() - 1; i >= 0; i--) {
            EmberParticle e = activeEmbers.get(i);
            e.age += dt;
            if (e.age >= e.life) {
                swapRemoveEmber(i);
                continue;
            }
            e.x += (e.vx + Math.sin(e.age * 4.2 + i) * 14.0) * dt;
            e.y += e.vy * dt;
        }
    }

    private void renderArmorShards(GraphicsContext g) {
        if (activeShards.isEmpty() || state == State.BANNER_FADE) {
            return;
        }
        for (int i = 0; i < activeShards.size(); i++) {
            ArmorShard s = activeShards.get(i);
            double t = clamp01(s.age / s.life);
            double alpha = t < 0.55 ? 1.0 : clamp01((1.0 - t) / 0.45);
            double rad = Math.toRadians(s.angleDeg);
            double cos = Math.cos(rad);
            double sin = Math.sin(rad);
            for (int v = 0; v < s.sides; v++) {
                shardPolyX[v] = s.x + s.localX[v] * cos - s.localY[v] * sin;
                shardPolyY[v] = s.y + s.localX[v] * sin + s.localY[v] * cos;
            }
            g.setGlobalAlpha(alpha);
            Color fill = switch (s.colorIndex) {
                case 0 -> COLOR_SHARD_IRON;
                case 1 -> COLOR_SHARD_RUST;
                case 2 -> COLOR_SHARD_BRONZE;
                default -> COLOR_SHARD_CORE_SLAG;
            };
            g.setFill(fill);
            g.fillPolygon(shardPolyX, shardPolyY, s.sides);
            // 暗墨外描边（1.2px）+ 单条受热棱边极细炽热微光
            g.setStroke(COLOR_SILHOUETTE_INK);
            g.setLineWidth(1.2);
            g.strokePolygon(shardPolyX, shardPolyY, s.sides);
            if (s.sides >= 2) {
                g.setStroke(s.colorIndex == 3 ? COLOR_SHARD_TEAL_RIM : COLOR_SHARD_EMBER_RIM);
                g.setLineWidth(0.9);
                g.strokeLine(shardPolyX[0], shardPolyY[0], shardPolyX[1], shardPolyY[1]);
            }
        }
        g.setGlobalAlpha(1.0);
    }

    private void renderEmbers(GraphicsContext g) {
        if (activeEmbers.isEmpty()) {
            return;
        }
        for (int i = 0; i < activeEmbers.size(); i++) {
            EmberParticle e = activeEmbers.get(i);
            double t = clamp01(e.age / e.life);
            double alpha = (t < 0.15 ? t / 0.15 : 1.0) * (1.0 - t);
            g.setGlobalAlpha(alpha * 0.85);
            g.setFill(e.cyan ? COLOR_EMBER_CYAN : COLOR_EMBER_AMBER);
            g.fillOval(e.x - e.radius, e.y - e.radius, e.radius * 2.0, e.radius * 2.0);
            g.setGlobalAlpha(alpha);
            g.setFill(COLOR_PURE_WHITE);
            double core = e.radius * 0.45;
            g.fillOval(e.x - core, e.y - core, core * 2.0, core * 2.0);
        }
        g.setGlobalAlpha(1.0);
    }

    private void captureEnemies(List<EnemyView> enemies) {
        capturedEnemyCount = 0;
        if (enemies == null || enemies.isEmpty()) {
            return;
        }
        for (int i = 0; i < enemies.size() && capturedEnemyCount < MAX_CAPTURED_ENEMIES; i++) {
            EnemyView e = enemies.get(i);
            if (e == null || e.hp() <= 0) {
                continue;
            }
            CapturedEnemy dst = capturedEnemies[capturedEnemyCount++];
            dst.defId = e.enemyDefId();
            dst.x = e.x();
            dst.y = e.y();
            dst.radius = Math.max(14.0, e.radius());
            dst.boss = e.boss();
        }
    }

    private void clearPooledParticles() {
        for (int i = activeShards.size() - 1; i >= 0; i--) {
            shardPool.release(activeShards.remove(i));
        }
        for (int i = activeEmbers.size() - 1; i >= 0; i--) {
            emberPool.release(activeEmbers.remove(i));
        }
    }

    private void swapRemoveShard(int index) {
        int last = activeShards.size() - 1;
        ArmorShard removed = activeShards.get(index);
        if (index != last) {
            activeShards.set(index, activeShards.get(last));
        }
        activeShards.remove(last);
        shardPool.release(removed);
    }

    private void swapRemoveEmber(int index) {
        int last = activeEmbers.size() - 1;
        EmberParticle removed = activeEmbers.get(index);
        if (index != last) {
            activeEmbers.set(index, activeEmbers.get(last));
        }
        activeEmbers.remove(last);
        emberPool.release(removed);
    }

    private void resetToIdle() {
        this.state = State.IDLE;
        this.mode = Mode.NONE;
        this.elapsed = 0.0;
        this.modeTotalDuration = 0.0;
        this.cameraZoom = 1.0;
        this.capturedEnemyCount = 0;
        clearPooledParticles();
    }

    private void fireBossCompletionOnce() {
        if (bossCompletionDispatched.compareAndSet(false, true)) {
            Runnable cb = this.onBossExecutionComplete;
            this.onBossExecutionComplete = null;
            if (cb != null) {
                cb.run();
            }
        }
    }

    // ==================== 只读查询接口（供 BattleCanvasView / 镜头 / HUD / 单测使用） ====================

    public State getState() {
        return state;
    }

    public Mode getMode() {
        return mode;
    }

    public boolean isActive() {
        return state != State.IDLE;
    }

    public boolean isBossExecutionActive() {
        return mode == Mode.BOSS_EXECUTION && state != State.IDLE;
    }

    /** 当前是否应暂停推进底层 {@link BattleSession} 逻辑时钟（仅 Boss 处决或全屏极性闪帧瞬间）。 */
    public boolean isBlockingWorldLogic() {
        if (state == State.IDLE) {
            return false;
        }
        if (mode == Mode.BOSS_EXECUTION) {
            return true;
        }
        return state == State.IMPACT_FLASH
                && (mode == Mode.DUAL_ULTIMATE_RESONANCE
                || mode == Mode.SOLO_CAPTAIN_BEAM
                || mode == Mode.BOSS_BREAK_FLASH);
    }

    /** 当前是否处于全屏覆盖演出态（用于压暗 HUD 及抑制 P5 Cut-in 重复白闪）。 */
    public boolean isFullScreenOverlayActive() {
        return state != State.IDLE && mode != Mode.LOCAL_MICRO_FLASH;
    }

    /** Boss 处决期间的戏剧性世界时间流速：0.20s 强定帧(0.0x) → 1.60s 极慢动作(0.15x) → 尾段恢复(0.65x)。 */
    public double getExecutionWorldTimeScale() {
        if (mode != Mode.BOSS_EXECUTION || state == State.IDLE) {
            return 1.0;
        }
        if (elapsed < BOSS_SLOWMO_START) {
            return 0.0;
        }
        if (elapsed < BOSS_SLOWMO_END) {
            return BOSS_SLOWMO_TIME_SCALE;
        }
        return 0.65;
    }

    /** 防止战斗收尾狂按按键误跳终结处决（0.85s 后允许 ESC / 鼠标点击跳过）。 */
    public boolean canUserSkip() {
        return isBossExecutionActive() && elapsed >= BOSS_USER_SKIP_GUARD_SECONDS;
    }

    /** Boss 处决期间隐藏原有实体渲染层中的 Boss 本体，改由斜切动画接管，零重影。 */
    public boolean isHidingBossEntity() {
        return mode == Mode.BOSS_EXECUTION && state != State.IDLE;
    }

    /** Boss 处决 0.00–1.75s 期间由本层接管阿锈穿身残影与低姿收刀绘制，零重影。 */
    public boolean isTakingOverVanguard() {
        return mode == Mode.BOSS_EXECUTION && state != State.IDLE && state != State.BANNER_FADE;
    }

    /** 返回当前 HUD 压暗透明度：全屏冲击帧/处决时 0.20~0.25，平时与档位 1 局部微闪为 1.0。 */
    public double getHudDimAlpha() {
        if (state == State.IDLE || mode == Mode.LOCAL_MICRO_FLASH) {
            return 1.0;
        }
        if (state == State.IMPACT_FLASH) {
            return 0.20;
        }
        if (mode == Mode.BOSS_EXECUTION) {
            return 0.22;
        }
        return 0.25;
    }

    public double getCameraZoom() {
        return state == State.IDLE ? 1.0 : cameraZoom;
    }

    public double getCameraFocusX() {
        return focusX;
    }

    public double getCameraFocusY() {
        return focusY;
    }

    public double getElapsed() {
        return elapsed;
    }

    public double getModeTotalDuration() {
        return modeTotalDuration;
    }

    public int getActiveShardCount() {
        return activeShards.size();
    }

    public int getActiveEmberCount() {
        return activeEmbers.size();
    }

    public long getShardPoolReusedCount() {
        return shardPool.getReusedCount();
    }

    private static double easeOutCubic(double t) {
        double inv = 1.0 - clamp01(t);
        return 1.0 - inv * inv * inv;
    }

    private static double clamp01(double value) {
        if (value <= 0.0) {
            return 0.0;
        }
        if (value >= 1.0) {
            return 1.0;
        }
        return value;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    // ==================== 对象池内部轻量结构体 ====================

    private static final class ArmorShard {
        double x;
        double y;
        double vx;
        double vy;
        double angleDeg;
        double spinDegPerSec;
        int colorIndex;
        int sides = 4;
        final double[] localX = new double[5];
        final double[] localY = new double[5];
        double age;
        double life = 0.8;

        void reset() {
            x = 0.0;
            y = 0.0;
            vx = 0.0;
            vy = 0.0;
            angleDeg = 0.0;
            spinDegPerSec = 0.0;
            colorIndex = 0;
            sides = 4;
            age = 0.0;
            life = 0.8;
        }
    }

    private static final class EmberParticle {
        double x;
        double y;
        double vx;
        double vy;
        double radius = 2.5;
        boolean cyan;
        double age;
        double life = 1.0;

        void reset() {
            x = 0.0;
            y = 0.0;
            vx = 0.0;
            vy = 0.0;
            radius = 2.5;
            cyan = false;
            age = 0.0;
            life = 1.0;
        }
    }

    private static final class CapturedEnemy {
        int defId;
        double x;
        double y;
        double radius = 20.0;
        boolean boss;
    }
}
