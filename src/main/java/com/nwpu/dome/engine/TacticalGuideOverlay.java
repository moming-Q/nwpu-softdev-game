package com.nwpu.dome.engine;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.BlendMode;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

/**
 * 随时可呼出的《地穹之上》战术百科与操作指南浮层（按 {@code [H]} 或点击顶栏【指南】开关）。
 *
 * <p>纯 Canvas 绘制（1280×720 逻辑坐标，零 {@code setEffect}、零 {@code BlendMode.ADD}），
 * 内置 3 个可点击 / {@code [1]/[2]/[3]} 切换页签：世界观与胜负目标、键鼠全操作清单、卡牌与武器附魔图鉴。</p>
 */
public final class TacticalGuideOverlay {

    public static final double LOGICAL_WIDTH = 1280.0;
    public static final double LOGICAL_HEIGHT = 720.0;

    private static final double PANEL_X = 110.0;
    private static final double PANEL_Y = 78.0;
    private static final double PANEL_W = 1060.0;
    private static final double PANEL_H = 564.0;
    private static final double TAB_Y = 128.0;
    private static final double TAB_H = 38.0;
    private static final double TAB_W = 240.0;
    private static final double TAB_GAP = 16.0;
    private static final double TAB_START_X = 148.0;
    private static final double CLOSE_X = 1084.0;
    private static final double CLOSE_Y = 92.0;
    private static final double CLOSE_W = 68.0;
    private static final double CLOSE_H = 26.0;

    private static final String[] TAB_TITLES = {
            "[1] 世界观与目标",
            "[2] 键鼠全操作",
            "[3] 卡牌与附魔武器"
    };

    private static final Color SCRIM_BG = Color.rgb(5, 9, 15, 0.72);
    private static final Color PANEL_BG = Color.rgb(11, 20, 30, 0.96);
    private static final Color CARD_BG = Color.rgb(18, 32, 46, 0.92);
    private static final Color BORDER_TEAL = Color.web("#5EEAD4");
    private static final Color BORDER_SUBTLE = Color.rgb(148, 163, 184, 0.32);
    private static final Color ACCENT_TEAL = Color.web("#5EEAD4");
    private static final Color ACCENT_GOLD = Color.web("#FFD166");
    private static final Color ACCENT_AMBER = Color.web("#F3B05A");
    private static final Color ACCENT_SKY = Color.web("#7DD3FC");
    private static final Color ACCENT_DANGER = Color.web("#EF6461");
    private static final Color TEXT_MAIN = Color.web("#EDF2F4");
    private static final Color TEXT_SOFT = Color.web("#C7D6E2");
    private static final Color TEXT_MUTED = Color.web("#90A7B8");
    private static final Color TAB_ACTIVE_BG = Color.rgb(28, 62, 76, 0.96);

    private static final Font FONT_TITLE = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 20);
    private static final Font FONT_SUBTITLE = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 14);
    private static final Font FONT_BODY = Font.font("Microsoft YaHei UI", 13);
    private static final Font FONT_SMALL = Font.font("Microsoft YaHei UI", 12);
    private static final Font FONT_BADGE = Font.font("Consolas", FontWeight.BOLD, 12);

    private boolean visible;
    private int activeTab;

    public void show() {
        this.visible = true;
    }

    public void dismiss() {
        this.visible = false;
    }

    public boolean toggle() {
        this.visible = !this.visible;
        return this.visible;
    }

    public boolean isVisible() {
        return visible;
    }

    public int getActiveTab() {
        return activeTab;
    }

    public void setActiveTab(int index) {
        if (index >= 0 && index < TAB_TITLES.length) {
            this.activeTab = index;
        }
    }

    /** 处理浮层内鼠标左键点击：切换页签、关闭按钮或点击背景关闭。 */
    public boolean handleClick(double mx, double my) {
        if (!visible) {
            return false;
        }
        if (hitRect(mx, my, CLOSE_X, CLOSE_Y, CLOSE_W, CLOSE_H)) {
            dismiss();
            return true;
        }
        for (int i = 0; i < TAB_TITLES.length; i++) {
            double tx = TAB_START_X + i * (TAB_W + TAB_GAP);
            if (hitRect(mx, my, tx, TAB_Y, TAB_W, TAB_H)) {
                this.activeTab = i;
                return true;
            }
        }
        if (!hitRect(mx, my, PANEL_X, PANEL_Y, PANEL_W, PANEL_H)) {
            dismiss();
            return true;
        }
        return true;
    }

    public void render(GraphicsContext g) {
        if (!visible || g == null) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);

        g.setFill(SCRIM_BG);
        g.fillRect(0.0, 0.0, LOGICAL_WIDTH, LOGICAL_HEIGHT);

        g.setFill(PANEL_BG);
        g.fillRoundRect(PANEL_X, PANEL_Y, PANEL_W, PANEL_H, 16.0, 16.0);
        g.setStroke(BORDER_TEAL);
        g.setLineWidth(2.0);
        g.strokeRoundRect(PANEL_X, PANEL_Y, PANEL_W, PANEL_H, 16.0, 16.0);

        // 标题与关闭按钮
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_TITLE);
        g.setFill(ACCENT_TEAL);
        g.fillText("地穹之上 · 战术百科与操作指南", 148.0, 112.0);

        g.setFill(CARD_BG);
        g.fillRoundRect(CLOSE_X, CLOSE_Y, CLOSE_W, CLOSE_H, 8.0, 8.0);
        g.setStroke(BORDER_SUBTLE);
        g.setLineWidth(1.2);
        g.strokeRoundRect(CLOSE_X, CLOSE_Y, CLOSE_W, CLOSE_H, 8.0, 8.0);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_BADGE);
        g.setFill(TEXT_MAIN);
        g.fillText("关闭 [H]", CLOSE_X + CLOSE_W * 0.5, CLOSE_Y + 17.5);

        // 3 个页签
        for (int i = 0; i < TAB_TITLES.length; i++) {
            double tx = TAB_START_X + i * (TAB_W + TAB_GAP);
            boolean active = (i == activeTab);
            g.setFill(active ? TAB_ACTIVE_BG : CARD_BG);
            g.fillRoundRect(tx, TAB_Y, TAB_W, TAB_H, 9.0, 9.0);
            g.setStroke(active ? ACCENT_GOLD : BORDER_SUBTLE);
            g.setLineWidth(active ? 2.0 : 1.0);
            g.strokeRoundRect(tx, TAB_Y, TAB_W, TAB_H, 9.0, 9.0);
            g.setFont(FONT_SUBTITLE);
            g.setFill(active ? ACCENT_GOLD : TEXT_MUTED);
            g.fillText(TAB_TITLES[i], tx + TAB_W * 0.5, TAB_Y + 24.0);
        }

        // 内容区
        switch (activeTab) {
            case 0 -> renderLoreTab(g);
            case 1 -> renderControlsTab(g);
            default -> renderCardsTab(g);
        }

        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_SMALL);
        g.setFill(TEXT_MUTED);
        g.fillText("按 [1]/[2]/[3] 切换页签  ·  按 [H] / [ESC] / [Space] 关闭并返回战斗（打开时自动冻结时间）",
                LOGICAL_WIDTH * 0.5, PANEL_Y + PANEL_H - 18.0);
        g.restore();
    }

    private void renderLoreTab(GraphicsContext g) {
        drawInfoBox(g, 148.0, 184.0, 480.0, 198.0, ACCENT_TEAL, "世界背景 · 三关地貌与双层协同", new String[]{
                "• 三千年前地表被灰雾吞没，幸存者退入地下「地穹」。",
                "• 1-1 灰井出口：上升气流区降低重力，跃起空中斩闪蛾。",
                "• 1-2 玻璃化公路：滑面区冲刺距离+35%，地面带倒影。",
                "• 1-3 潮喉沙渊：每14s扫过贴地沙潮波，提前预警逼跳！",
                "• 推荐单人选【指挥官模式】：你控07，AI控阿锈弹反跳避。",
                "• 胜负：清空3波（含精英/潮喉）胜，信标归零败。"
        });
        drawInfoBox(g, 650.0, 184.0, 482.0, 198.0, ACCENT_GOLD, "核心闭环 · 消弹爆蓝尘 × 破绽爆发", new String[]{
                "• 【圆弹】#E5324B 红圈落点：可弹反/剑气切/气浪反/声波碎。",
                "• 每消除或反弹 1 颗敌方弹幕，原地爆 +3 蓝尘飞回 07！",
                "• 【尖弹】细红预瞄线高速菱针：不可弹反，只能跳/极闪！",
                "• 信标自带 1 层每 10s 恢复的被动防流弹青盾。",
                "• 大招仅需 3 点 + 20 蓝尘，阿锈倒地限2次复苏([G]35尘拉起)。",
                "• 开局免费送 2 张 1 级起手牌，第 1 秒就能开打！"
        });
        drawInfoBox(g, 148.0, 398.0, 984.0, 186.0, ACCENT_AMBER, "灰纹双极体感联动（0–100）与三结局分支", new String[]{
                "• 0–35【白垩净化】：阿锈移速+8%、冲刺冷却-15%、冷白结晶刀光；通关触发≤30「白垩黎明」。",
                "• 36–69【灰纹平衡】：标准攻防节奏；通关触发「归穹平衡」。",
                "• 70–100【苔庭共生】：敌人近战与弹幕红圈预警提前+0.35s、无敌帧+0.10s、荧绿菌丝刀光与四角暗角；",
                "  （警告：达 100 触发暴走，请用抑制剂 [X] 或白垩净化牌降温！）通关≥70触发「苔庭开门」。",
                "• 按 [Tab] 随时 0.0x 战术冻结暂停：零卡顿展开全手牌详情、合成 2→3 分支并可左键施法自动恢复。"
        });
    }

    private void renderControlsTab(GraphicsContext g) {
        drawInfoBox(g, 148.0, 184.0, 316.0, 398.0, ACCENT_TEAL, "左手键盘 · 下层先锋【阿锈】", new String[]{
                "[A / D] 或 [←/→] 左右移动",
                "[W] 或 [↑]       跳跃 / 二段跳",
                "                 躲贴地波与沙潮",
                "[Space] 按住     持续三段连斩",
                "                 1/2段微击退打断",
                "[Shift / K]      冲刺 / 极限闪避",
                "                 极闪+10尘+必破绽",
                "[E / U]          电弧剑气(3.5s)",
                "                 穿透+斩碎圆弹+3尘",
                "[C / I]          铁壁弹反(115px)",
                "                 3x反圆弹/晕近战2s",
                "[J]              单次挥砍(兼容)"
        });
        drawInfoBox(g, 482.0, 184.0, 316.0, 398.0, ACCENT_SKY, "右手鼠标 · 上层【拓荒者07】", new String[]{
                "滚轮 / [1-6]     切换选中手牌",
                "                 （120ms 防抖单步）",
                "左键战场按住     预览落点范围圈",
                "    松开左键     施放当前选中牌",
                "右键单击战场     直接附魔阿锈武器",
                "                 （零拖拽负担！）",
                "中键 / [F]       一键智能合成",
                "                 激战优先1→2安全合",
                "                 2→3分支在[Tab]合",
                "[Q] 抽卡    [X] 抑制剂降温",
                "[R] 共鸣大招（全屏清弹！）",
                "[T] 声波打断（震碎圆弹/12s）"
        });
        drawInfoBox(g, 816.0, 184.0, 316.0, 398.0, ACCENT_GOLD, "全局与辅助功能", new String[]{
                "[Tab]       0.0x 战术冻结暂停",
                "            零漂移展开手牌/合成",
                "[G]         35蓝尘紧急拉起阿锈",
                "[V]         开关阿锈自动弹反 AI",
                "[P]         常规暂停 / 继续",
                "[H]         开关本 3 页百科指南",
                "[F2]        确定性战局回放",
                "[F3]        性能与对象池面板",
                "[F4]        压测实体档位切换",
                "[F5]        演示补满蓝尘",
                "[F6]        跳波召唤《潮喉》Boss",
                "[F7]/[F12]  信标无敌/一键胜利"
        });
    }

    private void renderCardsTab(GraphicsContext g) {
        drawInfoBox(g, 148.0, 184.0, 480.0, 186.0, ACCENT_AMBER, "白垩热熔（PURIFY_HEAT · 白垩净化）", new String[]{
                "• 灰纹变化：-8 / -12 / -14~-18（降温，导向白垩机动态）",
                "• 战术效果：高热灼烧 + 融化锈犬/潮喉护盾。",
                "• 右键附魔阿锈 →【烈焰宽刃】：",
                "  射程 +32px，每次命中附带 +18 高热融甲伤害。"
        });
        drawInfoBox(g, 650.0, 184.0, 482.0, 186.0, ACCENT_TEAL, "苔庭孢子（SPORE_SLOW · 苔庭共生）", new String[]{
                "• 灰纹变化：+10 / +14 / +16~+20（升温，导向苔庭预知态）",
                "• 战术效果：大范围减速，轻松创造「破！」2.5x 暴击窗。",
                "• 右键附魔阿锈 →【菌丝吸血刃】：",
                "  每次命中回复阿锈 +6 生命并附带 2.5s 孢子减速。"
        });
        drawInfoBox(g, 148.0, 386.0, 480.0, 198.0, ACCENT_SKY, "地穹声波（SONIC_STUN · 震碎圆弹）", new String[]{
                "• 灰纹变化：0 / -6（稳态控制，打断 Boss 蓄力）",
                "• 战术效果：眩晕并震碎范围内敌方圆弹，每颗爆 +3 蓝尘！",
                "• 右键附魔阿锈 →【音波共振刃】：",
                "  每次普攻自动额外射出穿透电弧波，切圆弹打闪蛾。"
        });
        drawInfoBox(g, 650.0, 386.0, 482.0, 198.0, ACCENT_GOLD, "裂隙气浪（GALE_KNOCKBACK · 反弹圆弹）", new String[]{
                "• 灰纹变化：+4 / +6 / +9 / +12（轻度升温）",
                "• 战术效果：击退怪群击落闪蛾，并 3x 反弹范围内圆弹！",
                "• 右键附魔阿锈 →【旋风突刺枪】：+48px 射程强击退。",
                "• 提醒：尖弹（细红预瞄线菱针）与贴地岩刺波不可弹反，需跳/闪！"
        });
    }

    private static void drawInfoBox(GraphicsContext g,
                                    double x, double y, double w, double h,
                                    Color accent, String title, String[] lines) {
        g.setFill(CARD_BG);
        g.fillRoundRect(x, y, w, h, 12.0, 12.0);
        g.setStroke(accent);
        g.setLineWidth(1.4);
        g.strokeRoundRect(x, y, w, h, 12.0, 12.0);

        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_SUBTITLE);
        g.setFill(accent);
        g.fillText(title, x + 18.0, y + 28.0);

        g.setStroke(BORDER_SUBTLE);
        g.setLineWidth(1.0);
        g.strokeLine(x + 16.0, y + 38.0, x + w - 16.0, y + 38.0);

        g.setFont(FONT_BODY);
        double rowY = y + 62.0;
        double step = Math.min(26.0, (h - 58.0) / Math.max(1, lines.length));
        for (int i = 0; i < lines.length; i++) {
            g.setFill(lines[i].startsWith("•") || lines[i].startsWith("[") ? TEXT_SOFT : TEXT_MAIN);
            g.fillText(lines[i], x + 18.0, rowY + i * step);
        }
    }

    private static boolean hitRect(double mx, double my, double x, double y, double w, double h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }
}
