package com.nwpu.dome.system;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.stage.Stage;

/**
 * M4 独立演示入口。M1 的主程序可直接 new AppShellNavigator(stage).start() 接入同一套页面。
 *
 * <p>运行示例：{@code mvn javafx:run -Dmain.class=com.nwpu.dome.system.SystemApplication}</p>
 */
public final class SystemApplication extends Application {

    @Override
    public void start(Stage stage) {
        try {
            new AppShellNavigator(stage).start();
        } catch (Exception ex) {
            UiSupport.error(null, "M4 启动失败", ex.getMessage());
            Platform.exit();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
