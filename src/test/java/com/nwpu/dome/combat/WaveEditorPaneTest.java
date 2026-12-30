package com.nwpu.dome.system;

import com.nwpu.dome.api.ConfigRepository.LevelDef;
import com.nwpu.dome.api.ConfigRepository.WaveDef;
import com.nwpu.dome.api.ConfigRepository.WaveEnemyDef;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class WaveEditorPaneTest {
    @TempDir Path tempDir;

    private WaveDef validWave() {
        return new WaveDef(1, 1, 1, 2.0, List.of(new WaveEnemyDef(1, 6, 1.5)));
    }

    @Test void acceptsValidWaveConfiguration() {
        assertDoesNotThrow(() -> WaveEditorPane.validateWaves(List.of(validWave()), Set.of(1, 2, 3, 4, 5)));
    }

    @Test void rejectsDuplicateWaveSequence() {
        WaveDef a = validWave();
        WaveDef b = new WaveDef(2, 1, 1, 5.0, List.of(new WaveEnemyDef(2, 2, 1.0)));
        assertThrows(IllegalArgumentException.class, () -> WaveEditorPane.validateWaves(List.of(a, b), Set.of(1, 2)));
    }

    @Test void rejectsUnknownEnemyId() {
        WaveDef wave = new WaveDef(1, 1, 1, 0, List.of(new WaveEnemyDef(99, 1, 0)));
        assertThrows(IllegalArgumentException.class, () -> WaveEditorPane.validateWaves(List.of(wave), Set.of(1, 2, 3)));
    }

    @Test void rejectsNegativeSpawnInterval() {
        WaveDef wave = new WaveDef(1, 1, 1, 0, List.of(new WaveEnemyDef(1, 1, -0.1)));
        assertThrows(IllegalArgumentException.class, () -> WaveEditorPane.validateWaves(List.of(wave), Set.of(1)));
    }

    @Test void exportsOneCsvRowPerEnemyGroup() throws Exception {
        LevelDef level = new LevelDef(1, "第一关,灰井", "第一章", 100, 30, List.of(validWave()));
        Path output = tempDir.resolve("waves.csv");
        WaveEditorPane.writeCsv(level, List.of(validWave()), output);
        List<String> lines = Files.readAllLines(output);
        assertEquals(2, lines.size());
        assertTrue(lines.get(1).contains("\"第一关,灰井\""));
        assertTrue(lines.get(1).endsWith(",1,6,1.500"));
    }
}
