package com.nwpu.dome.system;

import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * M4 非战斗界面导航器。
 *
 * <p>它把登录、注册、主菜单、选关、结算、统计看板与管理后台串成一个应用外壳；
 * M1 既可以直接实例化本类作为主界面，也可以只把 {@link #start()} 挂到现有 Stage 上。
 * 页面之间不互相 new，路由守卫统一走 {@link PermissionService}。</p>
 */
public final class AppShellNavigator {

    private static final Logger LOGGER = Logger.getLogger(AppShellNavigator.class.getName());

    private final Stage stage;
    private final DatabaseBootstrap database;
    private final AuthService authService;
    private final SQLiteConfigRepository configRepository;
    private final ConfigAdminService configAdminService;
    private final OperationLogDao operationLogDao;
    private final MatchRecordDao matchRecordDao;
    private final StatsDao statsDao;
    private final BattleStarter battleStarter;
    private final PermissionService permissionService = new PermissionService();
    private final StackPane root = new StackPane();
    private final Scene scene;
    private final Path replayDirectory;

    private UserSession session;
    private BattleRequest lastRequest;
    private BattleOutcome pendingOutcome;
    private boolean pendingSaved;
    private String pendingError;

    public AppShellNavigator(Stage stage) throws Exception {
        this(stage, null);
    }

    public AppShellNavigator(Stage stage, BattleStarter battleStarter) throws Exception {
        this.stage = Objects.requireNonNull(stage, "stage");
        this.database = DatabaseBootstrap.defaultUserDatabase();
        this.database.initializeSchemaAndSeed();
        this.authService = new AuthService(database);
        this.authService.ensureDefaultAccounts();
        this.configRepository = new SQLiteConfigRepository(database);
        this.operationLogDao = new OperationLogDao(database);
        this.configAdminService = new ConfigAdminService(database, configRepository, operationLogDao);
        this.matchRecordDao = new MatchRecordDao(database);
        this.statsDao = new StatsDao(database);
        this.battleStarter = battleStarter == null ? new EngineBattleStarter(configRepository) : battleStarter;
        this.replayDirectory = Path.of(System.getProperty("user.home"), ".above-the-dome", "replays");
        this.scene = new Scene(root, 1280, 720);
        SystemStyles.apply(scene);
        TacticalCursorFactory.applyToScene(scene);
        stage.setMinWidth(1100);
        stage.setMinHeight(700);
        stage.setTitle("地穹之上 · 登入");
    }

    /**
     * 显示登录页并将应用外壳装到 Stage。M1 的主应用可以只调用这一行完成接入。
     */
    public void start() {
        showLogin();
        stage.setScene(scene);
        if (!stage.isShowing()) {
            stage.show();
        }
        stage.centerOnScreen();
    }

    public UserSession currentSession() {
        return session;
    }

    public SQLiteConfigRepository configRepository() {
        return configRepository;
    }

    public AuthService authService() {
        return authService;
    }

    /**
     * 安全释放外壳关联的战斗循环与音频资源（供主程序 stop 生命周期调用）。
     */
    public void dispose() {
        if (battleStarter instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception ex) {
                LOGGER.log(Level.FINE, "关闭战斗启动器资源时跳过异常", ex);
            }
        }
    }

    private void showLogin() {
        stopBattleAndPlayMenuBgm();
        session = null;
        showPage(new LoginPane(authService, this::onAuthenticated, this::showRegister), "登入");
    }

    private void showRegister() {
        stopBattleAndPlayMenuBgm();
        session = null;
        showPage(new RegisterPane(authService, this::onAuthenticated, this::showLogin), "注册");
    }

    private void onAuthenticated(UserSession authenticated) {
        this.session = authenticated;
        showMainMenu();
    }

    private void showMainMenu() {
        stopBattleAndPlayMenuBgm();
        if (session == null) {
            showLogin();
            return;
        }
        MainMenuPane pane = new MainMenuPane(
                session,
                this::showLevelSelect,
                this::showCodex,
                this::showDashboard,
                this::showAdmin,
                this::logout);
        showPage(pane, "总控台");
    }

    private void showCodex() {
        if (session == null) {
            showLogin();
            return;
        }
        com.nwpu.dome.engine.AssetManager sharedAssets = (battleStarter instanceof EngineBattleStarter engineStarter)
                ? engineStarter.getAssetManager()
                : null;
        showPage(new CodexPane(session, configRepository, sharedAssets, this::showMainMenu), "落灰原博物志");
    }

    private void showLevelSelect() {
        if (session == null || !session.canPlay()) {
            showDenied("当前账号没有进入对局的权限");
            return;
        }
        Map<Integer, Integer> bestScores = loadCurrentUserBestScores(session);
        showPage(new LevelSelectPane(configRepository, session, this::startBattle, this::showMainMenu, bestScores),
                "关卡选择");
    }

    private Map<Integer, Integer> loadCurrentUserBestScores(UserSession current) {
        Map<Integer, Integer> bestScores = new HashMap<>();
        try {
            List<MatchRecordDao.MatchRecordRow> rows = matchRecordDao.findRecent(current, 200);
            for (MatchRecordDao.MatchRecordRow row : rows) {
                if (row.userId() != current.userId() || !row.victory()) {
                    continue;
                }
                bestScores.merge(row.levelId(), row.score(), Math::max);
            }
        } catch (SQLException | RuntimeException ex) {
            LOGGER.log(Level.FINE, "读取当前用户关卡最高分失败，已忽略并继续打开选关页", ex);
        }
        return bestScores;
    }

    private void showDashboard() {
        if (session == null) {
            showLogin();
            return;
        }
        if (!session.hasPermission(Permission.STATS_SELF) && !session.hasPermission(Permission.STATS_ALL)) {
            showDenied("缺少权限: STATS_SELF 或 STATS_ALL");
            return;
        }
        showPage(new StatsDashboardPane(session, statsDao, configRepository, this::showMainMenu), "统计看板");
    }

    private void showAdmin() {
        if (session == null) {
            showLogin();
            return;
        }
        if (!permissionService.has(session, Permission.CONFIG_MANAGE)) {
            showDenied("缺少权限: CONFIG_MANAGE");
            return;
        }
        showPage(new AdminConfigPane(session, configAdminService, operationLogDao, this::showMainMenu), "管理后台");
    }

    private void showDenied(String message) {
        UiSupport.error(stage, "无法进入", message);
        showMainMenu();
    }

    private void startBattle(BattleRequest request) {
        if (session == null) {
            showLogin();
            return;
        }
        this.lastRequest = request;
        try {
            battleStarter.startBattle(stage, request, this::showMainMenu, this::onBattleFinished);
        } catch (RuntimeException ex) {
            UiSupport.error(stage, "战斗启动失败", ex.getMessage());
            showMainMenu();
        }
    }

    private void onBattleFinished(BattleOutcome outcome) {
        if (outcome == null || outcome.result() == null || outcome.replayLog() == null) {
            UiSupport.error(stage, "结算失败", "战斗层没有返回完整的结果或回放");
            showMainMenu();
            return;
        }
        pendingOutcome = outcome;
        savePendingOutcome();
        showResult();
    }

    private void savePendingOutcome() {
        if (pendingOutcome == null || session == null) {
            pendingSaved = false;
            pendingError = "当前没有可保存的结算记录";
            return;
        }
        try {
            matchRecordDao.saveMatch(session, pendingOutcome.result(), pendingOutcome.replayLog(),
                    replayDirectory, gameVersion());
            pendingSaved = true;
            pendingError = null;
        } catch (Exception ex) {
            pendingSaved = false;
            pendingError = ex.getMessage();
        }
    }

    private void showResult() {
        if (pendingOutcome == null || session == null) {
            showMainMenu();
            return;
        }
        ResultPane pane = new ResultPane(
                pendingOutcome.result(),
                session,
                pendingSaved,
                pendingError,
                () -> {
                    savePendingOutcome();
                    showResult();
                },
                () -> {
                    if (lastRequest != null) {
                        startBattle(lastRequest);
                    } else {
                        showLevelSelect();
                    }
                },
                this::showMainMenu);
        showPage(pane, "战后结算");
    }

    private void stopBattleAndPlayMenuBgm() {
        if (battleStarter instanceof EngineBattleStarter engineStarter) {
            engineStarter.stopActiveBattle();
            engineStarter.playMenuBgm();
        }
    }

    private void logout() {
        authService.logout();
        session = null;
        pendingOutcome = null;
        showLogin();
    }

    private void showPage(Parent page, String title) {
        root.getChildren().setAll(page);
        stage.setTitle("地穹之上 · " + title);
        if (stage.getScene() != scene) {
            stage.setScene(scene);
        }
    }

    private String gameVersion() {
        Package pkg = AppShellNavigator.class.getPackage();
        String version = pkg == null ? null : pkg.getImplementationVersion();
        return version == null || version.isBlank() ? "0.1.0-SNAPSHOT" : version;
    }
}
