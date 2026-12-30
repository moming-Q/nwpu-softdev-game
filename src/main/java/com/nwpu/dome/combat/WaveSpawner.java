package com.nwpu.dome.combat;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.ConfigRepository.LevelDef;
import com.nwpu.dome.api.ConfigRepository.WaveDef;
import com.nwpu.dome.api.ConfigRepository.WaveEnemyDef;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 数据驱动波次调度器（M3）。
 *
 * <p>从 {@link ConfigRepository#loadLevels()} 读取目标关卡的真实 {@link WaveDef} 与
 * {@link WaveEnemyDef} 列表，按配置延迟与间隔确定性错峰刷怪：
 * <ul>
 *     <li>灰螨（id=1）：地面 {@code y=508±10} 错位集群刷出；</li>
 *     <li>闪蛾（id=2）：空中 {@code y=340} 飞行刷出；</li>
 *     <li>孢鼠（id=3）：地面 {@code y=512} 高速自爆刷出；</li>
 *     <li>锈犬（id=4）：地面 {@code y=506} 重甲护盾刷出；</li>
 *     <li>潮喉（id=5）：1-3 最终波 Boss，{@code x=1160, y=474} 压阵现身。</li>
 * </ul>
 * </p>
 *
 * <p>支持 {@code F6} 演示跳波/召唤 Boss 事件联动（带防重入标志，避免与事件总线互相递归）。</p>
 */
public final class WaveSpawner {

    public static final int GRAY_MITE_ID = 1;
    public static final int FLASH_MOTH_ID = 2;
    public static final int SPORE_RAT_ID = 3;
    public static final int RUST_HOUND_ID = 4;
    public static final int TIDE_THROAT_BOSS_ID = 5;

    public static final double SPAWN_X = 1220.0;
    public static final double BOSS_SPAWN_X = 1160.0;

    public static final double GROUND_MITE_Y = 508.0;
    public static final double AIR_MOTH_Y = 340.0;
    public static final double GROUND_RAT_Y = 512.0;
    public static final double GROUND_HOUND_Y = 506.0;
    public static final double BOSS_Y = 474.0;

    public static final double RADIUS_MITE = 18.0;
    public static final double RADIUS_MOTH = 20.0;
    public static final double RADIUS_RAT = 20.0;
    public static final double RADIUS_HOUND = 26.0;
    public static final double RADIUS_BOSS = 46.0;

    public static final double GROUP_STAGGER_SECONDS = 0.45;
    public static final double EARLY_WAVE_BREATHER_SECONDS = 1.5;

    private static final class GroupState {
        final int enemyId;
        final int totalQuantity;
        final double spawnIntervalSeconds;
        int spawnedCount;
        double nextSpawnTimer;

        GroupState(int enemyId, int totalQuantity, double spawnIntervalSeconds, double initialDelaySeconds) {
            this.enemyId = enemyId;
            this.totalQuantity = Math.max(0, totalQuantity);
            this.spawnIntervalSeconds = Math.max(0.0, spawnIntervalSeconds);
            this.nextSpawnTimer = Math.max(0.0, initialDelaySeconds);
        }

        boolean isDone() {
            return spawnedCount >= totalQuantity;
        }
    }

    private static final class WaveState {
        final int seq;
        final double startTimeSeconds;
        final boolean containsBoss;
        final List<GroupState> groups;
        boolean started;

        WaveState(int seq, double startTimeSeconds, List<GroupState> groups) {
            this.seq = seq;
            this.startTimeSeconds = Math.max(0.0, startTimeSeconds);
            this.groups = groups;
            boolean hasBoss = false;
            for (GroupState group : groups) {
                if (group.enemyId == TIDE_THROAT_BOSS_ID) {
                    hasBoss = true;
                    break;
                }
            }
            this.containsBoss = hasBoss;
        }

        boolean allSpawned() {
            for (GroupState group : groups) {
                if (!group.isDone()) {
                    return false;
                }
            }
            return true;
        }
    }

    private final EventBus eventBus;
    private final int levelId;
    private final String levelName;
    private final int beaconHp;
    private final List<WaveState> waves;
    private final int totalPlannedEnemies;

    private double elapsedSeconds;
    private double clearBreatherElapsed;
    private int currentWaveIndex = -1;
    private int spawnedEnemyCount;
    private int spawnCounter;
    private boolean demoBossPending;
    private boolean demoBossTriggered;
    private boolean publishingWaveEvent;
    private int lastAliveCount = -1;
    private boolean endlessMode;
    private double endlessNextWaveStartTime;
    private int endlessWaveSeedOffset;

    public static double endlessHpMultiplier(int wave) {
        int n = Math.max(1, wave);
        return 1.0 + 0.16 * (n - 1) + 0.015 * (n - 1) * (n - 1);
    }

    public static double endlessDamageMultiplier(int wave) {
        int n = Math.max(1, wave);
        return Math.min(3.0, 1.0 + 0.10 * (n - 1));
    }

    /** 标准战役（1-1/1-2/1-3）逐波怪物生命倍率：每推进一波 +8%，强化 5~6 波守备压力。 */
    public static double campaignWaveHpMultiplier(int wave) {
        int n = Math.max(1, wave);
        return 1.0 + 0.08 * (n - 1);
    }

    /** 标准战役逐波怪物伤害倍率：每推进一波 +4%，与生命成长共同抬升后期波次威胁。 */
    public static double campaignWaveDamageMultiplier(int wave) {
        int n = Math.max(1, wave);
        return 1.0 + 0.04 * (n - 1);
    }

    /** 开启无尽深渊无限波次生成（不修改剧情关 1-1/1-2/1-3 配置与行为）。 */
    public void enableEndlessMode(long seed) {
        this.endlessMode = true;
        this.endlessWaveSeedOffset = (int) (seed & 0x7FFF);
        this.waves.clear();
        this.currentWaveIndex = -1;
        this.elapsedSeconds = 0.0;
        this.clearBreatherElapsed = 0.0;
        this.spawnedEnemyCount = 0;
        this.endlessNextWaveStartTime = 2.0;
        this.waves.add(generateEndlessWave(1, 2.0));
    }

    public boolean isEndlessMode() {
        return endlessMode;
    }

    private WaveState generateEndlessWave(int waveSeq, double startSec) {
        int n = Math.max(1, waveSeq);
        List<GroupState> groups = new ArrayList<>();
        int baseCount = 6 + Math.min(18, (n - 1) * 2);
        double interval = Math.max(0.60, 1.35 - (n - 1) * 0.05);
        boolean isBossWave = (n % 5 == 0);
        if (isBossWave) {
            groups.add(new GroupState(TIDE_THROAT_BOSS_ID, 1, 0.0, 0.0));
            groups.add(new GroupState(GRAY_MITE_ID, Math.max(4, baseCount / 2), Math.max(0.85, interval), 1.0));
            groups.add(new GroupState(FLASH_MOTH_ID, 2 + n / 5, 1.8, 1.6));
        } else {
            int mites = Math.max(3, (int) Math.round(baseCount * 0.55));
            groups.add(new GroupState(GRAY_MITE_ID, mites, interval, 0.0));
            int moths = Math.max(1, baseCount / 4);
            groups.add(new GroupState(FLASH_MOTH_ID, moths, Math.max(1.1, interval * 1.45), GROUP_STAGGER_SECONDS));
            if (n >= 2) {
                int rats = 1 + Math.min(6, n / 2);
                groups.add(new GroupState(SPORE_RAT_ID, rats, Math.max(1.2, interval * 1.55), GROUP_STAGGER_SECONDS * 2.0));
            }
            if (n >= 3) {
                int hounds = 1 + Math.min(5, (n - 1) / 3);
                groups.add(new GroupState(RUST_HOUND_ID, hounds, Math.max(1.6, interval * 1.9), GROUP_STAGGER_SECONDS * 3.0));
            }
        }
        return new WaveState(n, startSec, groups);
    }

    public WaveSpawner(ConfigRepository configRepository, EventBus eventBus, int levelId) {
        Objects.requireNonNull(configRepository, "configRepository must not be null");
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus must not be null");

        List<LevelDef> levels = Objects.requireNonNull(
                configRepository.loadLevels(),
                "level definitions must not be null"
        );
        if (levels.isEmpty()) {
            throw new IllegalArgumentException("关卡配置不能为空");
        }

        LevelDef selected = resolveLevel(levels, levelId);
        this.levelId = selected.id();
        this.levelName = selected.name() == null ? ("关卡 " + selected.id()) : selected.name();
        this.beaconHp = Math.max(1, selected.beaconHp());

        List<WaveDef> rawWaves = selected.waves();
        if (rawWaves == null || rawWaves.isEmpty()) {
            throw new IllegalArgumentException("关卡 " + this.levelId + " 缺少波次配置");
        }

        List<WaveDef> sortedWaves = new ArrayList<>(rawWaves);
        sortedWaves.sort(Comparator.comparingInt(WaveDef::seq));

        List<WaveState> builtWaves = new ArrayList<>(sortedWaves.size());
        int planned = 0;
        for (WaveDef waveDef : sortedWaves) {
            List<WaveEnemyDef> specs = waveDef.enemies() == null ? List.of() : waveDef.enemies();
            List<GroupState> groups = new ArrayList<>(specs.size());
            for (int i = 0; i < specs.size(); i++) {
                WaveEnemyDef spec = specs.get(i);
                if (spec == null || spec.quantity() <= 0) {
                    continue;
                }
                double initialDelay = spec.enemyId() == TIDE_THROAT_BOSS_ID
                        ? 0.0
                        : i * GROUP_STAGGER_SECONDS;
                groups.add(new GroupState(
                        spec.enemyId(),
                        spec.quantity(),
                        spec.spawnIntervalSeconds(),
                        initialDelay
                ));
                planned += spec.quantity();
            }
            builtWaves.add(new WaveState(waveDef.seq(), waveDef.startTimeSeconds(), groups));
        }

        this.waves = builtWaves;
        this.totalPlannedEnemies = planned;
    }

    private static LevelDef resolveLevel(List<LevelDef> levels, int targetLevelId) {
        for (LevelDef def : levels) {
            if (def != null && def.id() == targetLevelId) {
                return def;
            }
        }
        return levels.getFirst();
    }

    /**
     * 推进波次计时并在 {@code combatSystem} 中按配置确定性生成到达时间的敌人。
     *
     * @return 本帧新生成的敌人实体列表（不可变）
     */
    public List<EnemyEntity> update(double dt, EnemyCombatSystem combatSystem) {
        Objects.requireNonNull(combatSystem, "combatSystem must not be null");
        if (!Double.isFinite(dt) || dt < 0.0) {
            throw new IllegalArgumentException("dt must be finite and non-negative");
        }

        List<EnemyEntity> spawnedThisTick = new ArrayList<>();

        if (demoBossPending) {
            demoBossPending = false;
            EnemyEntity boss = triggerDemoBossWave(combatSystem, false);
            if (boss != null) {
                spawnedThisTick.add(boss);
            }
        }

        elapsedSeconds += dt;
        int aliveNow = combatSystem.getAliveEnemyCount();
        lastAliveCount = aliveNow;

        // 判断是否需要开启下一波（无尽模式在清场喘息后无限生成第 N+1 波）
        if (endlessMode && currentWaveIndex >= 0
                && currentWaveIndex == waves.size() - 1
                && waves.get(currentWaveIndex).allSpawned()
                && aliveNow == 0) {
            clearBreatherElapsed += dt;
            if (clearBreatherElapsed + 1e-9 >= EARLY_WAVE_BREATHER_SECONDS) {
                int nextSeq = waves.getLast().seq + 1;
                waves.add(generateEndlessWave(nextSeq, elapsedSeconds));
                activateWave(waves.size() - 1, true);
                clearBreatherElapsed = 0.0;
            }
        } else {
            int nextIndex = currentWaveIndex + 1;
            if (nextIndex < waves.size()) {
                WaveState nextWave = waves.get(nextIndex);
                boolean reachedConfiguredTime = elapsedSeconds + 1e-9 >= nextWave.startTimeSeconds;
                boolean previousFinishedAndEmpty = currentWaveIndex >= 0
                        && waves.get(currentWaveIndex).allSpawned()
                        && aliveNow == 0;

                if (previousFinishedAndEmpty) {
                    clearBreatherElapsed += dt;
                } else {
                    clearBreatherElapsed = 0.0;
                }

                if (reachedConfiguredTime
                        || (previousFinishedAndEmpty && clearBreatherElapsed + 1e-9 >= EARLY_WAVE_BREATHER_SECONDS)) {
                    activateWave(nextIndex, true);
                    clearBreatherElapsed = 0.0;
                }
            }
        }

        // 所有已激活且尚未刷完的波次继续按各自的间隔出怪
        for (int w = 0; w <= currentWaveIndex && w < waves.size(); w++) {
            WaveState wave = waves.get(w);
            if (!wave.started || wave.allSpawned()) {
                continue;
            }
            for (GroupState group : wave.groups) {
                if (group.isDone()) {
                    continue;
                }
                group.nextSpawnTimer -= dt;
                while (!group.isDone() && group.nextSpawnTimer <= 1e-9) {
                    EnemyEntity spawned = spawnByDefId(combatSystem, group.enemyId);
                    spawnedThisTick.add(spawned);
                    group.spawnedCount++;
                    spawnedEnemyCount++;
                    if (group.spawnIntervalSeconds <= 1e-9) {
                        group.nextSpawnTimer = 0.0;
                    } else {
                        group.nextSpawnTimer += group.spawnIntervalSeconds;
                    }
                }
            }
        }

        lastAliveCount = combatSystem.getAliveEnemyCount();
        return spawnedThisTick.isEmpty() ? List.of() : List.copyOf(spawnedThisTick);
    }

    private void activateWave(int index, boolean publishEvent) {
        WaveState wave = waves.get(index);
        if (wave.started) {
            return;
        }
        wave.started = true;
        currentWaveIndex = Math.max(currentWaveIndex, index);

        if (publishEvent) {
            String bannerTitle = buildWaveTitle(wave);
            int bossPhase = wave.containsBoss ? 1 : 0;
            publishingWaveEvent = true;
            try {
                eventBus.publish(new GameEvent.WaveOrBossChanged(wave.seq, bannerTitle, false, bossPhase));
            } finally {
                publishingWaveEvent = false;
            }
        }
    }

    private String buildWaveTitle(WaveState wave) {
        if (endlessMode) {
            if (wave.containsBoss) {
                return "无尽第 " + wave.seq + " 波 · 深渊潮喉降临";
            }
            return "无尽第 " + wave.seq + " 波 · 深渊压境";
        }
        if (wave.containsBoss) {
            return "第 " + wave.seq + " 波 · 潮喉降临";
        }
        if (wave.seq == waves.getLast().seq) {
            return "第 " + wave.seq + " 波 · 最终防线";
        }
        return "第 " + wave.seq + " 波 · 灰潮逼近";
    }

    /**
     * 标记外部 F6 跳波/召唤 Boss 请求，将在下一次 {@link #update(double, EnemyCombatSystem)} 立即执行。
     */
    public void requestDemoBossJump() {
        if (publishingWaveEvent || demoBossTriggered) {
            return;
        }
        demoBossPending = true;
    }

    /**
     * 立即跳过前置波次并召唤 Boss《潮喉》（用于 F6 演示与单元测试）。
     *
     * @param combatSystem 敌人战斗核心
     * @param publishEvent 是否向 EventBus 发布 {@link GameEvent.WaveOrBossChanged}
     * @return 新召唤的 Boss 实体；若场上已存在存活 Boss 则返回 null
     */
    public EnemyEntity triggerDemoBossWave(EnemyCombatSystem combatSystem, boolean publishEvent) {
        Objects.requireNonNull(combatSystem, "combatSystem must not be null");
        demoBossTriggered = true;
        demoBossPending = false;

        int lastIdx = waves.size() - 1;
        for (int i = 0; i < lastIdx; i++) {
            WaveState wave = waves.get(i);
            wave.started = true;
            for (GroupState group : wave.groups) {
                group.spawnedCount = group.totalQuantity;
            }
        }

        WaveState finalWave = waves.get(lastIdx);
        finalWave.started = true;
        currentWaveIndex = lastIdx;

        // 标记最终波里的 Boss 规格已出，防止重复生成两只潮喉
        for (GroupState group : finalWave.groups) {
            if (group.enemyId == TIDE_THROAT_BOSS_ID) {
                group.spawnedCount = group.totalQuantity;
            }
        }

        EnemyEntity spawnedBoss = null;
        if (!hasAliveBoss(combatSystem)) {
            spawnedBoss = spawnByDefId(combatSystem, TIDE_THROAT_BOSS_ID);
            spawnedEnemyCount++;
        }

        if (publishEvent) {
            publishingWaveEvent = true;
            try {
                eventBus.publish(new GameEvent.WaveOrBossChanged(
                        finalWave.seq,
                        "Boss 潮喉降临（演示跳转）",
                        true,
                        1
                ));
            } finally {
                publishingWaveEvent = false;
            }
        }

        lastAliveCount = combatSystem.getAliveEnemyCount();
        return spawnedBoss;
    }

    private static boolean hasAliveBoss(EnemyCombatSystem combatSystem) {
        for (EnemyEntity enemy : combatSystem.getAliveEnemiesSorted()) {
            if (enemy.isBoss()) {
                return true;
            }
        }
        return false;
    }

    private EnemyEntity spawnByDefId(EnemyCombatSystem combatSystem, int enemyId) {
        double x = spawnXFor(enemyId);
        double y = spawnYFor(enemyId, spawnCounter);
        double radius = radiusFor(enemyId);
        spawnCounter++;
        return combatSystem.spawnEnemy(enemyId, x, y, radius);
    }

    public static double spawnXFor(int enemyId) {
        return enemyId == TIDE_THROAT_BOSS_ID ? BOSS_SPAWN_X : SPAWN_X;
    }

    public static double spawnYFor(int enemyId, int sequenceIndex) {
        return switch (enemyId) {
            case GRAY_MITE_ID -> GROUND_MITE_Y + ((Math.floorMod(sequenceIndex, 3)) - 1) * 10.0;
            case FLASH_MOTH_ID -> AIR_MOTH_Y;
            case SPORE_RAT_ID -> GROUND_RAT_Y;
            case RUST_HOUND_ID -> GROUND_HOUND_Y;
            case TIDE_THROAT_BOSS_ID -> BOSS_Y;
            default -> GROUND_MITE_Y;
        };
    }

    public static double radiusFor(int enemyId) {
        return switch (enemyId) {
            case GRAY_MITE_ID -> RADIUS_MITE;
            case FLASH_MOTH_ID -> RADIUS_MOTH;
            case SPORE_RAT_ID -> RADIUS_RAT;
            case RUST_HOUND_ID -> RADIUS_HOUND;
            case TIDE_THROAT_BOSS_ID -> RADIUS_BOSS;
            default -> RADIUS_MITE;
        };
    }

    public boolean isPublishingWaveEvent() {
        return publishingWaveEvent;
    }

    /**
     * 当前波次编号（1-based；尚未触发第 1 波时返回 1 以对齐 {@code BattleWorld} 默认显示）。
     */
    public int getCurrentWave() {
        if (currentWaveIndex < 0) {
            return waves.getFirst().seq;
        }
        return waves.get(currentWaveIndex).seq;
    }

    public int getTotalWaves() {
        return waves.size();
    }

    /** 判断指定波次是否已经激活（用于第 1 波首次增幅节点检测）。 */
    public boolean isWaveStarted(int waveSeq) {
        for (WaveState wave : waves) {
            if (wave.seq == waveSeq) {
                return wave.started;
            }
        }
        return false;
    }

    /** 判断指定波次序号是否包含潮喉 Boss（用于 Boss 波专属增幅节点）。 */
    public boolean isBossWave(int waveSeq) {
        for (WaveState wave : waves) {
            if (wave.seq == waveSeq) {
                return wave.containsBoss;
            }
        }
        return false;
    }

    public boolean isAllWavesSpawned() {
        for (WaveState wave : waves) {
            if (!wave.started || !wave.allSpawned()) {
                return false;
            }
        }
        return true;
    }

    /**
     * 基于最近一次 {@link #update(double, EnemyCombatSystem)} 记录的存活敌人数判断是否全部清空。
     */
    public boolean isAllWavesCleared() {
        return !endlessMode && isAllWavesSpawned() && lastAliveCount == 0;
    }

    /**
     * 传入当前精确存活敌人数判断是否全部波次均已刷完并清空。
     */
    public boolean isAllWavesCleared(int aliveEnemyCount) {
        return !endlessMode && isAllWavesSpawned() && aliveEnemyCount <= 0;
    }

    public int getLevelId() {
        return levelId;
    }

    public String getLevelName() {
        return levelName;
    }

    public int getBeaconHp() {
        return beaconHp;
    }

    public int getTotalPlannedEnemies() {
        return totalPlannedEnemies;
    }

    public int getSpawnedEnemyCount() {
        return spawnedEnemyCount;
    }

    public double getElapsedSeconds() {
        return elapsedSeconds;
    }

    /**
     * 当前波次距下一波自动开启的剩余秒数（HUD 倒计时读取）。
     *
     * <p>标准战役完成当前波清场后可提前 1.5s 呼吸后开下一波；若玩家刻意控场拖延，
     * 到达配置的下一波起始时刻仍会由 {@link #update(double, EnemyCombatSystem)} 强制自动开启，
     * 因此倒计时取“计划起始”与“清场呼吸”中的较小值。没有下一波或无尽模式返回 -1。</p>
     */
    public double getSecondsUntilNextWave() {
        if (endlessMode || currentWaveIndex < 0 || currentWaveIndex >= waves.size() - 1) {
            return -1.0;
        }
        WaveState nextWave = waves.get(currentWaveIndex + 1);
        double remaining = Math.max(0.0, nextWave.startTimeSeconds - elapsedSeconds);
        if (waves.get(currentWaveIndex).allSpawned() && lastAliveCount == 0) {
            remaining = Math.min(remaining,
                    Math.max(0.0, EARLY_WAVE_BREATHER_SECONDS - clearBreatherElapsed));
        }
        return remaining;
    }

    public boolean isDemoBossTriggered() {
        return demoBossTriggered;
    }
}
