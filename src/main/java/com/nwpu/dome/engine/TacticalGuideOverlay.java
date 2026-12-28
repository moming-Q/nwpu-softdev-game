package com.nwpu.dome.engine;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.BlendMode;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.List;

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

    private static final String[] GLOBAL_CONTROLS_DEFAULT = {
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
    };
    private static final String[] GLOBAL_CONTROLS_PLAYTEST = {
            "[Tab]       0.0x 战术冻结暂停",
            "            零漂移展开手牌/合成",
            "[G]         35蓝尘紧急拉起阿锈",
            "[V]         开关阿锈自动弹反 AI",
            "[P]         常规暂停 / 继续",
            "[H]         开关本 3 页百科指南",
            "[F1]        开关闪黑冲击帧演出",
            "            （光敏玩家可随时关闭）",
            "[Esc]       解除冻结 / 返回营地"
    };

    private boolean visible;
    private int activeTab;
    private boolean playtestMode;

    public void setPlaytestMode(boolean playtestMode) {
        this.playtestMode = playtestMode;
    }

    public boolean isPlaytestMode() {
        return playtestMode;
    }

    public List<String> getGlobalControlLines() {
        return List.of(playtestMode ? GLOBAL_CONTROLS_PLAYTEST : GLOBAL_CONTROLS_DEFAULT);
    }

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
        g.fillText("按 [1]/[2]/[3] 切换页签 · 建议切英文输入法防吞键 · [W/↑] 跳跃 · [Space] 按住连斩 · 按 [H]/[ESC] 关闭",
                LOGICAL_WIDTH * 0.5, PANEL_Y + PANEL_H - 18.0);
        g.restore();
    }

    private void renderLoreTab(GraphicsContext g) {
        drawInfoBox(g, 148.0, 184.0, 480.0, 206.0, ACCENT_TEAL, "落灰原 5 生物机制与克制速查", new String[]{
                "• 灰螨(78px)：集群低伏 + 酸雾尘爆 + 低抛圆弹 → 热熔/连斩。",
                "• 闪蛾(96px)：浮空 + 细红预瞄高速尖弹(不可弹反!) → 气浪击落。",
                "• 孢鼠(96px)：高速突进 + 贴脸引信自爆红圈 → 孢子减速/声波断。",
                "• 重甲锈犬(134px)：蓝青重盾 + 预警冲锋 + 高抛炮 → 热熔融甲。",
                "• 潮喉 Boss(416px)：三阶巨石/贴地波/陨石 → 蓄力按[T]强打断！",
                "• 提示：主菜单【落灰原博物志】可看 60FPS 活体动画与技能沙盒！"
        });
        drawInfoBox(g, 650.0, 184.0, 482.0, 206.0, ACCENT_GOLD, "核心闭环 · 消弹爆蓝尘 × 三阶合成质变", new String[]{
                "• 【圆弹】红圈落点：弹反[C]/剑气[E]/气浪/声波消除每颗爆+3尘！",
                "• 【尖弹】细红预瞄菱针与贴地波：不可弹反，必须跳[W]或极闪！",
                "• 合成质变：L2=2.2×伤害/+45px；L3=4.6×核爆/+95px+真名特写！",
                "• 三关地貌：1-1上升气流 / 1-2玻璃滑面+35%冲刺 / 1-3沙潮波。",
                "• 大招仅需 3 点 + 20 蓝尘，阿锈倒地限2次复苏([G]35尘拉起)。",
                "• 推荐单人选【指挥官模式】：你控07，AI控阿锈自动弹反走砍。"
        });
        drawInfoBox(g, 148.0, 404.0, 984.0, 180.0, ACCENT_AMBER, "灰纹四段体感联动（0–100）与三结局分支", new String[]{
                "• 0–35【白垩净化】：阿锈移速+8%、冲刺冷却-15%、冷白结晶刀光；通关≤30触发「白垩黎明」。",
                "• 36–69【灰纹平衡】：标准攻防节奏；通关触发「归穹平衡」。",
                "• 70–99【苔庭共生】：敌人前摇与红圈预警提前+0.35s、无敌帧+0.10s、荧绿菌丝刀光；通关≥70「苔庭开门」。",
                "• 100【暴走过载】：触发全场暴走并锁牌，立即用抑制剂 [X] 或白垩净化牌降温！",
                "• 按 [Tab] 随时 0.0x 战术冻结暂停：零漂移展开手牌详情、合成 2→3 满级分支。"
        });
    }

    private void renderControlsTab(GraphicsContext g) {
        drawInfoBox(g, 148.0, 184.0, 316.0, 398.0, ACCENT_TEAL, "左手键盘 · 下层先锋【阿锈】", new String[]{
                "[A / D] 或 [←/→] 左右移动",
                "[W / ↑]          跳跃 / 二段跳",
                "                 躲贴地波与沙潮",
                "[Space] 按住     持续三段连斩",
                "                 1/2段微击退打断",
                "[Shift / K]      冲刺 / 极限闪避",
                "                 极闪+10尘+必破绽",
                "[E / U]          电弧剑气(3.5s)",
                "                 穿透+斩碎圆弹+3尘",
                "[C / I]          铁壁弹反(115px)",
                "                 3x反圆弹/晕近战2s",
                "[J] 单斩 · 建议切英文输入法防吞键"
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
        drawInfoBox(g, 816.0, 184.0, 316.0, 398.0, ACCENT_GOLD, "全局与辅助功能",
                playtestMode ? GLOBAL_CONTROLS_PLAYTEST : GLOBAL_CONTROLS_DEFAULT);
    }

    private void renderCardsTab(GraphicsContext g) {
        drawInfoBox(g, 148.0, 184.0, 480.0, 192.0, ACCENT_AMBER, "白垩热熔弹（PURIFY_HEAT · 白垩净化）", new String[]{
                "• 实战阶跃：伤 55 → 121(L2) → 266/253(L3)  |  半径 150→195→245px",
                "• 灰纹变化：-8 / -12 / -18（降温，导向白垩净化机动态）",
                "• 战术效果：高热灼烧融化锈犬/潮喉护盾；L3 真名「白垩焚天·熔炉倾覆」",
                "• 右键附魔 →【烈焰宽刃】：射程+32px，每次命中附+18高热融甲。"
        });
        drawInfoBox(g, 650.0, 184.0, 482.0, 192.0, ACCENT_TEAL, "苔庭孢子网（SPORE_SLOW · 苔庭共生）", new String[]{
                "• 实战阶跃：伤 30 → 66(L2) → 145/142(L3)  |  半径 180→225→275px",
                "• 灰纹变化：+10 / +14 / +20（升温，导向苔庭预知态）",
                "• 战术效果：大范围强减速，稳造「破！」暴击窗；L3「苔庭噬界·剧毒深渊」",
                "• 右键附魔 →【菌丝吸血刃】：每次命中回+6血并附2.5s孢子减速。"
        });
        drawInfoBox(g, 148.0, 390.0, 480.0, 194.0, ACCENT_SKY, "地穹声波雷（SONIC_STUN · 震碎圆弹）", new String[]{
                "• 实战阶跃：伤 42 → 92(L2) → 200/193(L3)  |  半径 130→175→225px",
                "• 灰纹变化：0 / 0 / -6（稳态控制，打断 Boss 与自爆孢鼠）",
                "• 战术效果：眩晕并震碎圆弹爆+3尘；L3 真名「地穹震钟·万籁俱寂」",
                "• 右键附魔 →【音波共振刃】：普攻自动额外射出穿透电弧剑气！"
        });
        drawInfoBox(g, 650.0, 390.0, 482.0, 194.0, ACCENT_GOLD, "裂隙气浪脉冲（GALE_KNOCKBACK · 反弹圆弹）", new String[]{
                "• 实战阶跃：伤 38 → 84(L2) → 182/175(L3)  |  半径 230→275→325px",
                "• 灰纹变化：+6 / +9 / +12（轻度升温，大范围清场击落闪蛾）",
                "• 战术效果：强击退并 3× 反弹圆弹；L3 真名「天穹狂澜·裂隙坠空」",
                "• 右键附魔 →【旋风突刺枪】：+48px 长枪射程与强力击退控线。"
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
