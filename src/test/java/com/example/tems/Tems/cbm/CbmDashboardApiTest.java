package com.example.tems.Tems.cbm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

class CbmDashboardApiTest {
    private static final String KEY = "0123456789abcdef0123456789abcdef";   // 32 characters

    private static Map<String, String> req(String... pairs) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) m.put(pairs[i], pairs[i + 1]);
        return m;
    }

    // ---------------------------------------------------------------- the key

    @Test void noKeyOrAShortKeyMeansTheApiIsOffForEveryone() {
        assertEquals(CbmDashboardApi.Auth.DISABLED, CbmDashboardApi.authorize(null, "anything"));
        assertEquals(CbmDashboardApi.Auth.DISABLED, CbmDashboardApi.authorize("", ""));
        assertEquals(CbmDashboardApi.Auth.DISABLED, CbmDashboardApi.authorize("   ", "   "));
        assertEquals(CbmDashboardApi.Auth.DISABLED, CbmDashboardApi.authorize("short", "short"));
        String twentyThree = "a".repeat(23);
        assertEquals(CbmDashboardApi.Auth.DISABLED, CbmDashboardApi.authorize(twentyThree, twentyThree));
    }

    @Test void aKeyOfTwentyFourCharactersIsEnough() {
        String key = "k".repeat(24);
        assertEquals(CbmDashboardApi.Auth.OK, CbmDashboardApi.authorize(key, key));
    }

    @Test void theRightKeyIsAcceptedEvenWithSpacesAroundIt() {
        assertEquals(CbmDashboardApi.Auth.OK, CbmDashboardApi.authorize(KEY, KEY));
        assertEquals(CbmDashboardApi.Auth.OK, CbmDashboardApi.authorize(KEY, "  " + KEY + " "));
        assertEquals(CbmDashboardApi.Auth.OK, CbmDashboardApi.authorize(" " + KEY + "\n", KEY));
    }

    @Test void aMissingOrWrongKeyIsDenied() {
        assertEquals(CbmDashboardApi.Auth.DENIED, CbmDashboardApi.authorize(KEY, null));
        assertEquals(CbmDashboardApi.Auth.DENIED, CbmDashboardApi.authorize(KEY, ""));
        assertEquals(CbmDashboardApi.Auth.DENIED, CbmDashboardApi.authorize(KEY, "   "));
        assertEquals(CbmDashboardApi.Auth.DENIED, CbmDashboardApi.authorize(KEY, "wrong"));
        assertEquals(CbmDashboardApi.Auth.DENIED, CbmDashboardApi.authorize(KEY, KEY.toUpperCase()));
        assertEquals(CbmDashboardApi.Auth.DENIED, CbmDashboardApi.authorize(KEY, KEY.substring(1)));
        assertEquals(CbmDashboardApi.Auth.DENIED, CbmDashboardApi.authorize(KEY, KEY + "x"));
    }

    // ---------------------------------------------------------------- paging

    @Test void thePageStartsAtOneWithFiftyRows() {
        CbmDashboardApi.Paging p = CbmDashboardApi.paging(req());
        assertEquals(1, p.page());
        assertEquals(50, p.size());
        assertEquals(0, p.offset());
    }

    @Test void pageAndSizeAreReadAndKeptInsideTheLimits() {
        CbmDashboardApi.Paging p = CbmDashboardApi.paging(req("page", "3", "size", "20"));
        assertEquals(3, p.page());
        assertEquals(20, p.size());
        assertEquals(40, p.offset());
        assertEquals(200, CbmDashboardApi.paging(req("size", "1000")).size());
        assertEquals(200, CbmDashboardApi.paging(req("size", "200")).size());
        assertEquals(1, CbmDashboardApi.paging(req("size", "0")).size());
        assertEquals(1, CbmDashboardApi.paging(req("page", "0")).page());
        assertEquals(1, CbmDashboardApi.paging(req("page", "")).page());
        assertEquals(50, CbmDashboardApi.paging(req("size", "  ")).size());
    }

    @Test void aPageOrSizeThatIsNotAWholeNumberIsRejected() {
        for (String bad : new String[] {"abc", "-5", "2.5", "1e3", "9999999", "1 2"}) {
            assertThrows(CbmDashboardApi.BadRequestException.class, () -> CbmDashboardApi.paging(req("page", bad)));
            assertThrows(CbmDashboardApi.BadRequestException.class, () -> CbmDashboardApi.paging(req("size", bad)));
        }
    }

    // ---------------------------------------------------------------- the SQL

    @Test void withNoFiltersTheQueryHasNoWhereAndTheNewestComeFirst() {
        CbmDashboardApi.Query q = CbmDashboardApi.observationsQuery(req());
        assertEquals("select " + CbmDashboardApi.OBSERVATION_COLUMNS + " from cbm_election_observation"
            + " order by created_at desc, id desc limit :limit offset :offset", q.sql());
        assertEquals("select count(*) from cbm_election_observation", q.countSql());
        assertEquals(50, q.params().get("limit"));
        assertEquals(0, q.params().get("offset"));
        assertEquals(2, q.params().size());
        assertTrue(q.countParams().isEmpty());
    }

    @Test void onlyTheFiltersThatWereSentAreAddedAndTheCountIgnoresPaging() {
        CbmDashboardApi.Query q = CbmDashboardApi.observationsQuery(
            req("state", "Kano", "type", "Close of Voting", "page", "2", "size", "10"));
        assertTrue(q.sql().contains(" where lower(state) = lower(:state) and lower(observation_type) = lower(:type) order by"),
            q.sql());
        assertEquals("Kano", q.params().get("state"));
        assertEquals("Close of Voting", q.params().get("type"));
        assertEquals(10, q.params().get("limit"));
        assertEquals(10, q.params().get("offset"));
        assertEquals("select count(*) from cbm_election_observation where lower(state) = lower(:state) "
            + "and lower(observation_type) = lower(:type)", q.countSql());
        assertEquals(2, q.countParams().size());
        assertFalse(q.countParams().containsKey("limit"));
        assertFalse(q.sql().contains("lower(lga)"));
    }

    @Test void blankFiltersAndUnknownParametersAreIgnored() {
        CbmDashboardApi.Query q = CbmDashboardApi.observationsQuery(req("state", "   ", "lga", "", "colour", "red"));
        assertFalse(q.sql().contains(" where "), q.sql());
        assertEquals(2, q.params().size());
    }

    @Test void referenceAndStatusAreMatchedInUpperCase() {
        CbmDashboardApi.Query q = CbmDashboardApi.reportsQuery(req("reference", "cbm-inc1001", "status", "new"));
        assertTrue(q.sql().contains("reference = :reference"), q.sql());
        assertTrue(q.sql().contains("status = :status"), q.sql());
        assertEquals("CBM-INC1001", q.params().get("reference"));
        assertEquals("NEW", q.params().get("status"));
    }

    @Test void placeFiltersIgnoreUpperAndLowerCase() {
        CbmDashboardApi.Query q = CbmDashboardApi.resultsQuery(req("state", "abia", "lga", "ABA NORTH", "ward", "Eziama"));
        assertTrue(q.sql().contains("lower(state) = lower(:state)"), q.sql());
        assertTrue(q.sql().contains("lower(lga) = lower(:lga)"), q.sql());
        assertTrue(q.sql().contains("lower(ward) = lower(:ward)"), q.sql());
        assertEquals("ABA NORTH", q.params().get("lga"));
    }

    @Test void aPollingUnitCodeCanBeSentWithOrWithoutSlashes() {
        assertEquals("01/02/03/004", CbmDashboardApi.puCode("010203004"));
        assertEquals("01/02/03/004", CbmDashboardApi.puCode("01/02/03/004"));
        assertEquals("01/02/03/004", CbmDashboardApi.puCode("01-02-03-004"));
        assertEquals("01/02/03/004", CbmDashboardApi.puCode(" 01 02 03 004 "));
        assertEquals("abc", CbmDashboardApi.puCode("abc"));
        assertEquals("01/02", CbmDashboardApi.puCode("01/02"));
        assertNull(CbmDashboardApi.puCode(null));
        CbmDashboardApi.Query q = CbmDashboardApi.reportsQuery(req("puCode", "240101001"));
        assertEquals("24/01/01/001", q.params().get("puCode"));
        assertTrue(q.sql().contains("lower(pu_code) = lower(:puCode)"), q.sql());
    }

    @Test void aDateAloneMeansTheWholeDay() {
        CbmDashboardApi.Query q = CbmDashboardApi.observationsQuery(req("from", "2026-12-08", "to", "2026-12-08"));
        assertTrue(q.sql().contains("created_at >= :createdFrom and created_at < :createdTo"), q.sql());
        assertEquals(LocalDateTime.of(2026, 12, 8, 0, 0), q.params().get("createdFrom"));
        assertEquals(LocalDateTime.of(2026, 12, 9, 0, 0), q.params().get("createdTo"));
        assertEquals(2, q.countParams().size());
    }

    @Test void aDateAndTimeIsUsedAsGiven() {
        CbmDashboardApi.Query q = CbmDashboardApi.observationsQuery(
            req("from", "2026-12-08T09:30:00", "to", "2026-12-08 17:45"));
        assertTrue(q.sql().contains("created_at >= :createdFrom and created_at <= :createdTo"), q.sql());
        assertEquals(LocalDateTime.of(2026, 12, 8, 9, 30, 0), q.params().get("createdFrom"));
        assertEquals(LocalDateTime.of(2026, 12, 8, 17, 45, 0), q.params().get("createdTo"));
    }

    @Test void aDateThatCannotBeReadIsRejectedWithAHelpfulMessage() {
        for (String bad : new String[] {"08/12/2026", "yesterday", "2026-13-40", "2026-12-08T25:00"}) {
            CbmDashboardApi.BadRequestException e = assertThrows(CbmDashboardApi.BadRequestException.class,
                () -> CbmDashboardApi.observationsQuery(req("from", bad)));
            assertTrue(e.getMessage().startsWith("from must look like"), e.getMessage());
            e = assertThrows(CbmDashboardApi.BadRequestException.class,
                () -> CbmDashboardApi.observationsQuery(req("to", bad)));
            assertTrue(e.getMessage().startsWith("to must look like"), e.getMessage());
        }
    }

    @Test void whatTheCallerTypesNeverReachesTheSqlText() {
        String attack = "x'; drop table cbm_election_observation; --";
        CbmDashboardApi.Query q = CbmDashboardApi.observationsQuery(req(
            "state", attack, "lga", attack, "ward", attack, "type", attack, "reference", attack, "status", attack,
            "puCode", attack));
        assertFalse(q.sql().contains("drop"), q.sql());
        assertFalse(q.sql().contains("--"), q.sql());
        assertFalse(q.sql().contains("'"), q.sql());
        assertEquals(attack, q.params().get("state"));
        assertEquals(attack.toUpperCase(), q.params().get("reference"));
        for (CbmDashboardApi.Query each : List.of(q, CbmDashboardApi.reportsQuery(req("type", attack)),
            CbmDashboardApi.resultsQuery(req("electionType", attack)))) {
            assertFalse(each.sql().contains(";"), each.sql());
            assertFalse(each.countSql().contains(";"), each.countSql());
        }
    }

    @Test void everyStatementIsASelectOnFixedTables() {
        List<String> all = new ArrayList<>(List.of(
            CbmDashboardApi.observationsQuery(req()).sql(), CbmDashboardApi.reportsQuery(req()).sql(),
            CbmDashboardApi.resultsQuery(req()).sql(), CbmDashboardApi.observationsQuery(req()).countSql(),
            CbmDashboardApi.reportsQuery(req()).countSql(), CbmDashboardApi.resultsQuery(req()).countSql(),
            CbmDashboardApi.SUMMARY_SUPERVISORS_SQL, CbmDashboardApi.SUMMARY_RESULTS_SQL,
            CbmDashboardApi.SUMMARY_RESULT_UNITS_SQL, CbmDashboardApi.SUMMARY_OBSERVATIONS_SQL,
            CbmDashboardApi.SUMMARY_REPORTS_SQL));
        for (String sql : all) {
            assertTrue(sql.startsWith("select "), sql);
            assertFalse(sql.contains(";"), sql);
            for (String word : new String[] {"insert ", "update ", "delete ", "drop ", "alter ", "truncate "}) {
                assertFalse(sql.toLowerCase().contains(word), word + " in " + sql);
            }
        }
    }

    @Test void reportsReadTheIncidentTableAndFilterOnTheIncidentType() {
        CbmDashboardApi.Query q = CbmDashboardApi.reportsQuery(req("type", "Ballot Snatching"));
        assertTrue(q.sql().contains("from cbm_election_incident"), q.sql());
        assertTrue(q.sql().contains("lower(incident_type) = lower(:type)"), q.sql());
        assertTrue(q.countSql().startsWith("select count(*) from cbm_election_incident where"), q.countSql());
    }

    @Test void resultsReadTheResultTableAndTheElectionTypeIsWrittenAsItsCode() {
        for (String typed : new String[] {"House of Reps", "house-of-reps", "HOUSE_OF_REPS", "house  of  reps"}) {
            CbmDashboardApi.Query q = CbmDashboardApi.resultsQuery(req("electionType", typed));
            assertTrue(q.sql().contains("from cbm_election_result_submission"), q.sql());
            assertTrue(q.sql().contains("election_type = :electionType"), q.sql());
            assertEquals("HOUSE_OF_REPS", q.params().get("electionType"), typed);
        }
        assertEquals("PRESIDENTIAL", CbmDashboardApi.resultsQuery(req("electionType", "presidential")).params().get("electionType"));
    }

    @Test void flaggedAndCancelledFiltersWork() {
        assertTrue(CbmDashboardApi.resultsQuery(req("flagged", "true")).sql().contains("(flags is not null and flags <> '')"));
        assertTrue(CbmDashboardApi.resultsQuery(req("flagged", "FALSE")).sql().contains("(flags is null or flags = '')"));
        assertTrue(CbmDashboardApi.resultsQuery(req("cancelled", "True")).sql().contains("cancelled = true"));
        assertTrue(CbmDashboardApi.resultsQuery(req("cancelled", "false")).sql().contains("cancelled = false"));
        assertFalse(CbmDashboardApi.resultsQuery(req()).sql().contains("flags is"));
        assertFalse(CbmDashboardApi.resultsQuery(req()).sql().contains("cancelled ="));
        assertTrue(CbmDashboardApi.resultsQuery(req("flagged", "true", "cancelled", "false", "state", "Abia"))
            .sql().contains(" where lower(state) = lower(:state) and (flags is not null and flags <> '') and cancelled = false order by"));
        for (String bad : new String[] {"yes", "1", "maybe"}) {
            assertThrows(CbmDashboardApi.BadRequestException.class, () -> CbmDashboardApi.resultsQuery(req("flagged", bad)));
            assertThrows(CbmDashboardApi.BadRequestException.class, () -> CbmDashboardApi.resultsQuery(req("cancelled", bad)));
        }
    }

    // ---------------------------------------------------------------- rows to JSON

    private static Map<String, Object> observationRow() {
        Map<String, Object> row = new HashMap<>();
        row.put("reference", "CBM-OBS1005");
        row.put("observation_type", "Commencement of Voting");
        row.put("observation_value", "09:00");
        row.put("pu_code", "01/01/01/001");
        row.put("state", "Abia");
        row.put("lga", "ABA NORTH");
        row.put("ward", "EZIAMA");
        row.put("supervisor_reference", "CBM-SV1031");
        row.put("supervisor_name", "Mustaphaji Mohammed");
        row.put("phone_number", "08055550343");
        row.put("member_check", "CONFIRMED");
        row.put("status", "NEW");
        row.put("created_at", Timestamp.valueOf("2026-12-08 15:37:24"));
        return row;
    }

    @Test void anObservationShowsEveryFieldAndMasksThePhone() {
        Map<String, Object> out = CbmDashboardApi.observation(observationRow(), false);
        assertEquals("CBM-OBS1005", out.get("reference"));
        assertEquals("Commencement of Voting", out.get("observationType"));
        assertEquals("09:00", out.get("observationValue"));
        assertEquals("01/01/01/001", out.get("puCode"));
        assertEquals("Abia", out.get("state"));
        assertEquals("ABA NORTH", out.get("lga"));
        assertEquals("EZIAMA", out.get("ward"));
        assertEquals("CBM-SV1031", out.get("supervisorReference"));
        assertEquals("Mustaphaji Mohammed", out.get("supervisorName"));
        assertEquals("0805****343", out.get("supervisorPhone"));
        assertEquals("CONFIRMED", out.get("memberCheck"));
        assertEquals("NEW", out.get("status"));
        assertEquals("2026-12-08T15:37:24", out.get("createdAt"));
        assertEquals(13, out.size());
    }

    @Test void thePhoneIsShownInFullOnlyWhenSwitchedOn() {
        assertEquals("08055550343", CbmDashboardApi.observation(observationRow(), true).get("supervisorPhone"));
        assertEquals("08055550343", CbmDashboardApi.report(observationRow(), true).get("supervisorPhone"));
        assertEquals("08055550343", CbmDashboardApi.result(observationRow(), true).get("supervisorPhone"));
        assertEquals("0805****343", CbmDashboardApi.report(observationRow(), false).get("supervisorPhone"));
        assertEquals("0805****343", CbmDashboardApi.result(observationRow(), false).get("supervisorPhone"));
    }

    @Test void maskingKeepsTheFirstFourAndLastThreeCharacters() {
        assertEquals("0805****343", CbmDashboardApi.maskPhone("08055550343"));
        assertEquals("2348******343", CbmDashboardApi.maskPhone("2348055550343"));
        assertEquals("1234*678", CbmDashboardApi.maskPhone("12345678"));
        assertEquals("*******", CbmDashboardApi.maskPhone("1234567"));
        assertEquals("*****", CbmDashboardApi.maskPhone("12345"));
        assertNull(CbmDashboardApi.maskPhone(null));
        assertNull(CbmDashboardApi.maskPhone("  "));
    }

    @Test void aReportShowsTheIncidentFields() {
        Map<String, Object> row = observationRow();
        row.remove("observation_type");
        row.remove("observation_value");
        row.put("incident_type", "Violence/Threat");
        row.put("description", "hoodlums came and fired teargas");
        Map<String, Object> out = CbmDashboardApi.report(row, false);
        assertEquals("Violence/Threat", out.get("incidentType"));
        assertEquals("hoodlums came and fired teargas", out.get("description"));
        assertFalse(out.containsKey("observationType"));
        assertEquals("CBM-OBS1005", out.get("reference"));
        assertEquals("2026-12-08T15:37:24", out.get("createdAt"));
        assertEquals(13, out.size());
    }

    private static Map<String, Object> resultRow() {
        Map<String, Object> row = observationRow();
        row.remove("observation_type");
        row.remove("observation_value");
        row.put("reference", "CBM-RES1001");
        row.put("election_type", "SENATORIAL");
        row.put("source", "SUPERVISOR");
        row.put("cancelled", Boolean.FALSE);
        row.put("registered_voters", 100);
        row.put("accredited_voters", 95);
        row.put("votes_cast", 90);
        row.put("valid_votes", 85);
        row.put("rejected_votes", 5);
        row.put("party_votes", "APC=50;ADC=10;NDC=10");
        row.put("other_votes", 5);
        row.put("flags", "VALID+REJECTED!=CAST;PARTIES!=VALID");
        return row;
    }

    @Test void aResultShowsTheFiguresThePartiesAndTheFlags() {
        Map<String, Object> out = CbmDashboardApi.result(resultRow(), false);
        assertEquals("CBM-RES1001", out.get("reference"));
        assertEquals("SENATORIAL", out.get("electionType"));
        assertEquals("SUPERVISOR", out.get("source"));
        assertEquals(Boolean.FALSE, out.get("cancelled"));
        assertEquals(100L, out.get("registeredVoters"));
        assertEquals(95L, out.get("accreditedVoters"));
        assertEquals(90L, out.get("votesCast"));
        assertEquals(85L, out.get("validVotes"));
        assertEquals(5L, out.get("rejectedVotes"));
        assertEquals(5L, out.get("otherPartiesVotes"));
        assertEquals(List.of("VALID+REJECTED!=CAST", "PARTIES!=VALID"), out.get("flags"));
        assertEquals(Boolean.TRUE, out.get("flagged"));
        assertEquals("NEW", out.get("status"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> parties = (List<Map<String, Object>>) out.get("partyVotes");
        assertEquals(3, parties.size());
        assertEquals("APC", parties.get(0).get("party"));
        assertEquals(50L, parties.get(0).get("votes"));
        assertEquals("NDC", parties.get(2).get("party"));
        assertEquals(10L, parties.get(2).get("votes"));
    }

    @Test void aCancelledPollHasNoFiguresAndIsNotFlagged() {
        Map<String, Object> row = resultRow();
        for (String column : new String[] {"registered_voters", "accredited_voters", "votes_cast", "valid_votes",
            "rejected_votes", "party_votes", "other_votes", "flags"}) row.put(column, null);
        row.put("cancelled", Boolean.TRUE);
        Map<String, Object> out = CbmDashboardApi.result(row, false);
        assertEquals(Boolean.TRUE, out.get("cancelled"));
        assertNull(out.get("registeredVoters"));
        assertNull(out.get("validVotes"));
        assertNull(out.get("otherPartiesVotes"));
        assertEquals(List.of(), out.get("partyVotes"));
        assertEquals(List.of(), out.get("flags"));
        assertEquals(Boolean.FALSE, out.get("flagged"));
        row.put("cancelled", null);
        assertEquals(Boolean.FALSE, CbmDashboardApi.result(row, false).get("cancelled"));
    }

    @Test void partyVotesAreReadInOrderAndBrokenPiecesAreSkipped() {
        List<Map<String, Object>> parties = CbmDashboardApi.partyVotes("APC=50;;bad;ADC=x;NDC=10;=7;LP=12345;PDP= 3 ");
        assertEquals(4, parties.size());
        assertEquals("APC", parties.get(0).get("party"));
        assertEquals("NDC", parties.get(1).get("party"));
        assertEquals("LP", parties.get(2).get("party"));
        assertEquals(12345L, parties.get(2).get("votes"));
        assertEquals("PDP", parties.get(3).get("party"));
        assertEquals(3L, parties.get(3).get("votes"));
        assertEquals(List.of(), CbmDashboardApi.partyVotes(null));
        assertEquals(List.of(), CbmDashboardApi.partyVotes("  "));
    }

    @Test void flagsAreSplitIntoTheirCodes() {
        assertEquals(List.of("A", "B"), CbmDashboardApi.flags("A;B"));
        assertEquals(List.of("A", "B"), CbmDashboardApi.flags(" A ; ;B;"));
        assertEquals(List.of(), CbmDashboardApi.flags(null));
        assertEquals(List.of(), CbmDashboardApi.flags(""));
    }

    @Test void theTimeIsWrittenWithSecondsWhateverTheDatabaseDriverGivesBack() {
        assertEquals("2026-12-08T09:11:50", CbmDashboardApi.time(Timestamp.valueOf("2026-12-08 09:11:50")));
        assertEquals("2026-12-08T09:11:00", CbmDashboardApi.time(Timestamp.valueOf("2026-12-08 09:11:00")));
        assertEquals("2026-12-08T09:11:00", CbmDashboardApi.time(LocalDateTime.of(2026, 12, 8, 9, 11)));
        assertEquals("2026-12-08T09:11:50.25", CbmDashboardApi.time(LocalDateTime.of(2026, 12, 8, 9, 11, 50, 250_000_000)));
        assertNull(CbmDashboardApi.time(null));
    }

    @Test void everyColumnThatIsSelectedReachesTheJson() {
        Set<String> numbers = Set.of("registered_voters", "accredited_voters", "votes_cast", "valid_votes",
            "rejected_votes", "other_votes");
        for (String which : new String[] {"observation", "report", "result"}) {
            String columns = which.equals("observation") ? CbmDashboardApi.OBSERVATION_COLUMNS
                : which.equals("report") ? CbmDashboardApi.REPORT_COLUMNS : CbmDashboardApi.RESULT_COLUMNS;
            Map<String, Object> row = new LinkedHashMap<>();
            for (String column : columns.split(", ")) {
                Object value = "v_" + column;
                if (numbers.contains(column)) value = 7;
                if (column.equals("cancelled")) value = Boolean.TRUE;
                if (column.equals("created_at")) value = LocalDateTime.of(2026, 1, 2, 3, 4, 5);
                if (column.equals("party_votes")) value = "APC=1";
                if (column.equals("flags")) value = "F1";
                row.put(column, value);
            }
            Map<String, Object> out = which.equals("observation") ? CbmDashboardApi.observation(row, true)
                : which.equals("report") ? CbmDashboardApi.report(row, true) : CbmDashboardApi.result(row, true);
            for (Map.Entry<String, Object> e : out.entrySet()) {
                assertNotNull(e.getValue(), which + " " + e.getKey() + " is empty although its column was filled");
            }
            assertTrue(out.size() >= columns.split(", ").length - 1, which + " " + out.keySet());
        }
    }

    // ---------------------------------------------------------------- pages

    @Test void aPageSaysWhereItSitsInTheWholeList() {
        List<Map<String, Object>> items = List.of(Map.of("a", 1));
        Map<String, Object> out = CbmDashboardApi.page(items, 101, new CbmDashboardApi.Paging(2, 50));
        assertEquals(2, out.get("page"));
        assertEquals(50, out.get("size"));
        assertEquals(101L, out.get("total"));
        assertEquals(3L, out.get("pages"));
        assertEquals(items, out.get("items"));
        assertEquals(2L, CbmDashboardApi.page(items, 100, new CbmDashboardApi.Paging(1, 50)).get("pages"));
        assertEquals(1L, CbmDashboardApi.page(items, 1, new CbmDashboardApi.Paging(1, 50)).get("pages"));
        assertEquals(0L, CbmDashboardApi.page(List.of(), 0, new CbmDashboardApi.Paging(1, 50)).get("pages"));
    }

    // ---------------------------------------------------------------- summary and lists

    private static Map<String, Object> row(Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) m.put((String) pairs[i], pairs[i + 1]);
        return m;
    }

    @Test @SuppressWarnings("unchecked") void theSummaryAddsUpTheCounts() {
        Map<String, Object> out = CbmDashboardApi.summary(
            Arrays.asList(row("status", "AUTHORISED", "n", 3L), row("status", "PENDING", "n", 33L)),
            Arrays.asList(
                row("election_type", "PRESIDENTIAL", "n", 2L, "flagged", 2L, "cancelled", 0L),
                row("election_type", "SENATORIAL", "n", 3L, "flagged", 1L, "cancelled", 1L)),
            2L,
            Arrays.asList(row("type", "Close of Voting", "n", 4), row("type", "Other Observations", "n", 2)),
            Arrays.asList(row("type", "BVAS Fault", "n", 1L)));
        Map<String, Object> sup = (Map<String, Object>) out.get("supervisors");
        assertEquals(36L, sup.get("total"));
        assertEquals(3L, ((Map<String, Object>) sup.get("byStatus")).get("AUTHORISED"));
        assertEquals(33L, ((Map<String, Object>) sup.get("byStatus")).get("PENDING"));
        Map<String, Object> res = (Map<String, Object>) out.get("results");
        assertEquals(5L, res.get("total"));
        assertEquals(3L, res.get("flagged"));
        assertEquals(1L, res.get("cancelled"));
        assertEquals(2L, res.get("pollingUnitsReporting"));
        Map<String, Object> byElection = (Map<String, Object>) res.get("byElectionType");
        assertEquals(3L, ((Map<String, Object>) byElection.get("SENATORIAL")).get("total"));
        assertEquals(1L, ((Map<String, Object>) byElection.get("SENATORIAL")).get("flagged"));
        assertEquals(1L, ((Map<String, Object>) byElection.get("SENATORIAL")).get("cancelled"));
        assertEquals(2L, ((Map<String, Object>) byElection.get("PRESIDENTIAL")).get("flagged"));
        Map<String, Object> obs = (Map<String, Object>) out.get("observations");
        assertEquals(6L, obs.get("total"));
        assertEquals(4L, ((Map<String, Object>) obs.get("byType")).get("Close of Voting"));
        Map<String, Object> rep = (Map<String, Object>) out.get("reports");
        assertEquals(1L, rep.get("total"));
        assertEquals(1L, ((Map<String, Object>) rep.get("byType")).get("BVAS Fault"));
    }

    @Test @SuppressWarnings("unchecked") void anEmptyDatabaseGivesZeroCounts() {
        Map<String, Object> out = CbmDashboardApi.summary(List.of(), List.of(), null, List.of(), List.of());
        assertEquals(0L, ((Map<String, Object>) out.get("supervisors")).get("total"));
        assertEquals(0L, ((Map<String, Object>) out.get("results")).get("total"));
        assertEquals(0L, ((Map<String, Object>) out.get("results")).get("pollingUnitsReporting"));
        assertEquals(0L, ((Map<String, Object>) out.get("observations")).get("total"));
        assertEquals(0L, ((Map<String, Object>) out.get("reports")).get("total"));
    }

    @Test @SuppressWarnings("unchecked") void theListsMatchWhatTheUssdMenusOffer() {
        Map<String, Object> meta = CbmDashboardApi.meta();
        List<String> observationTypes = (List<String>) meta.get("observationTypes");
        assertEquals(CbmElectionFlow.OBSERVATION_TYPES.size(), observationTypes.size());
        assertTrue(observationTypes.contains("Arrival of Materials"));
        assertTrue(observationTypes.contains("Commencement of Voting"));
        assertTrue(observationTypes.contains("Other Observations"));
        assertEquals(CbmElectionFlow.INCIDENT_TYPES, meta.get("reportTypes"));
        assertTrue(((List<String>) meta.get("reportTypes")).contains("Violence/Threat"));
        List<Map<String, Object>> electionTypes = (List<Map<String, Object>>) meta.get("electionTypes");
        assertEquals(CbmElectionFlow.ELECTION_TYPES.size(), electionTypes.size());
        assertEquals("PRESIDENTIAL", electionTypes.get(0).get("code"));
        assertEquals("Presidential Election", electionTypes.get(0).get("name"));
        assertEquals(List.of("PENDING", "AUTHORISED", "REJECTED"), meta.get("supervisorStatuses"));
        assertEquals(List.of("NEW", "FLAGGED"), meta.get("resultStatuses"));
        List<Map<String, Object>> flags = (List<Map<String, Object>>) meta.get("resultFlags");
        assertEquals(CbmElectionFlow.FLAG_COUNT, flags.get(0).get("code"));
        assertEquals(CbmElectionFlow.FLAG_PARTIES, flags.get(1).get("code"));
        assertTrue(((String) flags.get(1).get("meaning")).contains("valid votes"));
    }
}
