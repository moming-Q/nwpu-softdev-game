package com.nwpu.dome.system;

import javafx.stage.Stage;

import java.util.function.Consumer;

/**
 * M1 战斗装配与 M4 界面之间的桥。
 *
 * <p>M4 的关卡选择页只负责构造 {@link BattleRequest}；真正的 BattleSession 由 M1
 * 实现并在此回调 {@link BattleOutcome}。这样 M4 的页面不依赖战斗内部类，
 * 也能在 M1 替换 M2/M3 实现时零改动。</p>
 */
@FunctionalInterface
public interface BattleStarter {

    void startBattle(Stage stage, BattleRequest request, Runnable onCancelled, Consumer<BattleOutcome> onFinished);
}
