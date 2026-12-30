package com.nwpu.dome;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.combat.BeaconManager;
import com.nwpu.dome.combat.CombatArenaSystem;
import com.nwpu.dome.combat.EnemyCombatSystem;
import com.nwpu.dome.combat.EnemyEntity;
import com.nwpu.dome.combat.LowerPlayerController;
import com.nwpu.dome.combat.ProjectileManager;
import com.nwpu.dome.combat.TacticalAugmentSystem;
import com.nwpu.dome.engine.BattleSession;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.FixedStepLoop;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.LocalInputCommandSource;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.engine.StoryOverlay;
import com.nwpu.dome.engine.TacticalGuideOverlay;
import com.nwpu.dome.strategy.CardMergeEngine;
import com.nwpu.dome.strategy.UpperStrategySystem;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 覆盖本轮「全拉满」全部新特性：手牌自动排序归类、大招提速节奏、对象池弹幕/弹反/极闪/元素连锁、
 * 有限复苏与 [G] 蓝尘拉起、阿锈双主动技能与附魔武器变形、三关精英怪与前摇攻击、
 * 波间战地增幅三选一，以及背景剧情与 [H] 战术百科指南浮层。
 */
class GameplayDepthAndOnboardingTest {

    private static ConfigRepository.CardDef findCard(ConfigRepository config, int id) {
        return config.loadCards().stream().filter(c -> c.id() == id).findFirst().orElseThrow();
    }

    @Test
    void cardMergeEngineSortAndCompactGroupsMergeablePairsAndPendingBranchFirst() {
        InMemoryConfigRepository config = new InMemoryConfigRepository();
        CardMergeEngine engine = new CardMergeEngine(config);

        engine.addCard(findCard(config, 104)); // 气浪
        engine.addCard(findCard(config, 102)); // 孢子 #1
        engine.addCard(findCard(config, 101)); // 热熔
        engine.addCard(findCard(config, 103)); // 声波
        engine.addCard(findCard(config, 102)); // 孢子 #2（可合对子）

        engine.sortAndCompact();
        List<CardView> sorted = engine.snapshot();
        assertEquals(5, sorted.size());
        assertEquals(0, sorted.get(0).slotIndex());
        assertEquals(1, sorted.get(1).slotIndex());
        assertEquals(102, sorted.get(0).cardDefId(), "可合成对子应自动紧邻置前");
        assertEquals(102, sorted.get(1).cardDefId());
        assertEquals(101, sorted.get(2).cardDefId(), "其余卡牌按元素顺序归类");
        assertEquals(103, sorted.get(3).cardDefId());
        assertEquals(104, sorted.get(4).cardDefId());
    }

    @Test
    void enhancedPacingLowersUltimateRequirementAndChargesOnBreakStrikes() {
        SimpleEventBus bus = new SimpleEventBus();
        InMemoryConfigRepository config = new InMemoryConfigRepository();
        UpperStrategySystem strategy = new UpperStrategySystem(bus, config, 123L, 1);
        strategy.setAutoSortEnabled(true);
        strategy.setEnhancedPacingEnabled(true);

        assertEquals(3, strategy.ultimatePointsRequired());
        assertEquals(40, strategy.ultimateDustCost());
        int dustBefore = strategy.blueDust();

        // 每 2 次破绽重击自动 +1 共鸣点、+6 蓝尘
        bus.publish(new GameEvent.BreakStrikeTriggered(1, 500.0, 500.0, 90));
        assertEquals(0, strategy.ultimatePoints());
        bus.publish(new GameEvent.BreakStrikeTriggered(1, 500.0, 500.0, 90));
        assertEquals(1, strategy.ultimatePoints());
        assertEquals(dustBefore + 6, strategy.blueDust());

        // 验证 spendBlueDust 扣款边界
        assertTrue(strategy.spendBlueDust(20));
        assertFalse(strategy.spendBlueDust(9999));
    }

    @Test
    void projectileManagerHandlesPoolingGroundWaveParryReflectAndElementChain() {
        SimpleEventBus bus = new SimpleEventBus();
        InMemoryConfigRepository config = new InMemoryConfigRepository();
        EnemyCombatSystem enemies = new EnemyCombatSystem(bus, config);
        BeaconManager beacon = new BeaconManager(bus, 100);
        LowerPlayerController player = new LowerPlayerController(bus, config, GameMode.DUAL_SYNC);
        player.setEnhancedMode(true);
        ProjectileManager pm = new ProjectileManager(bus);

        List<GameEvent.DamageRequest> dmgEvents = new ArrayList<>();
        List<GameEvent.AreaEffectRequest> areaEvents = new ArrayList<>();
        bus.subscribe(GameEvent.DamageRequest.class, dmgEvents::add);
        bus.subscribe(GameEvent.AreaEffectRequest.class, areaEvents::add);

        // 1. 贴地冲击波从远处滚来，玩家提前起跳应 cleanly 跃过躲避
        pm.spawnBossGroundWave(player.getX() + 120.0, 260.0, 20);
        player.handle(new Command.Jump());
        for (int i = 0; i < 36; i++) {
            player.update(FixedStepLoop.FIXED_DT, null, List.of());
            pm.update(FixedStepLoop.FIXED_DT, player, List.of(), beacon, null, null);
        }
        assertEquals(LowerPlayerController.MAX_HP, player.getHp(), "跳跃应躲避贴地冲击波");

        // 2. 铁壁弹反反弹敌方弹幕为 3 倍伤友方反弹弹
        pm.clear();
        for (int i = 0; i < 60; i++) {
            player.update(FixedStepLoop.FIXED_DT, null, List.of());
        }
        assertTrue(player.tryTriggerParryGuard());
        AtomicInteger reflected = new AtomicInteger(0);
        pm.spawn(ProjectileManager.Kind.ENEMY_SCORCH, player.getX() + 10.0, player.getY() - 10.0,
                -220.0, 0.0, 8.0, 25, 1, Element.PURIFY_HEAT, 3.0);
        pm.update(0.02, player, List.of(), beacon, null, new ProjectileManager.HitCallbacks() {
            @Override
            public void onParryReflected(double x, double y) {
                reflected.incrementAndGet();
            }

            @Override
            public void onPerfectDodge(double x, double y) {
            }

            @Override
            public boolean onPlayerHit(int damage, double sourceX) {
                return false;
            }

            @Override
            public void onMeteorDetonated(double x, double y, double radius, int damage) {
            }
        });
        assertEquals(1, reflected.get());
        assertEquals(1, pm.getTotalParryReflected());
        assertEquals(ProjectileManager.Kind.REFLECTED_ORB, pm.getActiveProjectilesSnapshot().getFirst().getKind());

        // 3. 电弧剑气命中受控敌人引爆元素连锁范围伤
        pm.clear();
        EnemyEntity stunned = enemies.spawnEnemy(1, player.getX() + 80.0, player.getY() - 10.0, 20.0);
        stunned.applyStun(2.0);
        pm.spawnPlayerArcWave(player.getX() + 20.0, player.getY() - 10.0, 1.0, 0.0, 30, Element.SONIC_STUN);
        for (int i = 0; i < 15; i++) {
            pm.update(FixedStepLoop.FIXED_DT, player, List.of(stunned), beacon, null, null);
        }
        assertEquals(1, pm.getTotalChainExplosions());
        assertFalse(dmgEvents.isEmpty());
        assertFalse(areaEvents.isEmpty());
        assertTrue(pm.getProjectilePool().getReusedCount() >= 1, "弹幕回收后应被对象池复用");
    }

    @Test
    void limitedRevivesEnforcePenaltyAndAllowEmergencyReviveWithBlueDust() {
        SimpleEventBus bus = new SimpleEventBus();
        InMemoryConfigRepository config = new InMemoryConfigRepository();
        LowerPlayerController player = new LowerPlayerController(bus, config, GameMode.DUAL_SYNC);
        player.setEnhancedMode(true);
        AtomicInteger penalties = new AtomicInteger(0);
        player.setRevivePenaltyHandler(penalties::addAndGet);

        // 第 1 次倒地：5.0s 后自动复苏并扣除信标 15
        assertEquals(2, player.getRevivesRemaining());
        assertTrue(player.applyDamage(200, player.getX() + 40.0));
        assertTrue(player.isDowned());
        for (int i = 0; i < 310; i++) {
            player.update(FixedStepLoop.FIXED_DT, null, List.of());
        }
        assertFalse(player.isDowned());
        assertEquals(1, player.getRevivesRemaining());
        assertEquals(15, penalties.get());

        // 第 2 次倒地：需 8.0s 后才复苏
        for (int i = 0; i < 70; i++) {
            player.update(FixedStepLoop.FIXED_DT, null, List.of());
        }
        assertTrue(player.applyDamage(200, player.getX() + 40.0));
        for (int i = 0; i < 420; i++) {
            player.update(FixedStepLoop.FIXED_DT, null, List.of());
        }
        assertTrue(player.isDowned(), "第 2 次复苏读秒 8.0s，7.0s 时应仍处于倒地状态");
        for (int i = 0; i < 90; i++) {
            player.update(FixedStepLoop.FIXED_DT, null, List.of());
        }
        assertFalse(player.isDowned());
        assertEquals(0, player.getRevivesRemaining());
        assertEquals(30, penalties.get());

        // 第 3 次倒地：次数耗尽后不会自动复苏，须靠 [G] 紧急拉起
        for (int i = 0; i < 100; i++) {
            player.update(FixedStepLoop.FIXED_DT, null, List.of());
        }
        assertTrue(player.applyDamage(200, player.getX() + 40.0));
        assertTrue(player.isRevivesExhausted());
        for (int i = 0; i < 600; i++) {
            player.update(FixedStepLoop.FIXED_DT, null, List.of());
        }
        assertTrue(player.isDowned(), "复苏耗尽后不得再无限免费复活");
        assertTrue(player.forceEmergencyRevive());
        assertFalse(player.isDowned());
        assertTrue(player.getHp() > 0);
    }

    @Test
    void vanguardEnchantWeaponMorphsAndPerfectDodgeWorkTogether() {
        SimpleEventBus bus = new SimpleEventBus();
        InMemoryConfigRepository config = new InMemoryConfigRepository();
        LowerPlayerController player = new LowerPlayerController(bus, config, GameMode.DUAL_SYNC);
        player.setEnhancedMode(true);
        AtomicInteger dustEarned = new AtomicInteger(0);
        player.setBlueDustRewardHandler(dustEarned::addAndGet);

        // 4 种附魔武器形态
        bus.publish(new GameEvent.WeaponEnchanted(Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 5.0));
        assertEquals("烈焰宽刃", player.getEnchantFormName());
        bus.publish(new GameEvent.WeaponEnchanted(Element.SONIC_STUN, EcologyFaction.NEUTRAL, 5.0));
        assertEquals("音波共振刃", player.getEnchantFormName());
        bus.publish(new GameEvent.WeaponEnchanted(Element.GALE_KNOCKBACK, EcologyFaction.MOSS_SYMBIOSIS, 5.0));
        assertEquals("旋风突刺枪", player.getEnchantFormName());
        bus.publish(new GameEvent.WeaponEnchanted(Element.SPORE_SLOW, EcologyFaction.MOSS_SYMBIOSIS, 5.0));
        assertEquals("菌丝吸血刃", player.getEnchantFormName());

        // 极限闪避触发下次必破绽 + 返还 10 蓝尘
        player.triggerPerfectDodge();
        assertTrue(player.isGuaranteedBreakNextHit());
        assertEquals(LowerPlayerController.PERFECT_DODGE_BASE_DUST, dustEarned.get());
        assertTrue(player.snapshotHudStatus().guaranteedBreakReady());
    }

    @Test
    void enhancedCombatArenaSpawnsEliteOffersWaveAugmentAndAppliesChoices() {
        SimpleEventBus bus = new SimpleEventBus();
        InMemoryConfigRepository config = new InMemoryConfigRepository();
        UpperStrategySystem strategy = new UpperStrategySystem(bus, config, 404L, 1);
        strategy.setEnhancedPacingEnabled(true);
        CombatArenaSystem arena = new CombatArenaSystem(bus, config, 1, GameMode.DUAL_SYNC, 404L);
        arena.enableEnhancedCombatMode();
        arena.setBlueDustGrantHandler(strategy::grantBonusBlueDust);
        arena.setUltimatePointGrantHandler(strategy::grantUltimatePoints);

        BattleWorld world = new BattleWorld(config, bus, 1, GameMode.DUAL_SYNC);
        world.bindEnemies(arena::snapshotEnemies);
        world.bindLowerPlayer(arena::snapshotLowerPlayer);
        world.bindBeaconHp(arena::getBeaconHp);
        world.bindCurrentWave(arena::getCurrentWave);

        BattleSession session = new BattleSession(1, 404L, GameMode.DUAL_SYNC, false,
                config, bus, world, List.of(arena, strategy), new LocalInputCommandSource());

        // 新版战地增幅节奏：第 1 波首次弹出；继续推进至第 2 波验证精英刷新
        boolean offeredOnWaveOne = false;
        for (int i = 0; i < 1200; i++) {
            session.stepOnce();
            if (arena.hasPendingAugmentChoice()) {
                offeredOnWaveOne = true;
                assertEquals(1, arena.getCurrentWave(), "首轮战地增幅应在第 1 波弹出");
                assertEquals(3, arena.getPendingAugmentOptions().size());
                TacticalAugmentSystem.Augment chosen = arena.selectAugment(0);
                assertNotNull(chosen);
                assertFalse(arena.hasPendingAugmentChoice());
                assertEquals(1, arena.getAcquiredAugments().size());
            }
            if (arena.getCurrentWave() >= 2 && arena.getActiveEliteCount() >= 1) {
                break;
            }
        }
        assertTrue(offeredOnWaveOne, "第 1 波应自动弹出战地增幅三选一");
        assertTrue(arena.getActiveEliteCount() >= 1, "1-1 第 2 波应刷出【精英】裂甲母螨");
        assertTrue(arena.snapshotEnemies().stream().anyMatch(e -> e.name().contains("精英")));
    }

    @Test
    void storyOverlayAndTacticalGuideOverlaySupportTabsAndNullRender() {
        for (int level = 1; level <= 3; level++) {
            assertTrue(StoryOverlay.forLevelIntro(level).isPresent());
        }
        assertTrue(StoryOverlay.forLevelIntro(2).orElseThrow().body().contains("害怕"));
        assertTrue(StoryOverlay.forLevelIntro(3).orElseThrow().body().contains("潮喉"));

        TacticalGuideOverlay guide = new TacticalGuideOverlay();
        assertFalse(guide.isVisible());
        assertTrue(guide.toggle());
        assertTrue(guide.isVisible());
        assertEquals(0, guide.getActiveTab());

        // 点击第 2、3 页签（坐标落在 tab 区域内）
        assertTrue(guide.handleClick(450.0, 145.0));
        assertEquals(1, guide.getActiveTab());
        assertTrue(guide.handleClick(700.0, 145.0));
        assertEquals(2, guide.getActiveTab());
        assertDoesNotThrow(() -> guide.render(null));

        // 点击关闭按钮
        assertTrue(guide.handleClick(1110.0, 105.0));
        assertFalse(guide.isVisible());
    }
}
