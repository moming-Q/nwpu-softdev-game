package com.nwpu.dome.api;

/**
 * 上层手牌槽位只读快照（供 HUD 渲染、规则 AI 决策和回放验证使用）。
 */
public record CardView(
        int slotIndex,
        int cardDefId,
        String name,
        Element element,
        EcologyFaction faction,
        int level,
        int rarity,
        boolean awaitingBranchChoice
) {
}
