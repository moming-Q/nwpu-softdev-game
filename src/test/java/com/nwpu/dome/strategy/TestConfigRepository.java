package com.nwpu.dome.strategy;

import com.nwpu.dome.api.ConfigRepository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M2 单测使用的轻量配置仓库，可按测试场景自由组合卡牌、配方与配置项。
 */
final class TestConfigRepository implements ConfigRepository {

    private List<EnemyDef> enemies = List.of();
    private List<CardDef> cards = List.of();
    private List<CardRecipe> recipes = List.of();
    private List<WeaponDef> weapons = List.of();
    private List<LevelDef> levels = List.of();
    private final Map<String, String> values = new LinkedHashMap<>();

    TestConfigRepository cards(CardDef... defs) {
        this.cards = List.of(defs);
        return this;
    }

    TestConfigRepository recipes(CardRecipe... defs) {
        this.recipes = List.of(defs);
        return this;
    }

    TestConfigRepository enemies(EnemyDef... defs) {
        this.enemies = List.of(defs);
        return this;
    }

    TestConfigRepository weapons(WeaponDef... defs) {
        this.weapons = List.of(defs);
        return this;
    }

    TestConfigRepository levels(LevelDef... defs) {
        this.levels = List.of(defs);
        return this;
    }

    TestConfigRepository value(String key, Object value) {
        this.values.put(key, String.valueOf(value));
        return this;
    }

    @Override
    public List<EnemyDef> loadEnemies() {
        return enemies;
    }

    @Override
    public List<CardDef> loadCards() {
        return cards;
    }

    @Override
    public List<CardRecipe> loadRecipes() {
        return recipes;
    }

    @Override
    public List<WeaponDef> loadWeapons() {
        return weapons;
    }

    @Override
    public List<LevelDef> loadLevels() {
        return levels;
    }

    @Override
    public String getConfigValue(String key, String defaultValue) {
        return values.getOrDefault(key, defaultValue);
    }
}
