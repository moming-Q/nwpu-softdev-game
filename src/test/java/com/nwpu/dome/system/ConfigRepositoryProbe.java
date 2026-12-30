package com.nwpu.dome.system;

import com.nwpu.dome.api.ConfigRepository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ConfigRepositoryProbe {

    private ConfigRepositoryProbe() {
    }

    static void assertLevelWaves(ConfigRepository repository) {
        assertEquals(5, repository.loadLevels().getFirst().waves().size());
        assertEquals(16, repository.loadLevels().stream().mapToInt(level -> level.waves().size()).sum());
        assertTrue(repository.loadLevels().stream().allMatch(level ->
                level.waves().size() >= 5 && level.waves().size() <= 6));
        assertTrue(repository.loadLevels().get(2).waves().getLast().enemies()
                .stream().anyMatch(enemy -> enemy.enemyId() == 5));
    }
}
