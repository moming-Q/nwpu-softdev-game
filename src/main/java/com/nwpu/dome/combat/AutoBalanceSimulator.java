package com.nwpu.dome.combat;

import com.nwpu.dome.api.CommandSource;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.engine.BattleSession;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.FixedSonicSkill;
import com.nwpu.dome.engine.FixedStepLoop;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.strategy.RuleBasedAiCommandSource;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * M3 无头自动平衡模拟器。
 *
 * <p>直接复用正式战斗管线 {@link CombatArenaSystem}、{@link BattleSession} 和规则 AI，
 * 不创建 JavaFX Canvas、不启动 AnimationTimer。每局使用独立事件总线、世界快照和固定随机种子，
 * 因而可重复运行并导出逐局 CSV。</p>
 *
 * <p>注意：该模拟器输出的是本类指定策略下的新模拟结果，不会自动复现项目历史 CSV 中
 * 未公开的策略实现。比较历史数据时必须先确认策略定义一致。</p>
 */
public final class AutoBalanceSimulator {

    public static final int DEFAULT_GAMES = 1_000;
    public static final int DEFAULT_MAX_TICKS = 60 * 60 * 10;

    public enum Strategy {
        UPPER_RULE_AI(false, false, false),
        UPPER_RULE_AI_WITH_FIXED_SONIC(true, false, false),
        DUAL_RULE_AI_WITH_FIXED_SONIC(true, true, true);

        private final boolean fixedSonic;
        private final boolean lowerAi;
        private final boolean dualMode;

        Strategy(boolean fixedSonic, boolean lowerAi, boolean dualMode) {
            this.fixedSonic = fixedSonic;
            this.lowerAi = lowerAi;
            this.dualMode = dualMode;
        }
    }

    public record SimulationResult(
            int simulationId,
            long seed,
            int levelId,
            Strategy strategy,
            boolean victory,
            boolean timedOut,
            int ticks,
            double durationSeconds,
            int killedEnemies,
            int beaconRemainingHp,
            int bossInterrupts,
            int score
    ) { }

    public record BatchResult(
            int games,
            int victories,
            int defeats,
            int timeouts,
            double winRate,
            double averageDurationSeconds,
            double averageBeaconHp,
            double averageBossInterrupts,
            List<SimulationResult> details
    ) {
        public BatchResult {
            details = List.copyOf(details);
        }
    }

    private final ConfigRepository config;
    private final int maxTicks;

    public AutoBalanceSimulator(ConfigRepository config) {
        this(config, DEFAULT_MAX_TICKS);
    }

    public AutoBalanceSimulator(ConfigRepository config, int maxTicks) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        if (maxTicks <= 0) {
            throw new IllegalArgumentException("maxTicks must be positive");
        }
        this.maxTicks = maxTicks;
    }

    public SimulationResult runOne(int simulationId, int levelId, Strategy strategy, long seed) {
        if (simulationId <= 0) throw new IllegalArgumentException("simulationId must be positive");
        if (levelId <= 0) throw new IllegalArgumentException("levelId must be positive");
        Objects.requireNonNull(strategy, "strategy must not be null");

        SimpleEventBus bus = new SimpleEventBus();
        GameMode mode = strategy.dualMode ? GameMode.DUAL_SYNC : GameMode.UPPER_ONLY;
        CombatArenaSystem arena = new CombatArenaSystem(bus, config, levelId, mode, seed);
        arena.enableEnhancedCombatMode();

        BattleWorld world = new BattleWorld(config, bus, levelId, mode);
        world.bindEnemies(arena::snapshotEnemies);
        world.bindLowerPlayer(arena::snapshotLowerPlayer);
        world.bindBeaconHp(arena::getBeaconHp);
        world.bindCurrentWave(arena::getCurrentWave);

        CommandSource ai = new RuleBasedAiCommandSource(config, true, strategy.lowerAi);
        BattleSession session = new BattleSession(
                levelId, seed, mode, false, config, bus, world, List.of(arena), ai
        );
        FixedSonicSkill sonic = strategy.fixedSonic ? new FixedSonicSkill(config) : null;

        int ticks = 0;
        while (ticks < maxTicks && !arena.isVictory() && !arena.isDefeated()) {
            if (sonic != null) {
                sonic.update(FixedStepLoop.FIXED_DT);
                if (arena.isBossCharging()) {
                    sonic.trigger(bus, world);
                }
            }
            session.stepOnce();
            ticks++;
        }

        boolean victory = arena.isVictory();
        boolean defeated = arena.isDefeated();
        return new SimulationResult(
                simulationId,
                seed,
                levelId,
                strategy,
                victory,
                !victory && !defeated,
                ticks,
                ticks * FixedStepLoop.FIXED_DT,
                arena.getTotalKillCount(),
                arena.getBeaconHp(),
                arena.getBossController().getInterruptCount(),
                arena.getTotalScore()
        );
    }

    public BatchResult runBatch(int levelId, Strategy strategy, int games, long baseSeed) {
        if (games <= 0) throw new IllegalArgumentException("games must be positive");
        Objects.requireNonNull(strategy, "strategy must not be null");

        List<SimulationResult> details = new ArrayList<>(games);
        int wins = 0;
        int losses = 0;
        int timeouts = 0;
        long totalTicks = 0L;
        long totalBeaconHp = 0L;
        long totalInterrupts = 0L;

        for (int i = 0; i < games; i++) {
            long seed = baseSeed + i;
            SimulationResult result = runOne(i + 1, levelId, strategy, seed);
            details.add(result);
            if (result.victory()) wins++;
            else if (result.timedOut()) timeouts++;
            else losses++;
            totalTicks += result.ticks();
            totalBeaconHp += result.beaconRemainingHp();
            totalInterrupts += result.bossInterrupts();
        }

        return new BatchResult(
                games,
                wins,
                losses,
                timeouts,
                (double) wins / games,
                totalTicks * FixedStepLoop.FIXED_DT / games,
                (double) totalBeaconHp / games,
                (double) totalInterrupts / games,
                details
        );
    }

    /** 导出逐局明细；父目录不存在时自动创建。 */
    public static void writeCsv(Path output, List<SimulationResult> results) throws IOException {
        Objects.requireNonNull(output, "output must not be null");
        Objects.requireNonNull(results, "results must not be null");
        Path parent = output.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);

        try (BufferedWriter writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8)) {
            writer.write("simulationId,seed,levelId,strategy,victory,timedOut,ticks,durationSeconds,defeatedEnemies,beaconRemainingHp,bossInterrupts,score");
            writer.newLine();
            for (SimulationResult r : results) {
                writer.write(String.format(Locale.ROOT,
                        "%d,%d,%d,%s,%s,%s,%d,%.4f,%d,%d,%d,%d",
                        r.simulationId(), r.seed(), r.levelId(), r.strategy(), r.victory(), r.timedOut(),
                        r.ticks(), r.durationSeconds(), r.killedEnemies(), r.beaconRemainingHp(),
                        r.bossInterrupts(), r.score()));
                writer.newLine();
            }
        }
    }

    /** 命令行：levelId games baseSeed strategy output.csv */
    public static void main(String[] args) throws IOException {
        int levelId = args.length > 0 ? Integer.parseInt(args[0]) : 3;
        int games = args.length > 1 ? Integer.parseInt(args[1]) : DEFAULT_GAMES;
        long seed = args.length > 2 ? Long.parseLong(args[2]) : 20261230L;
        Strategy strategy = args.length > 3 ? Strategy.valueOf(args[3])
                : Strategy.UPPER_RULE_AI_WITH_FIXED_SONIC;
        Path output = Path.of(args.length > 4 ? args[4] : "target/m3-simulation.csv");

        AutoBalanceSimulator simulator = new AutoBalanceSimulator(new InMemoryConfigRepository());
        BatchResult batch = simulator.runBatch(levelId, strategy, games, seed);
        writeCsv(output, batch.details());
        System.out.printf(Locale.ROOT,
                "M3 simulation complete: level=%d strategy=%s games=%d wins=%d losses=%d timeouts=%d winRate=%.2f%% avgDuration=%.2fs avgBeaconHp=%.2f avgBossInterrupts=%.2f%nCSV=%s%n",
                levelId, strategy, batch.games(), batch.victories(), batch.defeats(), batch.timeouts(),
                batch.winRate() * 100.0, batch.averageDurationSeconds(), batch.averageBeaconHp(),
                batch.averageBossInterrupts(), output.toAbsolutePath());
    }
}

