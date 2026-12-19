package com.example.tems.Tems.cbm;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The read-only API that lets CBM's dashboard (Miracle's micro service) read the election entries that supervisors
 * send over USSD: the observations, the incident reports and the results.
 *
 * Everything here is plain Java (no Spring, no database): it checks the API key, reads the request parameters, builds
 * the SQL and its parameters, and turns database rows into the JSON that is returned. The Spring controller and the
 * JDBC service only call these methods, so all the rules can be tested on their own.
 *
 * Safety rules kept here:
 *  - The API is OFF unless a key of at least {@link #MIN_KEY_LENGTH} characters is configured, and every call must
 *    carry that key. A short or missing key never opens the API.
 *  - Only SELECT statements are built. Every value from the request goes in as a bound parameter, never into the SQL
 *    text, and the table and column names are fixed.
 *  - Supervisor phone numbers are masked (0805****343) unless the deployment switches full numbers on.
 */
public final class CbmDashboardApi {
    private CbmDashboardApi() {}

    public static final int MIN_KEY_LENGTH = 24;
    public static final int DEFAULT_SIZE = 50;
    public static final int MAX_SIZE = 200;

    /** A request the caller got wrong (bad date, bad page number). The controller answers 400 with the message. */
    public static final class BadRequestException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        public BadRequestException(String message) { super(message); }
    }

    // ---------------------------------------------------------------- the key

    public enum Auth { OK, DISABLED, DENIED }

    /**
     * DISABLED: no usable key is configured, so the API is switched off for everyone.
     * DENIED: a key is configured but the caller sent none, or the wrong one.
     */
    public static Auth authorize(String configuredKey, String providedKey) {
        String configured = configuredKey == null ? "" : configuredKey.trim();
        if (configured.length() < MIN_KEY_LENGTH) return Auth.DISABLED;
        if (providedKey == null || providedKey.isBlank()) return Auth.DENIED;
        // Compare the digests, so the comparison takes the same time whatever the caller typed.
        boolean same = MessageDigest.isEqual(sha256(configured), sha256(providedKey.trim()));
        return same ? Auth.OK : Auth.DENIED;
    }

    private static byte[] sha256(String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);   // every JVM has SHA-256
        }
    }

    // ---------------------------------------------------------------- the request

    /** One page of a list: which page, how many rows. {@code page} starts at 1. */
    public record Paging(int page, int size) {
        public int offset() { return (page - 1) * size; }
    }

    /** The SQL for one list, with the named parameters, and the matching count query. */
    public record Query(String sql, Map<String, Object> params, String countSql, Map<String, Object> countParams,
                        Paging paging) {}

    static Paging paging(Map<String, String> request) {
        int page = intParam(request, "page", 1);
        int size = intParam(request, "size", DEFAULT_SIZE);
        return new Paging(Math.max(page, 1), Math.min(Math.max(size, 1), MAX_SIZE));
    }

    private static int intParam(Map<String, String> request, String name, int fallback) {
        String value = value(request, name);
        if (value == null) return fallback;
        if (!value.matches("\\d{1,6}")) throw new BadRequestException(name + " must be a whole number.");
        return Integer.parseInt(value);
    }

    /** A request parameter, trimmed; null when it is missing or blank. */
    private static String value(Map<String, String> request, String name) {
        if (request == null) return null;
        String v = request.get(name);
        if (v == null) return null;
        v = v.trim();
        return v.isEmpty() ? null : v;
    }

    /** The WHERE part of a list query, built only from the filters the caller actually sent. */
    private static final class Where {
        private final List<String> conditions = new ArrayList<>();
        private final Map<String, Object> params = new LinkedHashMap<>();

        /** column = value, ignoring upper/lower case. */
        void equalsIgnoreCase(String column, String name, String value) {
            if (value == null) return;
            conditions.add("lower(" + column + ") = lower(:" + name + ")");
            params.put(name, value);
        }

        /** column = value, for columns that always hold upper case codes. */
        void equalsUpper(String column, String name, String value) {
            if (value == null) return;
            conditions.add(column + " = :" + name);
            params.put(name, value.toUpperCase(Locale.ROOT));
        }

        void raw(String condition) { conditions.add(condition); }

        void createdBetween(String from, String to) {
            if (from != null) {
                conditions.add("created_at >= :createdFrom");
                params.put("createdFrom", parseTime(from, "from", false));
            }
            if (to != null) {
                LocalDateTime end = parseTime(to, "to", true);
                // A date alone means the whole day, so the end is the start of the next day and is not included.
                boolean wholeDay = to.length() <= 10;
                conditions.add(wholeDay ? "created_at < :createdTo" : "created_at <= :createdTo");
                params.put("createdTo", end);
            }
        }

        String sql() {
            return conditions.isEmpty() ? "" : " where " + String.join(" and ", conditions);
        }
    }

    private static LocalDateTime parseTime(String text, String name, boolean endOfDay) {
        String message = name + " must look like 2026-12-08 or 2026-12-08T09:30:00.";
        try {
            if (text.length() <= 10) {
                LocalDate day = LocalDate.parse(text);
                return endOfDay ? day.plusDays(1).atStartOfDay() : day.atStartOfDay();
            }
            return LocalDateTime.parse(text.replace(' ', 'T'));
        } catch (DateTimeParseException e) {
            throw new BadRequestException(message);
        }
    }

    /** A polling unit code in the form it is stored: 01/02/03/004. Nine digits (010203004) are accepted too. */
    static String puCode(String text) {
        if (text == null) return null;
        String digits = text.replaceAll("[\\s/-]", "");
        if (digits.matches("\\d{9}")) {
            return digits.substring(0, 2) + "/" + digits.substring(2, 4) + "/" + digits.substring(4, 6) + "/"
                + digits.substring(6);
        }
        return text;   // not a full code: it will simply match nothing
    }

    private static Where commonFilters(Map<String, String> request) {
        Where where = new Where();
        where.equalsUpper("reference", "reference", value(request, "reference"));
        where.equalsIgnoreCase("state", "state", value(request, "state"));
        where.equalsIgnoreCase("lga", "lga", value(request, "lga"));
        where.equalsIgnoreCase("ward", "ward", value(request, "ward"));
        where.equalsIgnoreCase("pu_code", "puCode", puCode(value(request, "puCode")));
        where.equalsUpper("status", "status", value(request, "status"));
        where.createdBetween(value(request, "from"), value(request, "to"));
        return where;
    }

    private static Query list(String select, String table, Where where, Paging paging) {
        String conditions = where.sql();
        Map<String, Object> params = new LinkedHashMap<>(where.params);
        params.put("limit", paging.size());
        params.put("offset", paging.offset());
        return new Query(
            "select " + select + " from " + table + conditions
                + " order by created_at desc, id desc limit :limit offset :offset",
            params,
            "select count(*) from " + table + conditions,
            new LinkedHashMap<>(where.params),
            paging);
    }

    /** Match the canonical state spelling already stored by the USSD election flow. */
    public static String stateFilterValue(String code) { return CbmElectionFlow.stateName(code); }

    /** Shared unpaged selection for aggregate queries; all user values remain bound. */
    public static String selection(Query query) {
        return query.sql().substring(0, query.sql().lastIndexOf(" order by created_at desc, id desc limit :limit offset :offset"));
    }

    public static Query resourceQuery(String resource, Map<String, String> request) {
        return switch (resource) {
            case "results" -> resultsQuery(request);
            case "observations" -> observationsQuery(request);
            case "reports" -> reportsQuery(request);
            default -> throw new BadRequestException("resource must be results, observations or reports.");
        };
    }

    // ---------------------------------------------------------------- the three lists

    static final String OBSERVATION_COLUMNS = "reference, observation_type, observation_value, pu_code, state, lga, ward, "
        + "supervisor_reference, supervisor_name, phone_number, member_check, status, created_at";

    static final String REPORT_COLUMNS = "reference, incident_type, description, pu_code, state, lga, ward, "
        + "supervisor_reference, supervisor_name, phone_number, member_check, status, created_at";

    static final String RESULT_COLUMNS = "reference, election_type, pu_code, state, lga, ward, supervisor_reference, "
        + "supervisor_name, phone_number, member_check, source, cancelled, registered_voters, accredited_voters, "
        + "votes_cast, valid_votes, rejected_votes, party_votes, other_votes, flags, status, created_at";

    /** Observations: the times and notes supervisors send from the Observations menu. Filter: type. */
    public static Query observationsQuery(Map<String, String> request) {
        Paging paging = paging(request);
        Where where = commonFilters(request);
        where.equalsIgnoreCase("observation_type", "type", value(request, "type"));
        return list(OBSERVATION_COLUMNS, "cbm_election_observation", where, paging);
    }

    /** Reports: the incidents sent from the Report Incident menu. Filter: type. */
    public static Query reportsQuery(Map<String, String> request) {
        Paging paging = paging(request);
        Where where = commonFilters(request);
        where.equalsIgnoreCase("incident_type", "type", value(request, "type"));
        return list(REPORT_COLUMNS, "cbm_election_incident", where, paging);
    }

    /** Results: the polling unit results sent from the Election Results menu. Filters: electionType, flagged, cancelled. */
    public static Query resultsQuery(Map<String, String> request) {
        Paging paging = paging(request);
        Where where = commonFilters(request);
        String electionType = value(request, "electionType");
        where.equalsUpper("election_type", "electionType",
            electionType == null ? null : electionType.replaceAll("[\\s-]+", "_"));
        Boolean flagged = flag(request, "flagged");
        if (flagged != null) {
            where.raw(flagged ? "(flags is not null and flags <> '')" : "(flags is null or flags = '')");
        }
        Boolean cancelled = flag(request, "cancelled");
        if (cancelled != null) where.raw(cancelled ? "cancelled = true" : "cancelled = false");
        return list(RESULT_COLUMNS, "cbm_election_result_submission", where, paging);
    }

    private static Boolean flag(Map<String, String> request, String name) {
        String v = value(request, name);
        if (v == null) return null;
        if (v.equalsIgnoreCase("true")) return Boolean.TRUE;
        if (v.equalsIgnoreCase("false")) return Boolean.FALSE;
        throw new BadRequestException(name + " must be true or false.");
    }

    // ---------------------------------------------------------------- rows to JSON

    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    public static Map<String, Object> observation(Map<String, Object> row, boolean showPhone) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("reference", text(row, "reference"));
        out.put("observationType", text(row, "observation_type"));
        out.put("observationValue", text(row, "observation_value"));
        supervisorAndPlace(out, row, showPhone);
        out.put("status", text(row, "status"));
        out.put("createdAt", time(row.get("created_at")));
        return out;
    }

    public static Map<String, Object> report(Map<String, Object> row, boolean showPhone) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("reference", text(row, "reference"));
        out.put("incidentType", text(row, "incident_type"));
        out.put("description", text(row, "description"));
        supervisorAndPlace(out, row, showPhone);
        out.put("status", text(row, "status"));
        out.put("createdAt", time(row.get("created_at")));
        return out;
    }

    public static Map<String, Object> result(Map<String, Object> row, boolean showPhone) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("reference", text(row, "reference"));
        out.put("electionType", text(row, "election_type"));
        supervisorAndPlace(out, row, showPhone);
        out.put("source", text(row, "source"));
        out.put("cancelled", Boolean.TRUE.equals(row.get("cancelled")));
        out.put("registeredVoters", number(row.get("registered_voters")));
        out.put("accreditedVoters", number(row.get("accredited_voters")));
        out.put("votesCast", number(row.get("votes_cast")));
        out.put("validVotes", number(row.get("valid_votes")));
        out.put("rejectedVotes", number(row.get("rejected_votes")));
        out.put("partyVotes", partyVotes(text(row, "party_votes")));
        out.put("otherPartiesVotes", number(row.get("other_votes")));
        List<String> flags = flags(text(row, "flags"));
        out.put("flagged", !flags.isEmpty());
        out.put("flags", flags);
        out.put("status", text(row, "status"));
        out.put("createdAt", time(row.get("created_at")));
        return out;
    }

    /** The place and the supervisor, in the same order for all three lists. */
    private static void supervisorAndPlace(Map<String, Object> out, Map<String, Object> row, boolean showPhone) {
        out.put("puCode", text(row, "pu_code"));
        out.put("state", text(row, "state"));
        out.put("lga", text(row, "lga"));
        out.put("ward", text(row, "ward"));
        out.put("supervisorReference", text(row, "supervisor_reference"));
        out.put("supervisorName", text(row, "supervisor_name"));
        String phone = text(row, "phone_number");
        out.put("supervisorPhone", showPhone ? phone : maskPhone(phone));
        out.put("memberCheck", text(row, "member_check"));
    }

    /** 08055550343 becomes 0805****343. The first four and last three digits stay, so a number can still be recognised. */
    public static String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) return null;
        String p = phone.trim();
        if (p.length() < 8) return "*".repeat(p.length());
        return p.substring(0, 4) + "*".repeat(p.length() - 7) + p.substring(p.length() - 3);
    }

    /** "APC=50;ADC=10" becomes [{party: APC, votes: 50}, {party: ADC, votes: 10}], in the order they were sent. */
    static List<Map<String, Object>> partyVotes(String stored) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (stored == null || stored.isBlank()) return out;
        for (String piece : stored.split(";")) {
            int eq = piece.lastIndexOf('=');
            if (eq <= 0) continue;
            String party = piece.substring(0, eq).trim();
            String votes = piece.substring(eq + 1).trim();
            if (party.isEmpty() || !votes.matches("\\d{1,9}")) continue;
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("party", party);
            one.put("votes", Long.parseLong(votes));
            out.add(one);
        }
        return out;
    }

    /** "VALID+REJECTED!=CAST;PARTIES!=VALID" becomes a list of the two codes. */
    static List<String> flags(String stored) {
        List<String> out = new ArrayList<>();
        if (stored == null || stored.isBlank()) return out;
        for (String flag : stored.split(";")) {
            if (!flag.isBlank()) out.add(flag.trim());
        }
        return out;
    }

    private static String text(Map<String, Object> row, String column) {
        Object v = row.get(column);
        return v == null ? null : String.valueOf(v);
    }

    private static Long number(Object v) {
        return v instanceof Number n ? Long.valueOf(n.longValue()) : null;
    }

    /** The time as the database holds it (the server's own clock, no time zone), for example 2026-12-08T09:11:50. */
    static String time(Object v) {
        if (v == null) return null;
        if (v instanceof java.sql.Timestamp t) return ISO.format(t.toLocalDateTime());
        if (v instanceof LocalDateTime t) return ISO.format(t);
        return String.valueOf(v);
    }

    /** One page of a list, as JSON: the rows and where they sit in the whole list. */
    public static Map<String, Object> page(List<Map<String, Object>> items, long total, Paging paging) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("page", paging.page());
        out.put("size", paging.size());
        out.put("total", total);
        out.put("pages", total == 0 ? 0 : (total + paging.size() - 1) / paging.size());
        out.put("items", items);
        return out;
    }

    // ---------------------------------------------------------------- summary

    public static final String SUMMARY_SUPERVISORS_SQL =
        "select status, count(*) as n from cbm_election_supervisor group by status order by status";

    public static final String SUMMARY_RESULTS_SQL =
        "select election_type, count(*) as n, count(*) filter (where flags is not null and flags <> '') as flagged, "
            + "count(*) filter (where cancelled = true) as cancelled from cbm_election_result_submission "
            + "group by election_type order by election_type";

    public static final String SUMMARY_RESULT_UNITS_SQL =
        "select count(distinct pu_code) as n from cbm_election_result_submission";

    public static final String SUMMARY_OBSERVATIONS_SQL =
        "select observation_type as type, count(*) as n from cbm_election_observation group by observation_type "
            + "order by observation_type";

    public static final String SUMMARY_REPORTS_SQL =
        "select incident_type as type, count(*) as n from cbm_election_incident group by incident_type "
            + "order by incident_type";

    /** The counts for the dashboard's tiles, from the rows the five SUMMARY_ queries return. */
    public static Map<String, Object> summary(List<Map<String, Object>> supervisors,
                                              List<Map<String, Object>> results,
                                              Object resultUnits,
                                              List<Map<String, Object>> observations,
                                              List<Map<String, Object>> reports) {
        Map<String, Object> out = new LinkedHashMap<>();

        Map<String, Object> bySupervisorStatus = new LinkedHashMap<>();
        long supervisorTotal = 0;
        for (Map<String, Object> row : supervisors) {
            long n = longOf(row.get("n"));
            bySupervisorStatus.put(text(row, "status"), n);
            supervisorTotal += n;
        }
        Map<String, Object> sup = new LinkedHashMap<>();
        sup.put("total", supervisorTotal);
        sup.put("byStatus", bySupervisorStatus);
        out.put("supervisors", sup);

        Map<String, Object> byElection = new LinkedHashMap<>();
        long total = 0, flagged = 0, cancelled = 0;
        for (Map<String, Object> row : results) {
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("total", longOf(row.get("n")));
            one.put("flagged", longOf(row.get("flagged")));
            one.put("cancelled", longOf(row.get("cancelled")));
            byElection.put(text(row, "election_type"), one);
            total += longOf(row.get("n"));
            flagged += longOf(row.get("flagged"));
            cancelled += longOf(row.get("cancelled"));
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("total", total);
        res.put("flagged", flagged);
        res.put("cancelled", cancelled);
        res.put("pollingUnitsReporting", longOf(resultUnits));
        res.put("byElectionType", byElection);
        out.put("results", res);

        out.put("observations", countsByType(observations));
        out.put("reports", countsByType(reports));
        return out;
    }

    private static Map<String, Object> countsByType(List<Map<String, Object>> rows) {
        Map<String, Object> byType = new LinkedHashMap<>();
        long total = 0;
        for (Map<String, Object> row : rows) {
            long n = longOf(row.get("n"));
            byType.put(text(row, "type"), n);
            total += n;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", total);
        out.put("byType", byType);
        return out;
    }

    private static long longOf(Object v) {
        return v instanceof Number n ? n.longValue() : 0L;
    }

    // ---------------------------------------------------------------- the fixed lists

    /** The lists the dashboard can use for its filters: the same ones the USSD menus offer. */
    public static Map<String, Object> meta() {
        Map<String, Object> out = new LinkedHashMap<>();

        List<String> observationTypes = new ArrayList<>();
        for (CbmElectionFlow.ObservationType t : CbmElectionFlow.OBSERVATION_TYPES) observationTypes.add(t.label());
        out.put("observationTypes", observationTypes);

        out.put("reportTypes", new ArrayList<>(CbmElectionFlow.INCIDENT_TYPES));

        List<Map<String, Object>> electionTypes = new ArrayList<>();
        for (CbmElectionFlow.ElectionType t : CbmElectionFlow.ELECTION_TYPES) {
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("code", t.code());
            one.put("name", t.label());
            electionTypes.add(one);
        }
        out.put("electionTypes", electionTypes);

        out.put("supervisorStatuses", List.of(CbmElectionFlow.STATUS_PENDING, CbmElectionFlow.STATUS_AUTHORISED,
            CbmElectionFlow.STATUS_REJECTED));
        out.put("resultStatuses", List.of(CbmElectionFlow.RESULT_NEW, CbmElectionFlow.RESULT_FLAGGED));

        List<Map<String, Object>> resultFlags = new ArrayList<>();
        resultFlags.add(flagMeaning(CbmElectionFlow.FLAG_COUNT, "Valid votes plus rejected votes do not equal the votes cast."));
        resultFlags.add(flagMeaning(CbmElectionFlow.FLAG_PARTIES,
            "The party votes plus the other parties do not equal the valid votes."));
        out.put("resultFlags", resultFlags);
        return out;
    }

    private static Map<String, Object> flagMeaning(String code, String meaning) {
        Map<String, Object> one = new LinkedHashMap<>();
        one.put("code", code);
        one.put("meaning", meaning);
        return one;
    }
}
