package com.nwpu.dome.combat;

import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.PlayerView;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LowerPlayerControllerTest {

    private static EnemyView miteAt(int id, double x, double y, boolean stunned, boolean slowed) {
        return new EnemyView(id, 1, "灰螨", x, y, 18.0, 60, 60,
                false, false, 0, stunned, slowed, false, 0);
    }

    @Test
    void upperOnlyModeShouldReturnInactiveAndIgnoreCommands() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        LowerPlayerController player = new LowerPlayerController(bus, cfg, GameMode.UPPER_ONLY);

        assertFalse(player.isActive());
        assertFalse(player.snapshot().active());
        player.handle(new Command.Move(1));
        player.handle(new Command.Attack());
        player.update(0.2, null, List.of(miteAt(1, 400.0, 510.0, false, false)));
        assertEquals(0, player.getTotalAttacksPerformed());
        assertTrue(player.drainSlashCues().isEmpty());
    }

    @Test
    void shouldSupportMoveJumpDoubleJumpAndDashWithInvulnAndAfterimages() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        LowerPlayerController player = new LowerPlayerController(bus, cfg, GameMode.DUAL_SYNC);

        assertTrue(player.isActive());
        PlayerView initial = player.snapshot();
        assertTrue(initial.active());
        assertEquals(LowerPlayerController.INITIAL_X, initial.x(), 1e-6);

        // 右移
        player.handle(new Command.Move(1));
        player.update(0.25, null, List.of());
        assertTrue(player.getX() > LowerPlayerController.INITIAL_X + 60.0);
        assertEquals(1, player.getFacing());

        // 起跳 + 空中二段跳
        player.handle(new Command.Move(0));
        player.handle(new Command.Jump());
        player.update(0.05, null, List.of());
        assertFalse(player.isOnGround());
        assertEquals(1, player.getAirJumpsRemaining());

        player.handle(new Command.Jump());
        player.update(0.05, null, List.of());
        assertEquals(0, player.getAirJumpsRemaining());
        assertTrue(player.getVy() < -350.0, "二段跳应重新赋予向上速度");

        // 落地后触发冲刺并检查无敌帧与残影队列
        for (int i = 0; i < 60; i++) {
            player.update(1.0 / 60.0, null, List.of());
        }
        assertTrue(player.isOnGround());
        double xBeforeDash = player.getX();
        player.handle(new Command.Dash());
        player.update(0.06, null, List.of());
        assertTrue(player.isDashing());
        assertTrue(player.isInvincible());
        assertTrue(player.getX() > xBeforeDash + 30.0);
        assertFalse(player.applyDamage(50, player.getX() + 10.0), "冲刺无敌期间应免疫伤害");

        List<LowerPlayerController.DashCue> dashes = player.drainDashCues();
        assertFalse(dashes.isEmpty());
        assertTrue(player.drainDashCues().isEmpty());
    }

    @Test
    void threeHitComboShouldLungeExactDistancesAndEmitSlashCues() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        LowerPlayerController player = new LowerPlayerController(bus, cfg, GameMode.DUAL_SYNC);

        double x0 = player.getX();
        player.handle(new Command.Attack());
        player.update(0.016, null, List.of());
        assertEquals(LowerPlayerController.AttackPhase.WINDUP, player.getAttackPhase());
        assertEquals(x0, player.getX(), 1e-6, "前摇阶段尚未突进");
        player.update(0.06, null, List.of());
        assertEquals(LowerPlayerController.AttackType.COMBO_1, player.getLastAttackType());
        assertEquals(x0 + LowerPlayerController.COMBO_STEP_1_LUNGE, player.getX(), 1e-6);

        // 完成第 1 段剩余时长进入第 2 段
        player.update(0.25, null, List.of());
        double x1 = player.getX();
        player.handle(new Command.Attack());
        player.update(0.016, null, List.of());
        assertEquals(LowerPlayerController.AttackPhase.WINDUP, player.getAttackPhase());
        player.update(0.07, null, List.of());
        assertEquals(LowerPlayerController.AttackType.COMBO_2, player.getLastAttackType());
        assertEquals(x1 + LowerPlayerController.COMBO_STEP_2_LUNGE, player.getX(), 1e-6);

        // 完成第 2 段剩余时长进入第 3 段重劈
        player.update(0.26, null, List.of());
        double x2 = player.getX();
        player.handle(new Command.Attack());
        player.update(0.016, null, List.of());
        assertEquals(LowerPlayerController.AttackPhase.WINDUP, player.getAttackPhase());
        player.update(0.15, null, List.of());
        assertEquals(LowerPlayerController.AttackType.COMBO_3, player.getLastAttackType());
        assertEquals(x2 + LowerPlayerController.COMBO_STEP_3_LUNGE, player.getX(), 1e-6);

        List<LowerPlayerController.SlashCue> slashes = player.drainSlashCues();
        assertEquals(3, slashes.size());
        assertTrue(player.drainSlashCues().isEmpty());

        // 完成第 3 段收刀停顿且超过 0.45s 后重置回第 1 段
        player.update(0.90, null, List.of());
        player.handle(new Command.Attack());
        player.update(0.016, null, List.of());
        player.update(0.06, null, List.of());
        assertEquals(LowerPlayerController.AttackType.COMBO_1, player.getLastAttackType());
    }

    @Test
    void dashThrustAndAirCleaveShouldHitTargetsAndTriggerEnchantAndBreakStrike() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        LowerPlayerController player = new LowerPlayerController(bus, cfg, GameMode.DUAL_SYNC);
        List<GameEvent.DamageRequest> dmgEvents = new ArrayList<>();
        List<GameEvent.BreakStrikeTriggered> breakEvents = new ArrayList<>();
        List<GameEvent.StatusRequest> statusEvents = new ArrayList<>();
        bus.subscribe(GameEvent.DamageRequest.class, dmgEvents::add);
        bus.subscribe(GameEvent.BreakStrikeTriggered.class, breakEvents::add);
        bus.subscribe(GameEvent.StatusRequest.class, statusEvents::add);

        // 武器附魔高热
        bus.publish(new GameEvent.WeaponEnchanted(Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 5.0));
        assertEquals(Element.PURIFY_HEAT, player.getEnchantElement());

        // 冲刺穿刺斩命中被眩晕目标 -> 触发 1.6x 破绽暴击 + fromMelee=true
        EnemyView stunnedMite = miteAt(10, 490.0, 510.0, true, false);
        player.handle(new Command.Dash());
        player.update(0.02, null, List.of(stunnedMite));
        player.handle(new Command.Attack());
        player.update(0.02, null, List.of(stunnedMite));

        assertEquals(LowerPlayerController.AttackType.DASH_THRUST, player.getLastAttackType());
        assertEquals(1, breakEvents.size());
        assertEquals(1, dmgEvents.size());
        assertTrue(dmgEvents.getFirst().fromMelee());
        assertEquals(Element.PURIFY_HEAT, dmgEvents.getFirst().element());
        assertTrue(dmgEvents.getFirst().baseAmount() > 100, "附魔 + 高热加成 + 1.6x 破绽应显著提升伤害");
        assertTrue(player.consumePendingBreakStrike(10));

        // 等待冲刺结束再测试附魔声波 + 空中劈砍命中 y=340 闪蛾
        for (int i = 0; i < 12; i++) {
            player.update(1.0 / 60.0, null, List.of());
        }
        bus.publish(new GameEvent.WeaponEnchanted(Element.SONIC_STUN, EcologyFaction.NEUTRAL, 5.0));
        EnemyView moth = new EnemyView(11, 2, "闪蛾", player.getX() + 70.0, 340.0, 20.0,
                80, 80, true, false, 0, false, false, false, 0);
        player.handle(new Command.Jump());
        for (int i = 0; i < 16; i++) {
            player.update(1.0 / 60.0, null, List.of(moth));
        }
        assertFalse(player.isOnGround());
        player.handle(new Command.Attack());
        player.update(0.02, null, List.of(moth));
        assertEquals(LowerPlayerController.AttackType.AIR_CLEAVE, player.getLastAttackType());
        assertTrue(statusEvents.stream().anyMatch(s -> s.targetEnemyId() == 11 && s.element() == Element.SONIC_STUN));
    }

    @Test
    void shouldEnterDownedAndReviveAfter3Seconds() {
        SimpleEventBus bus = new SimpleEventBus();
        LowerPlayerController player = new LowerPlayerController(bus, new InMemoryConfigRepository(), GameMode.DUAL_SYNC);

        assertTrue(player.applyDamage(120, player.getX() + 50.0));
        assertTrue(player.isDowned());
        assertEquals(0, player.getHp());

        player.update(2.9, null, List.of());
        assertTrue(player.isDowned());

        player.update(0.2, null, List.of());
        assertFalse(player.isDowned());
        assertEquals(LowerPlayerController.MAX_HP / 2, player.getHp());
    }

    @Test
    void autoAssistShouldDeterministicallyChaseAndStrikeEnemies() {
        ConfigRepository cfg = new InMemoryConfigRepository();
        SimpleEventBus busA = new SimpleEventBus();
        SimpleEventBus busB = new SimpleEventBus();
        LowerPlayerController aiA = new LowerPlayerController(busA, cfg, GameMode.AI_ASSIST_UPPER);
        LowerPlayerController aiB = new LowerPlayerController(busB, cfg, GameMode.AI_ASSIST_UPPER);

        aiA.setAutoAssistEnabled(true);
        aiB.setAutoAssistEnabled(true);
        EnemyView target = miteAt(5, 760.0, 510.0, true, false);

        for (int i = 0; i < 120; i++) {
            aiA.update(1.0 / 60.0, null, List.of(target));
            aiB.update(1.0 / 60.0, null, List.of(target));
        }

        assertEquals(aiA.getX(), aiB.getX(), 1e-9);
        assertEquals(aiA.getTotalAttacksPerformed(), aiB.getTotalAttacksPerformed());
        assertTrue(aiA.getTotalAttacksPerformed() > 0, "自动走砍 AI 应追击敌人并挥刀");
        assertTrue(aiA.getTotalBreakStrikes() > 0, "自动走砍 AI 命中控场目标应触发破绽暴击");
    }
}
