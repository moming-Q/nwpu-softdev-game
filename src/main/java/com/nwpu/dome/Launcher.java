package com.nwpu.dome;

/**
 * 独立启动入口（严禁继承 javafx.application.Application）。
 * 目的：确保打成 Fat JAR 及经 jpackage --type app-image 打包后，
 * 不会因 JavaFX 运行时模块检查而报 "缺少 JavaFX 运行时组件"。
 */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] args) {
        applyLaunchArgs(args);
        DomeApplication.launch(DomeApplication.class, args);
    }

    /**
     * 解析独立启动参数：若包含 {@code --playtest} 则自动激活纯游玩试玩模式。
     */
    public static boolean applyLaunchArgs(String[] args) {
        if (args == null) {
            return false;
        }
        for (String arg : args) {
            if ("--playtest".equalsIgnoreCase(arg)) {
                System.setProperty("dome.playtest", "true");
                return true;
            }
        }
        return false;
    }
}
