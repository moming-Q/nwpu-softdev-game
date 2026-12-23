package com.nwpu.dome.strategy.demo;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.WorldView;
import com.nwpu.dome.combat.CombatArenaStub;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.BattleCanvasView;
import com.nwpu.dome.engine.BattleSession;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.LocalInputCommandSource;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.engine.StressBenchmarkRunner;
import com.nwpu.dome.strategy.UpperStrategySystem;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;

import java.util.List;
import java.util.Locale;

/**
 * M2 的独立 JavaFX 验证窗口。
 *
 * <p>它复用 M1 的 {@link BattleSession} 与 {@link BattleCanvasView}，
 * 把 {@link UpperStrategySystem} 接进主循环并绑定资源；M3 暂时还是
 * {@link CombatArenaStub}，所以画面中的敌人仍是占位敌人，卡牌伤害事件
 * 会打印在控制台，但不会真正扣除占位敌人的血。这个 Demo 的用途是：
 * 在 M1 正式装配之前，先验证 M2 自己的逻辑、HUD 与输入链路。</p>
 */
public final class M2DemoApplication extends Application {

    private static final long DEMO_SEED = 20261223L;
    private static final int DEMO_LEVEL_ID = 1;
    private static final double DEFAULT_TARGET_X = 640.0;
    private static final double DEFAULT_TARGET_Y = 400.0;

    private BattleCanvasView battleView;

    @Override
    public void start(Stage stage) {
        EventBus eventBus = new SimpleEventBus();
        ConfigRepository config = new InMemoryConfigRepository();

        UpperStrategySystem strategy = new UpperStrategySystem(
                eventBus, config, DEMO_SEED, DEMO_LEVEL_ID);
        CombatArenaStub combatStub = new CombatArenaStub(eventBus, config);

        BattleWorld world = new BattleWorld(config, eventBus, DEMO_LEVEL_ID, GameMode.UPPER_ONLY);
        world.bindEnemies(combatStub::snapshotEnemies);
        world.bindLowerPlayer(() -> combatStub.snapshotLowerPlayer(GameMode.UPPER_ONLY));
        world.bindHandCards(strategy::snapshotHandCards);
        world.bindBlueDust(strategy::blueDust);
        world.bindAshMark(strategy::ashMark);
        world.bindUltimatePoints(strategy::ultimatePoints);
        world.bindSuppressorCount(strategy::suppressorCount);

        logEvents(eventBus);

        LocalInputCommandSource input = new LocalInputCommandSource();
        BattleSession session = new BattleSession(
                DEMO_LEVEL_ID,
                DEMO_SEED,
                GameMode.UPPER_ONLY,
                false,
                config,
                eventBus,
                world,
                List.of(combatStub, strategy),
                input
        );

        battleView = new BattleCanvasView(
                session, input, new AssetManager(), new StressBenchmarkRunner());
        Scene scene = new Scene(battleView, 1280.0, 720.0);
        bindKeys(scene, input, world);

        stage.setTitle("地穹之上 · M2 上层策略验证 Demo（M3 仍为占位）");
        stage.setScene(scene);
        stage.show();
        battleView.start();

        System.out.println("=== M2 Demo 启动 ===");
        System.out.println("Q=抽卡  E=抑制剂  R=共鸣大招  M=合成同名牌  B=选分支0  N=选分支1  1-6=快捷出牌");
        System.out.println("说明: 当前使用 M3 的 CombatArenaStub，卡牌事件会打印到控制台，但不会扣除占位敌人血量。");
    }

    private void bindKeys(Scene scene, LocalInputCommandSource input, WorldView world) {
        scene.setOnKeyPressed(event -> {
            if (event.isControlDown() || event.isAltDown() || event.isMetaDown()) {
                return;
            }
            KeyCode code = event.getCode();
            switch (code) {
                case Q -> input.enqueue(new Command.DrawCard());
                case E -> input.enqueue(new Command.UseSuppressor());
                case R -> input.enqueue(new Command.CastUltimate());
                case M -> enqueueMerge(input, world);
                case B -> enqueueBranch(input, world, 0);
                case N -> enqueueBranch(input, world, 1);
                case DIGIT1 -> enqueueCast(input, world, 0);
                case DIGIT2 -> enqueueCast(input, world, 1);
                case DIGIT3 -> enqueueCast(input, world, 2);
                case DIGIT4 -> enqueueCast(input, world, 3);
                case DIGIT5 -> enqueueCast(input, world, 4);
                case DIGIT6 -> enqueueCast(input, world, 5);
                default -> {
                    // 其余按键交给 M1 的视角/暂停逻辑；M2 Demo 不处理。
                }
            }
        });
    }

    private static void enqueueCast(LocalInputCommandSource input, WorldView world, int slotIndex) {
        List<CardView> hand = world.handCards();
        CardView card = hand.stream()
                .filter(item -> item.slotIndex() == slotIndex)
                .findFirst()
                .orElse(null);
        if (card == null || card.awaitingBranchChoice()) {
            return;
        }
        double[] target = nearestTarget(world);
        input.enqueue(new Command.CastCard(slotIndex, target[0], target[1], false));
    }

    private static void enqueueMerge(LocalInputCommandSource input, WorldView world) {
        List<CardView> hand = world.handCards();
        for (int i = 0; i < hand.size(); i++) {
            CardView first = hand.get(i);
            if (first.awaitingBranchChoice() || first.level() >= 3) {
                continue;
            }
            for (int j = i + 1; j < hand.size(); j++) {
                CardView second = hand.get(j);
                if (!second.awaitingBranchChoice()
                        && second.level() < 3
                        && first.cardDefId() == second.cardDefId()) {
                    input.enqueue(new Command.MergeCard(first.slotIndex(), second.slotIndex()));
                    return;
                }
            }
        }
    }

    private static void enqueueBranch(LocalInputCommandSource input, WorldView world, int branchIndex) {
        world.handCards().stream()
                .filter(CardView::awaitingBranchChoice)
                .findFirst()
                .ifPresent(card -> input.enqueue(
                        new Command.SelectBranch(card.slotIndex(), branchIndex)));
    }

    private static double[] nearestTarget(WorldView world) {
        return world.enemies().stream()
                .filter(enemy -> enemy.hp() > 0)
                .min((left, right) -> {
                    int xCompare = Double.compare(left.x(), right.x());
                    if (xCompare != 0) {
                        return xCompare;
                    }
                    return Integer.compare(left.id(), right.id());
                })
                .map(enemy -> new double[]{enemy.x(), enemy.y()})
                .orElse(new double[]{DEFAULT_TARGET_X, DEFAULT_TARGET_Y});
    }

    private static void logEvents(EventBus eventBus) {
        eventBus.subscribe(GameEvent.AreaEffectRequest.class, event ->
                System.out.printf(Locale.ROOT,
                        "[M2事件] AreaEffect element=%s damage=%d radius=%.1f center=(%.1f,%.1f)%n",
                        event.element(), event.baseAmount(), event.radius(),
                        event.centerX(), event.centerY()));
        eventBus.subscribe(GameEvent.DamageRequest.class, event ->
                System.out.printf(Locale.ROOT,
                        "[M2事件] DamageRequest target=%d damage=%d element=%s%n",
                        event.targetEnemyId(), event.baseAmount(), event.element()));
        eventBus.subscribe(GameEvent.WeaponEnchanted.class, event ->
                System.out.printf(Locale.ROOT,
                        "[M2事件] WeaponEnchanted element=%s faction=%s seconds=%.1f%n",
                        event.element(), event.faction(), event.seconds()));
        eventBus.subscribe(GameEvent.AshMarkChanged.class, event ->
                System.out.printf(Locale.ROOT,
                        "[M2事件] AshMarkChanged %d -> %d source=%s%n",
                        event.oldValue(), event.newValue(), event.sourceFaction()));
        eventBus.subscribe(GameEvent.EnemyKilled.class, event ->
                System.out.printf(Locale.ROOT,
                        "[M2事件] EnemyKilled id=%d reward=%d byMelee=%s%n",
                        event.enemyId(), event.blueDustReward(), event.byMelee()));
    }

    @Override
    public void stop() {
        if (battleView != null) {
            battleView.stop();
        }
    }
}
