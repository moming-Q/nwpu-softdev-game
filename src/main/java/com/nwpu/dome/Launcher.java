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
        DomeApplication.launch(DomeApplication.class, args);
    }
}
