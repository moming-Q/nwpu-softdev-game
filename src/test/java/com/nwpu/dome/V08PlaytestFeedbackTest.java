package com.nwpu.dome;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.combat.BeaconManager;
import com.nwpu.dome.combat.CombatArenaSystem;
import com.nwpu.dome.combat.EnemyCombatSystem;
import com.nwpu.dome.combat.TacticalAugmentSystem;
import com.nwpu.dome.combat.TideThroatBossController;
import com.nwpu.dome.combat.WaveSpawner;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.BattleCanvasView;
import com.nwpu.dome.engine.DefeatCinematicOverlay;
import com.nwpu.dome.engine.GameJuiceManager;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.LocalInputCommandSource;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.engine.SpriteRenderer;
import com.nwpu.dome.engine.TacticalHudRenderer;
import com.nwpu.dome.strategy.UpperStrategySystem;
import javafx.scene.image.Image;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * v0.8 试玩反馈升级回归：剑气大招、Boss 慢动作、元素破、翻牌换牌、三档品质、5–6 波与倒计时。
 */
class V08PlaytestFeedbackTest {

    @Test
    void bossUltSwordQiUsesSevenLayersAndCrimsonTexture() {
        AssetManager assets = new AssetManager();
        Image crimsonQi = assets.getCrimsonSwordQiTex();
        assertNotNull(crimsonQi);
        assertEquals(128.0, crimsonQi.getWidth(), 0.01);
        assertEquals(128.0, crimsonQi.getHeight(), 0.01);

        assertEquals(7, GameJuiceManager.BOSS_ULT_SWORD_QI_LAYERS);
        assertEquals(0.72, GameJuiceManager.BOSS_ULT_BEAM_DURATION, 1e-9);

        GameJuiceManager juice = new GameJuiceManager(new java.util.Random(8L));
        juice.setAssetManager(assets);
        juice.triggerBossUltBeam(820.0, 350.0);
        assertTrue(juice.isBossUltBeamActive(), "剑气蔓延演出应进入激活态");
        for (int i = 0; i < 12; i++) {
            juice.update(0.1);
        }
        assertFalse(juice.isBossUltBeamActive(), "剑气蔓延演出结束后应自动回收");
    }

    @Test
    void bossChargeUsesLocalizedContinuousSlowMotionFactor() {
        assertEquals(0.42, BattleCanvasView.BOSS_CHARGE_VISUAL_TIME_SCALE, 1e-9);
    }

    @Test
    void breakSealElementComesFromEnchantmentWithoutChangingFrozenEventContract() {
        GameEvent.BreakStrikeTriggered event = new GameEvent.BreakStrikeTriggered(
                7, 420.0, 500.0, 88);
        assertEquals(88, event.finalDamage(), "BreakStrikeTriggered 冻结四参契约应保持不变");

        GameJuiceManager juice = new GameJuiceManager(new java.util.Random(9L));
        assertEquals(Element.SONIC_STUN, juice.resolveBreakElement(),
                "无附魔时回落到声波天蓝");
        juice.setBreakElementSupplier(() -> Element.PURIFY_HEAT);
        assertEquals(Element.PURIFY_HEAT, juice.resolveBreakElement(),
                "「破！」印章颜色应跟随当前赋能元素");
    }

    @Test
    void campaignAugmentScheduleIsOnlyWavesOneThreeFiveAndBossWhileEndlessKeepsEveryWave() {
        assertTrue(CombatArenaSystem.shouldOfferAugmentAtWave(1, false, false));
        assertFalse(CombatArenaSystem.shouldOfferAugmentAtWave(2, false, false));
        assertTrue(CombatArenaSystem.shouldOfferAugmentAtWave(3, false, false));
        assertFalse(CombatArenaSystem.shouldOfferAugmentAtWave(4, false, false));
        assertTrue(CombatArenaSystem.shouldOfferAugmentAtWave(5, false, false));
        assertFalse(CombatArenaSystem.shouldOfferAugmentAtWave(6, false, false));
        assertTrue(CombatArenaSystem.shouldOfferAugmentAtWave(6, true, false),
                "Boss 波应保留一次三选一");
        for (int wave = 1; wave <= 99; wave++) {
            assertTrue(CombatArenaSystem.shouldOfferAugmentAtWave(wave, false, true),
                    "无尽模式每一波都应保留三选一");
        }
    }

    @Test
    void defeatCinematicPlaysCrystalTowerCollapseAndCompletesBeforeResult() {
        DefeatCinematicOverlay overlay = new DefeatCinematicOverlay(null);
        boolean[] finished = {false};
        overlay.setOnComplete(() -> finished[0] = true);
        overlay.trigger(132.0, 518.0, 248.0, 292.0, 520.0, 508.0);
        assertTrue(overlay.isActive());
        overlay.update(DefeatCinematicOverlay.DURATION * 0.5);
        assertTrue(overlay.isActive(), "失败演出应按时间轴完整播放");
        assertFalse(finished[0]);
        overlay.update(DefeatCinematicOverlay.DURATION);
        assertFalse(overlay.isActive());
        assertTrue(finished[0], "演出结束后必须回调进入结算页");
    }

    @Test
    void augmentThreeChoiceCanRerollOncePerOfferThenResetNextOffer() {
        TacticalAugmentSystem augments = new TacticalAugmentSystem(20261230L);
        assertTrue(augments.offerChoices("第 2 波 · 战地增幅三选一"));
        List<TacticalAugmentSystem.Augment> before = augments.getPendingOptions();
        assertEquals(3, before.size());
        assertTrue(augments.canReroll());

        assertTrue(augments.rerollChoices());
        assertFalse(augments.canReroll(), "每次三选一只能换牌一次");
        assertTrue(augments.isRerollUsed());
        assertFalse(augments.rerollChoices(), "第二次换牌必须被拒绝");
        assertEquals(3, augments.getPendingOptions().size());
        assertNotEquals(new HashSet<>(before), new HashSet<>(augments.getPendingOptions()),
                "换牌应给出与上一批不同的三选一组合");

        assertNotNull(augments.choose(0));
        assertTrue(augments.offerChoices("第 3 波 · 战地增幅三选一"));
        assertTrue(augments.canReroll(), "新一轮三选一应重置唯一一次换牌机会");
    }

    @Test
    void drawCardHasNoCooldownAndOnlyCostsDust() {
        UpperStrategySystem strategy = new UpperStrategySystem(
                new SimpleEventBus(), new InMemoryConfigRepository(), 20261230L, 1);
        strategy.setAutoSupplyEnabled(false);
        strategy.setEnhancedPacingEnabled(true);
        strategy.grantBonusBlueDust(100);
        int before = strategy.blueDust();
        for (int i = 0; i < 3; i++) {
            strategy.handle(new Command.DrawCard(), null);
        }
        assertEquals(3, strategy.handSize(), "抽牌无冷却，可连续抽取 3 张");
        assertEquals(before - 60, strategy.blueDust(), "仅扣除 3 x 20 蓝尘费用");
        assertEquals(0.0, strategy.getEmergencySupplyCooldownRemaining(), 1e-9);
        assertEquals(0.0, UpperStrategySystem.EMERGENCY_SUPPLY_COOLDOWN_SECONDS, 1e-9);
    }

    @Test
    void bossKeepsAdvancingAndShadowUsesModelRadiusAtProjectedFootCenter() {
        assertEquals(BeaconManager.DEFENSE_LINE_X + TideThroatBossController.BOSS_RADIUS + 8.0,
                TideThroatBossController.BOSS_STAND_X, 1e-6);
        assertTrue(TideThroatBossController.BOSS_STAND_X < 844.8,
                "Boss 最终拦截位应位于旧版 66% 站位线左侧，不再中途停驻");
        assertEquals(SpriteRenderer.BOSS_DRAW_SIZE * 0.5, SpriteRenderer.BOSS_SHADOW_RADIUS, 1e-9,
                "阴影水平半径取 Boss 建模最大边缘的一半");
        assertEquals(SpriteRenderer.BOSS_FOOT_Y, SpriteRenderer.BOSS_SHADOW_GROUND_Y, 1e-9,
                "阴影圆心投影到 Boss 行走基准线（地面）");
    }

    @Test
    void augmentRerollCommandIsWhitelistedForTacticalPauseReplay() {
        LocalInputCommandSource input = new LocalInputCommandSource();
        input.enqueue(new Command.CastCard(
                CombatArenaSystem.SLOT_RESERVED_REROLL_AUGMENT, 0, 0.0, false));
        List<Command> immediate = input.pollTacticalPauseCommands();
        assertEquals(1, immediate.size());
        assertInstanceOf(Command.CastCard.class, immediate.getFirst());
        assertEquals(CombatArenaSystem.SLOT_RESERVED_REROLL_AUGMENT,
                ((Command.CastCard) immediate.getFirst()).slotIndex(),
                "换牌指令必须能在 0.0x 弹窗暂停中即时落盘，保证回放确定性");
    }

    @Test
    void cardRarityMapsToNormalEliteLegendaryTiers() {
        CardView normal = new CardView(0, 101, "白垩热熔弹 I", Element.PURIFY_HEAT,
                EcologyFaction.CHALK_PURIFY, 1, 1, false);
        CardView elite = new CardView(1, 203, "地穹声波雷 II", Element.SONIC_STUN,
                EcologyFaction.NEUTRAL, 2, 2, false);
        CardView legendary = new CardView(2, 301, "白垩焚天矩阵", Element.PURIFY_HEAT,
                EcologyFaction.CHALK_PURIFY, 3, 3, false);

        assertEquals("普通", TacticalHudRenderer.resolveCardQualityLabel(normal));
        assertEquals("精英", TacticalHudRenderer.resolveCardQualityLabel(elite));
        assertEquals("传说", TacticalHudRenderer.resolveCardQualityLabel(legendary));
        assertEquals(1, TacticalHudRenderer.resolveCardQualityTier(normal));
        assertEquals(3, TacticalHudRenderer.resolveCardQualityTier(legendary));
    }

    @Test
    void campaignLevelsHaveFiveToSixWavesAndBossEndsLevelThree() {
        ConfigRepository config = new InMemoryConfigRepository();
        List<ConfigRepository.LevelDef> levels = config.loadLevels();
        assertEquals(3, levels.size());
        for (ConfigRepository.LevelDef level : levels) {
            assertTrue(level.waves().size() >= 5 && level.waves().size() <= 6,
                    "每关应扩充至 5–6 波");
        }
        assertEquals(5, levels.get(0).waves().size());
        assertEquals(5, levels.get(1).waves().size());
        assertEquals(6, levels.get(2).waves().size());

        ConfigRepository.WaveDef finalWave = levels.get(2).waves().getLast();
        assertTrue(finalWave.enemies().stream().anyMatch(e -> e.enemyId() == 5),
                "潮喉 Boss 必须位于 1-3 最终波");
    }

    @Test
    void laterWavesScaleEnemyHpAndDamageAndExposeCountdown() {
        assertEquals(1.0, WaveSpawner.campaignWaveHpMultiplier(1), 1e-9);
        assertEquals(1.32, WaveSpawner.campaignWaveHpMultiplier(5), 1e-9);
        assertEquals(1.16, WaveSpawner.campaignWaveDamageMultiplier(5), 1e-9);
        assertTrue(WaveSpawner.campaignWaveHpMultiplier(6) > WaveSpawner.campaignWaveHpMultiplier(5));

        ConfigRepository config = new InMemoryConfigRepository();
        SimpleEventBus bus = new SimpleEventBus();
        EnemyCombatSystem combat = new EnemyCombatSystem(bus, config);
        WaveSpawner spawner = new WaveSpawner(config, bus, 1);
        assertEquals(-1.0, spawner.getSecondsUntilNextWave(), "第 1 波未激活前不显示下一波倒计时");

        spawner.update(2.0, combat);
        assertEquals(1, spawner.getCurrentWave());
        assertEquals(16.0, spawner.getSecondsUntilNextWave(), 1e-6,
                "第 1 波激活后，下一波倒计时到 18.0s 应为 16s");
        assertTrue(spawner.getTotalPlannedEnemies() > 27, "扩充至 5 波后总怪数应增加");
    }
}
