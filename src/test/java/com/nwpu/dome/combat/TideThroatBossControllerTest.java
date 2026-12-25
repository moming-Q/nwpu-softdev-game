package com.nwpu.dome.combat;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TideThroatBossControllerTest {

    private SimpleEventBus eventBus;
    private EnemyCombatSystem combat;
    private BeaconManager beacon;
    private TideThroatBossController bossCtrl;
    private EnemyEntity boss;

    @BeforeEach
    void setUp() {
        eventBus = new SimpleEventBus();
        ConfigRepository cfg = new InMemoryConfigRepository();
        combat = new EnemyCombatSystem(eventBus, cfg);
        beacon = new BeaconManager(eventBus, cfg, 3);
        bossCtrl = new TideThroatBossController(eventBus);
        boss = combat.spawnEnemy(5, 960.0, 474.0, 46.0);
        bossCtrl.bindBoss(boss, 3);
    }

    @Test
    void phase1ShouldChargeEvery8SecondsAndBlastBeaconFor25WhenUninterrupted() {
        assertEquals(1, bossCtrl.getBossPhase());
        assertFalse(bossCtrl.isCharging());

        // 推进 7.9s 尚未开始蓄力
        bossCtrl.update(7.9, 3, beacon, null, req -> { });
        assertFalse(bossCtrl.isCharging());

        // 再推进 0.1s 恰好在 8.0s 进入蓄力
        bossCtrl.update(0.1, 3, beacon, null, req -> { });
        assertTrue(bossCtrl.isCharging());
        assertEquals(EnemyState.WINDUP, boss.getState());
        assertEquals(0.0, bossCtrl.getChargeProgress(), 1e-6);

        // 推进 1.5s 进度为 50%
        bossCtrl.update(1.5, 3, beacon, null, req -> { });
        assertEquals(0.5, bossCtrl.getChargeProgress(), 1e-6);

        // 再推进 1.5s 未被打断，轰击信标 -25
        bossCtrl.update(1.5, 3, beacon, null, req -> { });
        assertFalse(bossCtrl.isCharging());
        assertEquals(1, bossCtrl.getCompletedBlastCount());
        assertEquals(125, beacon.getHp(), "1-3 初始信标 150，未打断喷吐应扣 25");
    }

    @Test
    void sonicInterruptShouldCancelChargeStunDealBonusDamageAndExposeBoss() {
        List<GameEvent.BreakStrikeTriggered> breaks = new ArrayList<>();
        eventBus.subscribe(GameEvent.BreakStrikeTriggered.class, breaks::add);

        bossCtrl.update(8.0, 3, beacon, null, req -> { });
        assertTrue(bossCtrl.isCharging());

        int hpBefore = boss.getHp();
        assertTrue(bossCtrl.tryInterruptCharge(boss, combat));
        assertFalse(bossCtrl.isCharging());
        assertTrue(boss.isStunned());
        assertTrue(bossCtrl.isExposed());
        assertEquals(1, bossCtrl.getInterruptCount());
        assertEquals(hpBefore - TideThroatBossController.INTERRUPT_BREAK_DAMAGE, boss.getHp());
        assertEquals(150, beacon.getHp(), "被打断后不应再轰击信标");
        assertEquals(1, breaks.size());

        // 易伤窗口期间伤害乘以 1.35x
        TideThroatBossController.BossDamageResolution exposedHit = bossCtrl.resolveBossDamage(
                boss, 100, Element.PURIFY_HEAT, false
        );
        assertEquals(135, exposedHit.hpDamage());

        // 重复打断无效
        assertFalse(bossCtrl.tryInterruptCharge(boss, combat));
    }

    @Test
    void phase2ShouldPublishEventBoostSpeedAndSummonMitesAndMoths() {
        List<GameEvent.WaveOrBossChanged> phaseEvents = new ArrayList<>();
        List<TideThroatBossController.SummonRequest> summons = new ArrayList<>();
        eventBus.subscribe(GameEvent.WaveOrBossChanged.class, phaseEvents::add);

        // 血量降至 70%（1400 * 0.7 = 980）
        boss.takeDamage(420);
        double xBeforePhase2 = boss.getX();
        bossCtrl.update(1.0, 3, beacon, null, summons::add);

        assertEquals(2, bossCtrl.getBossPhase());
        assertEquals(1, phaseEvents.size());
        assertEquals(TideThroatBossController.PHASE_2_TITLE, phaseEvents.getFirst().title());
        assertTrue(phaseEvents.getFirst().bossPhaseChanged());
        assertEquals(2, phaseEvents.getFirst().bossPhase());

        double expectedDist = boss.getSpeed() * TideThroatBossController.PHASE_2_SPEED_MULTIPLIER * 1.0;
        assertEquals(expectedDist, xBeforePhase2 - boss.getX(), 1e-6, "二阶段移速应提升为 1.35x");

        assertEquals(5, summons.size(), "进入二阶段应立刻召唤 3 只灰螨 + 2 只空中闪蛾");
        long moths = summons.stream().filter(s -> s.enemyDefId() == WaveSpawner.FLASH_MOTH_ID).count();
        assertEquals(2, moths);
        assertTrue(summons.stream()
                .filter(s -> s.enemyDefId() == WaveSpawner.FLASH_MOTH_ID)
                .allMatch(s -> Math.abs(s.y() - WaveSpawner.AIR_MOTH_Y) < 1e-6));
    }

    @Test
    void phase3ShouldRefreshShieldSwitchToFastChargeAndHandleShieldBreak() {
        List<GameEvent.WaveOrBossChanged> phaseEvents = new ArrayList<>();
        eventBus.subscribe(GameEvent.WaveOrBossChanged.class, phaseEvents::add);

        // 单次巨量伤害从 100% 直跌 30%（420 HP），2/3 两阶段必须都依次触发
        boss.takeDamage(980);
        bossCtrl.update(0.1, 3, beacon, null, req -> { });

        assertEquals(3, bossCtrl.getBossPhase());
        assertEquals(2, phaseEvents.size());
        assertEquals(TideThroatBossController.PHASE_2_TITLE, phaseEvents.get(0).title());
        assertEquals(TideThroatBossController.PHASE_3_TITLE, phaseEvents.get(1).title());
        assertTrue(boss.isShielded());
        assertEquals(TideThroatBossController.PHASE_3_SHIELD_HP, bossCtrl.getShieldHp());

        // 三阶段高频蓄力：5.0s 内必触发
        bossCtrl.update(4.9, 3, beacon, null, req -> { });
        assertTrue(bossCtrl.isCharging(), "三阶段蓄力间隔缩短为 5.0s");

        // 高热攻击对护盾 1.4x：100 * 1.4 = 140
        TideThroatBossController.BossDamageResolution r1 = bossCtrl.resolveBossDamage(
                boss, 100, Element.PURIFY_HEAT, false
        );
        assertEquals(140, r1.shieldDamage());
        assertEquals(0, r1.hpDamage());
        assertEquals(120, bossCtrl.getShieldHp());

        // 再来一次高热破盾并溢出 20 * 1.35 = 27
        TideThroatBossController.BossDamageResolution r2 = bossCtrl.resolveBossDamage(
                boss, 100, Element.PURIFY_HEAT, false
        );
        assertTrue(r2.shieldBroken());
        assertEquals(120, r2.shieldDamage());
        assertEquals(27, r2.hpDamage());
        assertFalse(boss.isShielded());
        assertTrue(bossCtrl.isExposed());
    }

    @Test
    void renderShouldBeSafeWithNullGraphicsContext() {
        bossCtrl.update(8.0, 3, beacon, null, req -> { });
        assertTrue(bossCtrl.isCharging());
        assertDoesNotThrow(() -> bossCtrl.render(null));
    }
}
