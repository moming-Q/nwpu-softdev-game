package com.nwpu.dome.api;

/**
 * 对局运行模式。
 * 支撑“先保单上层可玩，后叠双层动作，并预留 AI 托管/回放/联机”的渐进架构。
 */
public enum GameMode {
    /** 保底模式：仅上层策略战斗（下层不激活，所有机制自洽通关） */
    UPPER_ONLY,
    /** 完整默认模式：一人同控双层（键盘下层 + 鼠标打牌自动 20% 慢放） */
    DUAL_SYNC,
    /** 辅助模式：玩家控下层，规则 AI 托管上层 */
    AI_ASSIST_UPPER,
    /** 辅助模式：玩家控上层，规则 AI 托管下层 */
    AI_ASSIST_LOWER,
    /** 确定性回放模式：重演历史对局指令流 */
    REPLAY,
    /** 拓展预留：局域网双人非对称合作（架构预留，不占用核心工期） */
    LAN_COOP_RESERVED
}
