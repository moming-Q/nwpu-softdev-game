package com.nwpu.dome;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.GameSystem;
import com.nwpu.dome.api.PlayerView;
import com.nwpu.dome.api.WorldView;
import com.nwpu.dome.engine.BattleSession;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.LocalInputCommandSource;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.replay.ReplayCommandSource;
import com.nwpu.dome.replay.ReplayLog;
import com.nwpu.dome.replay.ReplayRecorder;
import com.nwpu.dome.replay.ReplaySerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M1 确定性回放系统单元测试：覆盖全部 11 种指令序列化往返、非法文件头校验、诊断摘要与 180 tick 闭环零漂移重放。
 */
class ReplaySystemTest {

    @Test
    void allElevenCommandsRoundTripThroughStreamAndFile(@TempDir Path tempDir) throws IOException {
        List<Command> allCommands = List.of(
                new Command.Move(-1),
                new Command.Jump(),
                new Command.Dash(),
                new Command.Attack(),
                new Command.DrawCard(),
                new Command.CastCard(3, 642.5, 318.25, true),
                new Command.MergeCard(0, 4),
                new Command.SelectBranch(2, 1),
                new Command.CastUltimate(),
                new Command.UseSuppressor(),
                new Command.ToggleAiAssist(true, false)
        );

        ReplayLog original = new ReplayLog(3, 20261222L, GameMode.DUAL_SYNC);
        for (int i = 0; i < allCommands.size(); i++) {
            original.record(i * 5L, List.of(allCommands.get(i)));
        }
        original.record(100L, List.of(new Command.Move(1), new Command.Attack()));
        original.markCompleted(120L, 0x0123456789ABCDEFL);

        // 1. 内存流往返
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ReplaySerializer.write(original, out);
        ReplayLog fromStream = ReplaySerializer.read(new ByteArrayInputStream(out.toByteArray()));
        assertReplayLogEquals(original, fromStream);

        // 2. 文件往返
        Path replayFile = tempDir.resolve("nested").resolve("match.replay");
        ReplaySerializer.saveToFile(original, replayFile);
        ReplayLog fromFile = ReplaySerializer.loadFromFile(replayFile);
        assertReplayLogEquals(original, fromFile);
    }

    @Test
    void invalidMagicAndUnsupportedVersionThrowIOException() throws IOException {
        ByteArrayOutputStream badMagic = new ByteArrayOutputStream();
        DataOutputStream dosMagic = new DataOutputStream(badMagic);
        dosMagic.write(new byte[]{'N', 'O', 'P', 'E'});
        dosMagic.writeInt(ReplaySerializer.FORMAT_VERSION);
        dosMagic.flush();

        assertThrows(IOException.class,
                () -> ReplaySerializer.read(new ByteArrayInputStream(badMagic.toByteArray())));

        ByteArrayOutputStream badVersion = new ByteArrayOutputStream();
        DataOutputStream dosVer = new DataOutputStream(badVersion);
        dosVer.write(new byte[]{'D', 'O', 'M', 'E'});
        dosVer.writeInt(ReplaySerializer.FORMAT_VERSION + 99);
        dosVer.flush();

        assertThrows(IOException.class,
                () -> ReplaySerializer.read(new ByteArrayInputStream(badVersion.toByteArray())));
    }

    @Test
    void diagnosticSummaryContainsLevelSeedAndHexHash() {
        ReplayLog log = new ReplayLog(2, 778899L, GameMode.UPPER_ONLY);
        log.record(10L, List.of(new Command.DrawCard(), new Command.CastUltimate()));
        long expectedHash = 0xCAFEBABE12345678L;
        log.markCompleted(60L, expectedHash);

        String summary = ReplaySerializer.toDiagnosticSummary(log);
        assertNotNull(summary);
        assertFalse(summary.isBlank());
        assertTrue(summary.contains("2"), "摘要应包含关卡 ID");
        assertTrue(summary.contains("778899"), "摘要应包含随机种子");
        assertTrue(summary.contains(String.format("0x%016X", expectedHash)), "摘要应包含 16 位十六进制哈希");
    }

    @Test
    void deterministic180TickRecordSerializeAndReplayProducesIdenticalHash(@TempDir Path tempDir) throws IOException {
        final int levelId = 1;
        final long seed = 20260520L;
        final int totalTicks = 180;
        final GameMode mode = GameMode.DUAL_SYNC;

        // === 录制阶段 ===
        LocalInputCommandSource localInput = new LocalInputCommandSource();
        ReplayRecorder recorder = new ReplayRecorder(localInput, levelId, seed, mode);
        SimpleEventBus recBus = new SimpleEventBus();
        ConfigRepository recConfig = new InMemoryConfigRepository();
        BattleWorld recWorld = new BattleWorld(recConfig, recBus, levelId, mode);
        DeterministicStubSystem recSystem = new DeterministicStubSystem(recBus, recWorld);
        BattleSession recSession = new BattleSession(
                levelId, seed, mode, false, recConfig, recBus, recWorld, List.of(recSystem), recorder);
        recSystem.attachRandom(recSession.getLogicRandom());

        for (int t = 0; t < totalTicks; t++) {
            scheduleScriptedInputs(localInput, t);
            recSession.stepOnce();
        }

        long recordedTick = recWorld.tick();
        long recordedHash = recWorld.computeDeterministicHash();
        ReplayLog recordedLog = recorder.finish(recordedTick, recordedHash);
        assertFalse(recorder.isRecording());
        assertTrue(recordedLog.isCompleted());
        assertTrue(recordedLog.getTotalCommandCount() > 10);

        Path replayPath = tempDir.resolve("deterministic_180.dome");
        ReplaySerializer.saveToFile(recordedLog, replayPath);

        // === 反序列化 + 重放阶段 ===
        ReplayLog loadedLog = ReplaySerializer.loadFromFile(replayPath);
        ReplayCommandSource replaySource = new ReplayCommandSource(loadedLog);
        SimpleEventBus repBus = new SimpleEventBus();
        ConfigRepository repConfig = new InMemoryConfigRepository();
        BattleWorld repWorld = new BattleWorld(repConfig, repBus, loadedLog.getLevelId(), loadedLog.getMode());
        DeterministicStubSystem repSystem = new DeterministicStubSystem(repBus, repWorld);
        BattleSession repSession = new BattleSession(
                loadedLog.getLevelId(),
                loadedLog.getRandomSeed(),
                loadedLog.getMode(),
                true,
                repConfig,
                repBus,
                repWorld,
                List.of(repSystem),
                replaySource
        );
        repSystem.attachRandom(repSession.getLogicRandom());

        assertEquals(GameMode.REPLAY, repSession.getDisplayMode());
        assertEquals(mode, repWorld.mode(), "回放时 world.mode() 应保持原对局模式以防哈希漂移");

        for (int t = 0; t < totalTicks; t++) {
            repSession.stepOnce();
        }

        assertEquals(recordedTick, repWorld.tick(), "回放结束后 tick 必须 100% 相等");
        assertEquals(recordedHash, repWorld.computeDeterministicHash(), "回放结束后确定性哈希必须 100% 相等");
        assertEquals(loadedLog.getExpectedStateHash(), repWorld.computeDeterministicHash());
        assertTrue(replaySource.isFinished(repWorld.tick()));
        assertEquals(1.0, replaySource.getProgress(repWorld.tick()), 1e-9);
    }

    private static void scheduleScriptedInputs(LocalInputCommandSource input, int tick) {
        if (tick == 5) input.setMoveRight(true);
        if (tick == 12) input.enqueue(new Command.Jump());
        if (tick == 20) input.enqueue(new Command.DrawCard());
        if (tick == 30) input.setMoveRight(false);
        if (tick == 35) input.enqueue(new Command.Attack());
        if (tick == 45) {
            input.beginCardDrag(0, 300.0, 500.0);
            input.updateCardDrag(580.0, 320.0);
            input.endCardDrag(true, true);
        }
        if (tick == 60) input.enqueue(new Command.Dash());
        if (tick == 75) input.setMoveLeft(true);
        if (tick == 90) input.enqueue(new Command.MergeCard(0, 1));
        if (tick == 100) input.enqueue(new Command.SelectBranch(1, 0));
        if (tick == 110) input.setMoveLeft(false);
        if (tick == 125) input.enqueue(new Command.UseSuppressor());
        if (tick == 140) input.enqueue(new Command.CastUltimate());
        if (tick == 160) input.enqueue(new Command.ToggleAiAssist(false, true));
    }

    private static void assertReplayLogEquals(ReplayLog expected, ReplayLog actual) {
        assertEquals(expected.getLevelId(), actual.getLevelId());
        assertEquals(expected.getRandomSeed(), actual.getRandomSeed());
        assertEquals(expected.getMode(), actual.getMode());
        assertEquals(expected.getFinalTick(), actual.getFinalTick());
        assertEquals(expected.getExpectedStateHash(), actual.getExpectedStateHash());
        assertEquals(expected.isCompleted(), actual.isCompleted());
        assertEquals(expected.getFrames(), actual.getFrames());
    }

    /**
     * 纯确定性桩子系统：消费 logicRandom、响应指令、发布事件并向 BattleWorld 提供只读快照。
     */
    private static final class DeterministicStubSystem implements GameSystem {
        private final EventBus bus;
        private Random logicRandom;

        private int moveDir = 0;
        private double playerX = 320.0;
        private double playerY = 500.0;
        private int playerHp = 100;
        private Element enchant = null;
        private double enchantSeconds = 0.0;

        private double enemyX = 760.0;
        private double enemyY = 320.0;
        private int enemyHp = 240;
        private boolean enemyStunned = false;
        private boolean enemySlowed = false;
        private int bossPhase = 0;

        private final List<CardView> hand = new ArrayList<>();
        private int ashMark = 35;

        DeterministicStubSystem(EventBus bus, BattleWorld world) {
            this.bus = bus;
            this.hand.add(new CardView(0, 101, "白垩热熔弹 I", Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 1, 1, false));
            this.hand.add(new CardView(1, 102, "苔庭孢子网 I", Element.SPORE_SLOW, EcologyFaction.MOSS_SYMBIOSIS, 1, 1, false));

            world.bindLowerPlayer(() -> new PlayerView(true, playerX, playerY, moveDir == 0 ? 1 : moveDir,
                    playerHp, 100, playerHp <= 0, enchant, enchantSeconds));
            world.bindEnemies(() -> List.of(new EnemyView(1, 5, "潮喉", enemyX, enemyY, 32.0,
                    enemyHp, 240, false, false, 0, enemyStunned, enemySlowed, true, bossPhase)));
            world.bindHandCards(() -> List.copyOf(hand));
        }

        void attachRandom(Random logicRandom) {
            this.logicRandom = logicRandom;
        }

        @Override
        public void handle(Command command, WorldView world) {
            switch (command) {
                case Command.Move(int dir) -> moveDir = dir;
                case Command.Jump() -> playerY -= 18.0;
                case Command.Dash() -> playerX += (moveDir == 0 ? 1 : moveDir) * 32.0;
                case Command.Attack() -> {
                    int dmg = 12 + logicRandom.nextInt(9);
                    enemyHp = Math.max(0, enemyHp - dmg);
                    if (enemyHp == 0) {
                        bus.publish(new GameEvent.EnemyKilled(1, 5, enemyX, enemyY, 15, 200, true));
                    }
                }
                case Command.DrawCard() -> {
                    int slot = hand.size();
                    int defId = 101 + logicRandom.nextInt(4);
                    hand.add(new CardView(slot, defId, "卡#" + defId, Element.SONIC_STUN, EcologyFaction.NEUTRAL, 1, 1, false));
                }
                case Command.CastCard(int slot, double tx, double ty, boolean enchantLower) -> {
                    enemyStunned = true;
                    enemySlowed = true;
                    enemyX -= 12.0;
                    enemyHp = Math.max(0, enemyHp - (20 + logicRandom.nextInt(15)));
                    if (enchantLower) {
                        enchant = Element.PURIFY_HEAT;
                        enchantSeconds = 4.0;
                    }
                    int oldAsh = ashMark;
                    ashMark = Math.max(0, ashMark - 6);
                    bus.publish(new GameEvent.AshMarkChanged(oldAsh, ashMark, EcologyFaction.CHALK_PURIFY));
                }
                case Command.MergeCard(int from, int to) -> {
                    if (to >= 0 && to < hand.size()) {
                        CardView base = hand.get(to);
                        hand.set(to, new CardView(base.slotIndex(), base.cardDefId() + 100,
                                base.name() + "+", base.element(), base.faction(), base.level() + 1, base.rarity(), true));
                    }
                }
                case Command.SelectBranch(int slot, int branch) -> {
                    if (slot >= 0 && slot < hand.size()) {
                        CardView base = hand.get(slot);
                        hand.set(slot, new CardView(base.slotIndex(), base.cardDefId() + branch,
                                base.name() + "B" + branch, base.element(), base.faction(), 3, 3, false));
                    }
                }
                case Command.CastUltimate() -> {
                    bossPhase = 2;
                    enemyHp = Math.max(0, enemyHp - 35);
                    bus.publish(new GameEvent.WaveOrBossChanged(3, "Boss 二阶段", true, 2));
                }
                case Command.UseSuppressor() -> {
                    int oldAsh = ashMark;
                    ashMark = Math.max(0, ashMark - 15);
                    bus.publish(new GameEvent.AshMarkChanged(oldAsh, ashMark, EcologyFaction.CHALK_PURIFY));
                }
                case Command.ToggleAiAssist(boolean upperAi, boolean lowerAi) -> {
                    if (lowerAi) {
                        playerHp = Math.min(100, playerHp + 5);
                    }
                }
            }
        }

        @Override
        public void update(double dt, WorldView world) {
            playerX += moveDir * 120.0 * dt;
            enemyX -= (enemySlowed ? 12.0 : 28.0) * dt;
            if (enchantSeconds > 0.0) {
                enchantSeconds = Math.max(0.0, enchantSeconds - dt);
            }
            if (world.tick() > 0 && world.tick() % 60 == 0) {
                int dmg = 3 + logicRandom.nextInt(5);
                bus.publish(new GameEvent.BeaconDamaged(dmg, Math.max(0, world.beaconHp() - dmg)));
            }
        }
    }
}
