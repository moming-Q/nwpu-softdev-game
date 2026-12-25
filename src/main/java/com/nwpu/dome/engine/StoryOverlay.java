package com.nwpu.dome.engine;

import com.nwpu.dome.api.MatchResult;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 极简静态剧情文字框覆盖层（纯 Canvas 绘制，M1 渲染层组件）。
 *
 * <p><b>职责：</b>
 * 按《地穹之上》玩法微调定稿要求，在关卡开场（1-1、1-2、1-3）与终幕通关（1-3 结局）时，
 * 于固定 1280×720 逻辑画布中央展示一张半透明圆角剧情卡片，包含章节标签、说话人徽标、
 * 自动折行的台词正文及右下角操作提示语，点击画面或按 Space / Enter 即可关闭继续。
 * </p>
 *
 * <p><b>设计原因：</b>
 * 本项目核心卖点是双层联动与策略战斗，刻意不做复杂的分支对话树或立绘动画系统，
 * 而是用 3 段静态开场文字 + 1 段按结局分支变化的终幕结语高效建立世界观与情绪锚点。
 * 渲染层严格禁止调用 {@code GraphicsContext.setEffect(...)}，所有 {@link Color}、{@link Font}
 * 均静态预缓存，折行结果在 {@link #show(StoryEntry)} 时一次性计算缓存，确保渲染热路径零额外对象分配。
 * </p>
 *
 * <p><b>答辩怎么讲：</b>
 * “我们故意砍掉了冗长的分支对话树，把叙事成本压到极低的纯 Canvas 静态卡片：
 * 既能用三句话交代‘灰井出口—发现异兽在害怕—老井牺牲揭示地面非死地’的完整弧光，
 * 又与最终灰纹值决定的三结局（白垩黎明/苔庭开门/归穹平衡）严格联动，还不拖慢战斗帧率。”
 * </p>
 */
public final class StoryOverlay {

    /** 固定逻辑画布宽度，与 {@link BattleCanvasView#LOGICAL_WIDTH} 保持一致。 */
    public static final double LOGICAL_WIDTH = 1280.0;
    /** 固定逻辑画布高度，与 {@link BattleCanvasView#LOGICAL_HEIGHT} 保持一致。 */
    public static final double LOGICAL_HEIGHT = 720.0;

    // 剧情卡片居中几何尺寸
    private static final double CARD_X = 190.0;
    private static final double CARD_Y = 198.0;
    private static final double CARD_W = 900.0;
    private static final double CARD_H = 304.0;
    private static final double CARD_ARC = 16.0;
    private static final double CARD_PADDING_X = 42.0;

    // 自动折行视觉字宽上限（约 37 个中文字符）
    private static final double MAX_CHARS_PER_LINE = 37.0;
    private static final double BODY_LINE_HEIGHT = 29.0;

    // 预缓存全部颜色常量（零每帧对象分配）
    private static final Color SCRIM_BG = Color.rgb(6, 10, 16, 0.62);
    private static final Color CARD_BG = Color.rgb(12, 19, 28, 0.94);
    private static final Color CARD_INNER_GLOW_TEAL = Color.rgb(94, 234, 212, 0.14);
    private static final Color CARD_INNER_GLOW_GOLD = Color.rgb(255, 209, 102, 0.16);
    private static final Color BORDER_TEAL = Color.rgb(94, 234, 212, 0.85);
    private static final Color BORDER_GOLD = Color.rgb(255, 209, 102, 0.90);
    private static final Color ACCENT_TEAL = Color.web("#5EEAD4");
    private static final Color ACCENT_GOLD = Color.web("#FFD166");
    private static final Color BADGE_BG_TEAL = Color.rgb(94, 234, 212, 0.16);
    private static final Color BADGE_BG_GOLD = Color.rgb(255, 209, 102, 0.18);
    private static final Color DIVIDER_COLOR = Color.rgb(148, 163, 184, 0.22);
    private static final Color TEXT_BODY = Color.web("#EDF2F4");
    private static final Color TEXT_HINT = Color.web("#A8BCCB");

    // 预缓存全部字体常量（零每帧对象分配）
    private static final Font FONT_CHAPTER = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 14);
    private static final Font FONT_SPEAKER = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 15);
    private static final Font FONT_BODY = Font.font("Microsoft YaHei UI", FontWeight.NORMAL, 19);
    private static final Font FONT_HINT = Font.font("Microsoft YaHei UI", FontWeight.NORMAL, 13);

    /** 终幕通用开场前缀。 */
    private static final String OUTRO_BASE_PREFIX =
            "沙渊归于寂静，老井用最后一次信标过载替你挡下了余波。‘地面不是死地……只是等太久了。’ ";

    /**
     * 单条静态剧情文字记录。
     *
     * @param chapterTag  顶部章节标签（例如“第一章 · 1-1 灰井出口”）
     * @param speaker     说话人徽标文案（例如“老井 · 观测站向导”）
     * @param body        剧情正文（渲染时自动按约 34 个中文字符宽折行）
     * @param hint        右下角操作提示语
     * @param endingStyle 是否采用终幕暖金边框样式（否则采用常规青翠边框样式）
     */
    public record StoryEntry(String chapterTag, String speaker, String body, String hint, boolean endingStyle) {}

    private StoryEntry currentEntry = null;
    private List<String> wrappedLines = List.of();
    private boolean visible = false;

    /**
     * 根据关卡编号返回对应的开场剧情文字。
     *
     * @param levelId 关卡 ID（1/2/3 有剧情，其余返回空）
     * @return 对应关卡的开场剧情记录
     */
    public static Optional<StoryEntry> forLevelIntro(int levelId) {
        return switch (levelId) {
            case 1 -> Optional.of(new StoryEntry(
                    "第一章 · 1-1 灰井出口",
                    "老井 · 观测站向导",
                    "人类在地下地穹躲避灰雾三千年，今天终于由你带队重返地表「落灰原」。高台上的【拓荒者07】靠蓝尘抽卡[Q]、合成[F]与施法控场/附魔；地面上的【阿锈】负责挥砍[左键/J]、穿透剑气[U/右键战场]、铁壁弹反[C]与极闪[Shift]。守住信标、击败第2/3波【裂甲母螨】精英并迎接战地词条三选一！",
                    "[点击 / Space / Enter 开战]  ·  随时按 [H] 或点右上【指南】查阅百科",
                    false
            ));
            case 2 -> Optional.of(new StoryEntry(
                    "第一章 · 1-2 玻璃化公路",
                    "零 · 地表拾荒者",
                    "先别急着把它们全烧成灰……它们在害怕，不是想杀人。灰纹超过 40 就能听见异兽的躁动——【白垩净化】降温冲向洁净黎明，【苔庭共生】增幅引向开门结局。本关会出现重甲【锈犬】与精英【熔核重锈犬】：先用高热/声波破盾制造「破！」，再让阿锈吃附魔重击收割！",
                    "[点击 / Space / Enter 继续推进]  ·  按 [H] 查看附魔武器变形图鉴",
                    false
            ));
            case 3 -> Optional.of(new StoryEntry(
                    "第一章 · 1-3 潮喉沙渊",
                    "老井 · 通讯频道",
                    "信号断断续续……沙渊霸主《潮喉》就在前方！它会释放扇形灰烬弹、需要跳跃躲避的贴地冲击波，以及二/三阶段落石红圈与深渊护盾。它蓄力喷吐时立即按【声波打断 [T]】（固定12秒冷却）制造眩晕破绽；阿锈复苏限2次，倒地耗尽可花35蓝尘按[G]紧急拉起！",
                    "[点击 / Space / Enter 迎战潮喉]  ·  按 [H] 查阅Boss应对清单",
                    false
            ));
            default -> Optional.empty();
        };
    }

    /**
     * 根据关卡编号与结局分支返回终幕结语。
     * 仅在 1-3 关（{@code levelId == 3}）且非失败结局时触发。
     *
     * @param levelId      关卡 ID
     * @param endingBranch 结算结局分支
     * @return 对应的终幕剧情记录
     */
    public static Optional<StoryEntry> forLevelOutro(int levelId, MatchResult.EndingBranch endingBranch) {
        if (levelId != 3 || endingBranch == null || endingBranch == MatchResult.EndingBranch.DEFEAT) {
            return Optional.empty();
        }
        String suffix = switch (endingBranch) {
            case PURIFY_DAWN -> "【结局：白垩黎明】高热与白垩净化了灰雾，人类将在洁净的日光下重建高墙。";
            case SYMBIOSIS_GATE -> "【结局：苔庭开门】孢子与菌丝低语着退开，你推开了共生文明的青翠之门。";
            default -> "【结局：归穹平衡】灰纹停在温和的刻度，地下与地表终于找到了共存的呼吸。";
        };
        return Optional.of(new StoryEntry(
                "第一章 · 终幕",
                "老井的最后留言",
                OUTRO_BASE_PREFIX + suffix,
                "[点击画面 / 按 Space 或 Enter 返回]",
                true
        ));
    }

    /**
     * 展示指定剧情条目；若传入 {@code null}，则清空当前内容并隐藏浮层。
     *
     * @param entry 待展示的剧情记录
     */
    public void show(StoryEntry entry) {
        if (entry == null) {
            dismiss();
            return;
        }
        this.currentEntry = entry;
        this.wrappedLines = wrapText(entry.body(), MAX_CHARS_PER_LINE);
        this.visible = true;
    }

    /**
     * 关闭并隐藏当前剧情文字框。
     */
    public void dismiss() {
        this.visible = false;
        this.currentEntry = null;
        this.wrappedLines = List.of();
    }

    /**
     * 返回当前剧情浮层是否可见。
     */
    public boolean isVisible() {
        return visible && currentEntry != null;
    }

    /**
     * 返回当前正在展示的剧情条目（不可见时返回 {@code null}）。
     */
    public StoryEntry getCurrentEntry() {
        return currentEntry;
    }

    /**
     * 在固定 1280×720 逻辑画布上绘制静态剧情文字框。
     * 若当前不可见或 {@code g} 为 {@code null}，立即返回。
     *
     * @param g JavaFX Canvas 绘图上下文
     */
    public void render(GraphicsContext g) {
        if (!isVisible() || g == null) {
            return;
        }

        final StoryEntry entry = this.currentEntry;
        final boolean gold = entry.endingStyle();
        final Color borderColor = gold ? BORDER_GOLD : BORDER_TEAL;
        final Color accentColor = gold ? ACCENT_GOLD : ACCENT_TEAL;
        final Color badgeBg = gold ? BADGE_BG_GOLD : BADGE_BG_TEAL;
        final Color innerTint = gold ? CARD_INNER_GLOW_GOLD : CARD_INNER_GLOW_TEAL;

        g.save();

        // 1. 全屏半透明暗色遮罩，聚焦视线
        g.setFill(SCRIM_BG);
        g.fillRect(0.0, 0.0, LOGICAL_WIDTH, LOGICAL_HEIGHT);

        // 2. 居中圆角剧情卡片底板与内外双层描边（无模糊特效，零开销）
        g.setFill(CARD_BG);
        g.fillRoundRect(CARD_X, CARD_Y, CARD_W, CARD_H, CARD_ARC, CARD_ARC);

        g.setFill(innerTint);
        g.fillRoundRect(CARD_X + 2.0, CARD_Y + 2.0, CARD_W - 4.0, 6.0, 6.0, 6.0);

        g.setStroke(borderColor);
        g.setLineWidth(gold ? 2.4 : 2.0);
        g.strokeRoundRect(CARD_X, CARD_Y, CARD_W, CARD_H, CARD_ARC, CARD_ARC);

        // 3. 顶部章节标签（左）与说话人徽标（右）
        double leftX = CARD_X + CARD_PADDING_X;
        double rightX = CARD_X + CARD_W - CARD_PADDING_X;

        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_CHAPTER);
        g.setFill(accentColor);
        String chapterTag = safeText(entry.chapterTag());
        g.fillText(chapterTag, leftX, CARD_Y + 34.0);

        String speaker = safeText(entry.speaker());
        if (!speaker.isEmpty()) {
            double badgeW = estimateTextWidth(speaker, 15.0) + 28.0;
            double badgeH = 26.0;
            double badgeX = leftX;
            double badgeY = CARD_Y + 46.0;

            g.setFill(badgeBg);
            g.fillRoundRect(badgeX, badgeY, badgeW, badgeH, 8.0, 8.0);
            g.setStroke(borderColor);
            g.setLineWidth(1.0);
            g.strokeRoundRect(badgeX, badgeY, badgeW, badgeH, 8.0, 8.0);

            g.setFont(FONT_SPEAKER);
            g.setFill(accentColor);
            g.fillText(speaker, badgeX + 14.0, badgeY + 18.5);
        }

        // 4. 自动折行的剧情正文
        g.setFont(FONT_BODY);
        g.setFill(TEXT_BODY);
        double textY = CARD_Y + 104.0;
        int maxLines = 6;
        int lineCount = Math.min(maxLines, wrappedLines.size());
        for (int i = 0; i < lineCount; i++) {
            g.fillText(wrappedLines.get(i), leftX, textY + i * BODY_LINE_HEIGHT);
        }

        // 5. 底部分割线与右下角操作提示
        double dividerY = CARD_Y + CARD_H - 42.0;
        g.setStroke(DIVIDER_COLOR);
        g.setLineWidth(1.0);
        g.strokeLine(leftX, dividerY, rightX, dividerY);

        g.setFont(FONT_HINT);
        g.setFill(gold ? ACCENT_GOLD : TEXT_HINT);
        g.setTextAlign(TextAlignment.RIGHT);
        g.fillText(safeText(entry.hint()), rightX, CARD_Y + CARD_H - 18.0);

        g.restore();
    }

    /**
     * 按视觉字宽进行中英混排自动折行：全角/中文字符计为 1.0，半角 ASCII 字符计为 0.55。
     */
    private static List<String> wrapText(String rawText, double maxUnitsPerLine) {
        String text = safeText(rawText);
        if (text.isEmpty()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        double width = 0.0;

        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\r') {
                continue;
            }
            if (ch == '\n') {
                lines.add(current.toString());
                current.setLength(0);
                width = 0.0;
                continue;
            }
            double charUnits = ch < 128 ? 0.55 : 1.0;
            if (width + charUnits > maxUnitsPerLine && current.length() > 0) {
                lines.add(current.toString());
                current.setLength(0);
                width = 0.0;
                // 避免行首出现无意义的普通空格
                if (ch == ' ') {
                    continue;
                }
            }
            current.append(ch);
            width += charUnits;
        }
        if (current.length() > 0) {
            lines.add(current.toString());
        }
        return List.copyOf(lines);
    }

    private static double estimateTextWidth(String text, double fontSizePx) {
        double units = 0.0;
        for (int i = 0; i < text.length(); i++) {
            units += text.charAt(i) < 128 ? 0.58 : 1.02;
        }
        return units * fontSizePx;
    }

    private static String safeText(String text) {
        return text == null ? "" : text;
    }
}
