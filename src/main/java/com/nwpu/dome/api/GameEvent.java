package com.nwpu.dome.api;

/**
 * 模块间解耦通信事件（状态单主人原则：外部模块只发 Request，禁止直接改他人实体字段）。
 */
public sealed interface GameEvent {
    /** 请求对指定敌人造成伤害（由 M3 敌人系统唯一结算扣血与破绽翻倍） */
    record DamageRequest(int targetEnemyId, int baseAmount, Element element, boolean fromMelee) implements GameEvent {}

    /** 请求对指定范围敌人施加伤害与效果（供上层 AOE 卡牌与天穹大招使用） */
    record AreaEffectRequest(double centerX, double centerY, double radius, int baseAmount,
                             Element element, EcologyFaction faction, double statusSeconds) implements GameEvent {}

    /** 请求给指定敌人施加控制状态（减速/眩晕/击退/打断 Boss） */
    record StatusRequest(int targetEnemyId, Element element, double seconds) implements GameEvent {}

    /** 通知下层武器获得元素附魔（上层 -> 下层联动） */
    record WeaponEnchanted(Element element, EcologyFaction faction, double seconds) implements GameEvent {}

    /** 通知敌人被击杀（下层/上层击杀均产基础蓝尘，近战击杀享额外充能奖励） */
    record EnemyKilled(int enemyId, int enemyDefId, double x, double y,
                       int blueDustReward, int scoreReward, boolean byMelee) implements GameEvent {}

    /** 通知触发“破绽”双倍重击（上层控场 + 下层近战联动，供特效系统放顿帧震屏） */
    record BreakStrikeTriggered(int enemyId, double x, double y, int finalDamage) implements GameEvent {}

    /** 通知灰纹值变动（delta 可正可负，最终钳制在 0-100） */
    record AshMarkChanged(int oldValue, int newValue, EcologyFaction sourceFaction) implements GameEvent {}

    /** 通知前哨信标受损 */
    record BeaconDamaged(int amount, int remainingHp) implements GameEvent {}

    /** 通知波次变化或 Boss《潮喉》进入新阶段 */
    record WaveOrBossChanged(int waveSeq, String title, boolean bossPhaseChanged, int bossPhase) implements GameEvent {}

    /** 通知本局胜负结束（触发 M4 单事务结算写库与结算界面） */
    record MatchEnded(MatchResult result) implements GameEvent {}
}
