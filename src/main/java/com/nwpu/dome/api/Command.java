package com.nwpu.dome.api;

/**
 * 统一输入指令抽象（冻结契约）。
 * 键鼠输入、规则 AI 托管、回放文件及预留联机均产出 Command 喂给 60Hz 主机逻辑。
 */
public sealed interface Command {
    // ===== 下层近战先锋指令（GameMode.UPPER_ONLY 下自动忽略） =====
    record Move(int dir) implements Command {}
    record Jump() implements Command {}
    record Dash() implements Command {}
    record Attack() implements Command {}

    // ===== 上层拓荒指挥指令（单上层与双层模式通用） =====
    record DrawCard() implements Command {}
    record CastCard(int slotIndex, double targetX, double targetY, boolean enchantLower) implements Command {}
    record MergeCard(int fromSlot, int toSlot) implements Command {}
    record SelectBranch(int slotIndex, int branchIndex) implements Command {}
    record CastUltimate() implements Command {}
    record UseSuppressor() implements Command {}

    // ===== 全局控制指令 =====
    record ToggleAiAssist(boolean upperAi, boolean lowerAi) implements Command {}
}
