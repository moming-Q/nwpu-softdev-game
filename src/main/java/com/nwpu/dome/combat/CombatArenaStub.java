package com.nwpu.dome.combat;

import com.nwpu.dome.api.*;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

public final class CombatArenaStub implements GameSystem {

    private static final double BEACON_X = 78.0;
    private static final double BEACON_Y = 410.0;

    // 灰螨群聚参数：临时调试值，并非组长确认的正式平衡参数。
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

    // 闪蛾飞行行为
    private final FlashMothFlightBehavior flashMothFlightBehavior =
            new FlashMothFlightBehavior();

    private final List<DustExplosionEffect> dustExplosions =
            new ArrayList<>();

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

        eventBus.subscribe(
                GameEvent.EnemyKilled.class,
                this::onEnemyKilled
        );

        // 临时集成测试：生成一个真实灰螨实体。
        enemyCombatSystem.spawnEnemy(
                GRAY_MITE_DEF_ID,
                TEST_ENEMY_X,
                TEST_ENEMY_Y,
                TEST_ENEMY_RADIUS
        );
    }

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
        enemyCombatSystem.update(dt, world);

        updateSwarmMovement(dt);

        // 更新闪蛾飞行
        updateFlashMothFlight(dt);

        updateDustExplosions(dt);
    }

    /**
     * 更新闪蛾飞行行为。
     */
    private void updateFlashMothFlight(double dt) {
        if (dt == 0.0) {
            return;
        }

        for (EnemyView view : enemyCombatSystem.snapshotEnemies()) {
            EnemyEntity enemy = enemyCombatSystem.getEnemy(view.id());

            if (enemy == null || !enemy.isAlive()) {
                continue;
            }

            if (enemy.getEnemyDefId() != 2
                    || !"AIR_FLASH".equals(enemy.getBehavior())) {
                continue;
            }

            flashMothFlightBehavior.moveToward(
                    enemy,
                    BEACON_X,
                    BEACON_Y,
                    dt
            );
        }
    }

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

        swarmEnemies.sort(
                Comparator.comparingInt(EnemyEntity::getId)
        );

        List<MovementIntent> intents = new ArrayList<>();

        for (EnemyEntity enemy : swarmEnemies) {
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

        // 绘制灰螨死亡尘爆粒子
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

    public List<EnemyView> snapshotEnemies() {
        return enemyCombatSystem.snapshotEnemies();
    }

    int activeDustExplosionCount() {
        return dustExplosions.size();
    }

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