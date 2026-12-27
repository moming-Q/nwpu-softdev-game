package com.nwpu.dome.engine;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.Locale;

/**
 * F3 实时性能监控与答辩压测 HUD（M1 负责）。
 *
 * <p><b>职责：</b>在左上角以紧凑、低干扰的半透明监视面板展示 FPS、帧耗时拆解（总耗 / 逻辑 / 渲染）、
 * 实体与压测统计、空间哈希候选检测数、对象池复用率、录制/回放/无敌/Boss 阶段/贴图加载状态，
 * 并附带最近 60 帧耗时折线图（含 16.67ms 绿色 60FPS 基准线）与底部答辩热键提示条。</p>
 *
 * <p><b>优化原理：</b>所有 {@link Color} 与 {@link Font} 均以静态常量预缓存，折线图使用固定 60 槽环形缓冲区，
 * 渲染热路径严禁调用 {@code setEffect} 且避免临时集合分配，确保监控面板本身不会拖慢帧率。</p>
 *
 * <p><b>答辩怎么讲：</b>演示压测时，F3 面板可直接把“算法与工程优化收益”可视化——
 * 右侧折线图能直观对比帧耗时是否稳居 16.67ms 绿线以下，左侧实时跳动的候选检测数与复用率则
 * 一眼说明空间哈希与对象池是否正在生效。</p>
 */
public final class PerformanceHud {

    /**
     * 扩展性能监控快照数据。
     */
    public record HudMetrics(
            int gameEntities,
            int stressEntities,
            long tick,
            double logicMs,
            double renderMs,
            boolean spatialHashOn,
            long candidatesChecked,
            boolean objectPoolOn,
            double poolReuseRate,
            long poolCreated,
            double timeScale,
            boolean replaying,
            boolean recording,
            boolean beaconInvincible,
            int bossPhase,
            int loadedSprites
    ) {}

    private static final int HISTORY_CAPACITY = 60;
    private static final double TARGET_FRAME_MS = 16.67;

    // 预缓存全部颜色常量（零每帧对象分配）
    private static final Color BG_PANEL = Color.rgb(10, 16, 22, 0.82);
    private static final Color BG_GRAPH = Color.rgb(6, 10, 16, 0.72);
    private static final Color BG_HOTKEY_BAR = Color.rgb(10, 16, 22, 0.76);
    private static final Color BORDER_TEAL = Color.rgb(94, 234, 212, 0.42);
    private static final Color BORDER_GRAPH = Color.rgb(148, 163, 184, 0.25);

    private static final Color TEXT_PRIMARY = Color.web("#EDF2F4");
    private static final Color TEXT_MUTED = Color.web("#9BB0C1");
    private static final Color TEXT_OK = Color.web("#5EEAD4");
    private static final Color TEXT_WARN = Color.web("#FBBF24");
    private static final Color TEXT_BAD = Color.web("#F87171");
    private static final Color TEXT_ACCENT = Color.web("#7DD3FC");
    private static final Color LINE_TARGET_60 = Color.rgb(52, 211, 153, 0.78);
    private static final Color GRID_FAINT = Color.rgb(148, 163, 184, 0.14);

    // 预缓存字体常量（零每帧对象分配）
    private static final Font FONT_TITLE = Font.font("Consolas", 13);
    private static final Font FONT_BODY = Font.font("Consolas", 12);
    private static final Font FONT_SMALL = Font.font("Consolas", 11);

    private boolean visible = false;
    private boolean impactFrameEnabled = true;
    private double fps = 60.0;
    private double frameTimeMs = 0.0;
    private int framesInWindow = 0;
    private long windowStartNs = 0L;

    private final double[] frameHistoryMs = new double[HISTORY_CAPACITY];
    private int historyWriteIndex = 0;
    private int historyCount = 0;

    public void toggle() {
        visible = !visible;
    }

    public boolean isVisible() {
        return visible;
    }

    /** 同步或热切换闪黑冲击帧与 Boss 处决演出状态（默认开启，供 F3 面板展示与运行期回退）。 */
    public void setImpactFrameEnabled(boolean enabled) {
        this.impactFrameEnabled = enabled;
    }

    public boolean isImpactFrameEnabled() {
        return impactFrameEnabled;
    }

    public boolean toggleImpactFrameEnabled() {
        this.impactFrameEnabled = !this.impactFrameEnabled;
        return this.impactFrameEnabled;
    }

    public double getFps() {
        return fps;
    }

    public double getFrameTimeMs() {
        return frameTimeMs;
    }

    public void recordFrame(long nowNs, double updateAndRenderMs) {
        this.frameTimeMs = updateAndRenderMs;
        frameHistoryMs[historyWriteIndex] = Math.max(0.0, updateAndRenderMs);
        historyWriteIndex = (historyWriteIndex + 1) % HISTORY_CAPACITY;
        if (historyCount < HISTORY_CAPACITY) {
            historyCount++;
        }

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

    /**
     * 兼容旧版简版签名，保持 100% 向后兼容。
     */
    public void render(GraphicsContext g, int entityCount, long tick,
                       boolean spatialHashOn, boolean poolOn, double timeScale) {
        HudMetrics fallback = new HudMetrics(
                entityCount,
                0,
                tick,
                frameTimeMs,
                0.0,
                spatialHashOn,
                0L,
                poolOn,
                0.0,
                0L,
                timeScale,
                false,
                false,
                false,
                0,
                0
        );
        render(g, fallback);
    }

    /**
     * 绘制完整左上角监控卡片、60 帧耗时折线图与底部热键提示条。
     */
    public void render(GraphicsContext g, HudMetrics metrics) {
        if (!visible || metrics == null) {
            return;
        }

        final double x = 14.0;
        final double y = 69.0;
        final double panelW = 548.0;
        final double panelH = 126.0;
        final double graphX = x + 344.0;
        final double graphY = y + 26.0;
        final double graphW = 190.0;
        final double graphH = 84.0;

        g.save();

        // 主监控卡片底板
        g.setFill(BG_PANEL);
        g.fillRoundRect(x, y, panelW, panelH, 10, 10);
        g.setStroke(BORDER_TEAL);
        g.setLineWidth(1.0);
        g.strokeRoundRect(x, y, panelW, panelH, 10, 10);

        // 标题与 FPS/耗时拆解
        Color fpsColor = fps >= 50.0 ? TEXT_OK : (fps >= 30.0 ? TEXT_WARN : TEXT_BAD);
        g.setFont(FONT_TITLE);
        g.setFill(fpsColor);
        g.fillText(String.format(Locale.ROOT, "F3 性能监控 | FPS %.1f", fps), x + 12, y + 21);

        g.setFont(FONT_BODY);
        g.setFill(TEXT_PRIMARY);
        g.fillText(String.format(Locale.ROOT, "帧耗 %.2fms (逻辑 %.2f / 渲染 %.2f)",
                frameTimeMs, metrics.logicMs(), metrics.renderMs()), x + 12, y + 41);

        g.fillText(String.format(Locale.ROOT, "实体: %d + 压测 %d | Tick %d | %.1fx",
                metrics.gameEntities(), metrics.stressEntities(), metrics.tick(), metrics.timeScale()),
                x + 12, y + 60);

        g.setFill(metrics.spatialHashOn() ? TEXT_OK : TEXT_BAD);
        g.fillText(String.format(Locale.ROOT, "SpatialHash: %s | 候选 %d",
                metrics.spatialHashOn() ? "ON " : "OFF", metrics.candidatesChecked()), x + 12, y + 79);

        g.setFill(metrics.objectPoolOn() ? TEXT_OK : TEXT_WARN);
        g.fillText(String.format(Locale.ROOT, "ObjectPool: %s | 复用 %.1f%% | 新建 %d",
                metrics.objectPoolOn() ? "ON " : "OFF", metrics.poolReuseRate() * 100.0, metrics.poolCreated()),
                x + 12, y + 98);

        g.setFont(FONT_SMALL);
        g.setFill(TEXT_ACCENT);
        String modeText = metrics.replaying() ? "回放" : (metrics.recording() ? "录制" : "实时");
        String godText = metrics.beaconInvincible() ? "无敌" : "正常";
        String bossText = metrics.bossPhase() > 0 ? ("P" + metrics.bossPhase()) : "-";
        String impactText = impactFrameEnabled ? "ON" : "OFF";
        g.fillText(String.format(Locale.ROOT, "状态: %s | 烽塔: %s | Boss: %s | 冲击帧: %s | 贴图: %d",
                modeText, godText, bossText, impactText, metrics.loadedSprites()), x + 12, y + 116);

        // 右侧 60 帧耗时折线图
        renderFrameGraph(g, graphX, graphY, graphW, graphH);

        // 底部双行热键与演示说明条（默认隐藏，全部调试/展示热键集中收纳于 F3 面板，宽 960px 零溢出）
        final double barY = y + panelH + 6.0;
        final double barW = 960.0;
        final double barH = 42.0;
        g.setFill(BG_HOTKEY_BAR);
        g.fillRoundRect(x, barY, barW, barH, 6, 6);
        g.setStroke(BORDER_GRAPH);
        g.strokeRoundRect(x, barY, barW, barH, 6, 6);

        g.setFont(FONT_SMALL);
        g.setFill(TEXT_MUTED);
        g.fillText("[F1]冲击帧 [F2]回放 [F3]显隐 [F4]压测 [F5]满尘 [F6]跳Boss [F7]无敌 [F8]慢放 [F9]哈希 [F10]池 [F11]CSV [F12]结算",
                x + 10, barY + 16);
        g.setFill(TEXT_ACCENT);
        g.fillText("右手:[左键]放牌 [右键]附魔 [中键/F]合成 [Q]抽 [X]抑制 [R]大招 [T]声波 · 左手:[Space/J]斩 [E/U]剑气 [C]弹反 [Shift]极闪 [Tab]冻结 [P]暂停",
                x + 10, barY + 34);

        g.restore();
    }

    private void renderFrameGraph(GraphicsContext g, double gx, double gy, double gw, double gh) {
        g.setFont(FONT_SMALL);
        g.setFill(TEXT_MUTED);
        g.fillText("近60帧耗时 (绿线 16.67ms)", gx, gy - 7);

        g.setFill(BG_GRAPH);
        g.fillRect(gx, gy, gw, gh);
        g.setStroke(BORDER_GRAPH);
        g.setLineWidth(1.0);
        g.strokeRect(gx, gy, gw, gh);

        double maxScaleMs = 33.34;
        for (int i = 0; i < historyCount; i++) {
            double val = sampleAtOldestOffset(i);
            if (val > maxScaleMs) {
                maxScaleMs = val;
            }
        }
        // 留出一点顶部余量，防止峰值紧贴顶边
        maxScaleMs = Math.min(200.0, Math.max(33.34, maxScaleMs * 1.12));

        // 辅助水平线（半程）
        double midY = gy + gh * 0.5;
        g.setStroke(GRID_FAINT);
        g.strokeLine(gx, midY, gx + gw, midY);

        // 16.67ms 绿色 60FPS 基准线
        double targetY = gy + gh - Math.min(1.0, TARGET_FRAME_MS / maxScaleMs) * gh;
        g.setStroke(LINE_TARGET_60);
        g.setLineWidth(1.2);
        g.strokeLine(gx, targetY, gx + gw, targetY);

        if (historyCount < 2) {
            return;
        }

        double stepX = gw / (HISTORY_CAPACITY - 1);
        int startSlot = HISTORY_CAPACITY - historyCount;
        g.setLineWidth(1.5);

        double prevMs = sampleAtOldestOffset(0);
        double prevX = gx + startSlot * stepX;
        double prevY = gy + gh - Math.min(1.0, prevMs / maxScaleMs) * gh;

        for (int i = 1; i < historyCount; i++) {
            double curMs = sampleAtOldestOffset(i);
            double curX = gx + (startSlot + i) * stepX;
            double curY = gy + gh - Math.min(1.0, curMs / maxScaleMs) * gh;

            g.setStroke(curMs <= TARGET_FRAME_MS ? TEXT_OK : (curMs <= 33.33 ? TEXT_WARN : TEXT_BAD));
            g.strokeLine(prevX, prevY, curX, curY);

            prevX = curX;
            prevY = curY;
        }

        g.setFill(TEXT_MUTED);
        g.fillText(String.format(Locale.ROOT, "%.0fms", maxScaleMs), gx + 4, gy + 11);
    }

    private double sampleAtOldestOffset(int offsetFromOldest) {
        int oldest = (historyWriteIndex - historyCount + HISTORY_CAPACITY) % HISTORY_CAPACITY;
        return frameHistoryMs[(oldest + offsetFromOldest) % HISTORY_CAPACITY];
    }
}
