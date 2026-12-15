package com.example.tems.Tems.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

import javax.sql.DataSource;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import com.example.tems.Tems.cbm.CbmDashboardApi;
import com.example.tems.Tems.cbm.CbmDashboardStore;

/**
 * Reads the election entries for CBM's dashboard. It only runs the SELECT statements that {@link CbmDashboardApi}
 * builds (all values as bound parameters) and hands the rows back to it to turn into JSON. It never writes.
 */
@Service
public class CbmDashboardService implements CbmDashboardStore {
    /** A dashboard call that takes longer than this is cut off, so it cannot hold the database busy. */
    private static final int QUERY_TIMEOUT_SECONDS = 15;

    private final NamedParameterJdbcTemplate jdbc;

    public CbmDashboardService(DataSource dataSource) {
        this.jdbc = new NamedParameterJdbcTemplate(dataSource);
        this.jdbc.getJdbcTemplate().setQueryTimeout(QUERY_TIMEOUT_SECONDS);
    }

    @Override
    public Map<String, Object> observations(Map<String, String> request, boolean showPhone) {
        return list(CbmDashboardApi.observationsQuery(request), showPhone, CbmDashboardApi::observation);
    }

    @Override
    public Map<String, Object> reports(Map<String, String> request, boolean showPhone) {
        return list(CbmDashboardApi.reportsQuery(request), showPhone, CbmDashboardApi::report);
    }

    @Override
    public Map<String, Object> results(Map<String, String> request, boolean showPhone) {
        return list(CbmDashboardApi.resultsQuery(request), showPhone, CbmDashboardApi::result);
    }

    @Override
    public Map<String, Object> summary() {
        List<Map<String, Object>> supervisors = jdbc.queryForList(CbmDashboardApi.SUMMARY_SUPERVISORS_SQL, Map.of());
        List<Map<String, Object>> results = jdbc.queryForList(CbmDashboardApi.SUMMARY_RESULTS_SQL, Map.of());
        List<Map<String, Object>> units = jdbc.queryForList(CbmDashboardApi.SUMMARY_RESULT_UNITS_SQL, Map.of());
        List<Map<String, Object>> observations = jdbc.queryForList(CbmDashboardApi.SUMMARY_OBSERVATIONS_SQL, Map.of());
        List<Map<String, Object>> reports = jdbc.queryForList(CbmDashboardApi.SUMMARY_REPORTS_SQL, Map.of());
        Object unitCount = units.isEmpty() ? null : units.get(0).get("n");
        return CbmDashboardApi.summary(supervisors, results, unitCount, observations, reports);
    }

    private Map<String, Object> list(CbmDashboardApi.Query query, boolean showPhone,
                                     BiFunction<Map<String, Object>, Boolean, Map<String, Object>> toJson) {
        List<Map<String, Object>> rows = jdbc.queryForList(query.sql(), query.params());
        Long total = jdbc.queryForObject(query.countSql(), query.countParams(), Long.class);
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> row : rows) items.add(toJson.apply(row, showPhone));
        return CbmDashboardApi.page(items, total == null ? 0 : total, query.paging());
    }
}
