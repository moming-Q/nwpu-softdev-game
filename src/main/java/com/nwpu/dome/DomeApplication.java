package com.nwpu.dome;

import com.nwpu.dome.system.AppShellNavigator;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.stage.Stage;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 《地穹之上》JavaFX 统一成品应用程序入口（请始终通过 {@link Launcher#main(String[])} 启动）。
 *
 * <p><b>职责：</b>启动统一的 {@link AppShellNavigator} 应用外壳，完整串联：
 * 登录/注册（含答辩 1 秒快捷演示入口） → 主菜单 → 关卡/模式选择 → M1×M2 实战画布
 * （实时消费 SQLite 配置快照、支持 {@code F12} 一键通关结算） → 战后结算页与单事务落库
 * → 统计看板与管理员配置热更新后台。</p>
 *
 * <p><b>答辩怎么讲：</b>“整个游戏现在只有一个统一入口。启动即连接本地 SQLite 17 表数据库，
 * 管理员改完怪物或卡牌数值后下一局开战立刻生效，结算时自动单事务落库并更新统计看板图表。”</p>
 */
public final class DomeApplication extends Application {

    private static final Logger LOGGER = Logger.getLogger(DomeApplication.class.getName());

    private AppShellNavigator shellNavigator;

    @Override
    public void start(Stage stage) {
        try {
            shellNavigator = new AppShellNavigator(stage);
            shellNavigator.start();
        } catch (Exception ex) {
            LOGGER.log(Level.SEVERE, "《地穹之上》统一入口启动失败", ex);
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.initOwner(stage);
            alert.setTitle("启动失败");
            alert.setHeaderText("无法启动《地穹之上》统一入口");
            alert.setContentText(ex.getMessage());
            alert.showAndWait();
            Platform.exit();
        }
    }

    @Override
    public void stop() {
        if (shellNavigator != null) {
            shellNavigator.dispose();
            shellNavigator = null;
        }
    }
}
