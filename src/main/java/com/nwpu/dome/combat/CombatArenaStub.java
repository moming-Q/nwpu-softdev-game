package com.nwpu.dome.combat;

import com.nwpu.dome.api.*;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.List;

/**
 * M3（战场实体：敌人波次、Boss《潮喉》、特效与二阶段下层近战先锋）工程骨架占位类。
 * 开发顺序（严守先上层再下层铁律）：
 *  第一阶段（12/23-12/25）：落灰原 4 怪状态机、波次调度、信标血量、Boss《潮喉》三阶段机制、受击/飘字/粒子特效与波次编辑器；
 *  第二阶段（12/26-12/27）：接入下层近战先锋（移动/跳跃/冲刺无敌帧/三段扇形挥砍/附魔刀光/破绽 2 倍重击）与自动平衡模拟器。
 */
public final class CombatArenaStub implements GameSystem {

    private final EventBus eventBus;
    private final ConfigRepository configRepository;
    private double demoEnemyX = 1180.0;

    public CombatArenaStub(EventBus eventBus, ConfigRepository configRepository) {
        this.eventBus = eventBus;
        this.configRepository = configRepository;
    }

    @Override
    public void handle(Command command, WorldView world) {
        // 待 M3 二阶段实现：在 mode != UPPER_ONLY 时响应 Move / Jump / Dash / Attack
    }

    @Override
    public void update(double dt, WorldView world) {
        // 占位演示：一只灰螨沿落灰原地面匀速前进，验证 60Hz 固定步长平滑运行
        demoEnemyX -= 72.0 * dt;
        if (demoEnemyX < 180.0) {
            demoEnemyX = 1220.0;
        }
    }

    @Override
    public void render(GraphicsContext g, WorldView world) {
        g.save();
        g.setFill(Color.web("#ef6461"));
        g.fillOval(demoEnemyX - 18, 494, 36, 36);
        g.setFill(Color.web("#EDF2F4"));
        g.setFont(Font.font("Microsoft YaHei UI", 12));
        g.fillText("灰螨(占位) · 已加载怪物配置 " + configRepository.loadEnemies().size() + " 种",
                demoEnemyX - 50, 482);
        g.restore();
    }

    public List<EnemyView> snapshotEnemies() {
        return List.of(new EnemyView(
                1, 1, "灰螨", demoEnemyX, 512.0, 18.0,
                60, 60, false, false, 0, false, false, false, 0
        ));
    }

    public PlayerView snapshotLowerPlayer(GameMode mode) {
        if (mode == GameMode.UPPER_ONLY) {
            return PlayerView.inactive();
        }
        return new PlayerView(true, 360.0, 510.0, 1, 100, 100, false, null, 0.0);
    }
}
