package com.nwpu.dome.system;

import com.nwpu.dome.api.ConfigRepository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ConfigRepositoryProbe {

    private ConfigRepositoryProbe() {
    }

    static void assertLevelWaves(ConfigRepository repository) {
        assertEquals(3, repository.loadLevels().getFirst().waves().size());
        assertEquals(9, repository.loadLevels().stream().mapToInt(level -> level.waves().size()).sum());
        assertTrue(repository.loadLevels().get(2).waves().get(2).enemies()
                .stream().anyMatch(enemy -> enemy.enemyId() == 5));
    }
}
