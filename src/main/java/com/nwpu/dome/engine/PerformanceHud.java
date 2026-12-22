package com.nwpu.dome.engine;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

/**
 * F3 实时性能监控与答辩压测 HUD（M1 负责）。
 */
public final class PerformanceHud {

    private boolean visible = true;
    private double fps = 60.0;
    private double frameTimeMs = 0.0;
    private int framesInWindow = 0;
    private long windowStartNs = 0L;

    public void toggle() {
        visible = !visible;
    }

    public boolean isVisible() {
        return visible;
    }

    public void recordFrame(long nowNs, double updateAndRenderMs) {
        this.frameTimeMs = updateAndRenderMs;
        if (windowStartNs == 0L) {
            windowStartNs = nowNs;
        }
        framesInWindow++;
        long elapsed = nowNs - windowStartNs;
        if (elapsed >= 500_000_000L) {
            fps = framesInWindow * 1_000_000_000.0 / elapsed;
            framesInWindow = 0;
            windowStartNs = nowNs;
        }
    }

    public void render(GraphicsContext g, int entityCount, long tick,
                       boolean spatialHashOn, boolean poolOn, double timeScale) {
        if (!visible) {
            return;
        }
        g.save();
        g.setFill(Color.rgb(12, 18, 24, 0.78));
        g.fillRoundRect(16, 16, 315, 114, 10, 10);
        g.setStroke(Color.rgb(94, 234, 212, 0.45));
        g.strokeRoundRect(16, 16, 315, 114, 10, 10);

        g.setFill(Color.web("#EDF2F4"));
        g.setFont(Font.font("Consolas", 13));
        g.fillText(String.format("F3 性能监控 | FPS: %.1f (%.2f ms)", fps, frameTimeMs), 28, 38);
        g.fillText(String.format("Entities: %d | Tick: %d | Scale: %.1fx", entityCount, tick, timeScale), 28, 60);
        g.fillText(String.format("SpatialHash: %s | ObjectPool: %s",
                spatialHashOn ? "ON" : "OFF", poolOn ? "ON" : "OFF"), 28, 82);
        g.setFill(Color.web("#9BB0C1"));
        g.fillText("[F3] 显隐面板  [Space] 暂停  [Esc] 返回菜单", 28, 108);
        g.restore();
    }
}
