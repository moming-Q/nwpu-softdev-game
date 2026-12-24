package com.nwpu.dome;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.engine.AudioEngine;
import com.nwpu.dome.engine.GameJuiceManager;
import com.nwpu.dome.engine.LocalInputCommandSource;
import com.nwpu.dome.engine.P5CutInOverlay;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 《地穹之上》阶段 B 无头单元测试：覆盖 P5 Cut-in 特写时序、打击感管理器、
 * 对象池复用、输入缓冲窗口与音效音量抖动钳制。
 */
class StageBJuiceAndCutInTest {

    @Test
    void p5CutInTimelineFreezesWorldFiresImpactOnceAndCompletesAt065Seconds() {
        P5CutInOverlay overlay = new P5CutInOverlay(null);
        Runnable noop = () -> {};

        overlay.trigger(20, noop);
        assertEquals(P5CutInOverlay.Theme.PURIFY, overlay.getActiveTheme());

        overlay.trigger(80, noop);
        assertEquals(P5CutInOverlay.Theme.SYMBIOSIS, overlay.getActiveTheme());

        AtomicInteger impactCount = new AtomicInteger(0);
        overlay.trigger(50, impactCount::incrementAndGet);
        assertEquals(P5CutInOverlay.Theme.RESONANCE, overlay.getActiveTheme());
        assertTrue(overlay.isActive());
        assertTrue(overlay.isWorldFrozen());
        assertFalse(overlay.isImpactFired());
        assertEquals(0, impactCount.get());

        // 0.00..0.47s 期间世界持续冻结，回调未触发
        for (int i = 0; i < 47; i++) {
            overlay.update(0.01);
            assertTrue(overlay.isActive());
            assertTrue(overlay.isWorldFrozen(), "0.47s 内世界时钟应保持冻结，elapsed=" + overlay.getElapsed());
            assertFalse(overlay.isImpactFired());
            assertEquals(0, impactCount.get());
        }

        // 推进至 >= 0.48s（约 0.49s）：精确触发 1 次回调，世界仍冻结
        overlay.update(0.02);
        assertTrue(overlay.getElapsed() >= P5CutInOverlay.IMPACT_TIME);
        assertTrue(overlay.isImpactFired());
        assertEquals(1, impactCount.get());
        assertTrue(overlay.isWorldFrozen());
        assertTrue(overlay.isActive());

        // 继续推进至仍低于 0.55s，不重复触发
        overlay.update(0.04);
        assertEquals(1, impactCount.get());
        assertTrue(overlay.isWorldFrozen());
        assertTrue(overlay.isActive());

        // 推进至 >= 0.55s（约 0.56s）：解除世界冻结，动画仍未结束
        overlay.update(0.03);
        assertTrue(overlay.getElapsed() >= P5CutInOverlay.WORLD_FREEZE_DURATION);
        assertFalse(overlay.isWorldFrozen());
        assertTrue(overlay.isActive());
        assertEquals(1, impactCount.get());

        // 超过 0.65s：动画完整结束并保持回调仅执行 1 次
        overlay.update(0.10);
        assertFalse(overlay.isActive());
        assertFalse(overlay.isWorldFrozen());
        assertEquals(1, impactCount.get());
    }

    @Test
    void gameJuiceHitstopAndTraumaSquaredShakeDecayCorrectly() {
        GameJuiceManager juice = new GameJuiceManager(new Random(12345L));

        // 分层顿帧：轻击后触发破绽重击不被缩短，反向触发轻击也不得缩短重击
        juice.triggerHitstop(GameJuiceManager.HITSTOP_LIGHT);
        assertTrue(juice.isHitstopActive());
        assertEquals(GameJuiceManager.HITSTOP_LIGHT, juice.getHitstopRemaining(), 1e-9);

        juice.triggerHitstop(GameJuiceManager.HITSTOP_BREAK);
        assertEquals(GameJuiceManager.HITSTOP_BREAK, juice.getHitstopRemaining(), 1e-9);

        juice.triggerHitstop(GameJuiceManager.HITSTOP_LIGHT);
        assertEquals(GameJuiceManager.HITSTOP_BREAK, juice.getHitstopRemaining(), 1e-9);

        juice.update(0.05);
        assertTrue(juice.isHitstopActive());
        assertEquals(GameJuiceManager.HITSTOP_BREAK - 0.05, juice.getHitstopRemaining(), 1e-9);

        juice.update(0.06);
        assertFalse(juice.isHitstopActive());
        assertEquals(0.0, juice.getHitstopRemaining(), 1e-9);

        // Trauma² 衰减震屏与 [0, 1] 钳制
        juice.addTrauma(0.8);
        assertEquals(0.8, juice.getTrauma(), 1e-9);

        juice.update(0.016);
        double trauma = juice.getTrauma();
        assertTrue(trauma > 0.0 && trauma <= 1.0);
        double maxOffset = 18.0 * trauma * trauma;
        assertTrue(Math.abs(juice.getShakeOffsetX()) <= maxOffset + 1e-9);
        assertTrue(Math.abs(juice.getShakeOffsetY()) <= maxOffset + 1e-9);
        assertTrue(Math.abs(juice.getShakeOffsetX()) > 0.0 || Math.abs(juice.getShakeOffsetY()) > 0.0,
                "震屏激活时应产生非零偏移");

        // 叠加创伤值不得突破 1.0
        juice.addTrauma(0.9);
        assertEquals(1.0, juice.getTrauma(), 1e-9);

        // 推进 1.0s（单步上限 0.10s），trauma 与偏移归零
        for (int i = 0; i < 10; i++) {
            juice.update(0.10);
        }
        assertEquals(0.0, juice.getTrauma(), 1e-9);
        assertEquals(0.0, juice.getShakeOffsetX(), 1e-9);
        assertEquals(0.0, juice.getShakeOffsetY(), 1e-9);
    }

    @Test
    void gameJuiceSquashStretchAndBreakStampViaEventBus() {
        SimpleEventBus bus = new SimpleEventBus();
        GameJuiceManager juice = new GameJuiceManager(new Random(7L));
        juice.bindToEventBus(bus);

        bus.publish(new GameEvent.BreakStrikeTriggered(42, 600.0, 320.0, 250));
        assertEquals(GameJuiceManager.HITSTOP_BREAK, juice.getHitstopRemaining(), 1e-9);
        assertTrue(juice.getTrauma() > 0.0);
        assertTrue(juice.getActiveStampCount() >= 1);
        assertTrue(juice.getActivePopupCount() >= 1);
        assertTrue(juice.getActiveShockwaveCount() >= 1);

        bus.publish(new GameEvent.DamageRequest(99, 30, Element.SPORE_SLOW, false));
        assertTrue(juice.getEnemyScaleX(99) < 1.0);
        assertTrue(juice.getEnemyScaleY(99) > 1.0);
        assertTrue(juice.isEnemyHitFlashing(99));

        // 推进 0.5s（分 5 步避免单步 0.10s 钳制）
        for (int i = 0; i < 5; i++) {
            juice.update(0.10);
        }
        assertEquals(1.0, juice.getEnemyScaleX(99), 0.02);
        assertEquals(1.0, juice.getEnemyScaleY(99), 0.02);
        assertFalse(juice.isEnemyHitFlashing(99));
    }

    @Test
    void gameJuiceDustOrbsFlyAlongBezierAndPulseHudOnArrival() {
        SimpleEventBus bus = new SimpleEventBus();
        GameJuiceManager juice = new GameJuiceManager(new Random(2026L));
        juice.bindToEventBus(bus);

        bus.publish(new GameEvent.EnemyKilled(1, 101, 700.0, 400.0, 10, 50, true));
        assertEquals(3, juice.getActiveDustOrbCount());

        // F5 演示补蓝尘（enemyId == -1）不产生蓝尘飞球
        bus.publish(new GameEvent.EnemyKilled(-1, 101, 700.0, 400.0, 10, 50, false));
        assertEquals(3, juice.getActiveDustOrbCount());

        double maxHudScale = juice.getBlueDustHudScale();
        for (int i = 0; i < 48; i++) {
            juice.update(1.0 / 60.0);
            maxHudScale = Math.max(maxHudScale, juice.getBlueDustHudScale());
        }

        assertEquals(0, juice.getActiveDustOrbCount());
        assertTrue(maxHudScale > 1.0, "蓝尘飞球抵达 HUD 后应触发缩放弹跳脉冲");
        assertTrue(juice.getDustOrbPool().getReusedCount() >= 3);

        // 再次生成验证对象池归还后可继续复用
        long reusedBefore = juice.getDustOrbPool().getReusedCount();
        bus.publish(new GameEvent.EnemyKilled(2, 102, 740.0, 380.0, 10, 50, false));
        assertEquals(3, juice.getActiveDustOrbCount());
        assertEquals(reusedBefore + 3, juice.getDustOrbPool().getReusedCount());
    }

    @Test
    void gameJuiceMeleeSlashAndDashAfterimageUseObjectPools() {
        GameJuiceManager juice = new GameJuiceManager(new Random(99L));
        assertEquals(0, juice.getActiveSlashCount());
        assertEquals(0, juice.getActiveAfterimageCount());

        juice.spawnMeleeSlash(400.0, 350.0, 1, 1, Element.PURIFY_HEAT);
        juice.spawnMeleeSlash(420.0, 350.0, -1, 3, Element.SONIC_STUN);
        juice.spawnDashAfterimage(380.0, 350.0, 1);
        juice.spawnDashAfterimage(360.0, 350.0, 1);

        assertEquals(2, juice.getActiveSlashCount());
        assertEquals(2, juice.getActiveAfterimageCount());

        for (int i = 0; i < 10; i++) {
            juice.update(0.10);
        }
        assertEquals(0, juice.getActiveSlashCount());
        assertEquals(0, juice.getActiveAfterimageCount());
    }

    @Test
    void localInputCommandSourceBuffersActionsFor012SecondsAndExpires() {
        LocalInputCommandSource input = new LocalInputCommandSource();
        assertEquals(0.12, input.getBufferWindowSeconds(), 1e-9);

        input.bufferActionAtTick(new Command.Attack(), 100L);
        input.bufferActionAtTick(new Command.Dash(), 100L);
        assertEquals(2, input.getBufferedActionCount());

        // tick 105（约 0.083s < 0.12s）：成功取出首条缓冲指令
        Optional<Command> consumed = input.consumeBufferedAction(105L, null);
        assertTrue(consumed.isPresent());
        assertInstanceOf(Command.Attack.class, consumed.get());
        assertEquals(1, input.getBufferedActionCount());

        // tick 115（约 0.25s > 0.12s）：剩余指令过期淘汰，返回空 Optional
        Optional<Command> expired = input.consumeBufferedAction(115L, null);
        assertTrue(expired.isEmpty());
        assertEquals(0, input.getBufferedActionCount());
    }

    @Test
    void audioEngineAppliesBoundedSfxVolumeJitterWithoutBreakingClamp() {
        AudioEngine audio = new AudioEngine();
        audio.setMuted(false);
        audio.setMasterVolume(0.80);
        audio.setSfxVolume(0.90);
        audio.setSfxVolumeJitterEnabled(true);

        double base = 0.80 * 0.90;
        Set<Double> distinctVolumes = new HashSet<>();
        for (int i = 0; i < 20; i++) {
            audio.playSfx(AssetKeys.SFX_MELEE_SLASH);
            double vol = audio.getLastEffectiveSfxVolume();
            assertTrue(vol >= 0.0 && vol <= 1.0, "音效音量必须钳制在 [0, 1]，actual=" + vol);
            assertTrue(vol >= base * AudioEngine.JITTER_MIN - 1e-9
                    && vol <= base * AudioEngine.JITTER_MAX + 1e-9,
                    "抖动后音量应位于有界区间内，actual=" + vol);
            distinctVolumes.add(vol);
        }
        assertTrue(distinctVolumes.size() >= 2, "开启抖动后 20 次播放应至少出现 2 个不同音量值");

        // 满音量叠加抖动仍不得突破 [0, 1]
        audio.setMasterVolume(1.0);
        audio.setSfxVolume(1.0);
        for (int i = 0; i < 20; i++) {
            audio.playSfx(AssetKeys.SFX_MELEE_SLASH);
            double vol = audio.getLastEffectiveSfxVolume();
            assertTrue(vol >= 0.0 && vol <= 1.0, "满音量抖动仍应钳制在 [0, 1]，actual=" + vol);
        }

        // 关闭抖动后严格等于 master * sfx
        audio.setSfxVolumeJitterEnabled(false);
        audio.setMasterVolume(0.75);
        audio.setSfxVolume(0.60);
        audio.playSfx(AssetKeys.SFX_MELEE_SLASH);
        assertEquals(0.75 * 0.60, audio.getLastEffectiveSfxVolume(), 1e-9);

        // 大招切入音效无异常且触发计数 +1
        int countBefore = audio.getSfxTriggerCount();
        assertDoesNotThrow(audio::playUltimateCutInSfx);
        assertEquals(countBefore + 1, audio.getSfxTriggerCount());
    }
}
