package com.nwpu.dome.combat;

import com.nwpu.dome.api.*;
import com.nwpu.dome.engine.*;
import com.nwpu.dome.strategy.UpperStrategySystem;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CombatArenaSystemIntegrationTest {

    private static final double DT = FixedStepLoop.FIXED_DT;

    private record ArenaHarness(
            SimpleEventBus bus,
            InMemoryConfigRepository config,
            CombatArenaSystem arena,
            BattleWorld world,
            LocalInputCommandSource input,
            BattleSession session
    ) {
    }

    private static ArenaHarness createHarness(int levelId, GameMode mode, long seed) {
        SimpleEventBus bus = new SimpleEventBus();
        InMemoryConfigRepository config = new InMemoryConfigRepository();
        CombatArenaSystem arena = new CombatArenaSystem(bus, config, levelId, mode, seed);
        BattleWorld world = new BattleWorld(config, bus, levelId, mode);
        world.bindEnemies(arena::snapshotEnemies);
        world.bindLowerPlayer(arena::snapshotLowerPlayer);
        world.bindBeaconHp(arena::getBeaconHp);
        world.bindCurrentWave(arena::getCurrentWave);
        LocalInputCommandSource input = new LocalInputCommandSource();
        BattleSession session = new BattleSession(
                levelId, seed, mode, false, config, bus, world, List.of(arena), input
        );
        return new ArenaHarness(bus, config, arena, world, input, session);
    }

    @Test
    void clearingAllWavesShouldTriggerNaturalVictoryWithEndingBranch() {
        ArenaHarness h = createHarness(1, GameMode.UPPER_ONLY, 20261225L);
        List<GameEvent.MatchEnded> ended = new ArrayList<>();
        h.bus().subscribe(GameEvent.MatchEnded.class, ended::add);

        assertFalse(h.arena().snapshotLowerPlayer().active(), "UPPER_ONLY 模式下层必须未激活");
        assertEquals(100, h.arena().getBeaconHp());

        // 模拟玩家持续清场直至全部 3 波刷完清空
        for (int t = 0; t < 4000 && !h.arena().isVictory(); t++) {
            for (EnemyView enemy : h.arena().snapshotEnemies()) {
                h.bus().publish(new GameEvent.DamageRequest(enemy.id(), 500, Element.PURIFY_HEAT, false));
            }
            h.session().stepOnce();
        }

        assertTrue(h.arena().isVictory(), "清空 1-1 全部波次后应触发自然胜利");
        assertFalse(h.arena().isDefeated());
        assertEquals(1, ended.size(), "MatchEnded 只能发布一次");
        assertTrue(ended.getFirst().result().victory());
        assertEquals(MatchResult.EndingBranch.BALANCED_RETURN, ended.getFirst().result().endingBranch());
        assertEquals(27, h.arena().getTotalKillCount());
    }

    @Test
    void beaconReachingZeroShouldTriggerNaturalDefeatAndInvincibleBlocksIt() {
        // 1. 正常防线失守触发战败
        ArenaHarness defeatH = createHarness(1, GameMode.UPPER_ONLY, 99L);
        List<GameEvent.MatchEnded> ended = new ArrayList<>();
        defeatH.bus().subscribe(GameEvent.MatchEnded.class, ended::add);

        for (int t = 0; t < 3600 && !defeatH.arena().isDefeated(); t++) {
            defeatH.session().stepOnce();
        }
        assertTrue(defeatH.arena().isDefeated(), "不防守时敌人抵达防线应自然击破信标判败");
        assertEquals(0, defeatH.arena().getBeaconHp());
        assertEquals(1, ended.size());
        assertFalse(ended.getFirst().result().victory());
        assertEquals(MatchResult.EndingBranch.DEFEAT, ended.getFirst().result().endingBranch());

        // 2. 开启 F7 无敌开关应保护信标不归零
        ArenaHarness invH = createHarness(1, GameMode.UPPER_ONLY, 99L);
        invH.world().toggleBeaconInvincible();
        for (int t = 0; t < 3600; t++) {
            invH.session().stepOnce();
        }
        assertFalse(invH.arena().isDefeated());
        assertEquals(100, invH.arena().getBeaconHp());
    }

    @Test
    void f6JumpToBossAndFixedSonicSkillShouldInterruptBossAndTriggerVictoryOnKill() {
        ArenaHarness h = createHarness(3, GameMode.DUAL_SYNC, 777L);
        FixedSonicSkill sonicSkill = new FixedSonicSkill(h.config());
        List<GameEvent.MatchEnded> ended = new ArrayList<>();
        h.bus().subscribe(GameEvent.MatchEnded.class, ended::add);

        // 触发 F6 演示跳 Boss
        h.session().triggerJumpToBoss();
        h.session().stepOnce();

        assertTrue(h.arena().getBossController().isBossAlive());
        assertEquals(3, h.arena().getCurrentWave());

        // 推进 8.0s 让潮喉进入蓄力喷吐
        for (int t = 0; t < 485 && !h.arena().isBossCharging(); t++) {
            h.session().stepOnce();
        }
        assertTrue(h.arena().isBossCharging(), "潮喉应在约 8s 后进入蓄力喷吐");

        // 释放 [T] 固定声波打断技能
        assertTrue(sonicSkill.trigger(h.bus(), h.world()));
        h.session().stepOnce();
        assertFalse(h.arena().isBossCharging(), "声波打断应立刻取消 Boss 蓄力");
        assertEquals(1, h.arena().getBossController().getInterruptCount());

        // 清空剩余 Boss 与小怪，验证自然胜利
        for (int t = 0; t < 600 && !h.arena().isVictory(); t++) {
            for (EnemyView enemy : h.arena().snapshotEnemies()) {
                h.bus().publish(new GameEvent.DamageRequest(enemy.id(), 2000, Element.PURIFY_HEAT, false));
            }
            h.session().stepOnce();
        }
        assertTrue(h.arena().isVictory());
        assertEquals(1, ended.size());
    }

    @Test
    void upperHeatBreakAndLowerMeleeKillShouldAwardBonusBlueDustToStrategySystem() {
        SimpleEventBus bus = new SimpleEventBus();
        InMemoryConfigRepository config = new InMemoryConfigRepository();
        UpperStrategySystem strategy = new UpperStrategySystem(bus, config, 2026L, 2);
        CombatArenaSystem arena = new CombatArenaSystem(bus, config, 2, GameMode.DUAL_SYNC, 2026L);
        BattleWorld world = new BattleWorld(config, bus, 2, GameMode.DUAL_SYNC);
        world.bindEnemies(arena::snapshotEnemies);
        world.bindLowerPlayer(arena::snapshotLowerPlayer);
        world.bindHandCards(strategy::snapshotHandCards);
        world.bindBlueDust(strategy::blueDust);
        world.bindNextDrawCost(strategy::nextDrawCost);
        world.bindAshMark(strategy::ashMark);
        world.bindUltimatePoints(strategy::ultimatePoints);
        world.bindSuppressorCount(strategy::suppressorCount);
        world.bindBeaconHp(arena::getBeaconHp);
        world.bindCurrentWave(arena::getCurrentWave);

        int dustStart = strategy.blueDust();
        EnemyEntity hound = arena.getEnemyCombatSystem().spawnEnemy(4, 420.0, 506.0, 26.0);
        arena.getRustHoundArmorBehavior().register(hound);

        // 上层高热范围攻击打穿锈犬护盾（注意不会直接秒杀本体）
        List<GameEvent.BreakStrikeTriggered> breaks = new ArrayList<>();
        bus.subscribe(GameEvent.BreakStrikeTriggered.class, breaks::add);
        bus.publish(new GameEvent.AreaEffectRequest(
                420.0, 506.0, 120.0, 90, Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 3.0
        ));
        assertFalse(hound.isShielded());
        assertFalse(breaks.isEmpty());

        // 开启下层阿锈自动走砍 AI 并附魔，追击破甲锈犬直至近战击杀
        arena.setAutoAssistEnabled(true);
        bus.publish(new GameEvent.WeaponEnchanted(Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 6.0));
        for (int i = 0; i < 180 && hound.isAlive(); i++) {
            arena.update(DT, world);
        }
        assertFalse(hound.isAlive(), "阿锈应能击杀已破盾锈犬");
        // 锈犬奖励 10 蓝尘 + 近战额外 2 = 12（期间可能顺手杀掉第 1 波小怪，至少 +12）
        assertTrue(strategy.blueDust() >= dustStart + 12,
                "近战击杀锈犬后 UpperStrategySystem 应获得至少 12 点蓝尘反哺");
    }

    @Test
    void replayDeterminismShouldMatchExactlyAcross600Ticks() throws Exception {
        ArenaHarness a = createHarness(2, GameMode.DUAL_SYNC, 314159L);
        ArenaHarness b = createHarness(2, GameMode.DUAL_SYNC, 314159L);
        a.arena().setAutoAssistEnabled(true);
        b.arena().setAutoAssistEnabled(true);

        for (int t = 0; t < 600; t++) {
            if (t == 120) {
                a.bus().publish(new GameEvent.AreaEffectRequest(
                        900.0, 500.0, 220.0, 45, Element.SPORE_SLOW, EcologyFaction.MOSS_SYMBIOSIS, 3.0
                ));
                b.bus().publish(new GameEvent.AreaEffectRequest(
                        900.0, 500.0, 220.0, 45, Element.SPORE_SLOW, EcologyFaction.MOSS_SYMBIOSIS, 3.0
                ));
            }
            if (t == 240) {
                a.bus().publish(new GameEvent.AreaEffectRequest(
                        700.0, 460.0, 280.0, 75, Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 2.0
                ));
                b.bus().publish(new GameEvent.AreaEffectRequest(
                        700.0, 460.0, 280.0, 75, Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 2.0
                ));
            }
            a.session().stepOnce();
            b.session().stepOnce();
        }

        assertEquals(a.world().computeDeterministicHash(), b.world().computeDeterministicHash(),
                "双次独立运行 600 tick 后 64 位确定性状态哈希必须 100% 相等");
        assertEquals(a.arena().getCurrentWave(), b.arena().getCurrentWave());
        assertEquals(a.arena().getBeaconHp(), b.arena().getBeaconHp());
        assertEquals(a.arena().getTotalKillCount(), b.arena().getTotalKillCount());

        // 验证 writeState / readState 可正常序列化
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (DataOutputStream dos = new DataOutputStream(baos)) {
            a.arena().writeState(dos);
        }
        try (DataInputStream dis = new DataInputStream(new ByteArrayInputStream(baos.toByteArray()))) {
            b.arena().readState(dis);
        }
        assertDoesNotThrow(() -> a.arena().render(null, a.world()));
    }

    @Test
    void galeKnockbackAndVisualCueQueuesShouldWorkCleanly() {
        ArenaHarness h = createHarness(1, GameMode.DUAL_SYNC, 55L);
        EnemyEntity moth = h.arena().getEnemyCombatSystem().spawnEnemy(2, 600.0, 340.0, 20.0);
        h.bus().publish(new GameEvent.StatusRequest(moth.getId(), Element.GALE_KNOCKBACK, 2.0));
        assertFalse(moth.isAirborne(), "气浪应击落闪蛾");
        assertTrue(moth.getX() > 680.0, "气浪应水平击退敌人");

        // 推进使闪蛾下落靠近地面
        for (int i = 0; i < 40; i++) {
            h.session().stepOnce();
        }
        assertTrue(moth.getY() > 420.0, "击落后的闪蛾应落向地面");

        h.input().enqueue(new Command.Dash());
        h.session().stepOnce();
        h.input().enqueue(new Command.Attack());
        h.session().stepOnce();

        assertFalse(h.arena().drainDashCues().isEmpty());
        assertFalse(h.arena().drainSlashCues().isEmpty());
        assertTrue(h.arena().drainDashCues().isEmpty());
        assertTrue(h.arena().drainSlashCues().isEmpty());
    }
}
