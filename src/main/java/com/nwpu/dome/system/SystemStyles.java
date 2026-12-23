package com.nwpu.dome.system;

import javafx.scene.Scene;

/**
 * M4 界面样式装载器。M1 只需在创建 Scene 后调用一次，即可复用 theme.css 的色板变量。
 */
public final class SystemStyles {

    private SystemStyles() {
    }

    public static void apply(Scene scene) {
        if (scene == null) {
            return;
        }
        String theme = SystemStyles.class.getResource("/css/theme.css") == null
                ? null : SystemStyles.class.getResource("/css/theme.css").toExternalForm();
        String system = SystemStyles.class.getResource("/com/nwpu/dome/system/system.css") == null
                ? null : SystemStyles.class.getResource("/com/nwpu/dome/system/system.css").toExternalForm();
        if (theme != null && !scene.getStylesheets().contains(theme)) {
            scene.getStylesheets().add(theme);
        }
        if (system != null && !scene.getStylesheets().contains(system)) {
            scene.getStylesheets().add(system);
        }
    }
}
