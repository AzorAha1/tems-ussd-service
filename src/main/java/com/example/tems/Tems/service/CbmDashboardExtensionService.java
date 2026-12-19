package com.example.tems.Tems.service;

import com.example.tems.Tems.cbm.CbmDashboardApi;
import java.time.Instant;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Read-only Phase 3 views. No collation, vote summation, writes or synthetic register data. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 30)
public class CbmDashboardExtensionService {
    public static final int SNAPSHOT_LIMIT = 2000;
    private final NamedParameterJdbcTemplate jdbc;
    @Value("${cbm.dashboard.geography-source:Unverified polling-unit register}")
    private String geographySource = "Unverified polling-unit register";
    @Value("${cbm.dashboard.geography-version:unverified}")
    private String geographyVersion = "unverified";
    @Value("${cbm.dashboard.geography-verified:false}")
    private boolean geographyVerified;

    public static final class LimitException extends RuntimeException {
        public LimitException(String message) { super(message); }
    }
    @Autowired
    public CbmDashboardExtensionService(DataSource dataSource) {
        this.jdbc = new NamedParameterJdbcTemplate(dataSource);
        this.jdbc.getJdbcTemplate().setQueryTimeout(15);
    }
    /** Constructor for isolated JDBC tests; deployment uses the datasource constructor. */
    public CbmDashboardExtensionService(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static String value(Map<String, String> params, String key) {
        String value = params.get(key);
        return value == null || value.isBlank() ? null : value.trim();
    }
    private static String code(Map<String, String> params, String key, boolean required) {
        String value = value(params, key);
        if (value == null && !required) return null;
        if (value == null || !value.matches("\\d{2}"))
            throw new CbmDashboardApi.BadRequestException(key + " must be a two-digit code.");
        return value;
    }
    private Map<String, Object> dataset() {
        Long total = jdbc.queryForObject("select count(*) from cbm_polling_unit", Map.of(), Long.class);
        long count = total == null ? 0 : total;
        boolean verified = geographyVerified && count > 0 && !geographyVersion.equals("unverified")
            && !geographyVersion.isBlank() && !geographySource.isBlank();
        return Map.of("source", geographySource, "version", geographyVersion, "totalPollingUnits", count,
            "complete", verified, "status", count == 0 ? "EMPTY" : verified ? "VERIFIED" : "UNVERIFIED");
    }
    public Map<String, Object> geography(String level, Map<String, String> request) {
        String column = switch (level) {
            case "states" -> "state"; case "lgas" -> "lga"; case "wards" -> "ward";
            default -> throw new CbmDashboardApi.BadRequestException("Unknown geography level.");
        };
        Map<String, Object> params = new LinkedHashMap<>();
        String where = " where " + column + "_code is not null and " + column + "_name is not null";
        if (!level.equals("states")) {
            params.put("stateCode", code(request, "stateCode", true)); where += " and state_code = :stateCode";
        }
        if (level.equals("wards")) {
            params.put("lgaCode", code(request, "lgaCode", true)); where += " and lga_code = :lgaCode";
        }
        List<Map<String, Object>> rows = jdbc.queryForList("select distinct " + column + "_code as code, "
            + column + "_name as name from cbm_polling_unit" + where + " order by code, name", params);
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            String filter = level.equals("states") ? CbmDashboardApi.stateFilterValue(String.valueOf(row.get("code")))
                : String.valueOf(row.get("name")).replaceAll("\\p{Cntrl}", " ").trim().replaceAll("\\s+", " ");
            if (filter == null) filter = String.valueOf(row.get("name"));
            items.add(Map.of("code", row.get("code"), "name", row.get("name"), "filterValue", filter));
        }
        return Map.of("dataset", dataset(), "items", items);
    }
    public Map<String, Object> pollingUnits(Map<String, String> request) {
        Map<String, Object> params = new LinkedHashMap<>();
        List<String> conditions = new ArrayList<>();
        for (String name : List.of("state", "lga", "ward")) {
            String c = code(request, name + "Code", false);
            if (c != null) { conditions.add(name + "_code = :" + name + "Code"); params.put(name + "Code", c); }
            String n = value(request, name);
            if (n != null) { conditions.add("lower(" + name + "_name) = lower(:" + name + ")"); params.put(name, n); }
        }
        String pu = value(request, "puCode");
        if (pu != null) {
            String digits = pu.replaceAll("[\\s/-]", "");
            if (!digits.matches("\\d{9}")) throw new CbmDashboardApi.BadRequestException("puCode must contain nine digits.");
            conditions.add("digits_code = :puCode"); params.put("puCode", digits);
        }
        // Reuse the documented pagination validation, independently of resource filters.
        var paging = CbmDashboardApi.resultsQuery(Map.of("page", request.getOrDefault("page", "1"),
            "size", request.getOrDefault("size", "50"))).paging();
        String where = conditions.isEmpty() ? "" : " where " + String.join(" and ", conditions);
        Long total = jdbc.queryForObject("select count(*) from cbm_polling_unit" + where, params, Long.class);
        params.put("limit", paging.size()); params.put("offset", paging.offset());
        List<Map<String, Object>> rows = jdbc.queryForList("select state_code, state_name, lga_code, lga_name, "
            + "ward_code, ward_name, full_code, pu_name from cbm_polling_unit" + where
            + " order by full_code, id limit :limit offset :offset", params);
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            for (String name : List.of("state", "lga", "ward")) {
                item.put(name, row.get(name + "_name")); item.put(name + "Code", row.get(name + "_code"));
            }
            item.put("puCode", row.get("full_code")); item.put("name", row.get("pu_name")); items.add(item);
        }
        Map<String, Object> out = CbmDashboardApi.page(items, total == null ? 0 : total, paging);
        out.put("dataset", dataset()); return out;
    }
    public Map<String, Object> submissionCounts(Map<String, String> request) {
        String resource = request.getOrDefault("resource", "results");
        String group = request.getOrDefault("groupBy", "state");
        if (!List.of("state", "lga", "ward").contains(group))
            throw new CbmDashboardApi.BadRequestException("groupBy must be state, lga or ward.");
        var query = CbmDashboardApi.resourceQuery(resource, request);
        List<String> columns = group.equals("state") ? List.of("state") : group.equals("lga")
            ? List.of("state", "lga") : List.of("state", "lga", "ward");
        String keys = String.join(", ", columns);
        String flags = resource.equals("results") ? "sum(case when flags is not null and flags <> '' then 1 else 0 end)" : "0";
        String cancelled = resource.equals("results") ? "sum(case when cancelled = true then 1 else 0 end)" : "0";
        List<Map<String, Object>> rows = jdbc.queryForList("select " + keys + ", count(*) as submitted, "
            + flags + " as flagged, " + cancelled + " as cancelled, count(distinct pu_code) as polling_units_reporting "
            + "from (" + CbmDashboardApi.selection(query) + ") entries group by " + keys
            + " order by " + keys + " limit 2001", query.countParams());
        if (rows.size() > 2000) throw new LimitException("Too many geographic groups. Narrow the filters.");
        long total = 0;
        List<Map<String, Object>> groups = new ArrayList<>();
        for (var row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            for (String column : columns) item.put(column, row.get(column));
            item.put("submitted", row.get("submitted")); item.put("flagged", row.get("flagged"));
            item.put("cancelled", row.get("cancelled")); item.put("pollingUnitsReporting", row.get("polling_units_reporting"));
            total += ((Number) row.get("submitted")).longValue(); groups.add(item);
        }
        return Map.of("resource", resource, "groupBy", group, "total", total, "groups", groups,
            "retrievedAt", Instant.now().toString(), "scope", "submitted-records; includes flagged and cancelled records unless filtered");
    }
    /** Exactly one SELECT reads all rows: PostgreSQL guarantees one statement snapshot. */
    public Map<String, Object> snapshot(String resource, Map<String, String> request, boolean showPhone) {
        Map<String, String> filters = new LinkedHashMap<>(request);
        filters.put("page", "1"); filters.put("size", "200");
        var query = CbmDashboardApi.resourceQuery(resource, filters);
        Map<String, Object> params = new LinkedHashMap<>(query.params());
        params.put("limit", SNAPSHOT_LIMIT + 1); params.put("offset", 0);
        String startedAt = Instant.now().toString();
        List<Map<String, Object>> rows = jdbc.queryForList(query.sql(), params);
        if (rows.size() > SNAPSHOT_LIMIT) throw new LimitException("Snapshot exceeds 2,000 records. Narrow the filters.");
        List<Map<String, Object>> items = rows.stream().map(row -> switch (resource) {
            case "results" -> CbmDashboardApi.result(row, showPhone);
            case "observations" -> CbmDashboardApi.observation(row, showPhone);
            default -> CbmDashboardApi.report(row, showPhone);
        }).toList();
        return Map.of("resource", resource, "consistency", "single-statement-snapshot", "snapshotId", UUID.randomUUID().toString(),
            "startedAt", startedAt, "completedAt", Instant.now().toString(), "total", items.size(), "limit", SNAPSHOT_LIMIT, "items", items);
    }
}
