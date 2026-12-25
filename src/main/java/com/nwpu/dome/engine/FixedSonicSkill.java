package com.nwpu.dome.engine;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;

import java.util.List;

/**
 * 1-3 Boss 关防死局固定冷却声波打断技能（M1 公共机制组件）。
 *
 * <p><b>职责：</b>
 * 为 Boss《潮喉》战斗提供一条不依赖随机抽牌的保底反制通道：
 * <ul>
 *   <li>从 {@link ConfigRepository} 读取配置项 {@code boss.fixed_sonic_cooldown}（默认 {@code 12.0} 秒）；</li>
 *   <li>自动判定当前战局是否为 1-3 关或场上已进入 Boss 战；</li>
 *   <li>冷却就绪时释放全场 {@link Element#SONIC_STUN} 声波冲击事件（半径 2000、基础伤害 35、眩晕 2.5 秒），
 *       打断 Boss 蓄力并弹出 Toast 提示，随后进入固定冷却。</li>
 * </ul>
 * </p>
 *
 * <p><b>设计原因：</b>
 * 如果 Boss 的关键蓄力只能靠随机抽卡里的声波牌去打断，一旦连续脸黑抽不到，玩家就会陷入“必吃大招”的死局。
 * 将声波打断抽离为信标控制台上的固定 12 秒冷却主动技能（快捷键 {@code [T]}），
 * 既完全遵守“通过 {@link EventBus} 发布 {@link GameEvent.AreaEffectRequest} 通信”的解耦原则，
 * 也无需改动任何 {@code com.nwpu.dome.api} 冻结契约。
 * </p>
 *
 * <p><b>答辩怎么讲：</b>
 * “我们在 Roguelike 随机性和 Boss 公平性之间做了平衡：平时的控场与 combo 仍靠抽卡合成，
 * 但在最终 Boss《潮喉》关额外挂载了一个固定 12 秒冷却的‘声波打断 [T]’保底技能，
 * 参数全走配置表驱动、释放只发事件不直接改敌人血量，既防死局又解耦。”
 * </p>
 */
public final class FixedSonicSkill {

    private static final String CONFIG_KEY_COOLDOWN = "boss.fixed_sonic_cooldown";
    private static final double DEFAULT_COOLDOWN_SECONDS = 12.0;

    // 全场声波打断事件参数（中心位于 1280×720 战斗区中部，大半径覆盖全图）
    private static final double SONIC_CENTER_X = 640.0;
    private static final double SONIC_CENTER_Y = 440.0;
    private static final double SONIC_RADIUS = 2000.0;
    private static final int SONIC_DAMAGE = 35;
    private static final double SONIC_STUN_SECONDS = 2.5;
    private static final String TRIGGER_TOAST = "声波打断释放！强制眩晕并打断 Boss 蓄力";
    private static final double TRIGGER_TOAST_SECONDS = 2.0;

    private final double cooldownSeconds;
    private double cooldownRemaining = 0.0;

    /**
     * 从配置仓库读取固定冷却时长并构造技能实例。
     * 若配置缺失、格式非法或数值 {@code <= 0}，安全回退为 {@code 12.0} 秒。
     *
     * @param config 统一配置仓库（允许传 {@code null} 用于兜底测试）
     */
    public FixedSonicSkill(ConfigRepository config) {
        this.cooldownSeconds = parseCooldown(config);
    }

    private static double parseCooldown(ConfigRepository config) {
        if (config == null) {
            return DEFAULT_COOLDOWN_SECONDS;
        }
        String raw = config.getConfigValue(CONFIG_KEY_COOLDOWN, Double.toString(DEFAULT_COOLDOWN_SECONDS));
        if (raw == null || raw.isBlank()) {
            return DEFAULT_COOLDOWN_SECONDS;
        }
        try {
            double parsed = Double.parseDouble(raw.trim());
            if (!Double.isFinite(parsed) || parsed <= 0.0) {
                return DEFAULT_COOLDOWN_SECONDS;
            }
            return parsed;
        } catch (NumberFormatException ignored) {
            return DEFAULT_COOLDOWN_SECONDS;
        }
    }

    /**
     * 判定当前战局是否启用固定声波打断技能。
     * 满足以下任一条件即启用：第 3 关（1-3 潮喉沙渊）、Boss 已进入阶段、或场上存在 Boss 实体。
     *
     * @param levelId 当前关卡编号
     * @param world   只读战局视图（可为 {@code null}）
     * @return 是否可使用该技能
     */
    public boolean isAvailableForBattle(int levelId, BattleWorld world) {
        if (levelId == 3) {
            return true;
        }
        if (world == null) {
            return false;
        }
        if (world.getBossPhase() > 0) {
            return true;
        }
        List<EnemyView> enemies = world.enemies();
        if (enemies != null) {
            for (EnemyView enemy : enemies) {
                if (enemy != null && enemy.boss()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 按逻辑步长推进技能冷却倒计时。
     *
     * @param dt 固定步长（秒）；小于等于 0 或非有限值时忽略
     */
    public void update(double dt) {
        if (!Double.isFinite(dt) || dt <= 0.0 || cooldownRemaining <= 0.0) {
            return;
        }
        cooldownRemaining = Math.max(0.0, cooldownRemaining - dt);
    }

    /**
     * 尝试释放全场声波打断技能。
     * 冷却未就绪或 {@code eventBus} 为 {@code null} 时返回 {@code false} 且不改变冷却状态。
     *
     * @param eventBus 模块间通信事件总线
     * @param world    用于显示轻提示的战局视图（允许为 {@code null}）
     * @return 是否成功释放
     */
    public boolean trigger(EventBus eventBus, BattleWorld world) {
        if (cooldownRemaining > 0.0 || eventBus == null) {
            return false;
        }
        double centerX = SONIC_CENTER_X;
        double centerY = SONIC_CENTER_Y;
        if (world != null && world.enemies() != null && !world.enemies().isEmpty()) {
            EnemyView focus = null;
            for (EnemyView enemy : world.enemies()) {
                if (enemy == null) {
                    continue;
                }
                if (enemy.boss()) {
                    focus = enemy;
                    break;
                }
                if (focus == null || enemy.x() < focus.x()) {
                    focus = enemy;
                }
            }
            if (focus != null) {
                centerX = focus.x();
                centerY = focus.y();
            }
        }
        eventBus.publish(new GameEvent.AreaEffectRequest(
                centerX,
                centerY,
                SONIC_RADIUS,
                SONIC_DAMAGE,
                Element.SONIC_STUN,
                EcologyFaction.NEUTRAL,
                SONIC_STUN_SECONDS
        ));
        cooldownRemaining = cooldownSeconds;
        if (world != null) {
            world.showToast(TRIGGER_TOAST, TRIGGER_TOAST_SECONDS);
        }
        return true;
    }

    /**
     * 立即重置冷却时间至就绪状态（例如新开一局或重开 Boss 战）。
     */
    public void reset() {
        cooldownRemaining = 0.0;
    }

    /**
     * 返回技能当前是否冷却就绪。
     */
    public boolean isReady() {
        return cooldownRemaining <= 0.0;
    }

    /**
     * 返回当前剩余冷却秒数（最小为 {@code 0.0}）。
     */
    public double getCooldownRemaining() {
        return cooldownRemaining;
    }

    /**
     * 返回配置的完整冷却时长（秒）。
     */
    public double getCooldownSeconds() {
        return cooldownSeconds;
    }

    /**
     * 返回剩余冷却占比（{@code 0.0} 表示就绪，{@code 1.0} 表示刚释放完毕）。
     */
    public double getCooldownRatio() {
        if (cooldownSeconds <= 0.0) {
            return 0.0;
        }
        double ratio = cooldownRemaining / cooldownSeconds;
        return Math.max(0.0, Math.min(1.0, ratio));
    }
}
