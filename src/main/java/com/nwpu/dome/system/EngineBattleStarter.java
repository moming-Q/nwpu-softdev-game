package com.nwpu.dome.system;

import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.combat.CombatArenaStub;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.BattleCanvasView;
import com.nwpu.dome.engine.BattleSession;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.LocalInputCommandSource;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.engine.StressBenchmarkRunner;
import com.nwpu.dome.replay.ReplayLog;
import com.nwpu.dome.replay.ReplayRecorder;
import com.nwpu.dome.strategy.UpperStrategyStub;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * 用当前 M1 战斗引擎装配一局游戏，并在 MatchEnded 时向 M4 返回 MatchResult 与 ReplayLog。
 *
 * <p>本类位于 M4 包中，但只读取公共 api/engine/replay，不修改 M1/M2/M3 的代码。
 * 等 M2/M3 的实现替换掉占位 Stub 后，结算事件即可自动进入 M4 的结果页与单事务持久化。</p>
 */
public final class EngineBattleStarter implements BattleStarter {

    private static final long DEFAULT_SEED = 20261223L;

    private final ConfigRepository configRepository;
    private final AssetManager assetManager = new AssetManager();

    public EngineBattleStarter(ConfigRepository configRepository) {
        this.configRepository = Objects.requireNonNull(configRepository, "configRepository");
    }

    @Override
    public void startBattle(Stage stage,
                            BattleRequest request,
                            Runnable onCancelled,
                            Consumer<BattleOutcome> onFinished) {
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(onFinished, "onFinished");
        EventBus eventBus = new SimpleEventBus();
        CombatArenaStub combat = new CombatArenaStub(eventBus, configRepository);
        UpperStrategyStub strategy = new UpperStrategyStub(eventBus, configRepository);
        BattleWorld world = new BattleWorld(configRepository, eventBus, request.levelId(), request.mode());
        world.bindEnemies(combat::snapshotEnemies);
        world.bindLowerPlayer(() -> combat.snapshotLowerPlayer(request.mode()));
        world.bindHandCards(strategy::snapshotHandCards);

        LocalInputCommandSource input = new LocalInputCommandSource();
        ReplayRecorder recorder = new ReplayRecorder(input, request.levelId(), DEFAULT_SEED, request.mode());
        BattleSession session = new BattleSession(
                request.levelId(),
                DEFAULT_SEED,
                request.mode(),
                false,
                configRepository,
                eventBus,
                world,
                List.of(combat, strategy),
                recorder);
        assetManager.preloadAllKnownSprites();
        BattleCanvasView view = new BattleCanvasView(session, input, assetManager, new StressBenchmarkRunner());

        Scene scene = new Scene(view, 1280, 720);
        SystemStyles.apply(scene);

        AtomicBoolean resolved = new AtomicBoolean(false);
        eventBus.subscribe(GameEvent.MatchEnded.class, event -> {
            if (!resolved.compareAndSet(false, true)) {
                return;
            }
            ReplayLog replay = recorder.finish(world.tick(), session.computeDeterministicHash());
            Platform.runLater(() -> {
                view.stop();
                onFinished.accept(new BattleOutcome(event.result(), replay));
            });
        });

        scene.setOnKeyPressed(event -> {
            KeyCode code = event.getCode();
            if (code == KeyCode.ESCAPE) {
                if (resolved.compareAndSet(false, true)) {
                    view.stop();
                    if (onCancelled != null) {
                        onCancelled.run();
                    }
                }
                return;
            }
            if (resolved.get()) {
                return;
            }
            switch (code) {
                case SPACE -> view.togglePause();
                case F3 -> view.togglePerformanceHud();
                case A, LEFT -> input.setMoveLeft(true);
                case D, RIGHT -> input.setMoveRight(true);
                case W, UP -> input.enqueue(new Command.Jump());
                case K, SHIFT -> input.enqueue(new Command.Dash());
                case J -> input.enqueue(new Command.Attack());
                case Q -> input.enqueue(new Command.DrawCard());
                case E -> input.enqueue(new Command.UseSuppressor());
                case R -> input.enqueue(new Command.CastUltimate());
                case DIGIT1 -> input.enqueue(new Command.CastCard(0, view.getLastMouseX(), view.getLastMouseY(), false));
                case DIGIT2 -> input.enqueue(new Command.CastCard(1, view.getLastMouseX(), view.getLastMouseY(), false));
                case DIGIT3 -> input.enqueue(new Command.CastCard(2, view.getLastMouseX(), view.getLastMouseY(), false));
                case DIGIT4 -> input.enqueue(new Command.CastCard(3, view.getLastMouseX(), view.getLastMouseY(), false));
                case DIGIT5 -> input.enqueue(new Command.CastCard(4, view.getLastMouseX(), view.getLastMouseY(), false));
                case DIGIT6 -> input.enqueue(new Command.CastCard(5, view.getLastMouseX(), view.getLastMouseY(), false));
                default -> {
                    // 忽略未绑定键
                }
            }
        });
        scene.setOnKeyReleased(event -> {
            switch (event.getCode()) {
                case A, LEFT -> input.setMoveLeft(false);
                case D, RIGHT -> input.setMoveRight(false);
                default -> {
                    // 忽略
                }
            }
        });

        stage.setTitle("地穹之上 · " + request.mode().name());
        stage.setScene(scene);
        view.start();
    }
}
