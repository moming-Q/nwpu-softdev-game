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

class RustHoundArmorBehaviorTest {

    private SimpleEventBus eventBus;
    private EnemyCombatSystem enemyCombatSystem;
    private RustHoundArmorBehavior behavior;
    private EnemyEntity hound;

    @BeforeEach
    void setUp() {
        eventBus = new SimpleEventBus();
        enemyCombatSystem = new EnemyCombatSystem(eventBus, new InMemoryConfigRepository());
        behavior = new RustHoundArmorBehavior();
        hound = enemyCombatSystem.spawnEnemy(4, 520.0, 506.0, 26.0);
        behavior.register(hound);
    }

    @Test
    void shouldInitializeWithFullShieldAndShieldedState() {
        assertTrue(RustHoundArmorBehavior.isRustHound(hound));
        assertTrue(hound.isShielded());
        assertEquals(EnemyState.SHIELDED, hound.getState());
        assertEquals(RustHoundArmorBehavior.DEFAULT_MAX_SHIELD_HP, behavior.getShieldHp(hound.getId()));
        assertEquals(RustHoundArmorBehavior.DEFAULT_MAX_SHIELD_HP, behavior.getMaxShieldHp(hound.getId()));
        assertFalse(behavior.isVulnerable(hound.getId()));
    }

    @Test
    void nonArmorBreakAttackShouldBeReducedAndAbsorbedByShield() {
        int beforeShield = behavior.getShieldHp(hound.getId());
        int beforeHp = hound.getHp();

        RustHoundArmorBehavior.DamageResolution res = behavior.resolveDamage(
                hound, 40, Element.SPORE_SLOW, false, eventBus
        );

        assertTrue(res.damageReduced());
        assertFalse(res.shieldBroken());
        assertEquals(18, res.shieldDamage(), "40 * 0.45 应减伤至 18 点护盾伤害");
        assertEquals(0, res.hpDamage(), "护盾未击破前本体不掉血");
        assertEquals(beforeShield - 18, behavior.getShieldHp(hound.getId()));
        assertEquals(beforeHp, hound.getHp());
    }

    @Test
    void heatAttackShouldDealBonusShieldDamageAndBreakIntoVulnerableState() {
        List<GameEvent.BreakStrikeTriggered> breakEvents = new ArrayList<>();
        List<RustHoundArmorBehavior.ShieldBrokenEvent> listenerEvents = new ArrayList<>();
        eventBus.subscribe(GameEvent.BreakStrikeTriggered.class, breakEvents::add);
        behavior.setShieldBrokenListener(listenerEvents::add);

        // 80 * 1.60 = 128 > 120，击破护盾并产生 8 点溢出伤，溢出乘 1.35 => 11
        RustHoundArmorBehavior.DamageResolution res = behavior.resolveDamage(
                hound, 80, Element.PURIFY_HEAT, false, eventBus
        );

        assertTrue(res.shieldBroken());
        assertFalse(res.damageReduced());
        assertEquals(120, res.shieldDamage());
        assertEquals(11, res.hpDamage());
        assertTrue(res.vulnerableBonusApplied());

        assertFalse(hound.isShielded());
        assertEquals(EnemyState.ARMOR_BROKEN, hound.getState());
        assertEquals(0, behavior.getShieldHp(hound.getId()));
        assertTrue(behavior.isVulnerable(hound.getId()));
        assertTrue(hound.isStunned(), "破盾瞬间应进入硬直眩晕");
        assertEquals(1, behavior.getTotalShieldBreaks());
        assertEquals(1, breakEvents.size());
        assertEquals(1, listenerEvents.size());
        assertEquals(Element.PURIFY_HEAT, listenerEvents.getFirst().breakerElement());

        List<RustHoundArmorBehavior.ShieldBrokenEvent> drained = behavior.drainShieldBrokenEvents();
        assertEquals(1, drained.size());
        assertTrue(behavior.drainShieldBrokenEvents().isEmpty());
    }

    @Test
    void sonicAndMeleeShouldApplyHigherBreakMultipliers() {
        RustHoundArmorBehavior.DamageResolution sonicRes = behavior.resolveDamage(
                hound, 20, Element.SONIC_STUN, false, eventBus
        );
        assertEquals(28, sonicRes.shieldDamage(), "声波破甲应为 20 * 1.40 = 28");

        RustHoundArmorBehavior.DamageResolution meleeRes = behavior.resolveDamage(
                hound, 20, null, true, eventBus
        );
        assertEquals(26, meleeRes.shieldDamage(), "纯物理近战破甲应为 20 * 1.30 = 26");

        RustHoundArmorBehavior.DamageResolution enchantMeleeRes = behavior.resolveDamage(
                hound, 20, Element.PURIFY_HEAT, true, eventBus
        );
        assertEquals(36, enchantMeleeRes.shieldDamage(), "附魔近战破甲应为 20 * 1.80 = 36");
    }

    @Test
    void statusPressureShouldShatterShieldWhenDepleted() {
        List<GameEvent.BreakStrikeTriggered> breakEvents = new ArrayList<>();
        eventBus.subscribe(GameEvent.BreakStrikeTriggered.class, breakEvents::add);

        assertFalse(behavior.applyStatusPressure(hound, Element.SPORE_SLOW, 2.0, eventBus));
        assertFalse(behavior.applyStatusPressure(hound, Element.PURIFY_HEAT, 2.0, eventBus));
        assertFalse(behavior.applyStatusPressure(hound, Element.SONIC_STUN, 2.0, eventBus));
        assertFalse(behavior.applyStatusPressure(hound, Element.PURIFY_HEAT, 2.0, eventBus));
        assertEquals(15, behavior.getShieldHp(hound.getId()));

        assertTrue(behavior.applyStatusPressure(hound, Element.SONIC_STUN, 1.5, eventBus));
        assertFalse(hound.isShielded());
        assertEquals(EnemyState.ARMOR_BROKEN, hound.getState());
        assertEquals(1, breakEvents.size());
    }

    @Test
    void vulnerableWindowShouldAmplifyDamageAndExpireAfterDuration() {
        behavior.resolveDamage(hound, 100, Element.PURIFY_HEAT, false, eventBus);
        assertTrue(behavior.isVulnerable(hound.getId()));

        RustHoundArmorBehavior.DamageResolution duringVuln = behavior.resolveDamage(
                hound, 40, Element.SPORE_SLOW, false, eventBus
        );
        assertTrue(duringVuln.vulnerableBonusApplied());
        assertEquals(54, duringVuln.hpDamage(), "脆弱期间应受 40 * 1.35 = 54 伤害");

        // 推进超过脆弱时长 4.5s
        behavior.updateAndMove(hound, 240.0, 506.0, 240.0, 5.0);
        assertFalse(behavior.isVulnerable(hound.getId()));

        RustHoundArmorBehavior.DamageResolution afterVuln = behavior.resolveDamage(
                hound, 40, Element.SPORE_SLOW, false, eventBus
        );
        assertFalse(afterVuln.vulnerableBonusApplied());
        assertEquals(40, afterVuln.hpDamage());
    }

    @Test
    void shouldApproachThenWindupThenChargeAndTriggerBite() {
        // 初始 X=520，距离防线 240 为 280 > 260，先正常接近
        RustHoundArmorBehavior.MovementResult approach = behavior.updateAndMove(
                hound, 240.0, 506.0, 240.0, 0.5
        );
        assertFalse(approach.windingUp());
        assertFalse(approach.charging());
        assertEquals(-24.0, approach.dx(), 1e-6);
        assertEquals(496.0, hound.getX(), 1e-6);

        // 距离 251 <= 260，进入蓄势前摇 WINDUP
        RustHoundArmorBehavior.MovementResult windupStart = behavior.updateAndMove(
                hound, 240.0, 506.0, 240.0, 0.1
        );
        assertTrue(windupStart.windingUp());
        assertEquals(EnemyState.WINDUP, hound.getState());
        assertTrue(behavior.isWindingUp(hound.getId()));
        assertEquals(0.0, windupStart.dx(), 1e-9);

        // 完成 0.55s 蓄势后转入高速扑咬 CHARGING
        RustHoundArmorBehavior.MovementResult chargeStart = behavior.updateAndMove(
                hound, 240.0, 506.0, 240.0, RustHoundArmorBehavior.CHARGE_WINDUP_SECONDS
        );
        assertTrue(chargeStart.charging());
        assertEquals(EnemyState.ATTACKING, hound.getState());

        // 推进冲锋位移（48 * 2.35 = 112.8 px/s，0.3s ≈ 33.84）
        double xBeforeCharge = hound.getX();
        RustHoundArmorBehavior.MovementResult charging = behavior.updateAndMove(
                hound, 240.0, 506.0, 240.0, 0.3
        );
        assertTrue(xBeforeCharge - hound.getX() > 30.0, "前冲速度应显著高于普通步速");
        assertTrue(charging.dx() < 0.0);

        // 模拟贴近目标触发扑咬结束
        hound.setPosition(290.0, 506.0);
        RustHoundArmorBehavior.MovementResult bite = behavior.updateAndMove(
                hound, 240.0, 506.0, 240.0, 0.3
        );
        assertTrue(bite.biteTriggered());
        assertFalse(behavior.isCharging(hound.getId()));
        assertEquals(EnemyState.SHIELDED, hound.getState());
    }

    @Test
    void stunShouldCancelWindupAndPreventMovement() {
        hound.setPosition(400.0, 506.0);
        behavior.updateAndMove(hound, 240.0, 506.0, 240.0, 0.1);
        assertTrue(behavior.isWindingUp(hound.getId()));

        hound.applyStun(1.0);
        RustHoundArmorBehavior.MovementResult stunned = behavior.updateAndMove(
                hound, 240.0, 506.0, 240.0, 0.2
        );
        assertFalse(stunned.windingUp());
        assertFalse(stunned.charging());
        assertFalse(behavior.isWindingUp(hound.getId()));
        assertEquals(0.0, stunned.dx(), 1e-9);
        assertEquals(400.0, hound.getX(), 1e-9);
        assertEquals(EnemyState.SHIELDED, hound.getState());
    }

    @Test
    void shouldIgnoreNonRustHoundEntitiesAndRejectInvalidArguments() {
        EnemyEntity mite = enemyCombatSystem.spawnEnemy(1, 500.0, 508.0, 18.0);
        behavior.register(mite);
        assertEquals(0, behavior.getShieldHp(mite.getId()));

        ConfigRepository.EnemyDef custom = new ConfigRepository.EnemyDef(
                99, "假怪", 50, 10.0, 5, 1, 10, "OTHER", false, false, false
        );
        EnemyEntity other = new EnemyEntity(99, custom, 500.0, 500.0);
        assertFalse(RustHoundArmorBehavior.isRustHound(other));

        assertThrows(IllegalArgumentException.class, () -> new RustHoundArmorBehavior(0));
        assertThrows(IllegalArgumentException.class,
                () -> behavior.resolveDamage(hound, -5, Element.PURIFY_HEAT, false, eventBus));
        assertThrows(IllegalArgumentException.class,
                () -> behavior.updateAndMove(hound, 240.0, 506.0, 240.0, -0.1));
    }
}
