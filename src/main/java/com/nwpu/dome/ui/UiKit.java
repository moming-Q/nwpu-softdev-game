package com.nwpu.dome.ui;

import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;

/** HUD 绘制工具。只用默认 SRC_OVER，不用 Effect。仅在 FX 线程调用。 */
public final class UiKit {
    private UiKit() { }

    public static final Color INK = Color.web("#0E2029");
    public static final Color LINE = Color.web("#3A4A50");
    public static final Color BONE = Color.web("#E8E3D5");
    public static final Color MUTED = Color.web("#9BA9A8");
    public static final Color GOLD = Color.web("#C6A468");
    public static final Color HP = Color.web("#79C49A");
    public static final Color ENEMY_HP = Color.web("#9C3B46");
    public static final Color AMBER = Color.web("#F2A65A");
    public static final Color CYAN = Color.web("#5EEAD4");
    public static final Color RED = Color.web("#E5324B");
    public static final Color CREAM = Color.web("#FFF6E8");
    public static final Color MOSS = Color.web("#8CB369");

    private static final Color SHADOW = Color.web("#000000", 0.75);
    private static final Text PROBE = new Text();
    private static final Color ORB_BASE = Color.web("#18252B");
    private static final Color ORB_FRAME = Color.web("#8B9A94");
    private static final Color BAND = Color.web("#102A2A");
    private static final Color BAND_LINE = Color.web("#4A9F91");

    public static Color alpha(Color c, double a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(1, a)));
    }

    public static double textWidth(String s, Font f) {
        PROBE.setFont(f);
        PROBE.setText(s);
        return PROBE.getLayoutBounds().getWidth();
    }

    /** 带 1px 投影的文字，亮背景也读得清。 */
    public static void text(GraphicsContext g, String s, double x, double y, Font f, Color c) {
        g.setFont(f);
        g.setFill(SHADOW);
        g.fillText(s, x + 1, y + 1.5);
        g.setFill(c);
        g.fillText(s, x, y);
    }

    /** 标题加字距（JavaFX 没有 letter-spacing）。 */
    public static void tracked(GraphicsContext g, String s, double x, double y, Font f, Color c, double gap) {
        double cx = x;
        for (int i = 0; i < s.length(); i++) {
            String ch = s.substring(i, i + 1);
            text(g, ch, cx, y, f, c);
            cx += textWidth(ch, f) + gap;
        }
    }

    /** 分区暗幕：世界层之后、HUD 之前。压紧底部暗幕让战斗路面清晰露出。k 为顶部强度：1-2 用 1.0，1-1 和 1-3 用 0.7。 */
    public static void scrims(GraphicsContext g, double w, double h, double k) {
        fade(g, 0, 86, w, alpha(INK, 0.78 * k), alpha(INK, 0));
        fade(g, h - 166, 26, w, alpha(INK, 0), alpha(INK, 0.94));
        g.setFill(alpha(INK, 0.94));
        g.fillRect(0, h - 140, w, 140);
    }

    private static void fade(GraphicsContext g, double y, double h, double w, Color from, Color to) {
        g.setFill(new LinearGradient(0, y, 0, y + h, false, CycleMethod.NO_CYCLE,
                new Stop(0, from), new Stop(1, to)));
        g.fillRect(0, y, w, h);
    }

    /** 切角面板。LINE 不可用，MUTED 普通，GOLD 重点；selected 时 2px。 */
    public static void panel(GraphicsContext g, double x, double y, double w, double h, Color border,
            boolean selected) {
        double c = 6;
        double[] xs = {x + c, x + w - c, x + w, x + w, x + w - c, x + c, x, x};
        double[] ys = {y, y, y + c, y + h - c, y + h, y + h, y + h - c, y + c};
        g.setFill(alpha(INK, 0.92));
        g.fillPolygon(xs, ys, 8);
        g.setStroke(border);
        g.setLineWidth(selected ? 2 : 1);
        g.strokePolygon(xs, ys, 8);
    }

    /** 全游戏唯一的按键提示样式。返回宽度。 */
    public static double keycap(GraphicsContext g, String key, double x, double y, Font f, boolean ready) {
        double w = Math.max(24, textWidth(key, f) + 14);
        g.setFill(ready ? CYAN : LINE);
        g.fillRoundRect(x, y, w, 24, 6, 6);
        g.setFill(INK);
        g.fillRoundRect(x + 1.5, y + 1.5, w - 3, 19, 4, 4);
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.CENTER);
        text(g, key, x + w / 2, y + 11, f, ready ? CREAM : BONE);
        g.setTextAlign(TextAlignment.LEFT);
        g.setTextBaseline(VPos.BASELINE);
        return w;
    }

    /** 空手牌位：四角加数字键序号（阿拉伯数字，避免和卡牌等级 I/II 混淆）。 */
    public static void emptySlot(GraphicsContext g, double x, double y, double w, double h, int number, Font f) {
        g.setStroke(alpha(BONE, 0.30));
        g.setLineWidth(1.5);
        double n = 10;
        g.strokePolyline(new double[]{x, x, x + n}, new double[]{y + n, y, y}, 3);
        g.strokePolyline(new double[]{x + w - n, x + w, x + w}, new double[]{y, y, y + n}, 3);
        g.strokePolyline(new double[]{x + w, x + w, x + w - n}, new double[]{y + h - n, y + h, y + h}, 3);
        g.strokePolyline(new double[]{x + n, x, x}, new double[]{y + h, y + h, y + h - n}, 3);
        g.setTextAlign(TextAlignment.CENTER);
        text(g, Integer.toString(number), x + w / 2, y + h - 10, f, MUTED);
        g.setTextAlign(TextAlignment.LEFT);
    }

    /** 灰纹条，刻度与博物志一致（36 / 70）。 */
    public static void ashGauge(GraphicsContext g, double x, double y, double w, int value) {
        g.setFill(INK);
        g.fillRect(x - 2, y - 2, w + 4, 12);
        g.setFill(value >= 70 ? MOSS : value >= 36 ? AMBER : BONE);
        g.fillRect(x, y, w * Math.max(0, Math.min(100, value)) / 100.0, 8);
        g.setFill(CREAM);
        g.fillRect(x + w * 0.36 - 1, y - 3, 2, 14);
        g.fillRect(x + w * 0.70 - 1, y - 3, 2, 14);
    }

    /** 小怪血条：满血不显示；深红加深色底槽，和警示红分开。 */
    public static void enemyHp(GraphicsContext g, double cx, double y, double w, double ratio) {
        if (ratio >= 1 || ratio <= 0) {
            return;
        }
        g.setFill(INK);
        g.fillRect(cx - w / 2 - 1, y - 1, w + 2, 6);
        g.setFill(ENEMY_HP);
        g.fillRect(cx - w / 2, y, w * ratio, 4);
    }

    /** 元素晶核：统一深色底和灰框，元素色只用在内核和细环。t 是表现层时间。 */
    public static void elementOrb(GraphicsContext g, double cx, double cy, Color core, double t) {
        double r = 14 + Math.sin(t * 4);
        g.setStroke(alpha(core, 0.55));
        g.setLineWidth(1.5);
        g.strokeOval(cx - r - 4, cy - r - 4, (r + 4) * 2, (r + 4) * 2);
        diamond(g, cx, cy, r + 2, ORB_FRAME);
        diamond(g, cx, cy, r, ORB_BASE);
        diamond(g, cx, cy, r * 0.5, core);
    }

    private static void diamond(GraphicsContext g, double cx, double cy, double r, Color c) {
        g.setFill(c);
        g.fillPolygon(new double[]{cx, cx + r, cx, cx - r}, new double[]{cy - r, cy, cy + r, cy}, 4);
    }

    /** 敌方弹幕统一语言：墨环 + 奶白环 + 红，中心点表元素。 */
    public static void enemyShot(GraphicsContext g, double x, double y, double r, Color element) {
        disc(g, x, y, r + 5, INK);
        disc(g, x, y, r + 3, CREAM);
        disc(g, x, y, r, RED);
        disc(g, x, y, r * 0.45, element);
    }

    private static void disc(GraphicsContext g, double x, double y, double r, Color c) {
        g.setFill(c);
        g.fillOval(x - r, y - r, r * 2, r * 2);
    }

    /** 落点预警，必须画在角色之前。progress 0..1。 */
    public static void landingMark(GraphicsContext g, double cx, double cy, double rx, double progress) {
        double ry = rx * 0.22;
        g.setFill(alpha(RED, 0.20 + 0.25 * progress));
        g.fillOval(cx - rx * progress, cy - ry * progress, rx * 2 * progress, ry * 2 * progress);
        Color[] cs = {INK, CREAM, RED};
        double[] ws = {9, 6, 3};
        for (int i = 0; i < 3; i++) {
            g.setStroke(cs[i]);
            g.setLineWidth(ws[i]);
            g.strokeOval(cx - rx, cy - ry, rx * 2, ry * 2);
        }
    }

    /** 信标射击：三层描边 + 命中点。life 从 1 衰减到 0（约 0.15 秒）。 */
    public static void beam(GraphicsContext g, double x1, double y1, double x2, double y2, double life) {
        g.setLineCap(StrokeLineCap.ROUND);
        line(g, x1, y1, x2, y2, 12 * life, alpha(CYAN, 0.22 * life));
        line(g, x1, y1, x2, y2, 5 * life, alpha(CYAN, 0.75 * life));
        line(g, x1, y1, x2, y2, 1.5, alpha(CREAM, life));
        disc(g, x2, y2, 11 * life, alpha(CYAN, 0.5 * life));
        disc(g, x2, y2, 5 * life, CREAM);
        g.setLineCap(StrokeLineCap.SQUARE);
    }

    private static void line(GraphicsContext g, double x1, double y1, double x2, double y2, double w, Color c) {
        g.setStroke(c);
        g.setLineWidth(w);
        g.strokeLine(x1, y1, x2, y2);
    }

    /** Boss 蓄力提示，挂在 Boss 头顶：红条表危险，青色键帽表可操作。 */
    public static void interruptPrompt(GraphicsContext g, double cx, double y, double progress, Font big, Font key) {
        double w = 200;
        double x = cx - w / 2;
        panel(g, x, y, w, 62, RED, true);
        keycap(g, "T", x + 22, y + 9, key, true);
        text(g, "打断蓄力", x + 62, y + 29, big, CREAM);
        g.setFill(INK);
        g.fillRect(x + 10, y + 40, w - 20, 14);
        g.setFill(RED);
        g.fillRect(x + 10, y + 40, (w - 20) * Math.max(0, Math.min(1, progress)), 14);
        g.setStroke(alpha(CREAM, 0.7));
        g.setLineWidth(1);
        g.strokeRect(x + 10, y + 40, w - 20, 14);
    }

    /** 大招横幅：10 度斜切暗青实底，上下各一组双直线。 */
    public static void slashBand(GraphicsContext g, double w, double cy, double halfH) {
        g.save();
        g.translate(w / 2, cy);
        g.rotate(-10);
        double l = -w / 2 - 100;
        double len = w + 200;
        g.setFill(alpha(BAND, 0.96));
        g.fillRect(l, -halfH, len, halfH * 2);
        g.setFill(BAND_LINE);
        g.fillRect(l, -halfH - 3, len, 3);
        g.fillRect(l, halfH, len, 3);
        g.setFill(GOLD);
        g.fillRect(l, -halfH - 9, len, 1);
        g.fillRect(l, halfH + 8, len, 1);
        g.restore();
    }
}
