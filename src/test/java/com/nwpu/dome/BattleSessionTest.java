package com.nwpu.dome;

import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.GameSystem;
import com.nwpu.dome.api.WorldView;
import com.nwpu.dome.engine.BattleSession;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.FixedStepLoop;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.LocalInputCommandSource;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M1 核心会话与本地输入单元测试：覆盖模式指令过滤、双随机数隔离、拖牌慢放、演示热键与输入合并。
 */
class BattleSessionTest {

    private static List<Command> allCommandSamples() {
        return List.of(
                new Command.Move(1),
                new Command.Jump(),
                new Command.Dash(),
                new Command.Attack(),
                new Command.DrawCard(),
                new Command.CastCard(0, 420.0, 260.0, true),
                new Command.MergeCard(1, 2),
                new Command.SelectBranch(2, 1),
                new Command.CastUltimate(),
                new Command.UseSuppressor(),
                new Command.ToggleAiAssist(false, true)
        );
    }

    private static BattleSession createSession(GameMode mode,
                                               long seed,
                                               LocalInputCommandSource source,
                                               GameSystem system,
                                               EventBus bus) {
        ConfigRepository config = new InMemoryConfigRepository();
        BattleWorld world = new BattleWorld(config, bus, 1, mode);
        List<GameSystem> systems = system == null ? List.of() : List.of(system);
        return new BattleSession(1, seed, mode, false, config, bus, world, systems, source);
    }

    @Test
    void upperOnlyModeFiltersLowerCommandsAndKeepsUpperAndGlobalCommands() {
        List<Command> received = new ArrayList<>();
        GameSystem recorder = new GameSystem() {
            @Override
            public void handle(Command command, WorldView world) {
                received.add(command);
            }

            @Override
            public void update(double dt, WorldView world) {
            }
        };

        LocalInputCommandSource source = new LocalInputCommandSource();
        allCommandSamples().forEach(source::enqueue);

        BattleSession session = createSession(GameMode.UPPER_ONLY, 2026L, source, recorder, new SimpleEventBus());
        session.stepOnce();

        assertEquals(7, received.size(), "UPPER_ONLY 应过滤 4 条下层指令并保留 6 条上层 + 1 条全局指令");
        assertTrue(received.stream().noneMatch(c ->
                c instanceof Command.Move
                        || c instanceof Command.Jump
                        || c instanceof Command.Dash
                        || c instanceof Command.Attack));
        assertTrue(received.contains(new Command.DrawCard()));
        assertTrue(received.contains(new Command.CastCard(0, 420.0, 260.0, true)));
        assertTrue(received.contains(new Command.MergeCard(1, 2)));
        assertTrue(received.contains(new Command.SelectBranch(2, 1)));
        assertTrue(received.contains(new Command.CastUltimate()));
        assertTrue(received.contains(new Command.UseSuppressor()));
        assertTrue(received.contains(new Command.ToggleAiAssist(false, true)));
        assertEquals(7L, session.getDispatchedCommandCount());
    }

    @Test
    void dualSyncModePassesThroughAllLowerUpperAndGlobalCommands() {
        List<Command> received = new ArrayList<>();
        GameSystem recorder = new GameSystem() {
            @Override
            public void handle(Command command, WorldView world) {
                received.add(command);
            }

            @Override
            public void update(double dt, WorldView world) {
            }
        };

        List<Command> samples = allCommandSamples();
        LocalInputCommandSource source = new LocalInputCommandSource();
        samples.forEach(source::enqueue);

        BattleSession session = createSession(GameMode.DUAL_SYNC, 2026L, source, recorder, new SimpleEventBus());
        session.stepOnce();

        assertEquals(samples, received);
        assertEquals(samples.size(), session.getDispatchedCommandCount());
    }

    @Test
    void logicRandomIsCompletelyIsolatedFromVisualRandom() {
        long seed = 987654321L;
        BattleSession target = createSession(GameMode.DUAL_SYNC, seed, new LocalInputCommandSource(), null, new SimpleEventBus());
        BattleSession control = createSession(GameMode.DUAL_SYNC, seed, new LocalInputCommandSource(), null, new SimpleEventBus());

        for (int i = 0; i < 1000; i++) {
            target.getVisualRandom().nextInt();
        }

        for (int i = 0; i < 64; i++) {
            assertEquals(control.getLogicRandom().nextInt(), target.getLogicRandom().nextInt(),
                    "visualRandom 的消耗不得污染 logicRandom 序列（索引 " + i + "）");
        }
    }

    @Test
    void dragSlowMotionScalesTickRateWhileKeepingFixedDt() {
        List<Double> seenDts = new ArrayList<>();
        GameSystem dtProbe = new GameSystem() {
            @Override
            public void update(double dt, WorldView world) {
                seenDts.add(dt);
            }
        };

        BattleSession session = createSession(GameMode.DUAL_SYNC, 42L, new LocalInputCommandSource(), dtProbe, new SimpleEventBus());
        assertFalse(session.isDragSlowMotion());

        int normalSteps = 0;
        for (int i = 0; i < 60; i++) {
            normalSteps += session.advance(FixedStepLoop.FIXED_DT);
        }
        assertEquals(60, normalSteps, "原速连续喂入 60 帧 1/60s 应精确推进 60 tick");

        seenDts.clear();
        session.setDragSlowMotion(true);
        assertTrue(session.isDragSlowMotion());
        assertEquals(0.2, session.getLoop().getTimeScale(), 1e-9);

        int slowSteps = 0;
        for (int i = 0; i < 60; i++) {
            slowSteps += session.advance(FixedStepLoop.FIXED_DT);
        }
        assertEquals(12, slowSteps, "0.2x 慢放连续喂入 60 帧 1/60s 应推进 12 tick");
        assertEquals(12, seenDts.size());
        for (double dt : seenDts) {
            assertEquals(FixedStepLoop.FIXED_DT, dt, 1e-12, "慢放下每次固定步进仍必须严格使用 FIXED_DT");
        }

        session.setDragSlowMotion(false);
        assertFalse(session.isDragSlowMotion());
        assertEquals(1.0, session.getLoop().getTimeScale(), 1e-9);
    }

    @Test
    void demoHotkeysUpdateDustJumpToBossAndInterceptBeaconDamage() {
        SimpleEventBus bus = new SimpleEventBus();
        AtomicReference<GameEvent.WaveOrBossChanged> waveEvent = new AtomicReference<>();
        bus.subscribe(GameEvent.WaveOrBossChanged.class, waveEvent::set);

        BattleSession session = createSession(GameMode.DUAL_SYNC, 7L, new LocalInputCommandSource(), null, bus);
        BattleWorld world = session.getWorld();

        // 1. 蓝尘拉满
        session.triggerMaxBlueDust();
        assertEquals(999, world.blueDust());

        // 2. 跳转末波并广播 WaveOrBossChanged
        session.triggerJumpToBoss();
        assertEquals(world.totalWaves(), world.currentWave());
        assertTrue(world.isBossDemoTriggered());
        assertNotNull(waveEvent.get());
        assertEquals(world.totalWaves(), waveEvent.get().waveSeq());
        assertTrue(waveEvent.get().bossPhaseChanged());
        assertTrue(waveEvent.get().bossPhase() >= 1);

        // 3. 信标无敌拦截扣血并累计次数
        int initialHp = world.beaconHp();
        assertTrue(session.toggleBeaconInvincible());
        assertTrue(world.isBeaconInvincible());

        bus.publish(new GameEvent.BeaconDamaged(25, initialHp - 25));
        bus.publish(new GameEvent.BeaconDamaged(15, initialHp - 40));
        assertEquals(initialHp, world.beaconHp(), "无敌状态下不应扣除信标血量");
        assertEquals(2, world.getInvincibleBlockedCount());

        // 关闭无敌后恢复正常扣血
        assertFalse(session.toggleBeaconInvincible());
        bus.publish(new GameEvent.BeaconDamaged(20, initialHp - 20));
        assertEquals(initialHp - 20, world.beaconHp());
        assertEquals(2, world.getInvincibleBlockedCount());
    }

    @Test
    void localInputMergesMoveDirectionEmitsSingleStopAndCommitsCardDrag() {
        LocalInputCommandSource source = new LocalInputCommandSource();
        ConfigRepository config = new InMemoryConfigRepository();
        BattleWorld world = new BattleWorld(config, new SimpleEventBus(), 1, GameMode.DUAL_SYNC);

        // 持续右移合并
        source.setMoveRight(true);
        assertEquals(List.of(new Command.Move(1)), source.poll(world, 0));
        assertEquals(List.of(new Command.Move(1)), source.poll(world, 1));

        // 同时按下左移 -> 合并为 0，仅补发一次 Move(0)
        source.setMoveLeft(true);
        assertEquals(List.of(new Command.Move(0)), source.poll(world, 2));
        assertEquals(List.of(), source.poll(world, 3));

        // 松开右移 -> 仅剩左移 -1
        source.setMoveRight(false);
        assertEquals(List.of(new Command.Move(-1)), source.poll(world, 4));

        // 松开左移 -> 补发一次 Move(0)，后续不再重复发送
        source.setMoveLeft(false);
        assertEquals(List.of(new Command.Move(0)), source.poll(world, 5));
        assertEquals(List.of(), source.poll(world, 6));

        // 手牌拖拽提交 CastCard
        source.beginCardDrag(2, 300.0, 480.0);
        assertTrue(source.isDraggingCard());
        source.updateCardDrag(712.5, 295.0);
        assertEquals(2, source.getDragSlotIndex());
        assertEquals(712.5, source.getDragX(), 1e-9);
        assertEquals(295.0, source.getDragY(), 1e-9);
        source.endCardDrag(true, true);
        assertFalse(source.isDraggingCard());
        assertEquals(List.of(new Command.CastCard(2, 712.5, 295.0, true)), source.poll(world, 7));

        // 取消拖拽不应提交 CastCard
        source.beginCardDrag(1, 100.0, 500.0);
        source.updateCardDrag(600.0, 300.0);
        source.endCardDrag(false, false);
        assertFalse(source.isDraggingCard());
        assertEquals(List.of(), source.poll(world, 8));

        // 验证事件驱动字段未破坏基础契约
        assertEquals(EcologyFaction.CHALK_PURIFY, EcologyFaction.valueOf("CHALK_PURIFY"));
    }
}
