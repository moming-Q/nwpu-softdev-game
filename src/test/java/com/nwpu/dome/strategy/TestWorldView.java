package com.nwpu.dome.strategy;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.PlayerView;
import com.nwpu.dome.api.WorldView;

import java.util.List;

/**
 * M2 单测使用的可配置 {@link WorldView} 实现。字段包内可见，方便测试直接摆场景。
 */
final class TestWorldView implements WorldView {

    List<EnemyView> enemies = List.of();
    PlayerView lower = PlayerView.inactive();
    List<CardView> handCards = List.of();
    GameMode mode = GameMode.UPPER_ONLY;
    int blueDust = 36;
    int nextDrawCost = 10;
    int beaconHp = 100;
    int beaconMaxHp = 100;
    int ashMark = 35;
    int ultimatePoints = 0;
    int suppressorCount = 2;
    int currentWave = 1;
    int totalWaves = 3;
    long tick = 0;

    @Override
    public List<EnemyView> enemies() {
        return enemies;
    }

    @Override
    public PlayerView lower() {
        return lower;
    }

    @Override
    public List<CardView> handCards() {
        return handCards;
    }

    @Override
    public GameMode mode() {
        return mode;
    }

    @Override
    public int blueDust() {
        return blueDust;
    }

    @Override
    public int nextDrawCost() {
        return nextDrawCost;
    }

    @Override
    public int beaconHp() {
        return beaconHp;
    }

    @Override
    public int beaconMaxHp() {
        return beaconMaxHp;
    }

    @Override
    public int ashMark() {
        return ashMark;
    }

    @Override
    public int ultimatePoints() {
        return ultimatePoints;
    }

    @Override
    public int suppressorCount() {
        return suppressorCount;
    }

    @Override
    public int currentWave() {
        return currentWave;
    }

    @Override
    public int totalWaves() {
        return totalWaves;
    }

    @Override
    public long tick() {
        return tick;
    }
}
