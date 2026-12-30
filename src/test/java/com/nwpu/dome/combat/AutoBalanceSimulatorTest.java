package com.nwpu.dome.combat;

import com.nwpu.dome.engine.InMemoryConfigRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AutoBalanceSimulatorTest {

    @TempDir
    Path tempDir;

    @Test
    void sameSeedAndStrategyShouldProduceSameBattleResult() {
        AutoBalanceSimulator simulator = new AutoBalanceSimulator(new InMemoryConfigRepository(), 60 * 60 * 4);

        AutoBalanceSimulator.SimulationResult first = simulator.runOne(
                1, 1, AutoBalanceSimulator.Strategy.UPPER_RULE_AI, 20261230L);
        AutoBalanceSimulator.SimulationResult second = simulator.runOne(
                1, 1, AutoBalanceSimulator.Strategy.UPPER_RULE_AI, 20261230L);

        assertEquals(first.victory(), second.victory());
        assertEquals(first.timedOut(), second.timedOut());
        assertEquals(first.ticks(), second.ticks());
        assertEquals(first.killedEnemies(), second.killedEnemies());
        assertEquals(first.beaconRemainingHp(), second.beaconRemainingHp());
        assertEquals(first.bossInterrupts(), second.bossInterrupts());
        assertEquals(first.score(), second.score());
    }

    @Test
    void batchShouldContainEveryRunAndCorrectAggregateCounts() {
        AutoBalanceSimulator simulator = new AutoBalanceSimulator(new InMemoryConfigRepository(), 120);
        AutoBalanceSimulator.BatchResult batch = simulator.runBatch(
                1, AutoBalanceSimulator.Strategy.UPPER_RULE_AI, 3, 100L);

        assertEquals(3, batch.games());
        assertEquals(3, batch.details().size());
        assertEquals(3, batch.victories() + batch.defeats() + batch.timeouts());
        assertTrue(batch.winRate() >= 0.0 && batch.winRate() <= 1.0);
        assertTrue(batch.averageBeaconHp() >= 0.0);
    }

    @Test
    void shouldExportPerGameCsvWithSeedAndOutcome() throws Exception {
        AutoBalanceSimulator simulator = new AutoBalanceSimulator(new InMemoryConfigRepository(), 120);
        AutoBalanceSimulator.BatchResult batch = simulator.runBatch(
                1, AutoBalanceSimulator.Strategy.UPPER_RULE_AI, 2, 500L);
        Path csv = tempDir.resolve("nested").resolve("runs.csv");

        AutoBalanceSimulator.writeCsv(csv, batch.details());

        assertTrue(Files.exists(csv));
        List<String> lines = Files.readAllLines(csv);
        assertEquals(3, lines.size());
        assertTrue(lines.getFirst().contains("simulationId,seed,levelId,strategy"));
        assertTrue(lines.get(1).startsWith("1,500,1,UPPER_RULE_AI,"));
        assertTrue(lines.get(2).startsWith("2,501,1,UPPER_RULE_AI,"));
    }

    @Test
    void shouldRejectInvalidBatchSizeAndTickLimit() {
        assertThrows(IllegalArgumentException.class,
                () -> new AutoBalanceSimulator(new InMemoryConfigRepository(), 0));
        AutoBalanceSimulator simulator = new AutoBalanceSimulator(new InMemoryConfigRepository());
        assertThrows(IllegalArgumentException.class,
                () -> simulator.runBatch(1, AutoBalanceSimulator.Strategy.UPPER_RULE_AI, 0, 1L));
    }
}
