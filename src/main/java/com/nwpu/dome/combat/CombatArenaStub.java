
package com.nwpu.dome.combat;

import com.nwpu.dome.api.*;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

/**
 * M3 战场实体系统入口。
 *
 * 当前职责：
 * 1. 接入 EnemyCombatSystem，统一管理敌人实体。
 * 2. 接入灰螨群聚移动行为。
 * 3. 接入灰螨死亡尘爆表现。
 * 4. 向 BattleWorld 提供真实敌人快照。
 * 5. 保留下层玩家接口，等待第二阶段接入。
 *
 * 后续由 WaveSpawner 接管临时测试敌人的生成逻辑。
 */
public final class CombatArenaStub implements GameSystem {

    /*
     * 战场坐标。
     * 信标坐标目前来自 BattleCanvasView 的既有布局常量。
     * 冻结 API 尚未提供信标坐标，因此暂时在此镜像使用。
     */
    private static final double BEACON_X = 78.0;
    private static final double BEACON_Y = 410.0;

    /*
     * 灰螨群聚参数：临时调试值，并非组长确认的正式平衡参数。
     * 后续获得正式参数后统一调整。
     */
    private static final double SWARM_QUERY_RADIUS = 160.0;
    private static final double SWARM_COHESION_WEIGHT = 0.35;
    private static final double SWARM_SEPARATION_WEIGHT = 1.25;
    private static final double SWARM_TARGET_WEIGHT = 1.0;
    private static final double SWARM_SEPARATION_DISTANCE = 54.0;

    private static final int GRAY_MITE_DEF_ID = 1;

    private static final double TEST_ENEMY_X = 1180.0;
    private static final double TEST_ENEMY_Y = 512.0;
    private static final double TEST_ENEMY_RADIUS = 18.0;

    private final EnemyCombatSystem enemyCombatSystem;

    private final SwarmMovementBehavior swarmMovementBehavior =
            new SwarmMovementBehavior();

    /**
     * 当前正在播放的灰螨死亡尘爆。
     */
    private final List<DustExplosionEffect> dustExplosions =
            new ArrayList<>();

    /**
     * 一次移动意图。
     * 先统一计算，再统一应用，避免更新顺序影响群聚计算。
     */
    private record MovementIntent(
            EnemyEntity enemy,
            SwarmMovementBehavior.Movement movement
    ) {
    }

    public CombatArenaStub(
            EventBus eventBus,
            ConfigRepository configRepository
    ) {
        enemyCombatSystem = new EnemyCombatSystem(
                eventBus,
                configRepository
        );

        // 监听敌人死亡事件，只为灰螨创建死亡尘爆。
        eventBus.subscribe(
                GameEvent.EnemyKilled.class,
                this::onEnemyKilled
        );

        // 临时集成测试：生成一个真实灰螨实体。
        // 后续正式接入 WaveSpawner 后，由波次配置负责生成。
        enemyCombatSystem.spawnEnemy(
                GRAY_MITE_DEF_ID,
                TEST_ENEMY_X,
                TEST_ENEMY_Y,
                TEST_ENEMY_RADIUS
        );
    }

    /**
     * 处理敌人死亡事件。
     */
    private void onEnemyKilled(GameEvent.EnemyKilled event) {

        if (event.enemyDefId() != GRAY_MITE_DEF_ID) {
            return;
        }

        dustExplosions.add(
                new DustExplosionEffect(
                        event.x(),
                        event.y()
                )
        );
    }

    @Override
    public void handle(Command command, WorldView world) {
        enemyCombatSystem.handle(command, world);
    }

    @Override
    public void update(double dt, WorldView world) {

        // 先更新敌人控制计时器和状态机，并重建空间索引。
        enemyCombatSystem.update(dt, world);

        // 再执行灰螨群聚移动。
        updateSwarmMovement(dt);

        // 更新尘爆生命周期，并清理已经结束的效果。
        updateDustExplosions(dt);
    }

    /**
     * 更新尘爆生命周期。
     */
    private void updateDustExplosions(double dt) {

        Iterator<DustExplosionEffect> iterator =
                dustExplosions.iterator();

        while (iterator.hasNext()) {

            DustExplosionEffect effect = iterator.next();

            effect.update(dt);

            if (effect.isFinished()) {
                iterator.remove();
            }
        }
    }

    /**
     * 更新所有灰螨的群聚移动。
     *
     * 采用两阶段处理：
     * 第一阶段：按敌人 ID 顺序计算所有灰螨的移动意图。
     * 第二阶段：统一应用位移。
     *
     * 这样同一帧内的移动不会相互污染计算结果。
     */
    private void updateSwarmMovement(double dt) {

        if (dt == 0.0) {
            return;
        }

        List<EnemyEntity> swarmEnemies = new ArrayList<>();

        for (EnemyView view : enemyCombatSystem.snapshotEnemies()) {

            EnemyEntity enemy = enemyCombatSystem.getEnemy(view.id());

            if (enemy == null || !enemy.isAlive()) {
                continue;
            }

            if ("SWARM_DUST".equals(enemy.getBehavior())) {
                swarmEnemies.add(enemy);
            }
        }

        // 保证群聚计算顺序稳定，避免依赖 HashMap 遍历顺序。
        swarmEnemies.sort(
                Comparator.comparingInt(EnemyEntity::getId)
        );

        List<MovementIntent> intents = new ArrayList<>();

        for (EnemyEntity enemy : swarmEnemies) {

            // 眩晕期间不能移动。
            if (enemy.isStunned()) {
                continue;
            }

            List<EnemyEntity> nearbyEnemies = new ArrayList<>(
                    enemyCombatSystem.queryEnemies(
                            enemy.getX(),
                            enemy.getY(),
                            SWARM_QUERY_RADIUS
                    )
            );

            // 邻居排序，保证浮点计算顺序稳定。
            nearbyEnemies.sort(
                    Comparator.comparingInt(EnemyEntity::getId)
            );

            SwarmMovementBehavior.Movement movement =
                    swarmMovementBehavior.calculate(
                            enemy,
                            nearbyEnemies,
                            BEACON_X,
                            BEACON_Y,
                            dt,
                            SWARM_COHESION_WEIGHT,
                            SWARM_SEPARATION_WEIGHT,
                            SWARM_TARGET_WEIGHT,
                            SWARM_SEPARATION_DISTANCE
                    );

            intents.add(
                    new MovementIntent(enemy, movement)
            );
        }

        // 统一应用移动结果。
        for (MovementIntent intent : intents) {

            EnemyEntity enemy = intent.enemy();

            if (!enemy.isAlive() || enemy.isStunned()) {
                continue;
            }

            enemy.move(
                    intent.movement().dx(),
                    intent.movement().dy()
            );
        }
    }

    @Override
    public void render(GraphicsContext g, WorldView world) {

        List<EnemyView> enemies = snapshotEnemies();

        g.save();

        // 绘制存活敌人。
        for (EnemyView enemy : enemies) {

            double radius = enemy.radius();

            if (enemy.airborne()) {
                g.setFill(Color.web("#F4C95D"));
            } else if (enemy.shielded()) {
                g.setFill(Color.web("#8D99AE"));
            } else {
                g.setFill(Color.web("#EF6461"));
            }

            g.fillOval(
                    enemy.x() - radius,
                    enemy.y() - radius,
                    radius * 2.0,
                    radius * 2.0
            );

            g.setFill(Color.web("#EDF2F4"));
            g.setFont(Font.font("Microsoft YaHei UI", 12));

            g.fillText(
                    enemy.name() + "  "
                            + enemy.hp() + "/" + enemy.maxHp(),
                    enemy.x() - radius,
                    enemy.y() - radius - 7.0
            );
        }

        // 绘制灰螨死亡尘爆。
        for (DustExplosionEffect effect : dustExplosions) {

            for (DustExplosionEffect.Particle particle
                    : effect.getParticles()) {

                g.setFill(
                        Color.color(
                                0.72,
                                0.61,
                                0.39,
                                particle.opacity()
                        )
                );

                g.fillOval(
                        particle.x() - particle.radius(),
                        particle.y() - particle.radius(),
                        particle.radius() * 2.0,
                        particle.radius() * 2.0
                );
            }
        }

        g.restore();
    }

    /**
     * 向 BattleWorld 提供真实敌人快照。
     */
    public List<EnemyView> snapshotEnemies() {
        return enemyCombatSystem.snapshotEnemies();
    }

    /**
     * 当前活跃尘爆数量。
     * 包级可见，仅供同包测试验证。
     */
    int activeDustExplosionCount() {
        return dustExplosions.size();
    }

    /**
     * 第二阶段接入下层近战先锋时继续使用此接口。
     */
    public PlayerView snapshotLowerPlayer(GameMode mode) {

        if (mode == GameMode.UPPER_ONLY) {
            return PlayerView.inactive();
        }

        return new PlayerView(
                true,
                360.0,
                510.0,
                1,
                100,
                100,
                false,
                null,
                0.0
        );
    }
}
