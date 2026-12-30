package com.nwpu.dome.system;

import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.IOException;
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
    /** 界面切换柔和淡入过渡时长（毫秒，纯 Opacity 驱动，严禁 setEffect）。 */
    public static final double PAGE_FADE_DURATION_MS = 160.0;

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
    private final StackPane root;
    private final Scene scene;
    private final Path replayDirectory;

    private UserSession session;
    private BattleRequest lastRequest;
    private BattleOutcome pendingOutcome;
    private EndlessRecordStore.RecordUpdate pendingEndlessUpdate;
    private boolean pendingSaved;
    private String pendingError;
    private FadeTransition activePageFade;

    /**
     * 异步启动句柄：支持在启动加载尚未完成时安全退出并取消后台守护任务。
     */
    public static final class BootHandle {
        private volatile Task<?> bootTask;
        private volatile AppShellNavigator navigator;

        void attachNavigator(AppShellNavigator nav) {
            this.navigator = nav;
        }

        public void dispose() {
            Task<?> t = bootTask;
            if (t != null && t.isRunning()) {
                t.cancel(true);
            }
            AppShellNavigator nav = navigator;
            if (nav != null) {
                nav.dispose();
                navigator = null;
            }
        }
    }

    private record BootBundle(
            DatabaseBootstrap database,
            AuthService authService,
            SQLiteConfigRepository configRepository,
            ConfigAdminService configAdminService,
            OperationLogDao operationLogDao,
            MatchRecordDao matchRecordDao,
            StatsDao statsDao,
            EngineBattleStarter battleStarter,
            Path replayDirectory,
            UserSession playtestSession
    ) {
    }

    /**
     * 80ms 内优先弹出 60FPS {@link SplashLoadingPane}，并在后台守护线程串行完成
     * SQLite 初始化（严格在进入主菜单前释放锁）与全部重资源预加载。
     */
    public static BootHandle launchWithSplash(Stage stage) {
        Objects.requireNonNull(stage, "stage");
        BootHandle handle = new BootHandle();
        StackPane shellRoot = new StackPane();
        SplashLoadingPane splash = new SplashLoadingPane(true);
        shellRoot.getChildren().setAll(splash);

        boolean undecorated = DarkWindowChrome.tryApplyUndecorated(stage);
        Parent scaledRoot = ViewportScaler.wrap(shellRoot);
        Parent chromeRoot = undecorated ? DarkWindowChrome.wrap(stage, scaledRoot) : scaledRoot;
        StackPane sceneOverlayRoot = new StackPane(chromeRoot);
        double initH = undecorated ? (720.0 + DarkWindowChrome.TITLE_BAR_HEIGHT) : 720.0;
        Scene scene = new Scene(sceneOverlayRoot, 1280, initH);
        SystemStyles.apply(scene);
        TacticalCursorFactory.applyToScene(scene);
        ViewportScaler.installFullscreenHotkeys(scene, stage);

        stage.setMinWidth(1100);
        stage.setMinHeight(undecorated ? 730 : 700);
        stage.setTitle(PlaytestMode.isEnabled() ? "地穹之上 · 试玩测试版" : "地穹之上 · 登入");
        stage.setScene(scene);
        if (!stage.isShowing()) {
            stage.show();
        }
        stage.centerOnScreen();
        ViewportScaler.configureStageForFullscreen(stage, true);

        Task<BootBundle> task = new Task<>() {
            @Override
            protected BootBundle call() throws Exception {
                splash.updateProgress(0.05, "校准地穹裂隙坐标 · 核验本地档案库");
                DatabaseBootstrap db;
                Path replayDir;
                try {
                    db = DatabaseBootstrap.defaultUserDatabase();
                    db.initializeSchemaAndSeed();
                    replayDir = Path.of(System.getProperty("user.home"), ".above-the-dome", "replays");
                } catch (IOException | SQLException ex) {
                    if (!PlaytestMode.isEnabled()) {
                        throw ex;
                    }
                    LOGGER.log(Level.FINE, "试玩模式默认存档目录不可写，已回退至本地临时目录", ex);
                    Path fallbackDir = Path.of(System.getProperty("java.io.tmpdir"), "above-the-dome-playtest");
                    db = new DatabaseBootstrap(fallbackDir.resolve("dome.db"));
                    db.initializeSchemaAndSeed();
                    replayDir = fallbackDir.resolve("replays");
                }
                AuthService auth = new AuthService(db);
                auth.ensureDefaultAccounts();
                SQLiteConfigRepository cfg = new SQLiteConfigRepository(db);
                OperationLogDao opLog = new OperationLogDao(db);
                ConfigAdminService cfgAdmin = new ConfigAdminService(db, cfg, opLog);
                MatchRecordDao matchDao = new MatchRecordDao(db);
                StatsDao stats = new StatsDao(db);
                UserSession ptSession = PlaytestMode.isEnabled() ? auth.loginDemoAccount("pioneer07") : null;
                splash.updateProgress(0.20, "重构前哨信标与塔罗阵列");

                EngineBattleStarter starter = new EngineBattleStarter(cfg, true);
                starter.preloadResourcesStaged((p, label) ->
                        splash.updateProgress(0.20 + p * 0.72, label));
                UiSupport.preloadFlowUiImages();
                splash.updateProgress(1.0, "地穹已就绪 · 接入前哨总控");
                return new BootBundle(db, auth, cfg, cfgAdmin, opLog, matchDao, stats, starter, replayDir, ptSession);
            }
        };
        handle.bootTask = task;

        task.setOnSucceeded(e -> {
            BootBundle bundle = task.getValue();
            AppShellNavigator nav = new AppShellNavigator(stage, shellRoot, scene, bundle);
            handle.attachNavigator(nav);
            splash.markBootReady(nav::enterInitialScreenAfterSplash);
        });
        task.setOnFailed(e -> {
            Throwable err = task.getException();
            LOGGER.log(Level.SEVERE, "异步启动加载失败", err);
            splash.stop();
            javafx.scene.control.Alert alert = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.ERROR);
            alert.initOwner(stage);
            alert.setTitle("启动失败");
            alert.setHeaderText("无法初始化《地穹之上》运行环境");
            alert.setContentText(err != null ? err.getMessage() : "未知初始化异常");
            alert.showAndWait();
            Platform.exit();
        });

        Thread worker = new Thread(task, "dome-async-boot");
        worker.setDaemon(true);
        worker.start();
        return handle;
    }

    private AppShellNavigator(Stage stage, StackPane root, Scene scene, BootBundle bundle) {
        this.stage = Objects.requireNonNull(stage, "stage");
        this.root = Objects.requireNonNull(root, "root");
        this.scene = Objects.requireNonNull(scene, "scene");
        this.database = bundle.database();
        this.authService = bundle.authService();
        this.configRepository = bundle.configRepository();
        this.operationLogDao = bundle.operationLogDao();
        this.configAdminService = bundle.configAdminService();
        this.matchRecordDao = bundle.matchRecordDao();
        this.statsDao = bundle.statsDao();
        this.battleStarter = bundle.battleStarter();
        this.replayDirectory = bundle.replayDirectory();
        this.session = bundle.playtestSession();
        UiSupport.bindUiAudio(bundle.battleStarter().getAudioEngine());
    }

    private void enterInitialScreenAfterSplash() {
        if (PlaytestMode.isEnabled()) {
            ensurePlaytestSession();
            showMainMenu();
        } else {
            showLogin();
        }
    }

    public AppShellNavigator(Stage stage) throws Exception {
        this(stage, null);
    }

    public AppShellNavigator(Stage stage, BattleStarter battleStarter) throws Exception {
        this.stage = Objects.requireNonNull(stage, "stage");
        this.root = new StackPane();
        DatabaseBootstrap db;
        Path replayDir;
        try {
            db = DatabaseBootstrap.defaultUserDatabase();
            db.initializeSchemaAndSeed();
            replayDir = Path.of(System.getProperty("user.home"), ".above-the-dome", "replays");
        } catch (IOException | SQLException ex) {
            if (!PlaytestMode.isEnabled()) {
                throw ex;
            }
            LOGGER.log(Level.FINE, "试玩模式默认存档目录不可写，已回退至本地临时目录", ex);
            Path fallbackDir = Path.of(System.getProperty("java.io.tmpdir"), "above-the-dome-playtest");
            db = new DatabaseBootstrap(fallbackDir.resolve("dome.db"));
            db.initializeSchemaAndSeed();
            replayDir = fallbackDir.resolve("replays");
        }
        this.database = db;
        this.authService = new AuthService(database);
        this.authService.ensureDefaultAccounts();
        this.configRepository = new SQLiteConfigRepository(database);
        this.operationLogDao = new OperationLogDao(database);
        this.configAdminService = new ConfigAdminService(database, configRepository, operationLogDao);
        this.matchRecordDao = new MatchRecordDao(database);
        this.statsDao = new StatsDao(database);
        this.battleStarter = battleStarter == null ? new EngineBattleStarter(configRepository) : battleStarter;
        if (this.battleStarter instanceof EngineBattleStarter engineStarter) {
            UiSupport.bindUiAudio(engineStarter.getAudioEngine());
        }
        this.replayDirectory = replayDir;
        boolean undecorated = DarkWindowChrome.tryApplyUndecorated(stage);
        Parent scaledRoot = ViewportScaler.wrap(root);
        Parent chromeRoot = undecorated ? DarkWindowChrome.wrap(stage, scaledRoot) : scaledRoot;
        double initH = undecorated ? (720.0 + DarkWindowChrome.TITLE_BAR_HEIGHT) : 720.0;
        this.scene = new Scene(new StackPane(chromeRoot), 1280, initH);
        SystemStyles.apply(scene);
        TacticalCursorFactory.applyToScene(scene);
        ViewportScaler.installFullscreenHotkeys(scene, stage);
        stage.setMinWidth(1100);
        stage.setMinHeight(undecorated ? 730 : 700);
        stage.setTitle(PlaytestMode.isEnabled() ? "地穹之上 · 试玩测试版" : "地穹之上 · 登入");
    }

    /**
     * 显示登录页并将应用外壳装到 Stage。M1 的主应用可以只调用这一行完成接入。
     * 外部试玩模式下自动静默载入内置玩家会话并直达纯游戏主菜单。
     */
    public void start() {
        if (PlaytestMode.isEnabled()) {
            ensurePlaytestSession();
            showMainMenu();
        } else {
            showLogin();
        }
        stage.setScene(scene);
        if (!stage.isShowing()) {
            stage.show();
        }
        stage.centerOnScreen();
        ViewportScaler.configureStageForFullscreen(stage, true);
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

    private void ensurePlaytestSession() {
        if (session == null) {
            session = authService.loginDemoAccount("pioneer07");
        }
    }

    private void showLogin() {
        if (PlaytestMode.isEnabled()) {
            ensurePlaytestSession();
            showMainMenu();
            return;
        }
        stopBattleAndPlayMenuBgm();
        session = null;
        showPage(new LoginPane(authService, this::onAuthenticated, this::showRegister), "登入");
    }

    private void showRegister() {
        if (PlaytestMode.isEnabled()) {
            ensurePlaytestSession();
            showMainMenu();
            return;
        }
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
        boolean playtest = PlaytestMode.isEnabled();
        if (playtest) {
            ensurePlaytestSession();
        } else if (session == null) {
            showLogin();
            return;
        }
        MainMenuPane pane = new MainMenuPane(
                session,
                this::showLevelSelect,
                this::startTutorial,
                this::showCodex,
                this::showDashboard,
                this::showAdmin,
                playtest ? this::exitApplication : this::logout);
        showPage(pane, playtest ? "试玩测试版" : "总控台");
    }

    private void showCodex() {
        if (session == null) {
            showLogin();
            return;
        }
        com.nwpu.dome.engine.AssetManager sharedAssets = null;
        com.nwpu.dome.engine.AudioEngine sharedAudio = null;
        if (battleStarter instanceof EngineBattleStarter engineStarter) {
            sharedAssets = engineStarter.getAssetManager();
            sharedAudio = engineStarter.getAudioEngine();
        }
        showPage(new CodexPane(session, configRepository, sharedAssets, sharedAudio, this::showMainMenu), "落灰原博物志");
    }

    private void showLevelSelect() {
        stopBattleAndPlayMenuBgm();
        if (session == null || !session.canPlay()) {
            showDenied("当前账号没有进入对局的权限");
            return;
        }
        Map<Integer, Integer> bestScores = loadCurrentUserBestScores(session);
        EndlessRecordStore.EndlessRecord endlessRecord = EndlessRecordStore.loadDefault();
        showPage(new LevelSelectPane(configRepository, session, this::startBattle, this::showMainMenu,
                bestScores, this::startTutorial, endlessRecord), "关卡选择");
    }

    /** 启动 0-0 前哨战术演练（答辩版与外部试玩版均可用，不写入 match_record 战绩表）。 */
    public void startTutorial() {
        if (PlaytestMode.isEnabled()) {
            ensurePlaytestSession();
        } else if (session == null) {
            showLogin();
            return;
        }
        if (!session.canPlay()) {
            showDenied("当前账号没有进入演练的权限");
            return;
        }
        if (battleStarter instanceof EngineBattleStarter engineStarter) {
            SceneCurtainTransition.play(stage, "0-0 · 前哨战术演练", () -> {
                try {
                    engineStarter.startTutorial(
                            stage,
                            () -> startBattle(new BattleRequest(1, EngineBattleStarter.resolvePostTutorialRecommendedMode())),
                            this::showLevelSelect
                    );
                } catch (RuntimeException ex) {
                    UiSupport.error(stage, "演练启动失败", ex.getMessage());
                    showLevelSelect();
                }
            });
        } else {
            showLevelSelect();
        }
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
        if (PlaytestMode.isEnabled()) {
            showMainMenu();
            return;
        }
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
        if (PlaytestMode.isEnabled()) {
            showMainMenu();
            return;
        }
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

    private static String resolveCurtainSubtitle(BattleRequest request) {
        if (request == null) {
            return "地 穹 之 上";
        }
        if (request.endless()) {
            return "无尽深渊 · ENDLESS";
        }
        return switch (request.levelId()) {
            case 1 -> "1-1 · 灰井出口";
            case 2 -> "1-2 · 玻璃化公路";
            case 3 -> "1-3 · 潮喉沙渊";
            default -> "落 灰 原 战 区";
        };
    }

    private void showMainMenuWithCurtain() {
        SceneCurtainTransition.play(stage, "返回前哨总控", this::showMainMenu);
    }

    private void startBattle(BattleRequest request) {
        if (session == null) {
            showLogin();
            return;
        }
        this.lastRequest = request;
        SceneCurtainTransition.play(stage, resolveCurtainSubtitle(request), () -> {
            try {
                battleStarter.startBattle(stage, request, this::showMainMenuWithCurtain, this::onBattleFinished);
            } catch (RuntimeException ex) {
                UiSupport.error(stage, "战斗启动失败", ex.getMessage());
                showMainMenu();
            }
        });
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
            pendingError = PlaytestMode.isEnabled() ? null : "当前没有可保存的结算记录";
            return;
        }
        if (pendingOutcome.endless()) {
            pendingEndlessUpdate = EndlessRecordStore.recordDefaultRun(
                    pendingOutcome.endlessWaveReached(),
                    pendingOutcome.result().finalScore());
            pendingSaved = true;
            pendingError = null;
            return;
        }
        pendingEndlessUpdate = null;
        try {
            matchRecordDao.saveMatch(session, pendingOutcome.result(), pendingOutcome.replayLog(),
                    replayDirectory, gameVersion());
            pendingSaved = true;
            pendingError = null;
        } catch (Exception ex) {
            pendingSaved = false;
            if (PlaytestMode.isEnabled()) {
                LOGGER.log(Level.FINE, "试玩模式保存本地最高分失败，已静默忽略", ex);
                pendingError = null;
            } else {
                pendingError = ex.getMessage();
            }
        }
    }

    private void showResult() {
        if (pendingOutcome == null || session == null) {
            showMainMenu();
            return;
        }
        if (battleStarter instanceof EngineBattleStarter engineStarter) {
            if (pendingOutcome.result() != null && pendingOutcome.result().victory()) {
                engineStarter.playVictoryBgm();
            } else {
                engineStarter.playDefeatBgm();
            }
        }
        ResultPane pane = pendingOutcome.endless()
                ? new ResultPane(
                pendingOutcome.result(),
                session,
                pendingSaved,
                pendingError,
                pendingOutcome.endlessWaveReached(),
                pendingEndlessUpdate != null ? pendingEndlessUpdate.record() : EndlessRecordStore.loadDefault(),
                pendingEndlessUpdate != null && pendingEndlessUpdate.isNewRecord(),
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
                this::showMainMenuWithCurtain)
                : new ResultPane(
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
                this::showMainMenuWithCurtain);
        showPage(pane, "战后结算");
    }

    private void stopBattleAndPlayMenuBgm() {
        if (battleStarter instanceof EngineBattleStarter engineStarter) {
            engineStarter.stopActiveBattle();
            engineStarter.playMenuBgm();
        }
    }

    private void exitApplication() {
        dispose();
        Platform.exit();
    }

    private void logout() {
        if (PlaytestMode.isEnabled()) {
            exitApplication();
            return;
        }
        authService.logout();
        session = null;
        pendingOutcome = null;
        showLogin();
    }

    /**
     * 对切入的非战斗页面施加 160ms 纯 {@code Opacity} 驱动柔和淡入过渡（{@code 0.0 -> 1.0, EASE_OUT}，
     * 严禁 {@code setEffect}，且在无头测试环境安全不阻塞）。
     */
    public static FadeTransition applyPageFadeIn(Parent page) {
        if (page == null) {
            return null;
        }
        page.setOpacity(0.0);
        FadeTransition fade = new FadeTransition(Duration.millis(PAGE_FADE_DURATION_MS), page);
        fade.setFromValue(0.0);
        fade.setToValue(1.0);
        fade.setInterpolator(Interpolator.EASE_OUT);
        try {
            fade.play();
        } catch (Throwable t) {
            LOGGER.log(Level.FINE, "无头环境下跳过页面淡入动画并恢复不透明度", t);
            page.setOpacity(1.0);
        }
        return fade;
    }

    private void showPage(Parent page, String title) {
        if (activePageFade != null) {
            try {
                activePageFade.stop();
            } catch (Throwable t) {
                LOGGER.log(Level.FINE, "停止上一段页面淡入动画时跳过异常", t);
            }
            activePageFade = null;
        }
        root.getChildren().setAll(page);
        activePageFade = applyPageFadeIn(page);
        stage.setTitle("地穹之上 · " + title);
        if (stage.getScene() != scene) {
            boolean wasFullScreen = stage.isFullScreen();
            stage.setScene(scene);
            if (wasFullScreen) {
                ViewportScaler.configureStageForFullscreen(stage, true);
            }
        }
    }

    private String gameVersion() {
        Package pkg = AppShellNavigator.class.getPackage();
        String version = pkg == null ? null : pkg.getImplementationVersion();
        return version == null || version.isBlank() ? "0.1.0-SNAPSHOT" : version;
    }
}
