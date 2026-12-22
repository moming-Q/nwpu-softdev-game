package com.nwpu.dome.api;

import java.util.List;

/**
 * 战场全局只读快照视图（由 M1 汇总提供给 M2/M3/AI/渲染/HUD 读取）。
 */
public interface WorldView {

    List<EnemyView> enemies();

    PlayerView lower();

    List<CardView> handCards();

    GameMode mode();

    /** 局内抽卡与放大招核心资源：蓝尘 */
    int blueDust();

    /** 下一张抽卡所需蓝尘费用：Cost(n) = 10 + 2n */
    int nextDrawCost();

    /** 前哨信标当前/最大血量 */
    int beaconHp();

    int beaconMaxHp();

    /** 灰纹值（0-100），白垩净化降低，苔庭共生提升 */
    int ashMark();

    /** 共鸣大招充能点数（达到 5 且蓝尘 >= 30 可释放） */
    int ultimatePoints();

    /** 剩余抑制剂数量 */
    int suppressorCount();

    int currentWave();

    int totalWaves();

    long tick();
}
