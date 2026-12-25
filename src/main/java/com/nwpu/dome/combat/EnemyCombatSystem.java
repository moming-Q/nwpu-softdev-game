
package com.nwpu.dome.combat;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameSystem;
import com.nwpu.dome.api.WorldView;
import com.nwpu.dome.engine.SpatialHashGrid;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * M3 敌人战斗系统核心。
 *
 * 职责：
 * 1. 根据配置创建和管理敌人实例。
 * 2. 统一更新敌人控制效果和状态机。
 * 3. 维护敌人的空间哈希索引。
 * 4. 处理单体伤害、范围伤害和状态效果请求。
 * 5. 处理敌人破绽、护盾破除和死亡事件。
 * 6. 向其他模块提供只读 EnemyView 快照。
 *
 * 不负责：
 * 1. 波次生成与调度。
 * 2. Boss 专属阶段控制。
 * 3. 信标伤害结算。
 * 4. 尚未确认规则的元素伤害倍率计算。
 * 5. 阵营之间的特殊克制计算。
 */
public final class EnemyCombatSystem implements GameSystem {

    /**
     * 包内扩展钩子接口：仅在 {@link CombatArenaSystem} 装配时启用。
     * 未设置时 {@link EnemyCombatSystem} 保持 100% 原始逻辑，确保既有单测零影响。
     */
    interface CombatHooks {
        record DamageDecision(int hpDamage, boolean breakStrike, boolean breakStrikeAlreadyPublished) {
        }

        default void onBeforeStatus(EnemyEntity enemy, Element element, double seconds) {
        }

        default boolean overridesDefaultStatus(EnemyEntity enemy, Element element) {
            return false;
        }

        default DamageDecision resolveDamage(EnemyEntity enemy, int baseAmount, Element element, boolean fromMelee) {
            return null;
        }

        default void onAfterDamage(EnemyEntity enemy, int actualDamage, Element element, boolean fromMelee) {
        }

        default void onEnemyDied(EnemyEntity enemy, boolean byMelee) {
        }

        default int getShieldHp(EnemyEntity enemy) {
            return 0;
        }

        default int getBossPhase(EnemyEntity enemy) {
            return 0;
        }
    }

    /** 默认空间网格单元边长。 */
    private static final double DEFAULT_CELL_SIZE = 128.0;

    private final EventBus eventBus;

    private final Map<Integer, ConfigRepository.EnemyDef> definitions;

    private final Map<Integer, EnemyEntity> enemies = new HashMap<>();

    private final Map<Integer, Double> enemyRadii = new HashMap<>();

    private final EnemyStateMachine stateMachine =
            new EnemyStateMachine();

    private final SpatialHashGrid<EnemyEntity> spatialGrid;

    /** 范围查询使用的复用列表。 */
    private final List<EnemyEntity> queryBuffer =
            new ArrayList<>();

    private CombatHooks combatHooks;

    private int nextEnemyId = 1;

    public EnemyCombatSystem(
            EventBus eventBus,
            ConfigRepository configRepository
    ) {
        this(eventBus, configRepository, DEFAULT_CELL_SIZE);
    }

    public EnemyCombatSystem(
            EventBus eventBus,
            ConfigRepository configRepository,
            double cellSize
    ) {
        this.eventBus = Objects.requireNonNull(
                eventBus,
                "eventBus must not be null"
        );

        Objects.requireNonNull(
                configRepository,
                "configRepository must not be null"
        );

        if (!Double.isFinite(cellSize) || cellSize <= 0.0) {
            throw new IllegalArgumentException(
                    "cellSize must be finite and positive"
            );
        }

        this.spatialGrid = new SpatialHashGrid<>(cellSize);

        this.definitions = loadDefinitions(configRepository);

        subscribeEvents();

        rebuildSpatialIndex();
    }

    /**
     * 加载敌人静态配置，并检查重复配置 ID。
     */
    private static Map<Integer, ConfigRepository.EnemyDef> loadDefinitions(
            ConfigRepository repository
    ) {
        List<ConfigRepository.EnemyDef> loaded =
                Objects.requireNonNull(
                        repository.loadEnemies(),
                        "enemy definitions must not be null"
                );

        Map<Integer, ConfigRepository.EnemyDef> result =
                new HashMap<>();

        for (ConfigRepository.EnemyDef definition : loaded) {

            Objects.requireNonNull(
                    definition,
                    "enemy definition must not be null"
            );

            if (definition.id() <= 0) {
                throw new IllegalArgumentException(
                        "enemy definition ID must be positive"
                );
            }

            if (definition.hp() <= 0) {
                throw new IllegalArgumentException(
                        "enemy HP must be positive"
                );
            }

            if (result.putIfAbsent(
                    definition.id(),
                    definition
            ) != null) {
                throw new IllegalArgumentException(
                        "duplicate enemy definition ID: "
                                + definition.id()
                );
            }
        }

        return Map.copyOf(result);
    }

    /**
     * 订阅跨模块敌人战斗事件。
     */
    private void subscribeEvents() {

        eventBus.subscribe(
                GameEvent.StatusRequest.class,
                this::handleStatusRequest
        );

        eventBus.subscribe(
                GameEvent.DamageRequest.class,
                this::handleDamageRequest
        );

        eventBus.subscribe(
                GameEvent.AreaEffectRequest.class,
                this::handleAreaEffectRequest
        );
    }

    /**
     * 挂载包内战斗扩展钩子（传 null 恢复默认行为）。
     */
    void setCombatHooks(CombatHooks hooks) {
        this.combatHooks = hooks;
    }

    /**
     * 对外提供显式空间哈希重建入口，供总控在批量移动实体后同步索引。
     */
    void refreshSpatialIndex() {
        rebuildSpatialIndex();
    }

    /**
     * 按实体 ID 升序返回全部存活敌人列表，保证确定性遍历顺序。
     */
    List<EnemyEntity> getAliveEnemiesSorted() {
        List<EnemyEntity> alive = new ArrayList<>();
        for (EnemyEntity enemy : enemies.values()) {
            if (enemy.isAlive()) {
                alive.add(enemy);
            }
        }
        alive.sort(Comparator.comparingInt(EnemyEntity::getId));
        return alive;
    }

    /**
     * 直接结算破防/打断等附加伤害（不重复套用护盾减伤或破绽倍率），确保击杀正常走死亡与奖励事件管线。
     */
    int applyDirectBonusDamage(int enemyId, int amount, Element element, boolean fromMelee) {
        if (amount <= 0) {
            return 0;
        }
        EnemyEntity enemy = enemies.get(enemyId);
        if (enemy == null || !enemy.isAlive()) {
            return 0;
        }
        double deathX = enemy.getX();
        double deathY = enemy.getY();
        int actualDamage = enemy.takeDamage(amount);
        if (actualDamage <= 0) {
            return 0;
        }
        if (combatHooks != null) {
            combatHooks.onAfterDamage(enemy, actualDamage, element, fromMelee);
        }
        if (!enemy.isAlive()) {
            stateMachine.remove(enemy);
            if (combatHooks != null) {
                combatHooks.onEnemyDied(enemy, fromMelee);
            }
            eventBus.publish(
                    new GameEvent.EnemyKilled(
                            enemy.getId(),
                            enemy.getEnemyDefId(),
                            deathX,
                            deathY,
                            enemy.getBlueDustReward(),
                            enemy.getScoreReward(),
                            fromMelee
                    )
            );
            rebuildSpatialIndex();
        }
        return actualDamage;
    }

    /**
     * 根据敌人配置 ID 创建一个敌人实例。
     *
     * @param enemyDefId 配置中的敌人 ID
     * @param x 初始 X 坐标
     * @param y 初始 Y 坐标
     * @param radius 碰撞半径
     * @return 创建的敌人实体
     */
    public EnemyEntity spawnEnemy(
            int enemyDefId,
            double x,
            double y,
            double radius
    ) {
        ConfigRepository.EnemyDef definition =
                definitions.get(enemyDefId);

        if (definition == null) {
            throw new IllegalArgumentException(
                    "unknown enemy definition ID: " + enemyDefId
            );
        }

        validateRadius(radius);

        if (nextEnemyId <= 0
                || nextEnemyId == Integer.MAX_VALUE) {
            throw new IllegalStateException(
                    "enemy instance ID exhausted"
            );
        }

        int id = nextEnemyId++;

        EnemyEntity enemy = new EnemyEntity(
                id,
                definition,
                x,
                y
        );

        stateMachine.onSpawn(enemy);

        enemies.put(id, enemy);

        enemyRadii.put(id, radius);

        rebuildSpatialIndex();

        return enemy;
    }

    /**
     * 根据实例 ID 查找敌人。
     */
    public EnemyEntity getEnemy(int enemyId) {
        return enemies.get(enemyId);
    }

    /**
     * 让指定孢鼠进入自爆状态。重复调用或对死亡实体调用均不会成功。
     */
    public boolean beginExplosion(int enemyId) {
        EnemyEntity enemy = enemies.get(enemyId);
        if (enemy == null || !enemy.isAlive()
                || enemy.getEnemyDefId() != 3
                || !"RUSH_EXPLODE".equals(enemy.getBehavior())
                || enemy.getState() == EnemyState.EXPLODING) {
            return false;
        }
        stateMachine.beginExplosion(enemy);
        return enemy.getState() == EnemyState.EXPLODING;
    }

    /**
     * 通过统一伤害入口结束指定敌人，确保正常发布 EnemyKilled 奖励事件。
     */
    public boolean destroyEnemy(int enemyId) {
        EnemyEntity enemy = enemies.get(enemyId);
        if (enemy == null || !enemy.isAlive()) {
            return false;
        }
        applyDamage(enemy, enemy.getHp(), false);
        return !enemy.isAlive();
    }

    /**
     * 获取当前存活敌人的数量。
     */
    public int getAliveEnemyCount() {

        int count = 0;

        for (EnemyEntity enemy : enemies.values()) {
            if (enemy.isAlive()) {
                count++;
            }
        }

        return count;
    }

    /**
     * 移除指定敌人及其状态机数据。
     */
    public boolean removeEnemy(int enemyId) {

        EnemyEntity enemy = enemies.remove(enemyId);

        if (enemy == null) {
            return false;
        }

        enemyRadii.remove(enemyId);

        stateMachine.remove(enemy);

        rebuildSpatialIndex();

        return true;
    }

    /**
     * 处理其他模块发送的状态效果请求。
     */
    private void handleStatusRequest(
            GameEvent.StatusRequest request
    ) {
        Objects.requireNonNull(
                request,
                "request must not be null"
        );

        EnemyEntity enemy = enemies.get(
                request.targetEnemyId()
        );

        if (enemy == null || !enemy.isAlive()) {
            return;
        }

        Element element = Objects.requireNonNull(
                request.element(),
                "status element must not be null"
        );

        double seconds = request.seconds();

        validateDuration(seconds);

        applyStatus(enemy, element, seconds);
    }

    /**
     * 处理单体伤害请求。
     *
     * 由 M3 统一结算敌人生命值。
     */
    private void handleDamageRequest(
            GameEvent.DamageRequest request
    ) {
        Objects.requireNonNull(
                request,
                "damage request must not be null"
        );

        if (request.baseAmount() < 0) {
            throw new IllegalArgumentException(
                    "damage amount must not be negative"
            );
        }

        if (combatHooks == null && !request.fromMelee()) {
            Objects.requireNonNull(
                    request.element(),
                    "damage element must not be null"
            );
        }

        EnemyEntity enemy = enemies.get(
                request.targetEnemyId()
        );

        if (enemy == null || !enemy.isAlive()) {
            return;
        }

        applyDamage(
                enemy,
                request.baseAmount(),
                request.element(),
                request.fromMelee()
        );
    }

    /**
     * 处理范围伤害请求。
     *
     * 通过空间哈希查询范围内敌人，
     * 再逐个执行状态效果和伤害结算。
     */
    private void handleAreaEffectRequest(
            GameEvent.AreaEffectRequest request
    ) {
        Objects.requireNonNull(
                request,
                "area effect request must not be null"
        );

        if (!Double.isFinite(request.centerX())
                || !Double.isFinite(request.centerY())) {
            throw new IllegalArgumentException(
                    "area center must be finite"
            );
        }

        validateRadius(request.radius());

        if (request.baseAmount() < 0) {
            throw new IllegalArgumentException(
                    "area damage must not be negative"
            );
        }

        Element element = Objects.requireNonNull(
                request.element(),
                "area effect element must not be null"
        );

        Objects.requireNonNull(
                request.faction(),
                "area effect faction must not be null"
        );

        double seconds = request.statusSeconds();

        validateDuration(seconds);

        List<EnemyEntity> targets = new ArrayList<>(queryEnemies(
                request.centerX(),
                request.centerY(),
                request.radius()
        ));
        targets.sort(Comparator.comparingInt(EnemyEntity::getId));

        for (EnemyEntity enemy : targets) {

            if (!enemy.isAlive()) {
                continue;
            }

            // 先处理元素对应的状态效果。
            applyStatus(enemy, element, seconds);

            // 范围伤害不是近战攻击。
            applyDamage(
                    enemy,
                    request.baseAmount(),
                    element,
                    false
            );
        }
    }

    /**
     * 统一处理敌人状态效果。
     */
    private void applyStatus(
            EnemyEntity enemy,
            Element element,
            double seconds
    ) {
        if (!enemy.isAlive()) {
            return;
        }

        if (combatHooks != null) {
            combatHooks.onBeforeStatus(enemy, element, seconds);
            if (combatHooks.overridesDefaultStatus(enemy, element)) {
                return;
            }
        }

        switch (element) {

            // 高热净化：破除锈犬护盾。
            case PURIFY_HEAT ->
                    stateMachine.breakArmor(enemy);

            // 孢子减速。
            case SPORE_SLOW ->
                    enemy.applySlow(seconds);

            // 声波眩晕。
            case SONIC_STUN ->
                    enemy.applyStun(seconds);

            // 气浪击退：击落空中敌人。
            case GALE_KNOCKBACK ->
                    stateMachine.knockDown(enemy);
        }
    }

    /**
     * 统一处理敌人生命值伤害。
     *
     * 规则：
     * 1. 近战命中有护盾的敌人时，先破除护盾。
     * 2. 近战命中处于控场状态的敌人时，触发双倍破绽伤害。
     * 3. 普通伤害不额外添加未经确认的元素倍率。
     * 4. 敌人死亡时发布 EnemyKilled。
     */
    private void applyDamage(
            EnemyEntity enemy,
            int baseAmount,
            boolean fromMelee
    ) {
        applyDamage(enemy, baseAmount, null, fromMelee);
    }

    private void applyDamage(
            EnemyEntity enemy,
            int baseAmount,
            Element element,
            boolean fromMelee
    ) {
        if (!enemy.isAlive() || baseAmount == 0) {
            return;
        }

        // 非近战命中代表上层攻击；闪蛾被命中后落地 3 秒。
        if (!fromMelee && enemy.getEnemyDefId() == 2 && enemy.isAirborne()) {
            stateMachine.knockDown(enemy);
        }

        if (combatHooks != null) {
            CombatHooks.DamageDecision decision =
                    combatHooks.resolveDamage(enemy, baseAmount, element, fromMelee);
            int hpDamage = decision != null ? Math.max(0, decision.hpDamage()) : baseAmount;
            boolean breakStrike = decision != null && decision.breakStrike();
            boolean breakAlreadyPublished = decision != null && decision.breakStrikeAlreadyPublished();

            double deathX = enemy.getX();
            double deathY = enemy.getY();
            int actualDamage = hpDamage > 0 ? enemy.takeDamage(hpDamage) : 0;

            if (breakStrike && !breakAlreadyPublished && actualDamage > 0) {
                eventBus.publish(
                        new GameEvent.BreakStrikeTriggered(
                                enemy.getId(),
                                deathX,
                                deathY,
                                actualDamage
                        )
                );
            }

            if (actualDamage > 0) {
                combatHooks.onAfterDamage(enemy, actualDamage, element, fromMelee);
            }

            if (!enemy.isAlive()) {
                stateMachine.remove(enemy);
                combatHooks.onEnemyDied(enemy, fromMelee);
                eventBus.publish(
                        new GameEvent.EnemyKilled(
                                enemy.getId(),
                                enemy.getEnemyDefId(),
                                deathX,
                                deathY,
                                enemy.getBlueDustReward(),
                                enemy.getScoreReward(),
                                fromMelee
                        )
                );
                rebuildSpatialIndex();
            }
            return;
        }

        // 近战攻击可以破除锈犬护盾。
        if (fromMelee && enemy.isShielded()) {
            stateMachine.breakArmor(enemy);
        }

        // 控场状态下的近战攻击触发破绽双倍伤害。
        boolean breakStrike =
                fromMelee && (enemy.isStunned() || enemy.isSlowed());

        int finalDamage = breakStrike
                ? doubleDamageSafely(baseAmount)
                : baseAmount;

        // 保存死亡前的位置，用于死亡事件。
        double deathX = enemy.getX();
        double deathY = enemy.getY();

        int actualDamage = enemy.takeDamage(finalDamage);

        if (actualDamage <= 0) {
            return;
        }

        // 破绽事件供音效、特效和受击反馈系统使用。
        if (breakStrike) {
            eventBus.publish(
                    new GameEvent.BreakStrikeTriggered(
                            enemy.getId(),
                            deathX,
                            deathY,
                            actualDamage
                    )
            );
        }

        // 只在敌人真正死亡时发布一次死亡事件。
        if (!enemy.isAlive()) {

            stateMachine.remove(enemy);

            eventBus.publish(
                    new GameEvent.EnemyKilled(
                            enemy.getId(),
                            enemy.getEnemyDefId(),
                            deathX,
                            deathY,
                            enemy.getBlueDustReward(),
                            enemy.getScoreReward(),
                            fromMelee
                    )
            );

            // 死亡实体不再参与空间查询。
            rebuildSpatialIndex();
        }
    }

    /**
     * 安全计算双倍伤害，避免 int 溢出。
     */
    private static int doubleDamageSafely(int damage) {

        if (damage > Integer.MAX_VALUE / 2) {
            return Integer.MAX_VALUE;
        }

        return damage * 2;
    }

    /**
     * 每帧更新敌人控制计时和状态机。
     */
    @Override
    public void update(double dt, WorldView world) {

        if (!Double.isFinite(dt) || dt < 0.0) {
            throw new IllegalArgumentException(
                    "dt must be finite and non-negative"
            );
        }

        for (EnemyEntity enemy : enemies.values()) {

            if (!enemy.isAlive()) {
                stateMachine.remove(enemy);
                continue;
            }

            enemy.updateControlTimers(dt);

            stateMachine.update(enemy, dt);
        }

        rebuildSpatialIndex();
    }

    /**
     * 重建空间索引。
     *
     * SpatialHashGrid 当前采用 clear + insert 的方式更新位置，
     * 不需要修改其冻结实现。
     */
    private void rebuildSpatialIndex() {

        spatialGrid.clear();

        for (EnemyEntity enemy : enemies.values()) {

            if (!enemy.isAlive()) {
                continue;
            }

            double radius = enemyRadii.getOrDefault(
                    enemy.getId(),
                    0.0
            );

            spatialGrid.insert(
                    enemy,
                    enemy.getX(),
                    enemy.getY(),
                    radius
            );
        }
    }

    /**
     * 查询指定圆形范围内的存活敌人。
     *
     * 查询结果会考虑敌人的碰撞半径。
     * 返回独立列表，调用方可以安全保存查询结果。
     */
    public List<EnemyEntity> queryEnemies(
            double x,
            double y,
            double radius
    ) {
        if (!Double.isFinite(x)
                || !Double.isFinite(y)
                || !Double.isFinite(radius)
                || radius < 0.0) {
            throw new IllegalArgumentException(
                    "query coordinates and radius must be finite; "
                            + "radius must be non-negative"
            );
        }

        spatialGrid.queryCircleInto(
                x,
                y,
                radius,
                queryBuffer
        );

        List<EnemyEntity> result = new ArrayList<>();

        for (EnemyEntity enemy : queryBuffer) {
            if (enemy.isAlive()) {
                result.add(enemy);
            }
        }

        return List.copyOf(result);
    }

    /**
     * 获取空间查询最近一次检测的候选条目数。
     */
    public long getLastCandidatesChecked() {
        return spatialGrid.getLastCandidatesChecked();
    }

    /**
     * 开启或关闭空间哈希加速。
     */
    public void setSpatialHashEnabled(boolean enabled) {

        spatialGrid.setEnabled(enabled);

        rebuildSpatialIndex();
    }

    public boolean isSpatialHashEnabled() {
        return spatialGrid.isEnabled();
    }

    /**
     * 生成供 BattleWorld 使用的只读敌人快照。
     *
     * 当前护盾血量和 Boss 阶段由后续专属系统接入，
     * 因此暂时使用 0，不在此处伪造运行时数据。
     */
    public List<EnemyView> snapshotEnemies() {
        List<EnemyEntity> sorted = getAliveEnemiesSorted();
        List<EnemyView> snapshots = new ArrayList<>(sorted.size());

        for (EnemyEntity enemy : sorted) {
            int shieldHp = combatHooks != null ? combatHooks.getShieldHp(enemy) : 0;
            int bossPhase = combatHooks != null ? combatHooks.getBossPhase(enemy) : 0;

            snapshots.add(
                    new EnemyView(
                            enemy.getId(),
                            enemy.getEnemyDefId(),
                            enemy.getName(),
                            enemy.getX(),
                            enemy.getY(),
                            enemyRadii.getOrDefault(
                                    enemy.getId(),
                                    0.0
                            ),
                            enemy.getHp(),
                            enemy.getMaxHp(),
                            enemy.isAirborne(),
                            enemy.isShielded(),
                            shieldHp,
                            enemy.isStunned(),
                            enemy.isSlowed(),
                            enemy.isBoss(),
                            bossPhase
                    )
            );
        }

        return List.copyOf(snapshots);
    }

    /**
     * 返回当前敌人实例总数，包含尚未移除的死亡实体。
     */
    public int size() {
        return enemies.size();
    }

    /**
     * 校验碰撞半径。
     */
    private static void validateRadius(double radius) {

        if (!Double.isFinite(radius) || radius < 0.0) {
            throw new IllegalArgumentException(
                    "radius must be finite and non-negative"
            );
        }
    }

    /**
     * 校验状态效果持续时间。
     */
    private static void validateDuration(double seconds) {

        if (!Double.isFinite(seconds) || seconds < 0.0) {
            throw new IllegalArgumentException(
                    "duration must be finite and non-negative"
            );
        }
    }
}
