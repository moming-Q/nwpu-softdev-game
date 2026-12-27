package com.nwpu.dome.engine;

import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.CommandSource;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.PlayerView;
import com.nwpu.dome.api.WorldView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 下层先锋阿锈自动跟怪走砍辅助 AI（实现 {@link CommandSource}）。
 *
 * <p><b>职责：</b>
 * 在玩家希望专注上层卡牌策略时（按 {@code V} 一键开关，或处于 {@code AI_ASSIST_LOWER} 模式），
 * 仅通过标准 {@link Command} 驱动阿锈自动寻敌、残血冲刺躲避、远距突进、对空跳劈与破绽三段斩。
 * </p>
 *
 * <p><b>设计原因：</b>
 * 与本地键鼠、回放系统和 M2 上层规则 AI 完全同构，不直接修改任何实体状态；
 * 所有指令均经 {@code ReplayRecorder} 录制，确保回放 100% 确定性。
 * </p>
 */
public final class LowerAutoAssistCommandSource implements CommandSource {

    /** 供指挥官 AI 确定性判弹反/跳避的轻量弹幕威胁视图。 */
    public record ProjectileThreat(double x, double y, boolean parryable, boolean groundWave) {
    }

    /** 预留负槽位弹反指令（复用冻结 {@link Command.CastCard}）。 */
    public static final int SLOT_RESERVED_PARRY = -101;

    private static final double HOME_DEFENSE_X = 380.0;
    private static final double HOME_TOLERANCE_X = 28.0;
    private static final double LOW_HP_RATIO = 0.45;
    private static final double EVADE_DIST_PAD = 26.0;
    private static final double CHASE_DASH_DIST = 210.0;
    private static final double PIERCE_DIST_PAD = 125.0;
    private static final double AIR_TARGET_DY = -42.0;
    private static final double AIR_JUMP_MAX_DX = 150.0;
    private static final double MELEE_ENGAGE_PAD = 105.0;
    private static final double STAND_ATTACK_PAD = 36.0;
    private static final double STAND_HYSTERESIS_PAD = 16.0;
    private static final double PARRY_DETECT_RADIUS = 105.0;
    private static final double WAVE_JUMP_LOOKAHEAD_X = 135.0;

    private static final long EVADE_DASH_INTERVAL_TICKS = 42L;
    private static final long CHASE_DASH_INTERVAL_TICKS = 48L;
    private static final long PIERCE_DASH_INTERVAL_TICKS = 54L;
    private static final long AIR_JUMP_INTERVAL_TICKS = 36L;
    private static final long ATTACK_INTERVAL_TICKS = 10L;
    private static final long PARRY_AI_INTERVAL_TICKS = 330L;

    private boolean enabled;
    private int lastAiMoveDir = 0;
    private long lastDashTick = -1000L;
    private long lastJumpTick = -1000L;
    private long lastAttackTick = -1000L;
    private long lastParryTick = -1000L;
    private Supplier<List<ProjectileThreat>> projectileThreatSupplier = List::of;

    public LowerAutoAssistCommandSource() {
        this(false);
    }

    public LowerAutoAssistCommandSource(boolean initialEnabled) {
        this.enabled = initialEnabled;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean toggle() {
        this.enabled = !this.enabled;
        return this.enabled;
    }

    /** 绑定敌方弹幕威胁只读源，让指挥官 AI 自动弹反低空圆弹与跳避贴地波。 */
    public void setProjectileThreatSupplier(Supplier<List<ProjectileThreat>> supplier) {
        this.projectileThreatSupplier = supplier == null ? List::of : supplier;
    }

    /** 复位内部冷却与上次移动状态（保留当前开关状态）。 */
    public void reset() {
        this.lastAiMoveDir = 0;
        this.lastDashTick = -1000L;
        this.lastJumpTick = -1000L;
        this.lastAttackTick = -1000L;
        this.lastParryTick = -1000L;
    }

    @Override
    public List<Command> poll(WorldView world, long tick) {
        if (!enabled || world == null) {
            return emitStopIfMoving();
        }
        PlayerView lower = world.lower();
        if (lower == null || !lower.active() || lower.downed()) {
            return emitStopIfMoving();
        }

        // 0. 确定性弹幕应对：低空圆弹 <= 105px 自动弹反 / 贴地波前瞻起跳 / 高速尖弹极闪
        List<Command> threatResponse = respondToProjectiles(lower, tick);
        if (!threatResponse.isEmpty()) {
            return threatResponse;
        }

        EnemyView target = pickTarget(lower, world.enemies());
        if (target == null) {
            double homeDx = HOME_DEFENSE_X - lower.x();
            if (Math.abs(homeDx) <= HOME_TOLERANCE_X) {
                return emitStopIfMoving();
            }
            int homeDir = homeDx > 0.0 ? 1 : -1;
            lastAiMoveDir = homeDir;
            return List.of(new Command.Move(homeDir));
        }

        double dx = target.x() - lower.x();
        double absDx = Math.abs(dx);
        double dy = target.y() - lower.y();
        int dir = dx >= 0.0 ? 1 : -1;
        boolean lowHp = lower.hp() <= lower.maxHp() * LOW_HP_RATIO;

        List<Command> cmds = new ArrayList<>(3);

        // 1. 低血贴脸反向冲刺躲避
        if (lowHp && absDx <= target.radius() + EVADE_DIST_PAD
                && tick - lastDashTick >= EVADE_DASH_INTERVAL_TICKS) {
            int evadeDir = -dir;
            lastDashTick = tick;
            lastAiMoveDir = evadeDir;
            cmds.add(new Command.Move(evadeDir));
            cmds.add(new Command.Dash());
            return List.copyOf(cmds);
        }

        // 2. 远距追击冲刺
        if (absDx > CHASE_DASH_DIST && tick - lastDashTick >= CHASE_DASH_INTERVAL_TICKS) {
            lastDashTick = tick;
            lastAiMoveDir = dir;
            cmds.add(new Command.Move(dir));
            cmds.add(new Command.Dash());
            return List.copyOf(cmds);
        }

        // 3. 控场或 Boss 贴近穿刺斩（血量健康时积极抢破绽）
        boolean breakOrBoss = target.stunned() || target.slowed() || target.boss();
        if (!lowHp && breakOrBoss
                && absDx <= target.radius() + PIERCE_DIST_PAD
                && absDx > target.radius() + 18.0
                && tick - lastDashTick >= PIERCE_DASH_INTERVAL_TICKS) {
            lastDashTick = tick;
            lastAttackTick = tick;
            lastAiMoveDir = dir;
            cmds.add(new Command.Move(dir));
            cmds.add(new Command.Dash());
            cmds.add(new Command.Attack());
            return List.copyOf(cmds);
        }

        // 4. 对空跳劈
        if ((target.airborne() || dy < AIR_TARGET_DY) && absDx <= AIR_JUMP_MAX_DX
                && tick - lastJumpTick >= AIR_JUMP_INTERVAL_TICKS) {
            lastJumpTick = tick;
            lastAttackTick = tick;
            if (lower.facing() != dir) {
                lastAiMoveDir = dir;
                cmds.add(new Command.Move(dir));
            } else if (lastAiMoveDir != 0) {
                lastAiMoveDir = 0;
                cmds.add(new Command.Move(0));
            }
            cmds.add(new Command.Jump());
            cmds.add(new Command.Attack());
            return List.copyOf(cmds);
        }

        // 5. 近战走砍（含 ±16px 滞回死区，防止原地 IDLE ↔ RUN 抽搐）
        if (absDx <= target.radius() + MELEE_ENGAGE_PAD) {
            if (lower.facing() != dir) {
                lastAiMoveDir = dir;
                cmds.add(new Command.Move(dir));
            } else if (absDx <= target.radius() + STAND_ATTACK_PAD) {
                if (lastAiMoveDir != 0) {
                    lastAiMoveDir = 0;
                    cmds.add(new Command.Move(0));
                }
            } else if (lastAiMoveDir == 0 && absDx <= target.radius() + STAND_ATTACK_PAD + STAND_HYSTERESIS_PAD) {
                // 已处于站桩挥砍且目标仍在滞回死区内：保持停步继续挥砍
            } else {
                lastAiMoveDir = dir;
                cmds.add(new Command.Move(dir));
            }
            if (tick - lastAttackTick >= ATTACK_INTERVAL_TICKS) {
                lastAttackTick = tick;
                cmds.add(new Command.Attack());
            }
            return cmds.isEmpty() ? List.of() : List.copyOf(cmds);
        }

        // 6. 常规靠拢
        lastAiMoveDir = dir;
        return List.of(new Command.Move(dir));
    }

    private List<Command> respondToProjectiles(PlayerView lower, long tick) {
        List<ProjectileThreat> threats = projectileThreatSupplier.get();
        if (threats == null || threats.isEmpty()) {
            return List.of();
        }
        double px = lower.x();
        double py = lower.y() - 12.0;
        for (int i = 0; i < threats.size(); i++) {
            ProjectileThreat t = threats.get(i);
            if (t == null) {
                continue;
            }
            // A. 贴地锯齿冲击波 -> 自动起跳
            if (t.groundWave()) {
                double waveDx = t.x() - px;
                if (waveDx >= -16.0 && waveDx <= WAVE_JUMP_LOOKAHEAD_X
                        && lower.y() >= 500.0
                        && tick - lastJumpTick >= AIR_JUMP_INTERVAL_TICKS) {
                    lastJumpTick = tick;
                    return List.of(new Command.Jump());
                }
                continue;
            }
            double dist = Math.hypot(t.x() - px, t.y() - py);
            if (dist <= PARRY_DETECT_RADIUS && t.y() >= 380.0) {
                if (t.parryable() && tick - lastParryTick >= PARRY_AI_INTERVAL_TICKS) {
                    lastParryTick = tick;
                    return List.of(new Command.CastCard(SLOT_RESERVED_PARRY, px, py, false));
                }
                if (tick - lastDashTick >= EVADE_DASH_INTERVAL_TICKS) {
                    lastDashTick = tick;
                    return List.of(new Command.Dash());
                }
                if (lower.y() >= 500.0 && tick - lastJumpTick >= AIR_JUMP_INTERVAL_TICKS) {
                    lastJumpTick = tick;
                    return List.of(new Command.Jump());
                }
            }
        }
        return List.of();
    }

    private List<Command> emitStopIfMoving() {
        if (lastAiMoveDir != 0) {
            lastAiMoveDir = 0;
            return List.of(new Command.Move(0));
        }
        return List.of();
    }

    private static EnemyView pickTarget(PlayerView lower, List<EnemyView> enemies) {
        if (enemies == null || enemies.isEmpty()) {
            return null;
        }
        EnemyView bestControl = null;
        double bestControlDist = Double.POSITIVE_INFINITY;
        EnemyView bestAny = null;
        double bestAnyDist = Double.POSITIVE_INFINITY;

        for (int i = 0; i < enemies.size(); i++) {
            EnemyView e = enemies.get(i);
            if (e == null || e.hp() <= 0) {
                continue;
            }
            double dist = Math.abs(e.x() - lower.x());
            if (e.stunned() || e.slowed()) {
                if (bestControl == null || dist < bestControlDist
                        || (dist == bestControlDist && e.id() < bestControl.id())) {
                    bestControl = e;
                    bestControlDist = dist;
                }
            }
            if (bestAny == null || dist < bestAnyDist
                    || (dist == bestAnyDist && e.id() < bestAny.id())) {
                bestAny = e;
                bestAnyDist = dist;
            }
        }
        return bestControl != null ? bestControl : bestAny;
    }
}
