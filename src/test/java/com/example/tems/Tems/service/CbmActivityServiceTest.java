package com.example.tems.Tems.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.tems.Tems.cbm.CbmActivitiesFlow;
import com.example.tems.Tems.model.CbmActivity;
import com.example.tems.Tems.repository.CbmActivityRepository;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Tests the service against a small in-memory stand-in for the repository (a real database is not needed): it keeps
 * the rows it is given, hands out ids like the database does, and answers the two query methods the service uses the
 * way the database would (published rows only, category matched ignoring capital letters).
 */
class CbmActivityServiceTest {
    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");

    private final List<CbmActivity> rows = new ArrayList<>();
    private long nextId = 1;
    private CbmActivityService service;

    @BeforeEach void setup() {
        rows.clear();
        nextId = 1;
        InvocationHandler h = (proxy, method, args) -> {
            switch (method.getName()) {
                case "save": {
                    CbmActivity row = (CbmActivity) args[0];
                    if (row.getId() == null) row.setId(nextId++);
                    if (!rows.contains(row)) rows.add(row);
                    return row;
                }
                case "findByCategoryIgnoreCaseAndPublishedTrue": {
                    List<CbmActivity> out = new ArrayList<>();
                    for (CbmActivity r : rows) {
                        if (r.isPublished() && r.getCategory().equalsIgnoreCase((String) args[0])) out.add(r);
                    }
                    return out;
                }
                case "findByIdAndPublishedTrue": {
                    for (CbmActivity r : rows) {
                        if (r.isPublished() && r.getId().equals(args[0])) return Optional.of(r);
                    }
                    return Optional.empty();
                }
                case "hashCode": return System.identityHashCode(proxy);
                case "equals": return proxy == args[0];
                case "toString": return "CbmActivityRepository stand-in";
                default: throw new UnsupportedOperationException(method.getName());
            }
        };
        CbmActivityRepository repo = (CbmActivityRepository) Proxy.newProxyInstance(
            CbmActivityRepository.class.getClassLoader(), new Class<?>[] {CbmActivityRepository.class}, h);
        service = new CbmActivityService(repo);
        today("2026-12-10");
    }

    private void today(String date) {
        service.setClock(Clock.fixed(LocalDate.parse(date).atTime(12, 0).atZone(LAGOS).toInstant(), LAGOS));
    }

    // ---- helpers ----

    private CbmActivity row(String category, String title, String state, String date, int order, boolean published) {
        CbmActivity r = new CbmActivity();
        r.setId(nextId++);
        r.setCategory(category);
        r.setTitle(title);
        r.setState(state);
        r.setActivityDate(date == null ? null : LocalDate.parse(date));
        r.setSortOrder(order);
        r.setPublished(published);
        rows.add(r);
        return r;
    }

    private CbmActivity row(String category, String title, String date) {
        return row(category, title, null, date, 0, true);
    }

    private List<String> titles(String category, String state) {
        List<String> out = new ArrayList<>();
        for (CbmActivitiesFlow.Item item : service.items(category, state)) out.add(item.title());
        return out;
    }

    private List<String> titles(String category) { return titles(category, null); }

    // ---- what is shown ----

    @Test void onlyPublishedItemsOfTheAskedCategoryAreReturned() {
        row("EVENT", "Shown", "2026-12-20");
        row("EVENT", "Draft", null, "2026-12-21", 0, false);
        row("ENGAGEMENT", "Other category", "2026-12-22");
        assertEquals(List.of("Shown"), titles("EVENT"));
    }

    @Test void theCategoryNameMatchesIgnoringCapitalLettersAndSpaces() {
        row("event", "Lower case in the table", "2026-12-20");
        assertEquals(List.of("Lower case in the table"), titles("EVENT"));
        assertEquals(List.of("Lower case in the table"), titles(" event "));
    }

    @Test void anUnknownOrMissingCategoryGivesNothing() {
        row("EVENT", "x", "2026-12-20");
        assertTrue(titles("NOPE").isEmpty());
        assertTrue(titles(null).isEmpty());
        assertTrue(titles("  ").isEmpty());
    }

    @Test void anItemKeepsAllItsFields() {
        CbmActivity r = row("EVENT", "Youth Summit", null, "2026-12-20", 0, true);
        r.setVenue("Eagle Square");
        r.setDetails("Open to all.");
        CbmActivitiesFlow.Item item = service.items("EVENT", null).get(0);
        assertEquals(r.getId().longValue(), item.id());
        assertEquals("Youth Summit", item.title());
        assertEquals(LocalDate.of(2026, 12, 20), item.date());
        assertEquals("Eagle Square", item.venue());
        assertEquals("Open to all.", item.details());
    }

    @Test void aRowWithoutATitleIsNeverShown() {
        row("EVENT", "  ", "2026-12-20");
        row("EVENT", "Real", "2026-12-21");
        assertEquals(List.of("Real"), titles("EVENT"));
    }

    // ---- order and dates ----

    @Test void upcomingEventsAreSoonestFirstWithUndatedOnesLast() {
        row("EVENT", "Later", "2027-01-15");
        row("EVENT", "Undated", null);
        row("EVENT", "Soon", "2026-12-12");
        assertEquals(List.of("Soon", "Later", "Undated"), titles("EVENT"));
    }

    @Test void anEventWhoseDateHasPassedIsHiddenButTodayIsKept() {
        row("EVENT", "Yesterday", "2026-12-09");
        row("EVENT", "Today", "2026-12-10");
        row("EVENT", "Tomorrow", "2026-12-11");
        assertEquals(List.of("Today", "Tomorrow"), titles("EVENT"));
    }

    @Test void theTourScheduleFollowsTheSameRules() {
        row("TOUR_SCHEDULE", "Past stop", "2026-11-01");
        row("TOUR_SCHEDULE", "Kano", "2026-12-14");
        row("TOUR_SCHEDULE", "Kaduna", "2026-12-12");
        assertEquals(List.of("Kaduna", "Kano"), titles("TOUR_SCHEDULE"));
    }

    @Test void datesAreJudgedOnNigerianTimeNotUtc() {
        row("EVENT", "Dec 9", "2026-12-09");
        // 23:30 UTC on 9 Dec is 00:30 on 10 Dec in Lagos: the 9 Dec event is already over
        service.setClock(Clock.fixed(Instant.parse("2026-12-09T23:30:00Z"), LAGOS));
        assertTrue(titles("EVENT").isEmpty());
        service.setClock(Clock.fixed(Instant.parse("2026-12-09T22:30:00Z"), LAGOS));   // 23:30 in Lagos, still 9 Dec
        assertEquals(List.of("Dec 9"), titles("EVENT"));
    }

    @Test void theRealClockRunsOnNigerianTime() {
        CbmActivityService fresh = new CbmActivityService(null);
        assertEquals(LAGOS, fresh.clock().getZone());
    }

    @Test void pastItemsAreMostRecentFirstAndKeepTheirOldDates() {
        row("ENGAGEMENT", "Old", "2026-01-05");
        row("ENGAGEMENT", "New", "2026-11-20");
        row("ENGAGEMENT", "Undated", null);
        assertEquals(List.of("New", "Old", "Undated"), titles("ENGAGEMENT"));
        row("TOUR_PREVIOUS", "Abuja", "2026-03-01");
        row("TOUR_PREVIOUS", "Lagos", "2026-09-01");
        assertEquals(List.of("Lagos", "Abuja"), titles("TOUR_PREVIOUS"));
        row("REPORT", "Q1", "2026-04-01");
        row("REPORT", "Q3", "2026-10-01");
        assertEquals(List.of("Q3", "Q1"), titles("REPORT"));
        row("TOUR_REPORT", "Leg 1", "2026-05-01");
        row("TOUR_REPORT", "Leg 2", "2026-08-01");
        assertEquals(List.of("Leg 2", "Leg 1"), titles("TOUR_REPORT"));
    }

    @Test void sameDateGoesToTheNewerRowFirstForPastItems() {
        row("ENGAGEMENT", "First entered", "2026-11-20");
        row("ENGAGEMENT", "Second entered", "2026-11-20");
        assertEquals(List.of("Second entered", "First entered"), titles("ENGAGEMENT"));
    }

    @Test void communityAndCurrentTourFollowSortOrderThenNewest() {
        row("COMMUNITY", "Third", null, "2026-10-01", 2, true);
        row("COMMUNITY", "First", null, null, 1, true);
        row("COMMUNITY", "Second newest", null, "2026-11-01", 2, true);
        assertEquals(List.of("First", "Second newest", "Third"), titles("COMMUNITY"));
        row("TOUR_CURRENT", "Older", null, "2026-12-01", 0, true);
        row("TOUR_CURRENT", "Newer", null, "2026-12-08", 0, true);
        assertEquals(List.of("Newer", "Older"), titles("TOUR_CURRENT"));
    }

    @Test void aListIsCappedAtTheLimit() {
        for (int i = 0; i < CbmActivityService.MAX_LIST + 15; i++) {
            row("ENGAGEMENT", "E" + i, null, LocalDate.of(2026, 1, 1).plusDays(i).toString(), 0, true);
        }
        List<String> shown = titles("ENGAGEMENT");
        assertEquals(CbmActivityService.MAX_LIST, shown.size());
        assertEquals("E" + (CbmActivityService.MAX_LIST + 14), shown.get(0), "the most recent are kept");
    }

    // ---- states ----

    @Test void stateItemsAreFilteredByStateIgnoringCapitalsAndSpaces() {
        row("STATE", "Lagos A", "Lagos", null, 0, true);
        row("STATE", "Lagos B", " lagos  ", null, 0, true);
        row("STATE", "Abia A", "Abia", null, 0, true);
        row("EVENT", "Not a state item", "Lagos", "2026-12-20", 0, true);
        assertEquals(List.of("Lagos B", "Lagos A"), titles("STATE", "LAGOS"));
        assertEquals(List.of("Abia A"), titles("STATE", "Abia"));
        assertTrue(titles("STATE", "Kano").isEmpty());
        assertTrue(titles("STATE", null).isEmpty(), "a state item needs a state to be found");
    }

    @Test void statesAreDistinctSortedAndOnlyThoseWithPublishedItems() {
        row("STATE", "A", "Lagos", null, 0, true);
        row("STATE", "B", "lagos", null, 0, true);
        row("STATE", "C", "Abia", null, 0, true);
        row("STATE", "D", "Kano", null, 0, false);
        row("STATE", "E", "  ", null, 0, true);
        row("STATE", "F", null, null, 0, true);
        row("STATE", " ", "Rivers", null, 0, true);
        row("EVENT", "G", "Ogun", "2026-12-20", 0, true);
        assertEquals(List.of("Abia", "Lagos"), service.states());
    }

    @Test void noStateItemsMeansNoStates() {
        assertTrue(service.states().isEmpty());
    }

    // ---- one item ----

    @Test void itemByIdIsOnlyReturnedWhilePublished() {
        CbmActivity r = row("EVENT", "Youth Summit", "2026-12-20");
        assertNotNull(service.item(r.getId()));
        assertEquals("Youth Summit", service.item(r.getId()).title());
        r.setPublished(false);
        assertNull(service.item(r.getId()));
        assertNull(service.item(9999));
    }

    // ---- the flow and the service together ----

    @Test void aPersonCanWalkTheMenuOnTheRealServiceCode() {
        row("TOUR_CURRENT", "Kano Leg", null, "2026-12-12", 0, true).setVenue("Kano Central");
        row("EVENT", "Youth Summit", null, "2026-12-20", 0, true).setDetails("Open to all.");
        row("EVENT", "Old event", null, "2026-11-01", 0, true);
        row("STATE", "Clean-up", "Lagos", null, 0, true).setDetails("Lagos clean-up.");
        row("ENGAGEMENT", "Met traders", null, "2026-11-02", 0, true);

        Map<String, String> data = new HashMap<>();
        CbmActivitiesFlow.Session s = new CbmActivitiesFlow.Session() {
            @Override public String get(String key) { return data.get(key); }
            @Override public void set(String key, String value) {
                if (value == null) data.remove(key); else data.put(key, value);
            }
        };
        CbmActivitiesFlow flow = new CbmActivitiesFlow(() -> service);

        assertTrue(flow.start(s).startsWith("CON 1. Nationwide Tours"));
        assertTrue(flow.handle(s, "1").startsWith("CON NATIONWIDE TOURS"));
        assertEquals("CON Kano Leg\nDate: 12 Dec 2026\nVenue: Kano Central\n0. Back", flow.handle(s, "1"));
        flow.handle(s, "0");
        flow.handle(s, "0");
        assertEquals("CON UPCOMING EVENTS\n1. 20 Dec Youth Summit\n0. Back", flow.handle(s, "3"));
        assertEquals("CON Youth Summit\nDate: 20 Dec 2026\nOpen to all.\n0. Back", flow.handle(s, "1"));
        flow.handle(s, "0");
        flow.handle(s, "0");
        assertEquals("CON SELECT STATE\n1. Lagos\n0. Back", flow.handle(s, "2"));
        assertEquals("CON LAGOS ACTIVITIES\n1. Clean-up\n0. Back", flow.handle(s, "1"));
        assertEquals("CON Clean-up\nLagos clean-up.\n0. Back", flow.handle(s, "1"));
        flow.handle(s, "0");
        flow.handle(s, "0");
        flow.handle(s, "0");
        assertEquals("CON RECENT ENGAGEMENTS\n1. Met traders\n0. Back", flow.handle(s, "4"));
        assertFalse(flow.handle(s, "0").contains("Old event"));
    }
}
