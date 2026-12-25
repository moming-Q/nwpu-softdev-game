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
        drawInfoBox(g, 148.0, 184.0, 480.0, 198.0, ACCENT_TEAL, "世界背景 · 灰井重返落灰原", new String[]{
                "• 三千年前地表被致命灰雾覆盖，幸存者退入地下「地穹」。",
                "• 如今观测站重启前哨信标，派出双人拓荒小队探查「落灰原」：",
                "  - 上层高台【拓荒者07】：操控信标、抽卡合成、控场与附魔。",
                "  - 地面先锋【阿锈】：挥舞高频钻刃近战、弹反、闪避与斩破绽。",
                "• 核心胜利目标：清空全部 3 波敌人（含精英怪与 1-3《潮喉》）。",
                "• 失败条件：前哨信标完整度归零。"
        });
        drawInfoBox(g, 650.0, 184.0, 482.0, 198.0, ACCENT_GOLD, "核心循环 · 控场破绽 × 有限复苏", new String[]{
                "• 纯普攻伤害有限！先用上层卡牌减速/眩晕/破甲制造「破！」，",
                "  阿锈挥砍触发 2.5x 暴击，每 2 次破绽额外 +1 共鸣点 +6 蓝尘。",
                "• 共鸣大招仅需 3 点 + 20 蓝尘，1-1 就能爽放 P5 全屏爆发！",
                "• 科学复苏：阿锈倒地仅限 2 次信标供能复苏（5s→8s，扣15信标）。",
                "• 次数耗尽后保持倒地，上层可花 35 蓝尘按 [G] 紧急拉起！",
                "• 每清完一波可触发【战地增幅三选一】，自由叠加强化词条。"
        });
        drawInfoBox(g, 148.0, 398.0, 984.0, 186.0, ACCENT_AMBER, "灰纹温度（0–100）与三结局分支", new String[]{
                "• 稳定态（0–39）：常规作战。   共鸣态（40–79）：苔庭牌增幅并能听见异兽躁动。",
                "• 临界态（80–99）：高收益高风险警示。   暴走（100）：触发惩罚，请用抑制剂 [E] 或白垩净化牌降温！",
                "• 通关结局由最终灰纹值决定：",
                "  - ≤ 30 【白垩黎明】：高热净化灰雾，人类重建洁净高墙。",
                "  - 31–69【归穹平衡】：地下与地表找到温和共存的呼吸。",
                "  - ≥ 70 【苔庭开门】：菌丝低语退开，推开共生文明青翠之门。"
        });
    }

    private void renderControlsTab(GraphicsContext g) {
        drawInfoBox(g, 148.0, 184.0, 316.0, 398.0, ACCENT_TEAL, "下层先锋【阿锈】", new String[]{
                "[A] / [D]   左右移动",
                "[Space / W] 跳跃 / 二段跳",
                "            （躲贴地冲击波！）",
                "[Shift / K] 冲刺 / 极限闪避",
                "            极闪送下次必破绽+10蓝尘",
                "[左键战场 / J] 朝光标三段斩",
                "            1/2段微击退打断前摇",
                "[右键战场 / U] 电弧剑气 (3.5s)",
                "            穿透3敌+引爆异常连锁",
                "[C / I]     铁壁弹反 (5.5s)",
                "            反晕近战2s/反弹弹幕3倍伤",
                "[G]         35蓝尘紧急拉起倒地"
        });
        drawInfoBox(g, 482.0, 184.0, 316.0, 398.0, ACCENT_SKY, "上层指挥【拓荒者07】", new String[]{
                "[Q]         抽取战术卡牌",
                "[F]         一键智能合成同名同级",
                "            （手牌已自动归类排齐！）",
                "左键拖牌到战场：施放范围法术",
                "左键拖牌到阿锈脚下：附魔武器形态",
                "左键拖牌到同名牌：合成升阶",
                "右键点击手牌槽位：免拖速发最近敌",
                "[1]–[6]     快捷施放手牌",
                "[E]         灰纹抑制剂（降温）",
                "[R]         灰纹共鸣大招 (3点/20尘)",
                "[T]         Boss声波打断 (固定12s)",
                "3级分支/波间词条：点击或 [1][2][3]"
        });
        drawInfoBox(g, 816.0, 184.0, 316.0, 398.0, ACCENT_GOLD, "全局与辅助功能", new String[]{
                "[V]         开关阿锈自动走砍 AI",
                "            （专注玩上层策略时开启）",
                "按住 [Tab]  0.15x 主动战术慢放",
                "[P]         暂停 / 继续",
                "[H]         开关本操作与卡牌指南",
                "[F2]        确定性战局回放",
                "[F3]        性能与对象池监控面板",
                "[F4]        压测实体档位切换",
                "[F5]        演示补满蓝尘",
                "[F6]        跳波并召唤《潮喉》Boss",
                "[F7]        切换前哨信标无敌",
                "[F12]       一键胜利结算并入库"
        });
    }

    private void renderCardsTab(GraphicsContext g) {
        drawInfoBox(g, 148.0, 184.0, 480.0, 186.0, ACCENT_AMBER, "白垩热熔（PURIFY_HEAT · 白垩净化）", new String[]{
                "• 灰纹变化：-8 / -12 / -14~-18（降温，导向白垩黎明）",
                "• 战术效果：高额范围灼烧 + 融化锈犬/潮喉护盾。",
                "• 拖给阿锈附魔 →【烈焰宽刃】：",
                "  攻击距离 +32px，每次命中附带 +18 高热融甲伤害。"
        });
        drawInfoBox(g, 650.0, 184.0, 482.0, 186.0, ACCENT_TEAL, "苔庭孢子（SPORE_SLOW · 苔庭共生）", new String[]{
                "• 灰纹变化：+10 / +14 / +16~+20（升温，导向苔庭开门）",
                "• 战术效果：大范围持续减速，轻松制造「破！」触发窗口。",
                "• 拖给阿锈附魔 →【菌丝吸血刃】：",
                "  每次命中回复阿锈 +6 生命并附带 2.5s 孢子减速。"
        });
        drawInfoBox(g, 148.0, 386.0, 480.0, 198.0, ACCENT_SKY, "地穹声波（SONIC_STUN · 中立通用）", new String[]{
                "• 灰纹变化：0 / -6（稳态控制，随时用于打断）",
                "• 战术效果：范围眩晕，强打断精英前摇与《潮喉》蓄力喷吐！",
                "• 拖给阿锈附魔 →【音波共振刃】：",
                "  每次普攻自动额外射出穿透声波斩，可远程风筝与打闪蛾。"
        });
        drawInfoBox(g, 650.0, 386.0, 482.0, 198.0, ACCENT_GOLD, "裂隙气浪（GALE_KNOCKBACK · 苔庭共生）", new String[]{
                "• 灰纹变化：+4 / +6 / +9 / +12（轻度升温）",
                "• 战术效果：击退逼近防线的怪群，并把空中【闪蛾】击落地面。",
                "• 拖给阿锈附魔 →【旋风突刺枪】：",
                "  攻击距离 +48px，强力击退控场与对空清剿。",
                "• 提示：手牌已开启自动归类，同名可合牌会紧邻并闪金框！"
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
