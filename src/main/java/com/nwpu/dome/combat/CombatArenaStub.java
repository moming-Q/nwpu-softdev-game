package com.nwpu.dome.combat;

import com.nwpu.dome.api.*;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntConsumer;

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

    private final EventBus eventBus;
    private final EnemyCombatSystem enemyCombatSystem;

    private final RushExplodeBehavior rushExplodeBehavior =
            new RushExplodeBehavior();

    private final Map<Integer, Double> rushExplosionFuses =
            new HashMap<>();

    private final List<DustExplosionEffect> rushExplosionEffects =
            new ArrayList<>();

    /** 下层控制器接入后设置；当前只读 WorldView 无法直接修改玩家生命值。 */
    private IntConsumer playerDamageHandler = ignored -> { };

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
        this.eventBus = Objects.requireNonNull(eventBus, "eventBus must not be null");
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
        rushExplosionFuses.remove(event.enemyId());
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

        // 更新闪蛾飞行与孢鼠冲锋/自爆。
        updateFlashMothFlight(dt);
        updateRushExploders(dt, world);

        updateDustExplosions(dt);
        updateRushExplosionEffects(dt);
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

    /**
     * 更新孢鼠冲锋、自爆引信和爆炸结算。
     * 孢鼠固定以信标为冲锋目标；爆炸时分别检测信标与下层玩家。
     */
    private void updateRushExploders(double dt, WorldView world) {
        if (dt == 0.0) {
            return;
        }

        for (EnemyView view : enemyCombatSystem.snapshotEnemies()) {
            EnemyEntity rat = enemyCombatSystem.getEnemy(view.id());
            if (rat == null || !rat.isAlive()
                    || rat.getEnemyDefId() != 3
                    || !"RUSH_EXPLODE".equals(rat.getBehavior())) {
                continue;
            }

            if (rat.getState() == EnemyState.EXPLODING) {
                Double remaining = rushExplosionFuses.get(rat.getId());
                if (remaining == null) {
                    continue;
                }

                double nextRemaining = remaining - dt;
                if (nextRemaining <= 1e-9) {
                    rushExplosionFuses.remove(rat.getId());
                    detonateRat(rat, world);
                } else {
                    rushExplosionFuses.put(rat.getId(), nextRemaining);
                }
                continue;
            }

            if (rat.isStunned()) {
                continue;
            }

            RushExplodeBehavior.Movement movement =
                    rushExplodeBehavior.moveToward(
                            rat,
                            BEACON_X,
                            BEACON_Y,
                            dt
                    );

            if (movement.shouldExplode()
                    && enemyCombatSystem.beginExplosion(rat.getId())) {
                rushExplosionFuses.put(
                        rat.getId(),
                        RushExplodeBehavior.TEMP_FUSE_SECONDS
                );
            }
        }
    }

    /** 执行一次性爆炸结算，并通过 EnemyCombatSystem 正常处理孢鼠死亡。 */
    private void detonateRat(EnemyEntity rat, WorldView world) {
        if (rat == null || !rat.isAlive()) {
            return;
        }

        double explosionX = rat.getX();
        double explosionY = rat.getY();
        int damage = rat.getDamage();

        rushExplosionEffects.add(
                new DustExplosionEffect(explosionX, explosionY)
        );

        if (rushExplodeBehavior.isWithinExplosionRadius(
                explosionX, explosionY, BEACON_X, BEACON_Y
        )) {
            int remainingHp = world == null
                    ? 0
                    : Math.max(0, world.beaconHp() - damage);
            eventBus.publish(new GameEvent.BeaconDamaged(damage, remainingHp));
        }

        PlayerView lower = world == null ? PlayerView.inactive() : world.lower();
        if (lower != null && lower.active() && !lower.downed()
                && rushExplodeBehavior.isWithinExplosionRadius(
                        explosionX, explosionY, lower.x(), lower.y()
                )) {
            // PlayerView 是冻结 API 提供的只读快照；由下层控制器接入实际扣血回调。
            playerDamageHandler.accept(damage);
        }

        enemyCombatSystem.destroyEnemy(rat.getId());
    }

    /** 由下层控制器接入玩家受伤结算，不修改冻结的 PlayerView/GameEvent API。 */
    public void setPlayerDamageHandler(IntConsumer handler) {
        playerDamageHandler = Objects.requireNonNull(
                handler,
                "player damage handler must not be null"
        );
    }

    private void updateRushExplosionEffects(double dt) {
        Iterator<DustExplosionEffect> iterator =
                rushExplosionEffects.iterator();
        while (iterator.hasNext()) {
            DustExplosionEffect effect = iterator.next();
            effect.update(dt);
            if (effect.isFinished()) {
                iterator.remove();
            }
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

        // 绘制孢鼠自爆粒子（暖橙色，与灰螨尘爆区分）。
        for (DustExplosionEffect effect : rushExplosionEffects) {
            for (DustExplosionEffect.Particle particle : effect.getParticles()) {
                g.setFill(Color.color(1.0, 0.48, 0.12, particle.opacity()));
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
     * 供同包 WaveSpawner 使用的敌人生成入口。
     */
    EnemyEntity spawnEnemy(int enemyDefId, double x, double y, double radius) {
        return enemyCombatSystem.spawnEnemy(enemyDefId, x, y, radius);
    }

    public List<EnemyView> snapshotEnemies() {
        return enemyCombatSystem.snapshotEnemies();
    }

    int activeDustExplosionCount() {
        return dustExplosions.size();
    }

    int activeRushExplosionCount() {
        return rushExplosionEffects.size();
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
