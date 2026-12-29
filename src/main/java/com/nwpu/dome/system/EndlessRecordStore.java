package com.nwpu.dome.system;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 无尽深渊（Endless）本地最高纪录持久化工具（不触碰 SQLite 外键与剧情统计表）。
 */
public final class EndlessRecordStore {

    private static final Logger LOGGER = Logger.getLogger(EndlessRecordStore.class.getName());
    private static final String KEY_BEST_WAVE = "endless.best_wave";
    private static final String KEY_BEST_SCORE = "endless.best_score";

    public record EndlessRecord(int bestWave, int bestScore) {
        public static final EndlessRecord EMPTY = new EndlessRecord(0, 0);
    }

    public record RecordUpdate(EndlessRecord record, boolean newBestWave, boolean newBestScore) {
        public boolean isNewRecord() {
            return newBestWave || newBestScore;
        }
    }

    private EndlessRecordStore() {
    }

    public static Path defaultPath() {
        Path home = Path.of(System.getProperty("user.home"), ".above-the-dome", "endless-record.properties");
        try {
            Files.createDirectories(home.getParent());
            return home;
        } catch (IOException ex) {
            return Path.of(System.getProperty("java.io.tmpdir"), "above-the-dome-playtest", "endless-record.properties");
        }
    }

    public static EndlessRecord loadDefault() {
        return load(defaultPath());
    }

    public static RecordUpdate recordDefaultRun(int waveReached, int score) {
        return recordRun(defaultPath(), waveReached, score);
    }

    public static EndlessRecord load(Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return EndlessRecord.EMPTY;
        }
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(path)) {
            props.load(in);
            int wave = parseNonNegative(props.getProperty(KEY_BEST_WAVE));
            int score = parseNonNegative(props.getProperty(KEY_BEST_SCORE));
            return new EndlessRecord(wave, score);
        } catch (IOException ex) {
            LOGGER.log(Level.FINE, "读取无尽深渊纪录失败，已回落空记录", ex);
            return EndlessRecord.EMPTY;
        }
    }

    public static RecordUpdate recordRun(Path path, int waveReached, int score) {
        int safeWave = Math.max(1, waveReached);
        int safeScore = Math.max(0, score);
        EndlessRecord current = load(path);
        boolean bestWaveUpdated = safeWave > current.bestWave();
        boolean bestScoreUpdated = safeScore > current.bestScore();
        EndlessRecord updated = new EndlessRecord(
                Math.max(current.bestWave(), safeWave),
                Math.max(current.bestScore(), safeScore)
        );
        if (path != null && (bestWaveUpdated || bestScoreUpdated || !Files.exists(path))) {
            Properties props = new Properties();
            props.setProperty(KEY_BEST_WAVE, Integer.toString(updated.bestWave()));
            props.setProperty(KEY_BEST_SCORE, Integer.toString(updated.bestScore()));
            try {
                if (path.getParent() != null) {
                    Files.createDirectories(path.getParent());
                }
                try (OutputStream out = Files.newOutputStream(path)) {
                    props.store(out, "Above The Dome - Endless Abyss Best Record");
                }
            } catch (IOException ex) {
                LOGGER.log(Level.FINE, "写入无尽深渊纪录失败: " + path, ex);
            }
        }
        return new RecordUpdate(updated, bestWaveUpdated, bestScoreUpdated);
    }

    private static int parseNonNegative(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(raw.trim()));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }
}
