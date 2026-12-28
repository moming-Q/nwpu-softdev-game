package com.nwpu.dome.engine;

import com.nwpu.dome.api.MatchResult;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.BlendMode;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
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

    /** 魂系无框进关横幅总时长（1.8 秒自动淡入淡出，零弹窗拦截开局操作）。 */
    public static final double BANNER_DURATION_SECONDS = 1.8;
    private static final Font FONT_SOULS_TITLE = Font.font("STSong", FontWeight.BOLD, 44);
    private static final Font FONT_SOULS_SUB = Font.font("STSong", FontWeight.BOLD, 17);
    private static final Color SOULS_TITLE_BONE = Color.web("#F2ECE0");
    private static final Color SOULS_SUB_GOLD = Color.web("#D6B575");
    private static final Color SOULS_TEXT_STROKE = Color.rgb(6, 9, 12, 0.94);
    private static final LinearGradient SOULS_BAND_MIST = new LinearGradient(
            0.0, 0.0, 1.0, 0.0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(6, 9, 13, 0.0)),
            new Stop(0.18, Color.rgb(6, 9, 13, 0.68)),
            new Stop(0.50, Color.rgb(6, 9, 13, 0.84)),
            new Stop(0.82, Color.rgb(6, 9, 13, 0.68)),
            new Stop(1.0, Color.rgb(6, 9, 13, 0.0))
    );
    private static final LinearGradient SOULS_GOLD_RULE = new LinearGradient(
            0.0, 0.0, 1.0, 0.0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(200, 169, 110, 0.0)),
            new Stop(0.25, Color.rgb(200, 169, 110, 0.68)),
            new Stop(0.50, Color.rgb(236, 206, 146, 0.96)),
            new Stop(0.75, Color.rgb(200, 169, 110, 0.68)),
            new Stop(1.0, Color.rgb(200, 169, 110, 0.0))
    );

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

    // 魂系无框进关横幅状态（绝不拦截开局操作，1.8s 自动淡入淡出）
    private boolean bannerActive = false;
    private String bannerTitle = "";
    private String bannerSubtitle = "";
    private double bannerElapsed = 0.0;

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
                    "人类在地下地穹躲避灰雾三千年，今天终于由你带队重返地表「落灰原」。右手鼠标控高台【拓荒者07】：抽卡[Q]、合成[F]、左键放牌/右键附魔阿锈；左手键盘控地面【阿锈】：挥砍[Space/J]、穿透剑气[E/U]、铁壁弹反[C]与极闪[Shift]。守住信标，迎战【裂甲母螨】精英并选取战地词条！",
                    "[点击 / Space / Enter 开战]  ·  按 [H] 随时查看完整键位与卡牌指南（建议切英文输入法） · [W/↑] 跳跃 · [Space] 按住连斩",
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
        this.bannerActive = false;
        this.currentEntry = entry;
        this.wrappedLines = wrapText(entry.body(), MAX_CHARS_PER_LINE);
        this.visible = true;
    }

    /**
     * 触发 1.8 秒魂系无框大字关卡标题横幅（不拦截开局任何操作，零弹窗打断节奏）。
     */
    public void showLevelIntroBanner(int levelId) {
        switch (levelId) {
            case 1 -> showBanner("第 一 章  ·  灰 井 出 口", "按 [H] 随时查看完整键位与卡牌指南（建议切英文输入法） · [W/↑] 跳跃 · [Space] 按住连斩");
            case 2 -> showBanner("第 一 章  ·  玻 璃 化 公 路", "「先 别 急 着 把 它 们 全 烧 成 灰 …… 它 们 在 害 怕」");
            case 3 -> showBanner("第 一 章  ·  潮 喉 沙 渊", "沙 渊 霸 主 苏 醒  ·  蓄 力 喷 吐 时 按 [T] 声 波 打 断");
            default -> showBanner("第 一 章  ·  落 灰 原 远 征", "信 标 链 路 已 建 立  ·  守 护 地 穹 前 哨");
        }
    }

    /** 显示自定义魂系无框大字标题横幅（自动淡入淡出 1.8s，不阻塞战斗）。 */
    public void showBanner(String title, String subtitle) {
        if (title == null || title.isBlank()) {
            this.bannerActive = false;
            return;
        }
        this.bannerTitle = title;
        this.bannerSubtitle = subtitle == null ? "" : subtitle;
        this.bannerElapsed = 0.0;
        this.bannerActive = true;
    }

    /** 推进魂系进关横幅淡入淡出计时器（每帧调用）。 */
    public void update(double dt) {
        if (!bannerActive || dt <= 0.0) {
            return;
        }
        bannerElapsed += Math.min(dt, 0.10);
        if (bannerElapsed >= BANNER_DURATION_SECONDS) {
            bannerActive = false;
            bannerElapsed = 0.0;
        }
    }

    /** 当前魂系无框进关横幅是否正在淡入淡出显示。 */
    public boolean isBannerActive() {
        return bannerActive;
    }

    /** 返回当前魂系横幅主标题（未激活时返回空串）。 */
    public String getBannerTitle() {
        return bannerActive ? bannerTitle : "";
    }

    /**
     * 关闭并隐藏当前剧情文字框。
     */
    public void dismiss() {
        this.visible = false;
        this.currentEntry = null;
        this.wrappedLines = List.of();
        this.bannerActive = false;
    }

    /**
     * 返回当前剧情浮层是否可见（仅模态剧情框返回 {@code true}，魂系无框进关横幅不阻塞操作）。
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
     * 在固定 1280×720 逻辑画布上绘制静态剧情文字框或魂系无框进关大字横幅。
     * 若均不可见或 {@code g} 为 {@code null}，立即返回。
     *
     * @param g JavaFX Canvas 绘图上下文
     */
    public void render(GraphicsContext g) {
        if (g == null) {
            return;
        }
        if (!isVisible()) {
            if (bannerActive) {
                renderSoulsIntroBanner(g);
            }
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

    private void renderSoulsIntroBanner(GraphicsContext g) {
        double p = Math.max(0.0, Math.min(1.0, bannerElapsed / BANNER_DURATION_SECONDS));
        double alpha;
        if (p < 0.18) {
            alpha = p / 0.18;
        } else if (p > 0.72) {
            alpha = Math.max(0.0, (1.0 - p) / 0.28);
        } else {
            alpha = 1.0;
        }
        double driftY = (1.0 - Math.min(1.0, p / 0.22)) * 8.0;
        double centerX = LOGICAL_WIDTH * 0.5;
        double bandY = 186.0 + driftY;

        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        g.setGlobalAlpha(alpha);

        // 无框魂系淡雾底带（两端渐透明，零硬框、零阻塞）
        g.setFill(SOULS_BAND_MIST);
        g.fillRect(140.0, bandY, LOGICAL_WIDTH - 280.0, 108.0);

        // 上下两道鎏金细丝分隔线
        g.setFill(SOULS_GOLD_RULE);
        g.fillRect(240.0, bandY + 10.0, LOGICAL_WIDTH - 480.0, 1.6);
        g.fillRect(280.0, bandY + 96.0, LOGICAL_WIDTH - 560.0, 1.2);

        // 衬线大字主标题
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_SOULS_TITLE);
        g.setStroke(SOULS_TEXT_STROKE);
        g.setLineWidth(5.0);
        g.strokeText(bannerTitle, centerX, bandY + 60.0);
        g.setFill(SOULS_TITLE_BONE);
        g.fillText(bannerTitle, centerX, bandY + 60.0);

        // 暗金副标
        if (!bannerSubtitle.isBlank()) {
            g.setFont(FONT_SOULS_SUB);
            g.setStroke(SOULS_TEXT_STROKE);
            g.setLineWidth(3.0);
            g.strokeText(bannerSubtitle, centerX, bandY + 86.0);
            g.setFill(SOULS_SUB_GOLD);
            g.fillText(bannerSubtitle, centerX, bandY + 86.0);
        }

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
