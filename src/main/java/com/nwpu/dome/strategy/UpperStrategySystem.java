package com.nwpu.dome.strategy;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.ConfigRepository.CardDef;
import com.nwpu.dome.api.ConfigRepository.LevelDef;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameSystem;
import com.nwpu.dome.api.WorldView;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

/**
 * M2 上层策略主系统：把抽卡、合成、卡牌效果、灰纹/大招、自动信标与 HUD 串成一局。
 *
 * <p>资源所有权：本类持有 M2 的蓝尘、手牌、灰纹与共鸣状态；M1 应通过
 * {@code BattleWorld.bind*} 把本类的 {@code blueDust()/ashMark()/ultimatePoints()/
 * suppressorCount()/nextDrawCost()} 暴露给世界只读视图。这样 HUD 与回放哈希
 * 都能看到 M2 的真实资源变化。</p>
 */
public final class UpperStrategySystem implements GameSystem {

    private static final int INITIAL_BLUE_DUST_DEFAULT = 36;

    private static final Color PANEL_BG = Color.rgb(12, 20, 28, 0.88);
    private static final Color PANEL_BORDER = Color.rgb(94, 234, 212, 0.45);
    private static final Color SLOT_BG = Color.rgb(20, 31, 42, 0.95);
    private static final Color SLOT_BORDER = Color.rgb(155, 176, 193, 0.25);
    private static final Color TEXT_MAIN = Color.web("#EDF2F4");
    private static final Color TEXT_MUTED = Color.web("#9BB0C1");
    private static final Color TEXT_DANGER = Color.web("#ef6461");
    private static final Color TEXT_GOLD = Color.web("#ffd166");
    private static final Color HEAT = Color.web("#f2a65a");
    private static final Color SPORE = Color.web("#5eead4");
    private static final Color SONIC = Color.web("#7dd3fc");
    private static final Color GALE = Color.web("#ffd166");

    private static final Font FONT_SMALL = Font.font("Microsoft YaHei UI", 11);
    private static final Font FONT_CARD = Font.font("Microsoft YaHei UI", 11);
    private static final Font FONT_CARD_TITLE = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 12);
    private static final Font FONT_BADGE = Font.font("Consolas", FontWeight.BOLD, 11);

    private static final double PANEL_X = 330.0;
    private static final double PANEL_Y = 552.0;
    private static final double PANEL_WIDTH = 620.0;
    private static final double PANEL_HEIGHT = 158.0;
    private static final double CARD_Y = 584.0;
    private static final double CARD_WIDTH = 88.0;
    private static final double CARD_HEIGHT = 112.0;
    private static final double CARD_GAP = 10.0;
    private static final double CARD_START_X = 344.0;

    private final EventBus eventBus;
    private final ConfigRepository configRepository;
    private final int levelId;
    private final CardDeckManager deckManager;
    private final CardMergeEngine hand;
    private final AshMarkAndUltimateSystem ashSystem;
    private final CardEffectDispatcher effectDispatcher;
    private final UpperAutoTurret autoTurret;

    private int blueDust;
    private boolean upperAi;
    private boolean lowerAi;
    private boolean autoSortEnabled;
    private boolean enhancedPacingEnabled;
    private boolean enhancedCombatMode;
    private int breakChargeProgress;
    private int activeCastCardLevel;
    private String activeCastCardName = "";
    private int lastCastCardLevel = 1;
    private String lastCastCardName = "";
    private int totalCardsCast;
    private int totalMergeCount;
    private int totalUltimatesCast;
    private String statusMessage = "";
    private double statusRemainingSeconds;

    public UpperStrategySystem(EventBus eventBus, ConfigRepository config, Random random, int levelId) {
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus 不能为空");
        this.configRepository = Objects.requireNonNull(config, "config 不能为空");
        Objects.requireNonNull(random, "random 不能为空");
        this.levelId = levelId;

        this.deckManager = new CardDeckManager(config, random);
        this.hand = new CardMergeEngine(config);
        this.ashSystem = new AshMarkAndUltimateSystem(config, eventBus);
        this.effectDispatcher = new CardEffectDispatcher(eventBus, config);
        this.autoTurret = new UpperAutoTurret(eventBus, config);
        this.blueDust = initialBlueDust(config, levelId);

        eventBus.subscribe(GameEvent.EnemyKilled.class, this::onEnemyKilled);
        eventBus.subscribe(GameEvent.BreakStrikeTriggered.class, this::onBreakStrikeTriggered);
    }

    public UpperStrategySystem(EventBus eventBus, ConfigRepository config, long seed, int levelId) {
        this(eventBus, config, new Random(seed), levelId);
    }

    public UpperStrategySystem(EventBus eventBus, ConfigRepository config, Random random) {
        this(eventBus, config, random, 1);
    }

    public UpperStrategySystem(EventBus eventBus, ConfigRepository config, long seed) {
        this(eventBus, config, new Random(seed), 1);
    }

    private static int initialBlueDust(ConfigRepository config, int levelId) {
        if (config.loadLevels() == null) {
            return INITIAL_BLUE_DUST_DEFAULT;
        }
        for (LevelDef level : config.loadLevels()) {
            if (level != null && level.id() == levelId) {
                return Math.max(0, level.initialBlueDust());
            }
        }
        return INITIAL_BLUE_DUST_DEFAULT;
    }

    @Override
    public void handle(Command command, WorldView world) {
        if (command == null) {
            return;
        }
        switch (command) {
            case Command.DrawCard ignored -> drawCard();
            case Command.MergeCard merge -> mergeCard(merge.fromSlot(), merge.toSlot());
            case Command.SelectBranch branch -> selectBranch(branch.slotIndex(), branch.branchIndex());
            case Command.CastCard cast -> castCard(cast, world);
            case Command.CastUltimate ignored -> castUltimate();
            case Command.UseSuppressor ignored -> useSuppressor();
            case Command.ToggleAiAssist assist -> {
                this.upperAi = assist.upperAi();
                this.lowerAi = assist.lowerAi();
            }
            default -> {
                // 下层指令由 M3 处理，M2 忽略。
            }
        }
    }

    private void drawCard() {
        if (hand.isFull()) {
            showStatus("手牌已满，先合成或出牌");
            return;
        }
        int cost = deckManager.nextDrawCost();
        if (blueDust < cost) {
            showStatus("蓝尘不足，需要 " + cost);
            return;
        }
        CardDeckManager.DrawResult result = deckManager.draw();
        if (!hand.addCard(result.card())) {
            showStatus("手牌已满，先合成或出牌");
            return;
        }
        blueDust -= result.cost();
        if (autoSortEnabled) {
            hand.sortAndCompact();
        }
        showStatus(result.pityTriggered() ? "保底触发！" : "抽到 " + result.card().name());
    }

    private void mergeCard(int fromSlot, int toSlot) {
        CardMergeEngine.MergeResult result = hand.merge(fromSlot, toSlot);
        if (!result.merged()) {
            showStatus(result.message());
            return;
        }
        ashSystem.addUltimatePoints(1);
        totalMergeCount++;
        if (autoSortEnabled) {
            hand.sortAndCompact();
        }
        showStatus(result.awaitingBranchChoice()
                ? "合成成功，选择三级分支"
                : "合成成功：" + result.resultCard().name());
    }

    private void selectBranch(int slotIndex, int branchIndex) {
        CardMergeEngine.BranchResult result = hand.selectBranch(slotIndex, branchIndex);
        if (!result.selected()) {
            showStatus(result.message());
            return;
        }
        if (autoSortEnabled) {
            hand.sortAndCompact();
        }
        showStatus("分支确认：" + result.resultCard().name());
    }

    private void castCard(Command.CastCard cast, WorldView world) {
        if (cast.slotIndex() < 0) {
            // 预留负槽位（如 -101 弹反 / -102 电弧剑气）交由下层先锋处理并保持确定性回放
            return;
        }
        CardDef card = hand.removeCard(cast.slotIndex());
        if (card == null) {
            showStatus("该槽位没有可施放的牌");
            return;
        }
        boolean lowerActive = world != null && world.lower() != null && world.lower().active();
        this.activeCastCardLevel = card.level();
        this.activeCastCardName = card.name() != null ? card.name() : "";
        this.lastCastCardLevel = card.level();
        this.lastCastCardName = this.activeCastCardName;
        this.totalCardsCast++;
        try {
            effectDispatcher.dispatchCard(card, cast.targetX(), cast.targetY(),
                    cast.enchantLower(), lowerActive);
        } finally {
            this.activeCastCardLevel = 0;
            this.activeCastCardName = "";
        }
        ashSystem.addAshMark(card.ashMarkDelta(), card.faction());
        if (autoSortEnabled) {
            hand.sortAndCompact();
        }
        showStatus("施放 " + card.name());
    }

    private void castUltimate() {
        if (blueDust < ashSystem.ultimateDustCost()) {
            showStatus("蓝尘不足，大招需要 " + ashSystem.ultimateDustCost());
            return;
        }
        if (ashSystem.ultimatePoints() < ashSystem.ultimatePointsRequired()) {
            showStatus("共鸣点数不足，还需要合成 " + ashSystem.ultimatePointsRequired() + " 次");
            return;
        }
        if (!ashSystem.consumeUltimatePoints()) {
            showStatus("共鸣点数不足");
            return;
        }
        blueDust -= ashSystem.ultimateDustCost();
        totalUltimatesCast++;
        effectDispatcher.dispatchUltimate();
        showStatus("灰纹共鸣·全屏爆发");
    }

    private void useSuppressor() {
        if (!ashSystem.useSuppressor()) {
            showStatus("抑制剂已用完");
            return;
        }
        showStatus("使用抑制剂，灰纹下降");
    }

    @Override
    public void update(double dt, WorldView world) {
        autoTurret.update(dt, world);
        if (statusRemainingSeconds > 0.0) {
            statusRemainingSeconds = Math.max(0.0, statusRemainingSeconds - Math.max(0.0, dt));
            if (statusRemainingSeconds <= 0.0) {
                statusMessage = "";
            }
        }
    }

    private void showStatus(String message) {
        this.statusMessage = message == null ? "" : message;
        this.statusRemainingSeconds = 1.6;
    }

    private void onEnemyKilled(GameEvent.EnemyKilled event) {
        int reward = Math.max(0, event.blueDustReward()) + (event.byMelee() ? 2 : 0);
        blueDust += reward;
    }

    private void onBreakStrikeTriggered(GameEvent.BreakStrikeTriggered event) {
        if (!enhancedPacingEnabled || event == null) {
            return;
        }
        breakChargeProgress++;
        if (breakChargeProgress >= 2) {
            breakChargeProgress = 0;
            ashSystem.addUltimatePoints(1);
            blueDust += 6;
            showStatus("破绽共振！共鸣 +1 · 蓝尘 +6");
        }
    }

    /** 开启/关闭手牌自动排序归类（可合成同名同级紧邻排列）。 */
    public void setAutoSortEnabled(boolean enabled) {
        this.autoSortEnabled = enabled;
        if (enabled) {
            hand.sortAndCompact();
        }
    }

    public boolean isAutoSortEnabled() {
        return autoSortEnabled;
    }

    /** 开启/关闭进阶实战大招节奏（3 点 + 20 蓝尘，且每 2 次破绽重击 +1 共鸣点 +6 蓝尘）。 */
    public void setEnhancedPacingEnabled(boolean enabled) {
        this.enhancedPacingEnabled = enabled;
        this.breakChargeProgress = 0;
        if (enabled) {
            ashSystem.setUltimateRequirements(3, 20);
        }
    }

    public boolean isEnhancedPacingEnabled() {
        return enhancedPacingEnabled;
    }

    /** 开启/关闭 v0.6 实战三阶数值质变开关（默认 false 保持旧单测兼容，EngineBattleStarter 实战置 true）。 */
    public void setEnhancedCombatMode(boolean enabled) {
        this.enhancedCombatMode = enabled;
        this.effectDispatcher.setEnhancedCombatMode(enabled);
    }

    public boolean isEnhancedCombatMode() {
        return enhancedCombatMode;
    }

    /** 仅在同步派发当前手牌 {@code AreaEffectRequest} 的调用栈内返回非零等级（1/2/3），外部调用返回 0 防止串台。 */
    public int getActiveCastCardLevel() {
        return activeCastCardLevel;
    }

    public String getActiveCastCardName() {
        return activeCastCardName;
    }

    public int getLastCastCardLevel() {
        return lastCastCardLevel;
    }

    public String getLastCastCardName() {
        return lastCastCardName;
    }

    /** 查询指定手牌在当前模式下的真实有效半径（与瞄准圈 100% 同步）。 */
    public double resolveEffectiveRadius(CardView card) {
        if (card == null) {
            return 150.0;
        }
        return CardEffectDispatcher.resolveEffectiveRadius(card.element(), card.level(), enhancedCombatMode);
    }

    /**
     * 开局免费发放指定数量的 1 级基础起手牌（不消耗蓝尘、不涨价），确保玩家进图第 1 秒就能开打。
     */
    public int grantStarterCards(int count) {
        int granted = 0;
        for (int i = 0; i < count; i++) {
            if (hand.isFull()) {
                break;
            }
            CardDef starter = deckManager.drawFreeStarterCard();
            if (hand.addCard(starter)) {
                granted++;
            } else {
                break;
            }
        }
        if (granted > 0 && autoSortEnabled) {
            hand.sortAndCompact();
        }
        return granted;
    }

    /**
     * 演练场专属手牌与蓝尘兜底（仅在 0-0 新手教学 Step 4/5/6 按需调用，绝不干预正常实战牌局）：
     * 保证蓝尘 >= 60、手牌至少 2 张 1 级牌；当 {@code guaranteeMergePair == true} 时，
     * 额外确保手牌存在至少 1 对同名同级（&lt;3）可合成牌，彻底杜绝打光牌导致的教学卡死。
     */
    public void ensureTutorialCards(boolean guaranteeMergePair) {
        if (blueDust < 60) {
            blueDust = 60;
        }
        CardDef heatL1 = findCardDefById(101);
        CardDef controlL1 = findCardDefById(102);
        if (controlL1 == null) {
            controlL1 = findCardDefById(103);
        }
        if (heatL1 == null) {
            heatL1 = deckManager.drawFreeStarterCard();
        }
        if (controlL1 == null) {
            controlL1 = deckManager.drawFreeStarterCard();
        }

        if (guaranteeMergePair) {
            if (!hasAnyMergeablePair()) {
                CardDef target = findFirstLevel1CardInHand();
                if (target == null) {
                    target = heatL1;
                }
                int needed = countMatchingCardsInHand(target.id()) >= 1 ? 1 : 2;
                for (int i = 0; i < needed; i++) {
                    if (hand.isFull()) {
                        freeLastNonMatchingSlot(target.id());
                    }
                    hand.addCard(target);
                }
            }
        } else {
            int l1Count = countLevel1CardsInHand();
            if (l1Count < 2) {
                boolean hasControl = hasControlCardInHand();
                if (!hasControl && !hand.isFull()) {
                    hand.addCard(controlL1);
                    l1Count++;
                }
                while (l1Count < 2 && !hand.isFull()) {
                    hand.addCard(l1Count == 0 ? controlL1 : heatL1);
                    l1Count++;
                }
            }
        }
        if (autoSortEnabled) {
            hand.sortAndCompact();
        }
    }

    /**
     * 演练场 Step 6 专属补给：补满共鸣点（3/3）、蓝尘 >= {@code minBlueDust}，并保证至少 1 张控场牌在手。
     */
    public void ensureTutorialUltimateReady(int minBlueDust) {
        int dustTarget = Math.max(Math.max(0, minBlueDust), ashSystem.ultimateDustCost());
        if (blueDust < dustTarget) {
            blueDust = dustTarget;
        }
        int missingPts = ashSystem.ultimatePointsRequired() - ashSystem.ultimatePoints();
        if (missingPts > 0) {
            ashSystem.addUltimatePoints(missingPts);
        }
        if (!hasControlCardInHand()) {
            CardDef control = findCardDefById(102);
            if (control == null) {
                control = findCardDefById(103);
            }
            if (control == null) {
                control = deckManager.drawFreeStarterCard();
            }
            if (hand.isFull()) {
                freeLastNonMatchingSlot(-1);
            }
            hand.addCard(control);
            if (autoSortEnabled) {
                hand.sortAndCompact();
            }
        }
    }

    public int getTotalCardsCast() {
        return totalCardsCast;
    }

    public int getTotalMergeCount() {
        return totalMergeCount;
    }

    public int getTotalUltimatesCast() {
        return totalUltimatesCast;
    }

    private CardDef findCardDefById(int cardId) {
        if (configRepository.loadCards() == null) {
            return null;
        }
        for (CardDef def : configRepository.loadCards()) {
            if (def != null && def.id() == cardId) {
                return def;
            }
        }
        return null;
    }

    private boolean hasAnyMergeablePair() {
        List<CardView> snap = hand.snapshot();
        for (int i = 0; i < snap.size(); i++) {
            CardView a = snap.get(i);
            if (a.awaitingBranchChoice() || a.level() >= 3) {
                continue;
            }
            for (int j = i + 1; j < snap.size(); j++) {
                CardView b = snap.get(j);
                if (!b.awaitingBranchChoice() && b.level() == a.level() && b.cardDefId() == a.cardDefId()) {
                    return true;
                }
            }
        }
        return false;
    }

    private CardDef findFirstLevel1CardInHand() {
        for (int s = 0; s < hand.maxHandSize(); s++) {
            CardDef c = hand.getCard(s);
            if (c != null && c.level() == 1) {
                return c;
            }
        }
        return null;
    }

    private int countMatchingCardsInHand(int cardId) {
        int n = 0;
        for (int s = 0; s < hand.maxHandSize(); s++) {
            CardDef c = hand.getCard(s);
            if (c != null && c.id() == cardId) {
                n++;
            }
        }
        return n;
    }

    private int countLevel1CardsInHand() {
        int n = 0;
        for (int s = 0; s < hand.maxHandSize(); s++) {
            CardDef c = hand.getCard(s);
            if (c != null && c.level() == 1) {
                n++;
            }
        }
        return n;
    }

    private boolean hasControlCardInHand() {
        for (int s = 0; s < hand.maxHandSize(); s++) {
            CardDef c = hand.getCard(s);
            if (c != null && (c.element() == Element.SPORE_SLOW || c.element() == Element.SONIC_STUN)) {
                return true;
            }
        }
        return false;
    }

    private void freeLastNonMatchingSlot(int keepCardId) {
        for (int s = hand.maxHandSize() - 1; s >= 0; s--) {
            CardDef c = hand.getCard(s);
            if (c != null && c.id() != keepCardId && hand.removeCard(s) != null) {
                return;
            }
        }
        for (int s = hand.maxHandSize() - 1; s >= 0; s--) {
            if (hand.removeCard(s) != null) {
                return;
            }
        }
    }

    /** 发放额外蓝尘奖励（如极闪、弹反或波间词条补给）。 */
    public void grantBonusBlueDust(int amount) {
        if (amount > 0) {
            this.blueDust += amount;
        }
    }

    /** 发放额外共鸣大招点数。 */
    public void grantUltimatePoints(int delta) {
        if (delta > 0) {
            ashSystem.addUltimatePoints(delta);
        }
    }

    /** 尝试消耗指定数量蓝尘（如紧急复苏阿锈消耗 35 蓝尘）。 */
    public boolean spendBlueDust(int amount) {
        if (amount <= 0) {
            return true;
        }
        if (blueDust < amount) {
            return false;
        }
        blueDust -= amount;
        return true;
    }

    public int ultimatePointsRequired() {
        return ashSystem.ultimatePointsRequired();
    }

    public int ultimateDustCost() {
        return ashSystem.ultimateDustCost();
    }

    public List<CardView> snapshotHandCards() {
        return hand.snapshot();
    }

    public int blueDust() {
        return blueDust;
    }

    public int nextDrawCost() {
        return deckManager.nextDrawCost();
    }

    public int ashMark() {
        return ashSystem.ashMark();
    }

    public int ultimatePoints() {
        return ashSystem.ultimatePoints();
    }

    public int suppressorCount() {
        return ashSystem.suppressorCount();
    }

    public boolean isUpperAi() {
        return upperAi;
    }

    public boolean isLowerAi() {
        return lowerAi;
    }

    public int handSize() {
        return hand.size();
    }

    public List<CardDef> branchOptions(int slotIndex) {
        return hand.branchOptions(slotIndex);
    }

    @Override
    public void render(GraphicsContext g, WorldView world) {
        if (g == null || world == null) {
            return;
        }

        g.save();
        g.setFill(PANEL_BG);
        g.fillRoundRect(PANEL_X, PANEL_Y, PANEL_WIDTH, PANEL_HEIGHT, 12.0, 12.0);
        g.setStroke(PANEL_BORDER);
        g.strokeRoundRect(PANEL_X, PANEL_Y, PANEL_WIDTH, PANEL_HEIGHT, 12.0, 12.0);

        String hint = statusMessage.isBlank()
                ? "Q 抽卡   E 抑制剂   R 共鸣   1-6 快捷出牌   右键拖牌"
                : statusMessage;
        g.setFill(statusMessage.isBlank() ? TEXT_MUTED : TEXT_GOLD);
        g.setFont(FONT_SMALL);
        g.fillText(hint, PANEL_X + 14.0, PANEL_Y + 22.0);
        g.setFill(TEXT_MUTED);
        g.fillText(String.format("共鸣 %d/%d   蓝尘 %d   下一抽 %d",
                        ashSystem.ultimatePoints(),
                        ashSystem.ultimatePointsRequired(),
                        blueDust,
                        deckManager.nextDrawCost()),
                PANEL_X + PANEL_WIDTH - 230.0, PANEL_Y + 22.0);

        Map<Integer, CardView> handBySlot = new HashMap<>();
        for (CardView cardView : world.handCards()) {
            handBySlot.put(cardView.slotIndex(), cardView);
        }
        for (int slot = 0; slot < hand.maxHandSize(); slot++) {
            double x = CARD_START_X + slot * (CARD_WIDTH + CARD_GAP);
            g.setFill(SLOT_BG);
            g.fillRoundRect(x, CARD_Y, CARD_WIDTH, CARD_HEIGHT, 9.0, 9.0);
            g.setStroke(SLOT_BORDER);
            g.strokeRoundRect(x, CARD_Y, CARD_WIDTH, CARD_HEIGHT, 9.0, 9.0);

            CardView card = handBySlot.get(slot);
            if (card != null) {
                drawCard(g, x, CARD_Y, card);
            } else {
                g.setFill(Color.rgb(155, 176, 193, 0.35));
                g.setFont(FONT_SMALL);
                g.fillText(String.valueOf(slot + 1), x + 8.0, CARD_Y + 16.0);
            }
        }

        CardView pending = handBySlot.values().stream()
                .filter(CardView::awaitingBranchChoice)
                .findFirst()
                .orElse(null);
        if (pending != null) {
            drawBranchHint(g, pending);
        }
        g.restore();
    }

    private void drawCard(GraphicsContext g, double x, double y, CardView card) {
        Color accent = elementColor(card.element());
        g.setStroke(accent);
        g.setLineWidth(card.rarity() >= 2 ? 2.0 : 1.2);
        g.strokeRoundRect(x + 1.0, y + 1.0, CARD_WIDTH - 2.0, CARD_HEIGHT - 2.0, 9.0, 9.0);
        g.setLineWidth(1.0);

        g.setFill(accent);
        g.setFont(FONT_BADGE);
        g.fillText("L" + card.level(), x + 8.0, y + 16.0);
        g.setFill(TEXT_MUTED);
        g.fillText(String.valueOf(card.slotIndex() + 1), x + CARD_WIDTH - 16.0, y + 16.0);

        g.setFill(TEXT_MAIN);
        g.setFont(FONT_CARD_TITLE);
        g.fillText(shortName(card.name()), x + 8.0, y + 42.0);
        g.setFont(FONT_CARD);
        g.setFill(accent);
        g.fillText(card.element().name().substring(0, Math.min(4, card.element().name().length())),
                x + 8.0, y + 61.0);

        if (card.awaitingBranchChoice()) {
            g.setFill(TEXT_DANGER);
            g.setFont(FONT_CARD_TITLE);
            g.fillText("选择分支", x + 8.0, y + CARD_HEIGHT - 16.0);
        } else {
            g.setFill(TEXT_MUTED);
            g.setFont(FONT_SMALL);
            g.fillText(card.faction() == EcologyFaction.CHALK_PURIFY
                    ? "白垩" : card.faction() == EcologyFaction.MOSS_SYMBIOSIS
                    ? "苔庭" : "中立", x + 8.0, y + CARD_HEIGHT - 16.0);
        }
    }

    private void drawBranchHint(GraphicsContext g, CardView pending) {
        List<CardDef> options = hand.branchOptions(pending.slotIndex());
        double x = 380.0;
        double y = 280.0;
        double width = 520.0;
        double height = 190.0;
        g.setFill(Color.rgb(9, 16, 22, 0.96));
        g.fillRoundRect(x, y, width, height, 14.0, 14.0);
        g.setStroke(PANEL_BORDER);
        g.strokeRoundRect(x, y, width, height, 14.0, 14.0);
        g.setFill(TEXT_GOLD);
        g.setFont(FONT_CARD_TITLE);
        g.fillText("三级分支选择", x + 18.0, y + 30.0);
        g.setFill(TEXT_MUTED);
        g.setFont(FONT_SMALL);
        g.fillText("等待 SelectBranch 指令", x + 18.0, y + 52.0);
        for (int i = 0; i < options.size(); i++) {
            CardDef option = options.get(i);
            g.setFill(i == 0 ? HEAT : SPORE);
            g.setFont(FONT_CARD_TITLE);
            g.fillText("选项 " + (i + 1) + "：" + option.name(), x + 18.0, y + 86.0 + i * 26.0);
        }
    }

    private static String shortName(String name) {
        if (name == null) {
            return "";
        }
        return name.length() <= 5 ? name : name.substring(0, 5) + "…";
    }

    private static Color elementColor(Element element) {
        return switch (element) {
            case PURIFY_HEAT -> HEAT;
            case SPORE_SLOW -> SPORE;
            case SONIC_STUN -> SONIC;
            case GALE_KNOCKBACK -> GALE;
        };
    }
}
