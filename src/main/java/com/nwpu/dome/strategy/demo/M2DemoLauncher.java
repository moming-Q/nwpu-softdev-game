package com.nwpu.dome.strategy.demo;

/**
 * M2 独立验证入口。
 *
 * <p>它不修改 M1 的 {@code DomeApplication}，只在自己的窗口里把
 * {@link M2DemoApplication} 启动起来，用于检查 M2 的抽卡、合成、灰纹、
 * 共鸣大招与手牌 HUD 是否按预期工作。</p>
 */
public final class M2DemoLauncher {

    private M2DemoLauncher() {
    }

    public static void main(String[] args) {
        M2DemoApplication.launch(M2DemoApplication.class, args);
    }
}
