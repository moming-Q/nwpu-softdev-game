package com.nwpu.dome.engine;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.PlayerView;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.Objects;
import java.util.Optional;

/**
 * 《地穹之上》统一实体贴图与高辨识度 2D 分层剪影渲染器（M1 视听渲染管线）。
 * <p>
 * <b>职责</b>：统一绘制前哨信标塔、上层指挥拓荒者 07、下层近战先锋（含四元素附魔光刃与倒地态）
 * 以及落灰原 4 种常规怪与 Boss《潮喉》的贴图/矢量剪影、受击闪白帧、血条、护盾条与控场标识。
 * </p>
 * <p>
 * <b>设计原因</b>：
 * 1. 遵循“资源可热替换”原则：若 {@link AssetManager} 已载入对应 PNG 贴图则优先绘制贴图，
 *    受击时直接绘制预生成的 {@code getHitFlashImage} 纯白剪影帧；缺图时回退到轮廓差异极大、
 *    带单一荧光弱点的 2D 分层剪影，确保玩家在高速混战中一眼区分敌人职能；
 * 2. 渲染热路径严禁调用 {@code GraphicsContext.setEffect(...)}，所有 {@link Color}、{@link Font}
 *    与复用多边形缓冲数组均为预分配字段，实现零每帧 GC 分配（JavaFX 渲染仅在 FX 线程串行调用）。
 * </p>
 * <p>
 * <b>答辩怎么讲</b>：这是“可读性优先 + 零特效开销”的角色渲染层。一方面 5 种怪分别采用
 * 扁圆带刺（灰螨）、展翅浮空（闪蛾）、疾驰背囊（孢鼠）、厚甲四足（锈犬）、裂颚巨兽（潮喉）的差异化剪影；
 * 另一方面所有受击闪白均走预烘焙贴图/纯白剪影，彻底避开 JavaFX {@code setEffect} 的性能陷阱。
 * </p>
 */
public final class SpriteRenderer {

    // 通用预缓存颜色与字体（零每帧分配）
    private static final Color FLASH_WHITE = Color.WHITE;
    private static final Color SHADOW_COLOR = Color.rgb(4, 8, 12, 0.36);

    private static final Color BAR_BG = Color.rgb(10, 15, 22, 0.80);
    private static final Color BAR_BORDER = Color.rgb(210, 228, 236, 0.28);
    private static final Color HP_PLAYER = Color.web("#2ee59d");
    private static final Color HP_ENEMY = Color.web("#f25c54");
    private static final Color HP_BOSS = Color.web("#ff4d6d");
    private static final Color SHIELD_CYAN = Color.web("#66e3ff");
    private static final Color INVINCIBLE_GOLD = Color.web("#ffd166");

    private static final Color STATUS_STUN = Color.web("#ffe066");
    private static final Color STATUS_SLOW = Color.web("#4ade80");
    private static final Color DOWNED_RED = Color.web("#ff6b6b");

    // 建筑与友方配色
    private static final Color BEACON_BODY = Color.web("#253746");
    private static final Color BEACON_TRIM = Color.web("#557084");
    private static final Color BEACON_CORE = Color.web("#5eead4");
    private static final Color BEACON_HP_ARC = Color.web("#f2a65a");

    private static final Color CAPTAIN_COAT = Color.web("#1c2d3c");
    private static final Color CAPTAIN_SHOULDER = Color.web("#355068");
    private static final Color CAPTAIN_VISOR = Color.web("#5eead4");
    private static final Color TABLET_BODY = Color.web("#0f1a24");
    private static final Color TABLET_GLOW = Color.web("#38bdf8");

    private static final Color VANGUARD_ARMOR = Color.web("#2a3f52");
    private static final Color VANGUARD_CLOAK = Color.web("#e76f51");
    private static final Color VANGUARD_VISOR = Color.web("#7ef9ff");
    private static final Color BLADE_DEFAULT = Color.web("#cde8f4");
    private static final Color ENCHANT_HEAT = Color.web("#ff9f43");
    private static final Color ENCHANT_SPORE = Color.web("#2ee59d");
    private static final Color ENCHANT_SONIC = Color.web("#38bdf8");
    private static final Color ENCHANT_GALE = Color.web("#e0fbff");

    // 落灰原 4 怪 + Boss 潮喉配色（低饱和剪影底色 + 单一高对比荧光弱点）
    private static final Color MITE_BODY = Color.web("#2b262a");
    private static final Color MITE_STROKE = Color.web("#6b5c66");
    private static final Color MITE_EYE = Color.web("#ff9f43");

    private static final Color MOTH_WING = Color.web("#3d4f63", 0.82);
    private static final Color MOTH_BODY = Color.web("#1d2633");
    private static final Color MOTH_EYE = Color.web("#66f2ff");

    private static final Color RAT_BODY = Color.web("#262f26");
    private static final Color RAT_SPORE = Color.web("#6ef06e");
    private static final Color RAT_EYE = Color.web("#d8ff66");

    private static final Color HOUND_BODY = Color.web("#2c2320");
    private static final Color HOUND_ARMOR = Color.web("#7c4f3d");
    private static final Color HOUND_CORE = Color.web("#ff7b3a");

    private static final Color BOSS_BODY = Color.web("#1e1620");
    private static final Color BOSS_JAW = Color.web("#4c2838");
    private static final Color BOSS_EDGE = Color.web("#8f4654");
    private static final Color BOSS_CORE_P1 = Color.web("#ffb347");
    private static final Color BOSS_CORE_P2 = Color.web("#ff4d4d");
    private static final Color BOSS_CORE_P3 = Color.web("#e0aaff");

    private static final Font TINY_FONT = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 11);
    private static final Font BOSS_FONT = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 13);

    // 复用顶点数组（仅 FX 渲染线程访问，零每帧堆分配）
    private final double[] polyX = new double[8];
    private final double[] polyY = new double[8];

    private final AssetManager assetManager;

    public SpriteRenderer(AssetManager assetManager) {
        this.assetManager = Objects.requireNonNull(assetManager, "assetManager 不能为空");
    }

    /**
     * 将数据库怪物定义 ID 映射为逻辑贴图键名。
     * 1-&gt;灰螨, 2-&gt;闪蛾, 3-&gt;孢鼠, 4-&gt;锈犬, 5-&gt;潮喉，其余默认灰螨。
     */
    public static String resolveEnemyAssetKey(int enemyDefId) {
        return switch (enemyDefId) {
            case 1 -> AssetKeys.ENEMY_ASH_MITE;
            case 2 -> AssetKeys.ENEMY_FLASH_MOTH;
            case 3 -> AssetKeys.ENEMY_SPORE_RAT;
            case 4 -> AssetKeys.ENEMY_RUST_HOUND;
            case 5 -> AssetKeys.BOSS_TIDE_THROAT;
            default -> AssetKeys.ENEMY_ASH_MITE;
        };
    }

    /**
     * 渲染前哨信标塔（坐标 {@code (x, y)} 为塔体底座中心）。
     */
    public void renderBeaconTower(GraphicsContext g, double x, double y,
                                  int hp, int maxHp, boolean invincible, double timeSec) {
        double ratio = safeRatio(hp, maxHp);
        double pulse = 0.55 + 0.45 * Math.sin(timeSec * 3.8);

        g.save();
        // 无敌态金色护盾环
        if (invincible) {
            g.setStroke(INVINCIBLE_GOLD);
            g.setLineWidth(3.0);
            double ringR = 50.0 + pulse * 4.0;
            g.setGlobalAlpha(0.45 + 0.35 * pulse);
            g.strokeOval(x - ringR, y - 42.0 - ringR, ringR * 2.0, ringR * 2.0);
            double startDeg = (timeSec * 85.0) % 360.0;
            g.setGlobalAlpha(0.92);
            g.strokeArc(x - ringR + 4.0, y - 42.0 - ringR + 4.0,
                    (ringR - 4.0) * 2.0, (ringR - 4.0) * 2.0, startDeg, 95.0, ArcType.OPEN);
            g.strokeArc(x - ringR + 4.0, y - 42.0 - ringR + 4.0,
                    (ringR - 4.0) * 2.0, (ringR - 4.0) * 2.0, startDeg + 180.0, 95.0, ArcType.OPEN);
            g.setGlobalAlpha(1.0);
        }

        Optional<Image> spriteOpt = assetManager.getImage(AssetKeys.PROP_BEACON_TOWER);
        if (spriteOpt.isPresent()) {
            Image img = spriteOpt.get();
            g.drawImage(img, x - 34.0, y - 88.0, 68.0, 88.0);
        } else {
            // 塔座与主体斜切塔身
            g.setFill(SHADOW_COLOR);
            g.fillOval(x - 32.0, y - 6.0, 64.0, 12.0);

            polyX[0] = x - 26.0;
            polyY[0] = y;
            polyX[1] = x - 16.0;
            polyY[1] = y - 66.0;
            polyX[2] = x;
            polyY[2] = y - 82.0;
            polyX[3] = x + 16.0;
            polyY[3] = y - 66.0;
            polyX[4] = x + 26.0;
            polyY[4] = y;
            g.setFill(BEACON_BODY);
            g.fillPolygon(polyX, polyY, 5);
            g.setStroke(BEACON_TRIM);
            g.setLineWidth(2.0);
            g.strokePolygon(polyX, polyY, 5);

            // 侧翼支撑片
            g.setFill(BEACON_TRIM);
            g.fillRect(x - 28.0, y - 22.0, 10.0, 18.0);
            g.fillRect(x + 18.0, y - 22.0, 10.0, 18.0);

            // 脉动结晶核心（无 setEffect，采用内外双层模拟辉光）
            double coreR = 9.0 + pulse * 3.0;
            g.setFill(BEACON_CORE);
            g.setGlobalAlpha(0.28 + 0.25 * pulse);
            g.fillOval(x - coreR * 1.65, y - 48.0 - coreR * 1.65, coreR * 3.3, coreR * 3.3);
            g.setGlobalAlpha(1.0);
            g.fillOval(x - coreR, y - 48.0 - coreR, coreR * 2.0, coreR * 2.0);
            g.setFill(FLASH_WHITE);
            g.fillOval(x - 3.5, y - 51.5, 7.0, 7.0);
        }

        // 底部血量弧（直观反馈前哨信标耐久）
        double arcW = 68.0;
        double arcH = 22.0;
        g.setStroke(BAR_BG);
        g.setLineWidth(5.5);
        g.strokeArc(x - arcW * 0.5, y - 8.0, arcW, arcH, 195.0, 150.0, ArcType.OPEN);
        g.setStroke(invincible ? INVINCIBLE_GOLD : BEACON_HP_ARC);
        g.setLineWidth(3.5);
        g.strokeArc(x - arcW * 0.5, y - 8.0, arcW, arcH, 195.0, 150.0 * ratio, ArcType.OPEN);
        g.restore();
    }

    /**
     * 渲染上层高台指挥者“拓荒者 07”（坐标 {@code (x, y)} 为脚底中心）。
     */
    public void renderUpperCaptain(GraphicsContext g, double x, double y, double timeSec) {
        double bob = Math.sin(timeSec * 2.2) * 2.2;
        double pulse = 0.55 + 0.45 * Math.sin(timeSec * 4.5);

        g.save();
        g.setFill(SHADOW_COLOR);
        g.fillOval(x - 18.0, y - 4.0, 36.0, 8.0);

        Optional<Image> spriteOpt = assetManager.getImage(AssetKeys.CHAR_UPPER_CAPTAIN);
        if (spriteOpt.isPresent()) {
            g.drawImage(spriteOpt.get(), x - 26.0, y - 66.0 + bob, 52.0, 66.0);
            g.restore();
            return;
        }

        // 披风大衣剪影
        polyX[0] = x - 16.0;
        polyY[0] = y;
        polyX[1] = x - 11.0;
        polyY[1] = y - 42.0 + bob;
        polyX[2] = x + 9.0;
        polyY[2] = y - 42.0 + bob;
        polyX[3] = x + 15.0;
        polyY[3] = y;
        g.setFill(CAPTAIN_COAT);
        g.fillPolygon(polyX, polyY, 4);

        // 肩甲与头盔
        g.setFill(CAPTAIN_SHOULDER);
        g.fillRoundRect(x - 13.0, y - 44.0 + bob, 24.0, 12.0, 6.0, 6.0);
        g.setFill(CAPTAIN_COAT);
        g.fillOval(x - 10.0, y - 64.0 + bob, 20.0, 22.0);
        // 单一青色护目镜荧光点
        g.setFill(CAPTAIN_VISOR);
        g.fillRoundRect(x - 1.0, y - 55.0 + bob, 10.0, 4.0, 2.0, 2.0);

        // 蓝尘战术平板微光
        double tabX = x + 16.0;
        double tabY = y - 34.0 + bob * 1.3;
        g.setFill(TABLET_BODY);
        g.fillRoundRect(tabX, tabY, 16.0, 12.0, 3.0, 3.0);
        g.setFill(TABLET_GLOW);
        g.setGlobalAlpha(0.28 + 0.25 * pulse);
        g.fillOval(tabX - 4.0, tabY - 5.0, 24.0, 22.0);
        g.setGlobalAlpha(0.95);
        g.fillRect(tabX + 2.0, tabY + 2.0, 12.0, 8.0);
        g.setGlobalAlpha(1.0);
        g.restore();
    }

    /**
     * 渲染下层近战先锋（仅当 {@code player != null && player.active()} 时绘制）。
     */
    public void renderLowerVanguard(GraphicsContext g, PlayerView player, double timeSec) {
        if (player == null || !player.active()) {
            return;
        }
        double x = player.x();
        double y = player.y();
        double facing = (player.facing() >= 0) ? 1.0 : -1.0;
        boolean downed = player.downed();
        double bob = downed ? 0.0 : Math.sin(timeSec * 4.8) * 1.8;
        Color bladeColor = resolveEnchantColor(player.enchant());

        g.save();
        // 脚下接地阴影
        g.setFill(SHADOW_COLOR);
        g.fillOval(x - 20.0, y + 18.0, 40.0, 10.0);

        // 朝向与倒地变换
        g.save();
        g.translate(x, y);
        if (downed) {
            g.setGlobalAlpha(0.68);
            g.translate(0.0, 10.0);
            g.rotate(facing * 72.0);
        }
        g.scale(facing, 1.0);

        Optional<Image> spriteOpt = assetManager.getImage(AssetKeys.CHAR_LOWER_VANGUARD);
        if (spriteOpt.isPresent()) {
            g.drawImage(spriteOpt.get(), -28.0, -34.0 + bob, 56.0, 56.0);
        } else {
            // 橙红围巾尾羽
            polyX[0] = -8.0;
            polyY[0] = -12.0 + bob;
            polyX[1] = -26.0;
            polyY[1] = -6.0 + Math.sin(timeSec * 9.0) * 3.0;
            polyX[2] = -22.0;
            polyY[2] = 4.0 + Math.sin(timeSec * 9.0) * 2.0;
            polyX[3] = -6.0;
            polyY[3] = -4.0 + bob;
            g.setFill(VANGUARD_CLOAK);
            g.fillPolygon(polyX, polyY, 4);

            // 躯干护甲与腿部
            g.setFill(VANGUARD_ARMOR);
            g.fillRoundRect(-12.0, -14.0 + bob, 24.0, 26.0, 6.0, 6.0);
            g.fillRect(-10.0, 10.0 + bob * 0.5, 7.0, 14.0);
            g.fillRect(3.0, 10.0 + bob * 0.5, 7.0, 14.0);
            // 头盔与青色护目镜
            g.fillOval(-10.0, -31.0 + bob, 20.0, 20.0);
            g.setFill(VANGUARD_VISOR);
            g.fillRect(2.0, -24.0 + bob, 9.0, 4.0);
        }

        // 高频震刃（随上层附魔切换光刃色）
        if (!downed) {
            boolean enchanted = player.enchant() != null;
            if (enchanted) {
                double glowPulse = 0.25 + 0.20 * Math.sin(timeSec * 12.0);
                g.setStroke(bladeColor);
                g.setGlobalAlpha(glowPulse);
                g.setLineWidth(9.0);
                g.strokeLine(10.0, -2.0 + bob, 44.0, -20.0 + bob);
                g.setGlobalAlpha(1.0);
            }
            g.setStroke(bladeColor);
            g.setLineWidth(enchanted ? 4.2 : 3.0);
            g.strokeLine(10.0, -2.0 + bob, 42.0, -19.0 + bob);
            g.setStroke(FLASH_WHITE);
            g.setLineWidth(1.3);
            g.strokeLine(12.0, -3.0 + bob, 40.0, -18.0 + bob);
        }
        g.restore();

        // 头顶小型血条（保持正向从左到右阅读）
        drawBar(g, x, y - 40.0, 44.0, 5.0, safeRatio(player.hp(), player.maxHp()), HP_PLAYER);
        if (downed) {
            g.setFill(DOWNED_RED);
            g.setFont(TINY_FONT);
            g.fillText("倒地", x - 11.0, y - 45.0);
        }
        g.restore();
    }

    /**
     * 渲染单个敌人或 Boss《潮喉》（含贴图/受击闪白帧、分层剪影、血条、护盾条及眩晕/减速标识）。
     */
    public void renderEnemy(GraphicsContext g, EnemyView enemy, boolean hitFlash, double timeSec) {
        renderEnemy(g, enemy, hitFlash, 1.0, 1.0, timeSec);
    }

    /**
     * 渲染单个敌人或 Boss《潮喉》，支持围绕敌人锚点 {@code (enemy.x(), enemy.y())} 施加弹性挤压拉伸缩放。
     */
    public void renderEnemy(GraphicsContext g, EnemyView enemy, boolean hitFlash,
                            double scaleX, double scaleY, double timeSec) {
        if (enemy == null) {
            return;
        }
        double x = enemy.x();
        double y = enemy.y();
        double r = Math.max(10.0, enemy.radius());
        int defId = enemy.enemyDefId();
        String key = resolveEnemyAssetKey(defId);

        g.save();
        if (Math.abs(scaleX - 1.0) > 0.001 || Math.abs(scaleY - 1.0) > 0.001) {
            g.translate(x, y);
            g.scale(scaleX, scaleY);
            g.translate(-x, -y);
        }
        // 落地阴影
        g.setFill(SHADOW_COLOR);
        double shadowY = enemy.airborne() ? y + r * 1.45 : y + r * 0.72;
        double shadowScale = enemy.airborne() ? 0.65 : 1.0;
        g.fillOval(x - r * shadowScale, shadowY, r * 2.0 * shadowScale, r * 0.42);

        Optional<Image> spriteOpt = hitFlash
                ? assetManager.getHitFlashImage(key)
                : assetManager.getImage(key);
        if (spriteOpt.isPresent()) {
            double size = enemy.boss() ? r * 2.5 : r * 2.25;
            g.drawImage(spriteOpt.get(), x - size * 0.5, y - size * 0.5, size, size);
        } else {
            switch (defId) {
                case 2 -> drawFlashMoth(g, x, y, r, hitFlash, timeSec, enemy.id());
                case 3 -> drawSporeRat(g, x, y, r, hitFlash, timeSec, enemy.id());
                case 4 -> drawRustHound(g, x, y, r, hitFlash, timeSec);
                case 5 -> drawTideThroatBoss(g, x, y, r, enemy.bossPhase(), hitFlash, timeSec);
                default -> drawAshMite(g, x, y, r, hitFlash, timeSec, enemy.id());
            }
        }

        // 护盾外圈
        if (enemy.shielded() && enemy.shieldHp() > 0) {
            g.setStroke(SHIELD_CYAN);
            g.setLineWidth(2.2);
            g.setGlobalAlpha(0.75);
            g.strokeOval(x - r - 4.0, y - r - 4.0, (r + 4.0) * 2.0, (r + 4.0) * 2.0);
            g.setGlobalAlpha(1.0);
        }

        // 头顶血条与护盾条
        double barW = enemy.boss() ? Math.max(118.0, r * 2.1) : Math.max(36.0, r * 1.9);
        double barH = enemy.boss() ? 8.0 : 5.0;
        double barY = y - r - (enemy.boss() ? 22.0 : 13.0);
        drawBar(g, x, barY, barW, barH, safeRatio(enemy.hp(), enemy.maxHp()),
                enemy.boss() ? HP_BOSS : HP_ENEMY);
        if (enemy.shielded() && enemy.shieldHp() > 0) {
            double shieldRatio = Math.min(1.0, (double) enemy.shieldHp() / Math.max(1, enemy.maxHp()));
            drawBar(g, x, barY - 5.0, barW, 3.2, shieldRatio, SHIELD_CYAN);
        }
        if (enemy.boss()) {
            g.setFill(FLASH_WHITE);
            g.setFont(BOSS_FONT);
            String label = enemy.name() != null ? enemy.name() : "潮喉";
            double labelOffsetY = enemy.shielded() && enemy.shieldHp() > 0 ? 11.0 : 6.0;
            g.fillText(label, x - barW * 0.5, barY - labelOffsetY);
        }

        // 控场状态标识（眩晕 / 减速）
        double statusY = barY - (enemy.boss() ? 24.0 : (enemy.shielded() && enemy.shieldHp() > 0 ? 11.0 : 6.0));
        if (enemy.stunned()) {
            double ringR = 5.5;
            double ox = enemy.slowed() ? x - 11.0 : x;
            g.setStroke(STATUS_STUN);
            g.setLineWidth(1.8);
            double start = (timeSec * 220.0) % 360.0;
            g.strokeArc(ox - ringR, statusY - ringR * 1.6, ringR * 2.0, ringR * 1.3, start, 210.0, ArcType.OPEN);
            g.setFill(STATUS_STUN);
            g.setFont(TINY_FONT);
            g.fillText("晕", ox - 5.5, statusY - 12.0);
        }
        if (enemy.slowed()) {
            double ox = enemy.stunned() ? x + 11.0 : x;
            g.setFill(STATUS_SLOW);
            g.fillOval(ox - 3.5, statusY - 6.0, 7.0, 7.0);
            g.setFont(TINY_FONT);
            g.fillText("缓", ox - 5.5, statusY - 12.0);
        }
        g.restore();
    }

    /** 灰螨（1）：带刺扁圆低伏体 + 爬行短足 + 单一琥珀荧光眼 */
    private void drawAshMite(GraphicsContext g, double x, double y, double r,
                             boolean hitFlash, double timeSec, int id) {
        double wiggle = Math.sin(timeSec * 12.0 + id) * 2.0;
        g.setStroke(hitFlash ? FLASH_WHITE : MITE_STROKE);
        g.setLineWidth(1.8);
        for (int i = -1; i <= 1; i++) {
            double lx = x + i * r * 0.48;
            g.strokeLine(lx, y + r * 0.25, lx - 3.0 + wiggle * i, y + r * 0.85);
        }

        // 背刺
        g.setFill(hitFlash ? FLASH_WHITE : MITE_STROKE);
        polyX[0] = x - r * 0.55;
        polyY[0] = y - r * 0.35;
        polyX[1] = x - r * 0.2;
        polyY[1] = y - r * 0.95;
        polyX[2] = x + r * 0.1;
        polyY[2] = y - r * 0.45;
        polyX[3] = x + r * 0.45;
        polyY[3] = y - r * 0.92;
        polyX[4] = x + r * 0.62;
        polyY[4] = y - r * 0.25;
        g.fillPolygon(polyX, polyY, 5);

        // 扁圆主躯干
        g.setFill(hitFlash ? FLASH_WHITE : MITE_BODY);
        g.fillOval(x - r, y - r * 0.62, r * 2.0, r * 1.24);
        if (!hitFlash) {
            g.setFill(MITE_EYE);
            g.fillOval(x - r * 0.55, y - r * 0.18, r * 0.36, r * 0.36);
        }
    }

    /** 闪蛾（2）：展翅浮空剪影 + 高频扇翅 + 单一亮青荧光眼 */
    private void drawFlashMoth(GraphicsContext g, double x, double y, double r,
                               boolean hitFlash, double timeSec, int id) {
        double flap = Math.sin(timeSec * 14.0 + id * 1.3) * r * 0.55;
        double hover = Math.cos(timeSec * 5.0 + id) * 3.0;
        double cy = y + hover;

        // 双翼（不对称扇动）
        g.setFill(hitFlash ? FLASH_WHITE : MOTH_WING);
        polyX[0] = x;
        polyY[0] = cy;
        polyX[1] = x - r * 1.35;
        polyY[1] = cy - r * 0.85 - flap;
        polyX[2] = x - r * 0.95;
        polyY[2] = cy + r * 0.42;
        g.fillPolygon(polyX, polyY, 3);

        polyX[0] = x;
        polyY[0] = cy;
        polyX[1] = x + r * 1.35;
        polyY[1] = cy - r * 0.78 - flap;
        polyX[2] = x + r * 0.92;
        polyY[2] = cy + r * 0.45;
        g.fillPolygon(polyX, polyY, 3);

        // 细长躯干
        g.setFill(hitFlash ? FLASH_WHITE : MOTH_BODY);
        g.fillOval(x - r * 0.34, cy - r * 0.62, r * 0.68, r * 1.32);
        if (!hitFlash) {
            g.setFill(MOTH_EYE);
            g.fillOval(x - r * 0.18, cy - r * 0.25, r * 0.36, r * 0.36);
        }
    }

    /** 孢鼠（3）：低姿疾驰剪影 + 背部荧光孢囊 + 长尾 */
    private void drawSporeRat(GraphicsContext g, double x, double y, double r,
                              boolean hitFlash, double timeSec, int id) {
        double runBob = Math.abs(Math.sin(timeSec * 14.0 + id)) * 2.5;
        double cy = y - runBob;

        // 长尾
        g.setStroke(hitFlash ? FLASH_WHITE : RAT_BODY);
        g.setLineWidth(2.6);
        g.strokeLine(x + r * 0.75, cy + r * 0.1, x + r * 1.42, cy - r * 0.25 + runBob);

        // 疾驰前倾身躯
        polyX[0] = x - r * 1.15;
        polyY[0] = cy + r * 0.22;
        polyX[1] = x - r * 0.38;
        polyY[1] = cy - r * 0.56;
        polyX[2] = x + r * 0.78;
        polyY[2] = cy - r * 0.42;
        polyX[3] = x + r * 0.92;
        polyY[3] = cy + r * 0.46;
        polyX[4] = x - r * 0.85;
        polyY[4] = cy + r * 0.52;
        g.setFill(hitFlash ? FLASH_WHITE : RAT_BODY);
        g.fillPolygon(polyX, polyY, 5);

        // 背部发光孢囊
        g.setFill(hitFlash ? FLASH_WHITE : RAT_SPORE);
        double sacPulse = 0.88 + 0.16 * Math.sin(timeSec * 7.0 + id);
        g.fillOval(x - r * 0.08, cy - r * 0.92 * sacPulse, r * 0.56, r * 0.56);
        g.fillOval(x + r * 0.32, cy - r * 0.72 * sacPulse, r * 0.40, r * 0.40);
        if (!hitFlash) {
            g.setFill(RAT_EYE);
            g.fillOval(x - r * 0.72, cy - r * 0.08, r * 0.26, r * 0.26);
        }
    }

    /** 锈犬（4）：厚重装甲四足犬形剪影 + 背甲板 + 橙红反应眼 */
    private void drawRustHound(GraphicsContext g, double x, double y, double r,
                               boolean hitFlash, double timeSec) {
        double stride = Math.sin(timeSec * 7.5) * 3.0;
        g.setFill(hitFlash ? FLASH_WHITE : HOUND_BODY);
        // 四足
        g.fillRect(x - r * 0.72 + stride, y + r * 0.2, r * 0.28, r * 0.65);
        g.fillRect(x + r * 0.34 - stride, y + r * 0.2, r * 0.28, r * 0.65);
        // 厚重躯干与方颌头部
        g.fillRoundRect(x - r * 0.85, y - r * 0.58, r * 1.72, r * 0.92, 8.0, 8.0);
        g.fillRect(x - r * 1.24, y - r * 0.44, r * 0.52, r * 0.56);

        // 锈铁背甲
        g.setFill(hitFlash ? FLASH_WHITE : HOUND_ARMOR);
        polyX[0] = x - r * 0.75;
        polyY[0] = y - r * 0.45;
        polyX[1] = x - r * 0.35;
        polyY[1] = y - r * 0.98;
        polyX[2] = x + r * 0.52;
        polyY[2] = y - r * 0.82;
        polyX[3] = x + r * 0.88;
        polyY[3] = y - r * 0.38;
        g.fillPolygon(polyX, polyY, 4);

        if (!hitFlash) {
            g.setFill(HOUND_CORE);
            g.fillRect(x - r * 1.05, y - r * 0.26, r * 0.34, r * 0.16);
        }
    }

    /** Boss《潮喉》（5）：巨型裂颚轮廓 + 背脊骨板 + 阶段发光核心 */
    private void drawTideThroatBoss(GraphicsContext g, double x, double y, double r,
                                    int bossPhase, boolean hitFlash, double timeSec) {
        int phase = Math.max(1, bossPhase);
        double pulse = 0.5 + 0.5 * Math.sin(timeSec * (3.2 + phase * 1.6));
        double jawOpen = r * (0.24 + 0.16 * pulse);

        // 躯体主体
        g.setFill(hitFlash ? FLASH_WHITE : BOSS_BODY);
        g.fillOval(x - r * 0.98, y - r * 0.86, r * 1.96, r * 1.72);

        // 巨型裂颚（上颚 + 下颚张合）
        g.setFill(hitFlash ? FLASH_WHITE : BOSS_JAW);
        polyX[0] = x - r * 1.32;
        polyY[0] = y - jawOpen * 0.9;
        polyX[1] = x - r * 0.35;
        polyY[1] = y - r * 0.78;
        polyX[2] = x + r * 0.12;
        polyY[2] = y - r * 0.15;
        g.fillPolygon(polyX, polyY, 3);

        polyX[0] = x - r * 1.24;
        polyY[0] = y + jawOpen;
        polyX[1] = x - r * 0.32;
        polyY[1] = y + r * 0.84;
        polyX[2] = x + r * 0.12;
        polyY[2] = y + r * 0.18;
        g.fillPolygon(polyX, polyY, 3);

        // 背部锯齿骨脊
        g.setStroke(hitFlash ? FLASH_WHITE : BOSS_EDGE);
        g.setLineWidth(3.0);
        g.strokeLine(x - r * 0.45, y - r * 0.76, x - r * 0.1, y - r * 1.12);
        g.strokeLine(x + r * 0.08, y - r * 0.82, x + r * 0.42, y - r * 1.18);
        g.strokeLine(x + r * 0.56, y - r * 0.62, x + r * 0.92, y - r * 0.94);

        // 阶段核心（1 琥珀 / 2 猩红 / 3+ 紫金）
        if (!hitFlash) {
            Color core = (phase >= 3) ? BOSS_CORE_P3 : (phase == 2 ? BOSS_CORE_P2 : BOSS_CORE_P1);
            double coreR = r * (0.28 + 0.08 * pulse);
            g.setFill(core);
            g.setGlobalAlpha(0.32 + 0.25 * pulse);
            g.fillOval(x - r * 0.28 - coreR * 1.5, y - coreR * 1.5, coreR * 3.0, coreR * 3.0);
            g.setGlobalAlpha(1.0);
            g.fillOval(x - r * 0.28 - coreR, y - coreR, coreR * 2.0, coreR * 2.0);
            g.setFill(FLASH_WHITE);
            g.fillOval(x - r * 0.28 - coreR * 0.38, y - coreR * 0.38, coreR * 0.76, coreR * 0.76);
        }
    }

    private static void drawBar(GraphicsContext g, double centerX, double y,
                                double width, double height, double ratio, Color fill) {
        double left = centerX - width * 0.5;
        g.setFill(BAR_BG);
        g.fillRect(left, y, width, height);
        if (ratio > 0.0) {
            g.setFill(fill);
            g.fillRect(left, y, width * ratio, height);
        }
        g.setStroke(BAR_BORDER);
        g.setLineWidth(0.8);
        g.strokeRect(left, y, width, height);
    }

    private static Color resolveEnchantColor(Element enchant) {
        if (enchant == null) {
            return BLADE_DEFAULT;
        }
        return switch (enchant) {
            case PURIFY_HEAT -> ENCHANT_HEAT;
            case SPORE_SLOW -> ENCHANT_SPORE;
            case SONIC_STUN -> ENCHANT_SONIC;
            case GALE_KNOCKBACK -> ENCHANT_GALE;
        };
    }

    private static double safeRatio(int current, int max) {
        if (max <= 0) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, (double) current / max));
    }
}
