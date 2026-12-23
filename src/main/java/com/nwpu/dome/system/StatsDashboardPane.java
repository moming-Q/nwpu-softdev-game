package com.nwpu.dome.system;

import com.nwpu.dome.api.ConfigRepository;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableView;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 统计看板：玩家个人数据与管理员全服数据的展示层。
 *
 * <p>界面只接收已经由 DAO 按会话限定的数据；管理员/玩家标记只是可读反馈，
 * 真正的 user_id 过滤在 StatsDao 的 SQL 中强制完成。</p>
 */
public final class StatsDashboardPane extends BorderPane {

    private final UserSession session;
    private final StatsDao statsDao;

    private final ComboBox<LevelChoice> levelCombo = new ComboBox<>();
    private final ComboBox<String> resultCombo = new ComboBox<>();
    private final DatePicker fromDate = new DatePicker();
    private final DatePicker toDate = new DatePicker();
    private final Label errorLabel = UiSupport.errorLabel();
    private final ProgressIndicator loading = new ProgressIndicator();
    private final Button queryButton = UiSupport.primaryButton("查询");

    private final Label totalValue = new Label("—");
    private final Label winRateValue = new Label("—");
    private final Label durationValue = new Label("—");
    private final Label scoreValue = new Label("—");
    private final Label favoriteCardValue = new Label("—");
    private final Label scopeLabel = new Label();

    private final PieChart winPie = new PieChart();
    private final PieChart endingPie = new PieChart();
    private final BarChart<String, Number> cardBar = new BarChart<>(new CategoryAxis(), new NumberAxis());
    private final LineChart<String, Number> trendLine = new LineChart<>(new CategoryAxis(), new NumberAxis());
    private final TableView<StatsDao.RecentMatch> recentTable = new TableView<>();

    public StatsDashboardPane(UserSession session, StatsDao statsDao, ConfigRepository configRepository,
                              Runnable onBack) {
        this.session = session;
        this.statsDao = statsDao;
        getStyleClass().add("m4-root");
        setTop(UiSupport.topBar("战绩与统计看板", session, "返回主菜单", onBack));

        scopeLabel.setText(session.canViewAllStats() ? "管理员全服视图" : "我的数据（仅本人）");
        scopeLabel.getStyleClass().add("m4-chip");

        levelCombo.getItems().add(new LevelChoice(null, "全部关卡"));
        for (ConfigRepository.LevelDef level : configRepository.loadLevels()) {
            levelCombo.getItems().add(new LevelChoice(level.id(), level.name()));
        }
        levelCombo.getSelectionModel().selectFirst();
        levelCombo.setConverter(new StringConverter<>() {
            @Override
            public String toString(LevelChoice choice) {
                return choice == null ? "" : choice.name();
            }

            @Override
            public LevelChoice fromString(String string) {
                return null;
            }
        });
        resultCombo.getItems().setAll("全部结果", "胜利", "失败");
        resultCombo.getSelectionModel().selectFirst();
        fromDate.setPromptText("开始日期");
        toDate.setPromptText("结束日期");
        queryButton.setOnAction(event -> refresh());
        Button reset = UiSupport.secondaryButton("重置筛选");
        reset.setOnAction(event -> {
            levelCombo.getSelectionModel().selectFirst();
            resultCombo.getSelectionModel().selectFirst();
            fromDate.setValue(null);
            toDate.setValue(null);
            refresh();
        });

        HBox filters = new HBox(10,
                UiSupport.muted("关卡"), levelCombo,
                UiSupport.muted("结果"), resultCombo,
                UiSupport.muted("从"), fromDate,
                UiSupport.muted("到"), toDate,
                queryButton, reset, loading, errorLabel);
        filters.setAlignment(Pos.CENTER_LEFT);
        filters.getStyleClass().add("m4-filter-bar");
        errorLabel.setMaxWidth(300);
        loading.setPrefSize(20, 20);
        loading.setVisible(false);

        GridPane kpiRow = new GridPane();
        kpiRow.setHgap(12);
        kpiRow.setVgap(12);
        kpiRow.add(kpi("对局总数", totalValue), 0, 0);
        kpiRow.add(kpi("胜率", winRateValue), 1, 0);
        kpiRow.add(kpi("平均通关时长", durationValue), 2, 0);
        kpiRow.add(kpi("平均得分", scoreValue), 3, 0);
        kpiRow.add(kpi("常用战术牌", favoriteCardValue), 4, 0);
        for (int i = 0; i < 5; i++) {
            GridPane.setHgrow(kpiRow.getChildren().get(i), Priority.ALWAYS);
        }

        winPie.setTitle("胜负分布");
        endingPie.setTitle("结局分布");
        cardBar.setTitle("常用战术牌");
        trendLine.setTitle("近 7 日胜率趋势");
        winPie.setLabelsVisible(true);
        endingPie.setLabelsVisible(true);
        cardBar.setLegendVisible(false);
        trendLine.setLegendVisible(false);
        configureChartCard(winPie);
        configureChartCard(endingPie);
        configureChartCard(cardBar);
        configureChartCard(trendLine);

        HBox chartRowOne = new HBox(12, winPie, endingPie);
        HBox chartRowTwo = new HBox(12, cardBar, trendLine);
        HBox.setHgrow(winPie, Priority.ALWAYS);
        HBox.setHgrow(endingPie, Priority.ALWAYS);
        HBox.setHgrow(cardBar, Priority.ALWAYS);
        HBox.setHgrow(trendLine, Priority.ALWAYS);
        winPie.setPrefWidth(520);
        endingPie.setPrefWidth(520);
        cardBar.setPrefWidth(520);
        trendLine.setPrefWidth(520);

        UiSupport.configureTable(recentTable);
        recentTable.getColumns().setAll(List.of(
                UiSupport.textColumn("时间", row -> UiSupport.timestamp(row.startedAt()), 145),
                UiSupport.textColumn("关卡", StatsDao.RecentMatch::levelName, 155),
                UiSupport.textColumn("结果", row -> row.victory() ? "胜利" : "失败", 65),
                UiSupport.textColumn("结局", row -> UiSupport.endingName(row.endingBranch()), 105),
                UiSupport.textColumn("得分", row -> Integer.toString(row.score()), 70),
                UiSupport.textColumn("时长", row -> UiSupport.formatDuration(row.durationSeconds()), 70),
                UiSupport.textColumn("玩家", StatsDao.RecentMatch::username, 90)
        ));
        recentTable.setPrefHeight(190);

        VBox center = new VBox(12,
                new HBox(12, UiSupport.title("统计看板"), scopeLabel),
                filters,
                kpiRow,
                chartRowOne,
                chartRowTwo,
                UiSupport.sectionTitle("最近对局"),
                recentTable);
        center.setPadding(new Insets(20, 28, 24, 28));
        ScrollPane scroll = new ScrollPane(center);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("m4-scroll");
        setCenter(scroll);

        refresh();
    }

    private VBox kpi(String label, Label value) {
        Label caption = new Label(label);
        caption.getStyleClass().add("m4-kpi-label");
        value.getStyleClass().add("m4-kpi-value");
        VBox box = new VBox(4, caption, value);
        box.getStyleClass().add("m4-kpi-card");
        box.setMaxWidth(Double.MAX_VALUE);
        box.setMinWidth(160);
        return box;
    }

    private void configureChartCard(javafx.scene.chart.Chart chart) {
        chart.setAnimated(false);
        chart.setMinHeight(280);
        chart.getStyleClass().add("m4-chart-card");
    }

    private void refresh() {
        errorLabel.setText("");
        LocalDate from = fromDate.getValue();
        LocalDate to = toDate.getValue();
        if (from != null && to != null && from.isAfter(to)) {
            errorLabel.setText("开始日期不能晚于结束日期");
            return;
        }
        LevelChoice level = levelCombo.getValue();
        String result = resultCombo.getValue();
        Boolean victory = "胜利".equals(result) ? Boolean.TRUE : "失败".equals(result) ? Boolean.FALSE : null;
        StatsDao.StatsFilter filter = new StatsDao.StatsFilter(
                level == null ? null : level.id(),
                victory,
                from,
                to);
        queryButton.setDisable(true);
        loading.setVisible(true);

        Task<DashboardData> task = new Task<>() {
            @Override
            protected DashboardData call() throws Exception {
                StatsDao.Overview overview = statsDao.loadOverview(session, filter);
                List<StatsDao.TopCard> cards = statsDao.topCards(session, filter, 5);
                Map<String, Long> endings = statsDao.endingDistribution(session, filter);
                List<StatsDao.DailyWinRate> daily = statsDao.dailyWinRate(session, filter, 7);
                List<StatsDao.RecentMatch> recent = statsDao.recentMatches(session, filter, 50);
                return new DashboardData(overview, cards, endings, daily, recent);
            }
        };
        task.setOnSucceeded(event -> {
            queryButton.setDisable(false);
            loading.setVisible(false);
            render(task.getValue());
        });
        task.setOnFailed(event -> {
            queryButton.setDisable(false);
            loading.setVisible(false);
            Throwable error = task.getException();
            errorLabel.setText(error == null ? "查询失败" : error.getMessage());
        });
        Thread thread = new Thread(task, "m4-stats-query");
        thread.setDaemon(true);
        thread.start();
    }

    private void render(DashboardData data) {
        StatsDao.Overview overview = data.overview();
        totalValue.setText(Long.toString(overview.totalMatches()));
        winRateValue.setText(overview.totalMatches() == 0 ? "—" : UiSupport.formatPercent(overview.winRate()));
        durationValue.setText(overview.wins() == 0 ? "—" : UiSupport.formatDuration(overview.averageDurationSeconds()));
        scoreValue.setText(overview.totalMatches() == 0 ? "—" : String.format(Locale.ROOT, "%.0f", overview.averageScore()));
        favoriteCardValue.setText(data.topCards().isEmpty() ? "—" : data.topCards().getFirst().cardName());

        winPie.getData().clear();
        if (overview.totalMatches() > 0) {
            winPie.getData().add(new PieChart.Data("胜 " + overview.wins(), overview.wins()));
            long losses = overview.totalMatches() - overview.wins();
            winPie.getData().add(new PieChart.Data("负 " + losses, losses));
        }

        endingPie.getData().clear();
        data.endings().forEach((branch, count) ->
                endingPie.getData().add(new PieChart.Data(UiSupport.endingName(branch) + " " + count, count)));

        cardBar.getData().clear();
        XYChart.Series<String, Number> cardSeries = new XYChart.Series<>();
        for (StatsDao.TopCard card : data.topCards()) {
            cardSeries.getData().add(new XYChart.Data<>(card.cardName(), card.casts()));
        }
        cardBar.getData().add(cardSeries);

        trendLine.getData().clear();
        XYChart.Series<String, Number> trendSeries = new XYChart.Series<>();
        for (StatsDao.DailyWinRate point : data.daily()) {
            trendSeries.getData().add(new XYChart.Data<>(point.date().substring(Math.max(0, point.date().length() - 5)),
                    point.winRate() * 100.0));
        }
        trendLine.getData().add(trendSeries);

        recentTable.getItems().setAll(data.recent());
    }

    private record LevelChoice(Integer id, String name) {
    }

    private record DashboardData(
            StatsDao.Overview overview,
            List<StatsDao.TopCard> topCards,
            Map<String, Long> endings,
            List<StatsDao.DailyWinRate> daily,
            List<StatsDao.RecentMatch> recent
    ) {
    }
}
