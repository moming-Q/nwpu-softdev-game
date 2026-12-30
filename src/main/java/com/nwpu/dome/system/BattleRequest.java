package com.nwpu.dome.system;

import com.nwpu.dome.api.GameMode;

/**
 * 关卡选择页传给战斗启动桥的参数。
 */
public record BattleRequest(int levelId, GameMode mode, boolean endless) {
    public BattleRequest(int levelId, GameMode mode) {
        this(levelId, mode, false);
    }
}
