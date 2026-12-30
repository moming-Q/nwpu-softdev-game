package com.nwpu.dome;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.combat.BeaconManager;
import com.nwpu.dome.combat.CombatArenaSystem;
import com.nwpu.dome.combat.EnemyCombatSystem;
import com.nwpu.dome.combat.EnemyEntity;
import com.nwpu.dome.combat.LowerPlayerController;
import com.nwpu.dome.combat.TideThroatBossController;
import com.nwpu.dome.combat.WaveSpawner;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.BattleSession;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.FixedStepLoop;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.LocalInputCommandSource;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.engine.SpriteRenderer;
import com.nwpu.dome.strategy.AshMarkAndUltimateSystem;
import com.nwpu.dome.strategy.CardMergeEngine;
import com.nwpu.dome.strategy.UpperStrategySystem;
import com.nwpu.dome.system.EngineBattleStarter;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * v0.7.4 第一批核心逻辑回归测试：
 * 第 1 项（种子/不放回开局/独立抽牌 RNG）、第 2 项（7s 自动补给 / [Q] 无CD+20尘 / 精英专属爆牌 / 实例追踪）、
 * 第 4 项（大招 40尘+3共鸣+12s CD / 上限钳制 3 / 归零 / 防自充能）、第 8 项（Boss 持续压进至防线）、
 * 第 9 项（地面怪统一脚底基线）、第 11 项逻辑层（阿锈长刀三段连斩节奏、收刀停顿与冲刺/弹反取消）。
 */
class V074Batch1LogicTest {

    private static EnemyView enemyAt(int id, double x, double y) {
        return new EnemyView(id, 1, "灰螨", x, y, 18.0, 400, 400,
                false, false, 0, false, false, false, 0);
    }

    @Test
    void item1SeedPolicyDistinctStarterAndIsolatedDrawRng() {
        assertEquals(20261223L, EngineBattleStarter.resolveBattleSeed(1), "1-1 应保持固定开局种子");
        Set<Long> level2Seeds = new HashSet<>();
        for (int i = 0; i < 12; i++) {
            long s = EngineBattleStarter.resolveBattleSeed(2);
            assertNotEquals(0L, s);
            level2Seeds.add(s);
        }
        assertTrue(level2Seeds.size() >= 10, "1-2 每局应生成新随机种子");

        ConfigRepository cfg = new InMemoryConfigRepository();
        // 连续 30 个不同种子验证开局 2 张牌均来自 101–104 且互不相同
        for (long seed = 1L; seed <= 30L; seed++) {
            UpperStrategySystem s = new UpperStrategySystem(new SimpleEventBus(), cfg, seed, 2);
            assertEquals(2, s.grantStarterCards(2));
            List<CardView> hand = s.snapshotHandCards();
            assertEquals(2, hand.size());
            assertNotEquals(hand.get(0).cardDefId(), hand.get(1).cardDefId(), "起手两张 1 级牌必须互不相同");
            assertTrue(hand.get(0).cardDefId() >= 101 && hand.get(0).cardDefId() <= 104);
            assertTrue(hand.get(1).cardDefId() >= 101 && hand.get(1).cardDefId() <= 104);
            assertTrue(s.drainCardArrivals().isEmpty(), "开局起手牌不应入飞牌队列");
        }

        // 独立 drawRandom：外部战斗随机消耗不影响相同种子的抽牌序列
        long seed = 987654321L;
        UpperStrategySystem a = new UpperStrategySystem(new SimpleEventBus(), cfg, seed, 2);
        UpperStrategySystem b = new UpperStrategySystem(new SimpleEventBus(), cfg, seed, 2);
        Random unrelatedCombatRng = new Random(seed);
        for (int i = 0; i < 50; i++) {
            unrelatedCombatRng.nextDouble();
        }
        a.grantStarterCards(2);
        b.grantStarterCards(2);
        assertEquals(a.snapshotHandCards().stream().map(CardView::cardDefId).toList(),
                b.snapshotHandCards().stream().map(CardView::cardDefId).toList());
    }

    @Test
    void item2AutoSupplyEmergencySupplyAndEliteDropWithInstanceTracking() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        UpperStrategySystem strategy = new UpperStrategySystem(bus, cfg, 42L, 1);
        strategy.setAutoSortEnabled(true);
        strategy.setEnhancedPacingEnabled(true);
        AtomicBoolean modalOpen = new AtomicBoolean(false);
        strategy.setAutoSupplyPausePredicate(modalOpen::get);
        strategy.grantStarterCards(2);

        // 1. 7.0s 自动补给（弹窗开启期间暂停）
        modalOpen.set(true);
        strategy.update(10.0, null);
        assertEquals(2, strategy.handSize(), "增幅弹窗开启期间应暂停自动补给");
        modalOpen.set(false);
        strategy.update(6.9, null);
        assertEquals(2, strategy.handSize());
        strategy.update(0.15, null);
        assertEquals(3, strategy.handSize(), "满 7.0s 自动补给应发 1 张 1 级牌");
        List<UpperStrategySystem.CardArrivalInfo> arrivals = strategy.drainCardArrivals();
        assertEquals(1, arrivals.size());
        assertEquals(UpperStrategySystem.CardOrigin.AUTO_SUPPLY, arrivals.getFirst().origin());

        // 2. [Q] 紧急补给：20 蓝尘、无冷却，可连续抽取
        strategy.grantBonusBlueDust(100);
        int dustBeforeQ = strategy.blueDust();
        strategy.handle(new Command.DrawCard(), null);
        assertEquals(4, strategy.handSize());
        assertEquals(dustBeforeQ - 20, strategy.blueDust());
        assertEquals(0.0, strategy.getEmergencySupplyCooldownRemaining(), 1e-9,
                "抽牌不再进入冷却");
        assertEquals(UpperStrategySystem.CardOrigin.EMERGENCY_SUPPLY,
                strategy.drainCardArrivals().getFirst().origin());

        strategy.handle(new Command.DrawCard(), null);
        assertEquals(5, strategy.handSize(), "无冷却时连续按 [Q] 应立刻再抽一张");
        assertEquals(dustBeforeQ - 40, strategy.blueDust(), "连续抽牌仅受蓝尘费用约束");

        // 3. 手牌填满后自动补给暂停，[Q] 不扣费，精英爆牌折算 +20 蓝尘
        strategy.update(18.0, null);
        assertEquals(6, strategy.handSize());
        assertTrue(strategy.isAutoSupplyPaused());
        int dustWhenFull = strategy.blueDust();
        strategy.handle(new Command.DrawCard(), null);
        assertEquals(dustWhenFull, strategy.blueDust(), "手满按 [Q] 不扣蓝尘");
        assertEquals(0.0, strategy.getEmergencySupplyCooldownRemaining(), 1e-9);

        assertEquals(0, strategy.grantEliteDropCard(700.0, 500.0));
        assertEquals(dustWhenFull + 20, strategy.blueDust(), "手满精英爆牌应折算 +20 蓝尘");
        List<UpperStrategySystem.DustFallbackCue> fallbackCues = strategy.drainDustFallbackCues();
        assertEquals(1, fallbackCues.size());
        assertEquals(20, fallbackCues.getFirst().dustAmount());
        assertEquals("+20蓝尘(手牌已满)", fallbackCues.getFirst().label());

        // 4. 腾出空位后精英爆牌记录 ELITE_DROP 与坐标
        strategy.drainCardArrivals();
        strategy.handle(new Command.CastCard(0, 600.0, 500.0, false), null);
        assertEquals(5, strategy.handSize());
        assertEquals(1, strategy.grantEliteDropCard(720.0, 490.0));
        UpperStrategySystem.CardArrivalInfo eliteCue = strategy.drainCardArrivals().getFirst();
        assertEquals(UpperStrategySystem.CardOrigin.ELITE_DROP, eliteCue.origin());
        assertEquals(720.0, eliteCue.originX(), 1e-6);
        assertEquals(490.0, eliteCue.originY(), 1e-6);

        // 5. CardMergeEngine 排序后保留实例 ID
        CardMergeEngine merge = new CardMergeEngine(cfg);
        ConfigRepository.CardDef c101 = cfg.loadCards().stream().filter(c -> c.id() == 101).findFirst().orElseThrow();
        ConfigRepository.CardDef c102 = cfg.loadCards().stream().filter(c -> c.id() == 102).findFirst().orElseThrow();
        long id102 = merge.addCardWithInstanceId(c102);
        long id101 = merge.addCardWithInstanceId(c101);
        merge.sortAndCompact();
        Map<Integer, Long> ids = merge.snapshotSlotInstanceIds();
        assertEquals(id101, ids.get(0), "排序后 101 的实例 ID 应随牌移动到槽位 0");
        assertEquals(id102, ids.get(1), "排序后 102 的实例 ID 应随牌移动到槽位 1");
    }

    @Test
    void item2EliteOnlyDropsOncePerWaveAndNormalMobsNeverDrop() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        UpperStrategySystem strategy = new UpperStrategySystem(bus, cfg, 77L, 1);
        strategy.setAutoSupplyEnabled(false);
        CombatArenaSystem arena = new CombatArenaSystem(bus, cfg, 1, GameMode.DUAL_SYNC, 77L);
        arena.enableEnhancedCombatMode();
        arena.setEliteCardDropHandler(strategy::grantEliteDropCard);

        BattleWorld world = new BattleWorld(cfg, bus, 1, GameMode.DUAL_SYNC);
        world.bindEnemies(arena::snapshotEnemies);
        world.bindLowerPlayer(arena::snapshotLowerPlayer);
        world.bindBeaconHp(arena::getBeaconHp);
        world.bindCurrentWave(arena::getCurrentWave);

        BattleSession session = new BattleSession(1, 77L, GameMode.DUAL_SYNC, false,
                cfg, bus, world, List.of(arena, strategy), new LocalInputCommandSource());

        // 推进至第 2 波并刷出精英
        for (int i = 0; i < 1200 && arena.getActiveEliteCount() == 0; i++) {
            session.stepOnce();
        }
        assertTrue(arena.getActiveEliteCount() >= 1);
        int handBefore = strategy.handSize();

        // 击杀所有非精英小怪：绝对不能爆牌
        for (EnemyView e : arena.snapshotEnemies()) {
            if (!e.name().contains("精英")) {
                bus.publish(new GameEvent.DamageRequest(e.id(), 99999, Element.PURIFY_HEAT, false));
            }
        }
        assertEquals(handBefore, strategy.handSize(), "普通小怪阵亡严禁爆牌");
        assertEquals(0, arena.getEliteCardDropCount());

        // 击杀精英怪：爆 1 张牌
        EnemyView elite = arena.snapshotEnemies().stream()
                .filter(e -> e.name().contains("精英")).findFirst().orElseThrow();
        bus.publish(new GameEvent.DamageRequest(elite.id(), 99999, Element.PURIFY_HEAT, false));
        assertEquals(handBefore + 1, strategy.handSize(), "精英阵亡应爆 1 张牌");
        assertEquals(1, arena.getEliteCardDropCount());
    }

    @Test
    void item4UltimateCapsAtThreeClearsToZeroRespectsCooldownAndIgnoresSelfFuel() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        AshMarkAndUltimateSystem ash = new AshMarkAndUltimateSystem(cfg, bus);
        ash.addUltimatePoints(20);
        assertEquals(3, ash.ultimatePoints(), "共鸣点数上限必须严格钳制在 3");
        assertTrue(ash.consumeUltimatePoints());
        assertEquals(0, ash.ultimatePoints());

        UpperStrategySystem strategy = new UpperStrategySystem(bus, cfg, 100L, 1);
        strategy.setEnhancedPacingEnabled(true);
        strategy.setAutoSupplyEnabled(false);
        strategy.grantBonusBlueDust(200);
        strategy.grantUltimatePoints(10);
        assertEquals(3, strategy.ultimatePoints());

        // 订阅大招 AreaEffectRequest，模拟大招瞬间触发 4 次 BreakStrikeTriggered
        bus.subscribe(GameEvent.AreaEffectRequest.class, e -> {
            if (e.radius() >= 1500.0) {
                for (int i = 0; i < 4; i++) {
                    bus.publish(new GameEvent.BreakStrikeTriggered(900 + i, 500, 500, 200));
                }
            }
        });

        int dustBefore = strategy.blueDust();
        strategy.handle(new Command.CastUltimate(), null);
        assertEquals(0, strategy.ultimatePoints(), "大招自身触发的破绽严禁反哺共鸣点");
        assertEquals(dustBefore - 40, strategy.blueDust(), "大招应消耗 40 蓝尘");
        assertEquals(12.0, strategy.getUltimateCooldownRemaining(), 1e-9);

        // 冷却期间补满点数再按 [R]：不扣蓝尘不清空点数
        strategy.grantUltimatePoints(3);
        int dustDuringCd = strategy.blueDust();
        strategy.handle(new Command.CastUltimate(), null);
        assertEquals(3, strategy.ultimatePoints(), "冷却期间按 [R] 不应清空共鸣点");
        assertEquals(dustDuringCd, strategy.blueDust(), "冷却期间按 [R] 不应扣除蓝尘");
        assertEquals(1, strategy.getTotalUltimatesCast());
    }

    @Test
    void item8BossMarchesPast66PercentToDefenseStopInsteadOfHalting() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        EnemyCombatSystem combat = new EnemyCombatSystem(bus, cfg);
        BeaconManager beacon = new BeaconManager(bus, cfg, 3);
        TideThroatBossController ctrl = new TideThroatBossController(bus);
        EnemyEntity boss = combat.spawnEnemy(5, WaveSpawner.BOSS_SPAWN_X, 474.0, 46.0);
        ctrl.bindBoss(boss, 3);

        assertEquals(BeaconManager.DEFENSE_LINE_X + TideThroatBossController.BOSS_RADIUS + 8.0,
                TideThroatBossController.BOSS_STAND_X, 1e-6);
        assertTrue(TideThroatBossController.BOSS_STAND_X < 844.8,
                "Boss 不应再在旧版 66% 站位线停驻");
        for (int i = 0; i < 3600; i++) {
            ctrl.update(FixedStepLoop.FIXED_DT, 3, beacon, null, req -> { });
        }
        assertEquals(TideThroatBossController.BOSS_STAND_X, boss.getX(), 1e-6,
                "Boss 应一路推进到信标防线前的最终拦截位");
        assertTrue(ctrl.getCompletedBlastCount() >= 1, "行进与抵达后 Boss 仍应正常蓄力释放");
    }

    @Test
    void item9UnifiedFootBaselineUsesLowestOpaqueRowAcrossFrames() {
        assertEquals(518.0, SpriteRenderer.GROUND_Y, 1e-6);
        WritableImage f1 = new WritableImage(16, 20);
        WritableImage f2 = new WritableImage(16, 20);
        PixelWriter w1 = f1.getPixelWriter();
        PixelWriter w2 = f2.getPixelWriter();
        // f1 最底不透明行在 y=14；f2 最底不透明行在 y=17；仅 2 像素噪点在 y=19（应被忽略）
        for (int x = 4; x <= 7; x++) {
            w1.setColor(x, 14, Color.color(1, 0, 0, 1.0));
            w2.setColor(x, 17, Color.color(0, 1, 0, 1.0));
        }
        w1.setColor(0, 19, Color.color(1, 1, 1, 1.0));
        w1.setColor(1, 19, Color.color(1, 1, 1, 1.0));
        double ratio = AssetManager.computeUnifiedFootBaselineRatio(new WritableImage[]{f1, f2});
        assertEquals(18.0 / 20.0, ratio, 1e-6);
    }

    @Test
    void item11ThreeHitKatanaComboTimingReachResetAndCancels() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        LowerPlayerController player = new LowerPlayerController(bus, cfg, GameMode.DUAL_SYNC);
        player.setEnhancedMode(true);
        assertEquals(0.67, LowerPlayerController.ENHANCED_BASE_DAMAGE_SCALE, 1e-6);

        List<Integer> hitDamages = new ArrayList<>();
        bus.subscribe(GameEvent.DamageRequest.class, e -> hitDamages.add(e.baseAmount()));
        List<EnemyView> dummy = List.of(enemyAt(1, player.getX() + 90.0, 510.0));

        // 第 1 段：总时长 0.30s（0.06/0.08/0.16），1.00x
        player.handle(new Command.Attack());
        player.update(0.016, null, dummy);
        assertEquals(LowerPlayerController.AttackPhase.WINDUP, player.getAttackPhase());
        assertEquals(0, hitDamages.size(), "前摇阶段不应出伤害");
        player.update(0.05, null, dummy);
        assertEquals(LowerPlayerController.AttackPhase.WINDUP, player.getAttackPhase(), "0.05s 仍处前摇");
        player.update(0.015, null, dummy);
        assertEquals(LowerPlayerController.AttackPhase.ACTIVE, player.getAttackPhase());
        assertEquals(1, hitDamages.size());
        assertEquals(1, player.getTotalAttacksPerformed(), "每次挥刀只计数 1 次（修复重复累加 bug）");
        player.update(0.24, null, dummy);
        assertEquals(LowerPlayerController.AttackPhase.NONE, player.getAttackPhase());

        // 第 2 段：总时长 0.32s（0.07/0.08/0.17），1.15x
        dummy = List.of(enemyAt(1, player.getX() + 95.0, 510.0));
        player.handle(new Command.Attack());
        player.update(0.016, null, dummy);
        assertEquals(LowerPlayerController.AttackPhase.WINDUP, player.getAttackPhase());
        player.update(0.075, null, dummy);
        assertEquals(LowerPlayerController.AttackType.COMBO_2, player.getLastAttackType());
        assertEquals(2, hitDamages.size());
        player.update(0.25, null, dummy);
        assertEquals(LowerPlayerController.AttackPhase.NONE, player.getAttackPhase());

        // 第 3 段：蓄力前摇 0.15s，强判定 0.11s（1.60x + 1.25x 射程），收刀停顿 0.28s
        dummy = List.of(enemyAt(1, player.getX() + 170.0, 510.0));
        player.handle(new Command.Attack());
        player.update(0.016, null, dummy);
        player.update(0.14, null, dummy);
        assertEquals(LowerPlayerController.AttackPhase.WINDUP, player.getAttackPhase(), "第 3 段须走完 0.15s 蓄力");
        assertEquals(2, hitDamages.size());
        player.update(0.015, null, dummy);
        assertEquals(LowerPlayerController.AttackType.COMBO_3, player.getLastAttackType());
        assertEquals(3, hitDamages.size(), "第 3 段 1.25x 范围应能命中远端目标");
        assertTrue(hitDamages.get(2) > hitDamages.get(1) && hitDamages.get(1) > hitDamages.get(0));

        // 进入 0.28s 收刀后摇后，[Shift] 冲刺可立即取消
        player.update(0.12, null, dummy);
        assertEquals(LowerPlayerController.AttackPhase.RECOVERY, player.getAttackPhase());
        player.handle(new Command.Dash());
        player.update(0.016, null, dummy);
        assertEquals(LowerPlayerController.AttackPhase.NONE, player.getAttackPhase(), "冲刺应立即取消收刀后摇");
        assertTrue(player.isDashing());

        // 等待冲刺结束再测试 [C] 弹反取消第 1 段前摇
        player.update(0.60, null, List.of());
        player.handle(new Command.Attack());
        player.update(0.02, null, List.of());
        assertEquals(LowerPlayerController.AttackPhase.WINDUP, player.getAttackPhase());
        assertTrue(player.tryTriggerParryGuard());
        assertEquals(LowerPlayerController.AttackPhase.NONE, player.getAttackPhase(), "弹反应立即取消普攻前摇");
        assertTrue(player.isParrying());
    }
}
