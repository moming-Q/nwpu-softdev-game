package com.nwpu.dome.engine;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.ConfigRepository.LevelDef;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.MatchResult;
import com.nwpu.dome.api.PlayerView;
import com.nwpu.dome.api.WorldView;

import java.util.List;
import java.util.Objects;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * M1 核心战局共享只读视图与公共态势中心（实现 {@link WorldView}）。
 *
 * <p><b>职责：</b>
 * 作为 M2（上层卡牌）、M3（敌人/Boss/下层先锋）、渲染层、HUD 与确定性回放校验之间的统一只读数据面板：
 * <ul>
 *   <li>从 {@link ConfigRepository} 初始化关卡基础数值与全局参数；</li>
 *   <li>通过可选的 {@link Supplier} / {@link IntSupplier} 绑定外部子系统的实时快照，未绑定时回退到内部默认状态；</li>
 *   <li>订阅 {@link EventBus} 自动维护公共战局指标（蓝尘、得分、击杀数、灰纹值、信标血量、波次/Boss 阶段、胜负结算）；</li>
 *   <li>提供答辩演示救场 API（蓝尘拉满、跳转 Boss 波次、信标无敌开关）与短暂提示 Toast 状态；</li>
 *   <li>提供基于 FNV-1a 64 位哈希的 {@link #computeDeterministicHash()} 用于验证确定性回放零漂移。</li>
 * </ul>
 *
 * <p><b>设计原因：</b>
 * 遵循“状态单主人”原则——各子系统只暴露不可变快照视图或发布 {@link GameEvent}，禁止跨模块直接修改彼此实体字段。
 * 同时允许 M1 在 M2/M3 尚未接入时独立运行与测试，后期只需通过 {@code bind*} 方法平滑挂载真实数据源。
 *
 * <p><b>答辩怎么讲：</b>
 * “BattleWorld 是整个战场的‘只读仪表盘’：所有子系统都通过事件总线汇报战况、通过只读快照暴露状态，
 * 既避免模块之间互相乱改数据，又能随时算出整个战场的 64 位指纹（哈希值），
 * 证明同样随机种子和同样操作回放出来每一帧状态完全一致。”
 */
public final class BattleWorld implements WorldView {

    private static final long FNV_OFFSET_BASIS = 0xcbf29ce484222325L;
    private static final long FNV_PRIME = 0x100000001b3L;

    private static final int DEFAULT_LEVEL_ID = 1;
    private static final String DEFAULT_LEVEL_NAME = "默认关卡";
    private static final String DEFAULT_CHAPTER_NAME = "默认章节";
    private static final int DEFAULT_BEACON_HP = 100;
    private static final int DEFAULT_BLUE_DUST = 36;
    private static final int DEFAULT_DRAW_BASE_COST = 10;
    private static final int DEFAULT_DRAW_COST_STEP = 2;
    private static final int DEFAULT_ASH_MARK = 35;
    private static final int DEFAULT_SUPPRESSOR_COUNT = 2;

    private final GameMode mode;
    private final int levelId;
    private final String levelName;
    private final String chapterName;
    private final int beaconMaxHp;
    private final int totalWaves;
    private final int drawBaseCost;
    private final int drawCostStep;

    // ===== 内部公共战局状态（当对应外部 Supplier 未绑定时作为数据源） =====
    private int blueDust;
    private int drawCount = 0;
    private int beaconHp;
    private int ashMark;
    private int ultimatePoints = 0;
    private int suppressorCount;
    private int currentWave = 1;
    private long tick = 0L;

    // ===== 事件驱动汇总统计 =====
    private int score = 0;
    private int killCount = 0;
    private int bossPhase = 0;
    private String waveBannerTitle = "";
    private boolean matchEnded = false;
    private MatchResult lastMatchResult = null;

    // ===== 答辩演示救场状态 =====
    private boolean beaconInvincible = false;
    private int invincibleBlockedCount = 0;
    private boolean bossDemoTriggered = false;

    // ===== 界面轻提示 Toast 状态 =====
    private String toastMessage = "";
    private double toastRemainingSeconds = 0.0;

    // ===== 可选外部只读快照绑定 =====
    private Supplier<List<EnemyView>> enemiesSupplier = List::of;
    private Supplier<PlayerView> lowerPlayerSupplier = PlayerView::inactive;
    private Supplier<List<CardView>> handCardsSupplier = List::of;
    private IntSupplier blueDustSupplier = null;
    private IntSupplier ashMarkSupplier = null;
    private IntSupplier ultimatePointsSupplier = null;
    private IntSupplier suppressorCountSupplier = null;
    private IntSupplier beaconHpSupplier = null;
    private IntSupplier beaconMaxHpSupplier = null;
    private IntSupplier currentWaveSupplier = null;
    private IntSupplier nextDrawCostSupplier = null;
    private boolean endlessMode = false;

    /**
     * 创建战局只读视图并订阅公共战局事件。
     *
     * @param config       数据驱动配置仓库
     * @param eventBus     模块通信事件总线（允许传 null 用于纯静态测试）
     * @param levelId      目标关卡 ID（找不到时自动回退首个关卡）
     * @param gameplayMode 真实玩法模式（回放模式下仍应传入原对局模式以保证哈希一致）
     */
    public BattleWorld(ConfigRepository config, EventBus eventBus, int levelId, GameMode gameplayMode) {
        Objects.requireNonNull(config, "config 不能为空");
        this.mode = gameplayMode == null ? GameMode.DUAL_SYNC : gameplayMode;

        LevelDef level = resolveLevel(config.loadLevels(), levelId);
        if (level != null) {
            this.levelId = level.id();
            this.levelName = level.name() == null ? DEFAULT_LEVEL_NAME : level.name();
            this.chapterName = level.chapterName() == null ? DEFAULT_CHAPTER_NAME : level.chapterName();
            this.beaconMaxHp = Math.max(1, level.beaconHp());
            this.blueDust = Math.max(0, level.initialBlueDust());
            this.totalWaves = Math.max(1, level.waves() == null ? 0 : level.waves().size());
        } else {
            this.levelId = levelId > 0 ? levelId : DEFAULT_LEVEL_ID;
            this.levelName = DEFAULT_LEVEL_NAME;
            this.chapterName = DEFAULT_CHAPTER_NAME;
            this.beaconMaxHp = DEFAULT_BEACON_HP;
            this.blueDust = DEFAULT_BLUE_DUST;
            this.totalWaves = 1;
        }

        this.beaconHp = this.beaconMaxHp;
        this.currentWave = 1;
        this.drawBaseCost = parseIntConfig(config, "draw.base_cost", DEFAULT_DRAW_BASE_COST);
        this.drawCostStep = parseIntConfig(config, "draw.cost_step", DEFAULT_DRAW_COST_STEP);
        this.ashMark = clampAshMark(parseIntConfig(config, "ash_mark.initial", DEFAULT_ASH_MARK));
        this.suppressorCount = Math.max(0, parseIntConfig(config, "suppressor.initial_count", DEFAULT_SUPPRESSOR_COUNT));

        if (eventBus != null) {
            subscribeEvents(eventBus);
        }
    }

    private static LevelDef resolveLevel(List<LevelDef> levels, int targetLevelId) {
        if (levels == null || levels.isEmpty()) {
            return null;
        }
        for (LevelDef def : levels) {
            if (def != null && def.id() == targetLevelId) {
                return def;
            }
        }
        return levels.getFirst();
    }

    private static int parseIntConfig(ConfigRepository config, String key, int defaultValue) {
        String raw = config.getConfigValue(key, Integer.toString(defaultValue));
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    private static int clampAshMark(int value) {
        return Math.max(0, Math.min(100, value));
    }

    private void subscribeEvents(EventBus eventBus) {
        eventBus.subscribe(GameEvent.EnemyKilled.class, e -> {
            blueDust += e.blueDustReward() + (e.byMelee() ? 2 : 0);
            score += e.scoreReward();
            if (e.enemyId() >= 0) {
                killCount++;
            }
        });
        eventBus.subscribe(GameEvent.AshMarkChanged.class,
                e -> ashMark = clampAshMark(e.newValue()));
        eventBus.subscribe(GameEvent.BeaconDamaged.class, e -> {
            if (beaconInvincible) {
                invincibleBlockedCount++;
                return;
            }
            beaconHp = Math.max(0, beaconHp - Math.max(0, e.amount()));
        });
        eventBus.subscribe(GameEvent.WaveOrBossChanged.class, e -> {
            currentWave = Math.max(1, e.waveSeq());
            waveBannerTitle = e.title() == null ? "" : e.title();
            if (e.bossPhaseChanged()) {
                bossPhase = e.bossPhase();
            }
        });
        eventBus.subscribe(GameEvent.MatchEnded.class, e -> {
            matchEnded = true;
            lastMatchResult = e.result();
        });
    }

    // ===== 可选外部快照绑定方法 =====

    /** 绑定敌人只读快照列表来源（传 null 时恢复为空列表）。 */
    public void bindEnemies(Supplier<List<EnemyView>> supplier) {
        this.enemiesSupplier = supplier == null ? List::of : supplier;
    }

    /** 绑定下层近战先锋只读快照来源（传 null 时恢复为未激活视图）。 */
    public void bindLowerPlayer(Supplier<PlayerView> supplier) {
        this.lowerPlayerSupplier = supplier == null ? PlayerView::inactive : supplier;
    }

    /** 绑定上层手牌只读快照列表来源（传 null 时恢复为空列表）。 */
    public void bindHandCards(Supplier<List<CardView>> supplier) {
        this.handCardsSupplier = supplier == null ? List::of : supplier;
    }

    /** 绑定蓝尘实时读取器（传 null 时回退到内部字段）。 */
    public void bindBlueDust(IntSupplier supplier) {
        this.blueDustSupplier = supplier;
    }

    /** 绑定灰纹值实时读取器（传 null 时回退到内部字段）。 */
    public void bindAshMark(IntSupplier supplier) {
        this.ashMarkSupplier = supplier;
    }

    /** 绑定共鸣大招点数实时读取器（传 null 时回退到内部字段）。 */
    public void bindUltimatePoints(IntSupplier supplier) {
        this.ultimatePointsSupplier = supplier;
    }

    /** 绑定剩余抑制剂数量实时读取器（传 null 时回退到内部字段）。 */
    public void bindSuppressorCount(IntSupplier supplier) {
        this.suppressorCountSupplier = supplier;
    }

    /** 绑定前哨信标当前血量实时读取器（传 null 时回退到内部字段）。 */
    public void bindBeaconHp(IntSupplier supplier) {
        this.beaconHpSupplier = supplier;
    }

    /** 绑定前哨信标最大血量实时读取器（用于纯策略模式 1.35x 血量显示）。 */
    public void bindBeaconMaxHp(IntSupplier supplier) {
        this.beaconMaxHpSupplier = supplier;
    }

    /** 切换无尽深渊模式展示标记。 */
    public void setEndlessMode(boolean endlessMode) {
        this.endlessMode = endlessMode;
    }

    public boolean isEndlessMode() {
        return endlessMode;
    }

    /** 绑定当前波次实时读取器（传 null 时回退到内部字段）。 */
    public void bindCurrentWave(IntSupplier supplier) {
        this.currentWaveSupplier = supplier;
    }

    /** 绑定下一抽蓝尘费用实时读取器（传 null 时回退到内部公式）。 */
    public void bindNextDrawCost(IntSupplier supplier) {
        this.nextDrawCostSupplier = supplier;
    }

    // ===== WorldView 只读契约实现 =====

    @Override
    public List<EnemyView> enemies() {
        List<EnemyView> list = enemiesSupplier.get();
        return list == null ? List.of() : list;
    }

    @Override
    public PlayerView lower() {
        PlayerView view = lowerPlayerSupplier.get();
        return view == null ? PlayerView.inactive() : view;
    }

    @Override
    public List<CardView> handCards() {
        List<CardView> list = handCardsSupplier.get();
        return list == null ? List.of() : list;
    }

    @Override
    public GameMode mode() {
        return mode;
    }

    @Override
    public int blueDust() {
        return blueDustSupplier != null ? blueDustSupplier.getAsInt() : blueDust;
    }

    @Override
    public int nextDrawCost() {
        return nextDrawCostSupplier != null
                ? nextDrawCostSupplier.getAsInt()
                : (drawBaseCost + drawCount * drawCostStep);
    }

    @Override
    public int beaconHp() {
        return beaconHpSupplier != null ? beaconHpSupplier.getAsInt() : beaconHp;
    }

    @Override
    public int beaconMaxHp() {
        return beaconMaxHpSupplier != null ? beaconMaxHpSupplier.getAsInt() : beaconMaxHp;
    }

    @Override
    public int ashMark() {
        return ashMarkSupplier != null ? ashMarkSupplier.getAsInt() : ashMark;
    }

    @Override
    public int ultimatePoints() {
        return ultimatePointsSupplier != null ? ultimatePointsSupplier.getAsInt() : ultimatePoints;
    }

    @Override
    public int suppressorCount() {
        return suppressorCountSupplier != null ? suppressorCountSupplier.getAsInt() : suppressorCount;
    }

    @Override
    public int currentWave() {
        return currentWaveSupplier != null ? currentWaveSupplier.getAsInt() : currentWave;
    }

    @Override
    public int totalWaves() {
        return totalWaves;
    }

    @Override
    public long tick() {
        return tick;
    }

    // ===== 包内与演示救场 API =====

    /** 由同包 {@link BattleSession} 在每个固定步进同步当前逻辑 tick。 */
    void setTick(long tick) {
        this.tick = tick;
    }

    /**
     * 演示救场：将内部蓝尘补满至 999 并弹出轻提示。
     * 注：若外部已绑定 {@code blueDustSupplier}，显示值将优先取外部绑定源。
     */
    public void grantMaxBlueDust() {
        this.blueDust = 999;
        showToast("演示热键：蓝尘已补满至 999", 2.2);
    }

    /**
     * 演示救场：直接跳转至最终 Boss 波次并通知事件总线。
     *
     * @param bus 事件总线（可为 null）
     */
    public void jumpToBossWave(EventBus bus) {
        this.currentWave = this.totalWaves;
        this.bossPhase = Math.max(1, this.bossPhase);
        this.bossDemoTriggered = true;
        String title = "Boss 潮喉降临（演示跳转）";
        this.waveBannerTitle = title;
        if (bus != null) {
            bus.publish(new GameEvent.WaveOrBossChanged(this.totalWaves, title, true, this.bossPhase));
        }
        showToast("演示热键：已跳转至 Boss 波次", 2.4);
    }

    /**
     * 演示救场：切换前哨信标无敌状态。
     *
     * @return 切换后的最新无敌状态
     */
    public boolean toggleBeaconInvincible() {
        this.beaconInvincible = !this.beaconInvincible;
        showToast(this.beaconInvincible ? "演示热键：信标无敌已开启" : "演示热键：信标无敌已关闭", 2.2);
        return this.beaconInvincible;
    }

    // ===== 确定性状态指纹（FNV-1a 64-bit） =====

    /**
     * 计算当前战局关键状态的 FNV-1a 64 位确定性哈希值，用于验证同种子回放零漂移。
     */
    public long computeDeterministicHash() {
        long h = FNV_OFFSET_BASIS;
        h = mixLong(h, tick);
        h = mixInt(h, mode().ordinal());
        h = mixInt(h, blueDust());
        h = mixInt(h, nextDrawCost());
        h = mixInt(h, beaconHp());
        h = mixInt(h, ashMark());
        h = mixInt(h, ultimatePoints());
        h = mixInt(h, suppressorCount());
        h = mixInt(h, currentWave());
        h = mixInt(h, bossPhase);

        for (EnemyView enemy : enemies()) {
            h = mixInt(h, enemy.id());
            h = mixLong(h, Math.round(enemy.x() * 100.0));
            h = mixLong(h, Math.round(enemy.y() * 100.0));
            h = mixInt(h, enemy.hp());
            h = mixBool(h, enemy.stunned());
            h = mixBool(h, enemy.slowed());
            h = mixInt(h, enemy.bossPhase());
        }

        PlayerView p = lower();
        h = mixBool(h, p.active());
        h = mixLong(h, Math.round(p.x() * 100.0));
        h = mixLong(h, Math.round(p.y() * 100.0));
        h = mixInt(h, p.hp());
        h = mixBool(h, p.downed());

        for (CardView card : handCards()) {
            h = mixInt(h, card.slotIndex());
            h = mixInt(h, card.cardDefId());
            h = mixInt(h, card.level());
        }
        return h;
    }

    private static long mixLong(long hash, long value) {
        long h = hash;
        for (int i = 0; i < Long.BYTES; i++) {
            h ^= (value >>> (i * 8)) & 0xFFL;
            h *= FNV_PRIME;
        }
        return h;
    }

    private static long mixInt(long hash, int value) {
        long h = hash;
        for (int i = 0; i < Integer.BYTES; i++) {
            h ^= (value >>> (i * 8)) & 0xFFL;
            h *= FNV_PRIME;
        }
        return h;
    }

    private static long mixBool(long hash, boolean value) {
        return mixInt(hash, value ? 1 : 0);
    }

    // ===== Toast 轻提示管理 =====

    /** 显示一条持续指定秒数的屏幕轻提示。 */
    public void showToast(String msg, double seconds) {
        this.toastMessage = msg == null ? "" : msg;
        this.toastRemainingSeconds = Math.max(0.0, seconds);
    }

    /** 按逻辑步长衰减轻提示剩余时间，归零时清空文案。 */
    public void decayToast(double dt) {
        if (dt <= 0.0 || toastRemainingSeconds <= 0.0) {
            return;
        }
        toastRemainingSeconds = Math.max(0.0, toastRemainingSeconds - dt);
        if (toastRemainingSeconds <= 0.0) {
            toastMessage = "";
        }
    }

    // ===== 常用只读 Getter =====

    public int getLevelId() {
        return levelId;
    }

    public String getLevelName() {
        return endlessMode ? "无尽深渊" : levelName;
    }

    public String getChapterName() {
        return chapterName;
    }

    public int getScore() {
        return score;
    }

    public int getKillCount() {
        return killCount;
    }

    public int getBossPhase() {
        return bossPhase;
    }

    public String getWaveBannerTitle() {
        return waveBannerTitle;
    }

    public boolean isBeaconInvincible() {
        return beaconInvincible;
    }

    public int getInvincibleBlockedCount() {
        return invincibleBlockedCount;
    }

    public boolean isBossDemoTriggered() {
        return bossDemoTriggered;
    }

    public boolean isMatchEnded() {
        return matchEnded;
    }

    public MatchResult getLastMatchResult() {
        return lastMatchResult;
    }

    public String getToastMessage() {
        return toastMessage;
    }

    public double getToastRemainingSeconds() {
        return toastRemainingSeconds;
    }
}
