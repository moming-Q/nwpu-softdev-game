
package com.nwpu.dome.combat;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class EnemyCombatSystemTest {

    private SimpleEventBus eventBus;
    private InMemoryConfigRepository configRepository;
    private EnemyCombatSystem combatSystem;

    @BeforeEach
    void setUp() {
        eventBus = new SimpleEventBus();
        configRepository = new InMemoryConfigRepository();
        combatSystem = new EnemyCombatSystem(eventBus, configRepository);
    }

    @Test
    void shouldLoadAllFiveEnemyDefinitions() {
        int[] definitionIds = {1, 2, 3, 4, 5};

        for (int definitionId : definitionIds) {
            EnemyEntity enemy = combatSystem.spawnEnemy(
                    definitionId, 100.0, 100.0, 20.0
            );

            assertNotNull(enemy);
            assertEquals(definitionId, enemy.getEnemyDefId());
        }

        assertEquals(5, combatSystem.getAliveEnemyCount());
    }

    @Test
    void shouldCreateEnemyWithUniqueInstanceIds() {
        EnemyEntity first = combatSystem.spawnEnemy(
                1, 100.0, 100.0, 18.0
        );

        EnemyEntity second = combatSystem.spawnEnemy(
                1, 200.0, 200.0, 18.0
        );

        assertNotEquals(first.getId(), second.getId());
        assertEquals(60, first.getHp());
        assertEquals(60, first.getMaxHp());
        assertEquals(2, second.getId());
        assertEquals(2, combatSystem.size());
    }

    @Test
    void shouldRejectUnknownEnemyDefinition() {
        assertThrows(
                IllegalArgumentException.class,
                () -> combatSystem.spawnEnemy(
                        999, 100.0, 100.0, 20.0
                )
        );

        assertEquals(0, combatSystem.size());
    }

    @Test
    void shouldRejectInvalidRadius() {
        assertThrows(
                IllegalArgumentException.class,
                () -> combatSystem.spawnEnemy(
                        1, 100.0, 100.0, -1.0
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> combatSystem.spawnEnemy(
                        1, 100.0, 100.0, Double.NaN
                )
        );

        assertEquals(0, combatSystem.size());
    }

    @Test
    void shouldRejectDuplicateEnemyDefinitionIds() {
        ConfigRepository duplicateRepository =
                new ConfigRepository() {

                    private final ConfigRepository delegate =
                            new InMemoryConfigRepository();

                    @Override
                    public List<EnemyDef> loadEnemies() {
                        EnemyDef definition =
                                delegate.loadEnemies().get(0);

                        return List.of(definition, definition);
                    }

                    @Override
                    public List<CardDef> loadCards() {
                        return delegate.loadCards();
                    }

                    @Override
                    public List<CardRecipe> loadRecipes() {
                        return delegate.loadRecipes();
                    }

                    @Override
                    public List<WeaponDef> loadWeapons() {
                        return delegate.loadWeapons();
                    }

                    @Override
                    public List<LevelDef> loadLevels() {
                        return delegate.loadLevels();
                    }

                    @Override
                    public String getConfigValue(
                            String key,
                            String defaultValue
                    ) {
                        return delegate.getConfigValue(key, defaultValue);
                    }
                };

        assertThrows(
                IllegalArgumentException.class,
                () -> new EnemyCombatSystem(
                        new SimpleEventBus(),
                        duplicateRepository
                )
        );
    }

    @Test
    void shouldApplySlowAndStunStatusEvents() {
        EnemyEntity enemy = combatSystem.spawnEnemy(
                1, 100.0, 100.0, 18.0
        );

        eventBus.publish(new GameEvent.StatusRequest(
                enemy.getId(),
                Element.SPORE_SLOW,
                2.5
        ));

        assertTrue(enemy.isSlowed());
        assertEquals(2.5, enemy.getSlowRemaining(), 1e-9);

        eventBus.publish(new GameEvent.StatusRequest(
                enemy.getId(),
                Element.SONIC_STUN,
                1.5
        ));

        assertTrue(enemy.isStunned());
        assertEquals(1.5, enemy.getStunRemaining(), 1e-9);

        combatSystem.update(0.5, null);

        assertEquals(2.0, enemy.getSlowRemaining(), 1e-9);
        assertEquals(1.0, enemy.getStunRemaining(), 1e-9);
    }

    @Test
    void shouldBreakRustDogArmorWithPurifyHeat() {
        EnemyEntity rustDog = combatSystem.spawnEnemy(
                4, 100.0, 100.0, 25.0
        );

        assertTrue(rustDog.isShielded());
        assertEquals(EnemyState.SHIELDED, rustDog.getState());

        eventBus.publish(new GameEvent.StatusRequest(
                rustDog.getId(),
                Element.PURIFY_HEAT,
                2.0
        ));

        assertFalse(rustDog.isShielded());
        assertEquals(EnemyState.ARMOR_BROKEN, rustDog.getState());
    }

    @Test
    void shouldKnockDownFlashMothAndRestoreFlightAfterThreeSeconds() {
        EnemyEntity flashMoth = combatSystem.spawnEnemy(
                2, 100.0, 100.0, 20.0
        );

        assertTrue(flashMoth.isAirborne());

        eventBus.publish(new GameEvent.StatusRequest(
                flashMoth.getId(),
                Element.GALE_KNOCKBACK,
                1.0
        ));

        assertFalse(flashMoth.isAirborne());
        assertEquals(EnemyState.GROUNDED, flashMoth.getState());

        combatSystem.update(2.9, null);

        assertFalse(flashMoth.isAirborne());
        assertEquals(EnemyState.GROUNDED, flashMoth.getState());

        combatSystem.update(0.1, null);

        assertTrue(flashMoth.isAirborne());
        assertEquals(EnemyState.AIRBORNE, flashMoth.getState());
    }

    @Test
    void shouldIgnoreStatusEventsForMissingOrDeadEnemies() {
        eventBus.publish(new GameEvent.StatusRequest(
                999,
                Element.SONIC_STUN,
                2.0
        ));

        EnemyEntity enemy = combatSystem.spawnEnemy(
                1, 100.0, 100.0, 18.0
        );

        enemy.takeDamage(enemy.getMaxHp());

        assertFalse(enemy.isAlive());

        assertDoesNotThrow(() -> eventBus.publish(
                new GameEvent.StatusRequest(
                        enemy.getId(),
                        Element.SONIC_STUN,
                        2.0
                )
        ));

        assertFalse(enemy.isStunned());
    }

    @Test
    void shouldQueryEnemiesInsideSpatialRange() {
        EnemyEntity nearby = combatSystem.spawnEnemy(
                1, 100.0, 100.0, 18.0
        );

        combatSystem.spawnEnemy(
                3, 500.0, 500.0, 20.0
        );

        List<EnemyEntity> result = combatSystem.queryEnemies(
                100.0, 100.0, 50.0
        );

        assertEquals(1, result.size());
        assertEquals(nearby.getId(), result.get(0).getId());
    }

    @Test
    void shouldIncludeEntitiesWhoseCollisionRadiusIntersectsQuery() {
        EnemyEntity enemy = combatSystem.spawnEnemy(
                1, 100.0, 0.0, 10.0
        );

        List<EnemyEntity> result = combatSystem.queryEnemies(
                0.0, 0.0, 90.0
        );

        assertEquals(1, result.size());
        assertEquals(enemy.getId(), result.get(0).getId());
    }

    @Test
    void shouldFilterDeadEnemiesFromSpatialQuery() {
        EnemyEntity enemy = combatSystem.spawnEnemy(
                1, 100.0, 100.0, 18.0
        );

        enemy.takeDamage(enemy.getMaxHp());

        combatSystem.update(0.0, null);

        assertTrue(combatSystem.queryEnemies(
                100.0, 100.0, 50.0
        ).isEmpty());
    }

    @Test
    void shouldReturnSameQueryResultsWithSpatialHashEnabledOrDisabled() {
        combatSystem.spawnEnemy(1, 100.0, 100.0, 18.0);
        combatSystem.spawnEnemy(2, 130.0, 100.0, 20.0);
        combatSystem.spawnEnemy(3, 500.0, 500.0, 25.0);
        combatSystem.spawnEnemy(4, 150.0, 120.0, 25.0);

        Set<Integer> enabledResults = new HashSet<>();

        for (EnemyEntity enemy : combatSystem.queryEnemies(
                100.0, 100.0, 80.0
        )) {
            enabledResults.add(enemy.getId());
        }

        combatSystem.setSpatialHashEnabled(false);

        assertFalse(combatSystem.isSpatialHashEnabled());

        Set<Integer> disabledResults = new HashSet<>();

        for (EnemyEntity enemy : combatSystem.queryEnemies(
                100.0, 100.0, 80.0
        )) {
            disabledResults.add(enemy.getId());
        }

        assertEquals(enabledResults, disabledResults);

        combatSystem.setSpatialHashEnabled(true);

        assertTrue(combatSystem.isSpatialHashEnabled());

        Set<Integer> restoredResults = new HashSet<>();

        for (EnemyEntity enemy : combatSystem.queryEnemies(
                100.0, 100.0, 80.0
        )) {
            restoredResults.add(enemy.getId());
        }

        assertEquals(enabledResults, restoredResults);
    }

    @Test
    void shouldReturnImmutableEnemySnapshots() {
        combatSystem.spawnEnemy(1, 100.0, 100.0, 18.0);
        combatSystem.spawnEnemy(2, 200.0, 200.0, 20.0);

        var snapshots = combatSystem.snapshotEnemies();

        assertEquals(2, snapshots.size());

        assertThrows(
                UnsupportedOperationException.class,
                snapshots::clear
        );
    }

    @Test
    void shouldExcludeDeadEnemiesFromSnapshots() {
        EnemyEntity enemy = combatSystem.spawnEnemy(
                1, 100.0, 100.0, 18.0
        );

        enemy.takeDamage(enemy.getMaxHp());

        List<?> snapshots = combatSystem.snapshotEnemies();

        assertTrue(snapshots.isEmpty());
    }

    @Test
    void shouldRemoveEnemyAndItsSpatialRecord() {
        EnemyEntity enemy = combatSystem.spawnEnemy(
                1, 100.0, 100.0, 18.0
        );

        assertTrue(combatSystem.removeEnemy(enemy.getId()));
        assertNull(combatSystem.getEnemy(enemy.getId()));
        assertEquals(0, combatSystem.size());
        assertEquals(0, combatSystem.getAliveEnemyCount());

        assertTrue(combatSystem.queryEnemies(
                100.0, 100.0, 50.0
        ).isEmpty());

        assertFalse(combatSystem.removeEnemy(enemy.getId()));
    }

    @Test
    void shouldRejectInvalidUpdateDelta() {
        assertThrows(
                IllegalArgumentException.class,
                () -> combatSystem.update(-1.0, null)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> combatSystem.update(Double.NaN, null)
        );
    }

    @Test
    void shouldRejectInvalidQueryArguments() {
        assertThrows(
                IllegalArgumentException.class,
                () -> combatSystem.queryEnemies(
                        Double.NaN, 0.0, 10.0
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> combatSystem.queryEnemies(
                        0.0, 0.0, -1.0
                )
        );
    }
    
    @Test
    void shouldApplyNormalDamageRequest() {
        EnemyEntity enemy = combatSystem.spawnEnemy(
                1, 100.0, 100.0, 18.0
        );

        eventBus.publish(new GameEvent.DamageRequest(
                enemy.getId(),
                15,
                Element.PURIFY_HEAT,
                false
        ));

        assertEquals(45, enemy.getHp());
        assertTrue(enemy.isAlive());
    }

    @Test
    void shouldDoubleMeleeDamageAgainstControlledEnemy() {
        EnemyEntity enemy = combatSystem.spawnEnemy(
                1, 100.0, 100.0, 18.0
        );

        eventBus.publish(new GameEvent.StatusRequest(
                enemy.getId(),
                Element.SONIC_STUN,
                2.0
        ));

        List<GameEvent.BreakStrikeTriggered> breakStrikes =
                new java.util.ArrayList<>();

        eventBus.subscribe(
                GameEvent.BreakStrikeTriggered.class,
                breakStrikes::add
        );

        eventBus.publish(new GameEvent.DamageRequest(
                enemy.getId(),
                10,
                Element.PURIFY_HEAT,
                true
        ));

        assertEquals(40, enemy.getHp());
        assertEquals(1, breakStrikes.size());
        assertEquals(enemy.getId(), breakStrikes.get(0).enemyId());
        assertEquals(20, breakStrikes.get(0).finalDamage());
    }

    @Test
    void shouldBreakRustDogShieldOnMeleeHit() {
        EnemyEntity rustDog = combatSystem.spawnEnemy(
                4, 100.0, 100.0, 25.0
        );

        assertTrue(rustDog.isShielded());
        int initialHp = rustDog.getHp();

        eventBus.publish(new GameEvent.DamageRequest(
                rustDog.getId(),
                10,
                Element.PURIFY_HEAT,
                true
        ));

        assertFalse(rustDog.isShielded());
        assertEquals(initialHp - 10, rustDog.getHp());
        assertEquals(EnemyState.ARMOR_BROKEN, rustDog.getState());
    }

    @Test
    void shouldDamageOnlyEnemiesInsideAreaEffect() {
        EnemyEntity inside = combatSystem.spawnEnemy(
                1, 100.0, 100.0, 10.0
        );

        EnemyEntity outside = combatSystem.spawnEnemy(
                1, 300.0, 300.0, 10.0
        );

        eventBus.publish(new GameEvent.AreaEffectRequest(
                100.0,
                100.0,
                30.0,
                12,
                Element.SPORE_SLOW,
                EcologyFaction.NEUTRAL,
                2.0
        ));

        assertEquals(48, inside.getHp());
        assertTrue(inside.isSlowed());

        assertEquals(60, outside.getHp());
        assertFalse(outside.isSlowed());
    }

    @Test
    void shouldPublishEnemyKilledOnlyOnce() {
        EnemyEntity enemy = combatSystem.spawnEnemy(
                1, 100.0, 100.0, 18.0
        );

        List<GameEvent.EnemyKilled> killedEvents =
                new java.util.ArrayList<>();

        eventBus.subscribe(
                GameEvent.EnemyKilled.class,
                killedEvents::add
        );

        eventBus.publish(new GameEvent.DamageRequest(
                enemy.getId(),
                60,
                Element.PURIFY_HEAT,
                false
        ));

        eventBus.publish(new GameEvent.DamageRequest(
                enemy.getId(),
                60,
                Element.PURIFY_HEAT,
                false
        ));

        assertFalse(enemy.isAlive());
        assertEquals(1, killedEvents.size());
        assertEquals(enemy.getId(), killedEvents.get(0).enemyId());
        assertEquals(4, killedEvents.get(0).blueDustReward());
        assertEquals(100, killedEvents.get(0).scoreReward());
    }
}
