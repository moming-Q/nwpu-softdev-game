package com.nwpu.dome.strategy;

import com.nwpu.dome.api.*;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.List;

/**
 * M2（上层策略、灰纹共鸣与规则 AI）工程骨架占位类。
 * 认领 M2 的同学在此包下扩展：
 *  1) 加权抽卡与 10 抽保底（CardDeckManager）
 *  2) 同名同级合成与 3 级二选一分支（CardMergeEngine）
 *  3) 灰纹值(0-100)动态模型与共鸣大招（AshMarkSystem）
 *  4) 上层自动信标普攻与规则打分 AI 托管（UpperAiController）
 *  5) 上层手牌拖拽与灰纹 HUD 渲染
 */
public final class UpperStrategyStub implements GameSystem {

    private final EventBus eventBus;
    private final ConfigRepository configRepository;

    public UpperStrategyStub(EventBus eventBus, ConfigRepository configRepository) {
        this.eventBus = eventBus;
        this.configRepository = configRepository;
    }

    @Override
    public void handle(Command command, WorldView world) {
        // 待 M2 实现：响应 DrawCard / CastCard / MergeCard / SelectBranch / CastUltimate / UseSuppressor
    }

    @Override
    public void update(double dt, WorldView world) {
        // 待 M2 实现：上层自动信标普攻冷却、冷却计时与灰纹共鸣状态更新
    }

    @Override
    public void render(GraphicsContext g, WorldView world) {
        g.save();
        g.setFill(Color.rgb(20, 28, 36, 0.85));
        g.fillRoundRect(340, 565, 600, 130, 12, 12);
        g.setStroke(Color.web("#5eead4", 0.5));
        g.strokeRoundRect(340, 565, 600, 130, 12, 12);

        g.setFill(Color.web("#EDF2F4"));
        g.setFont(Font.font("Microsoft YaHei UI", 15));
        g.fillText("上层手牌与灰纹槽占位区（M2 认领开发）", 365, 598);
        g.setFill(Color.web("#9BB0C1"));
        g.setFont(Font.font("Microsoft YaHei UI", 13));
        g.fillText(String.format("模式: %s | 蓝尘: %d | 灰纹: %d/100 | 卡池配置已加载: %d 张牌",
                world.mode(), world.blueDust(), world.ashMark(), configRepository.loadCards().size()),
                365, 632);
        g.fillText("单上层保底优先：抽卡 -> 拖拽施放/合成 -> 灰纹共鸣大招", 365, 662);
        g.restore();
    }

    public List<CardView> snapshotHandCards() {
        return List.of();
    }
}
