package com.example.tems.Tems.cbm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.tems.Tems.cbm.CbmActivitiesFlow.Item;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CbmActivitiesFlowTest {
    private static final String BACK = CbmActivitiesFlow.BACK_TO_CBM;

    /** In-memory store. It returns items in the order they were added (the real service does the sorting). */
    static class MemoryStore implements CbmActivitiesFlow.Store {
        final List<String> categories = new ArrayList<>();
        final List<Item> all = new ArrayList<>();
        final List<String> requested = new ArrayList<>();
        boolean down = false;
        long nextId = 1;

        Item add(String category, String title) {
            return add(category, title, null, null, null, null);
        }

        Item add(String category, String title, String state, LocalDate date, String venue, String details) {
            Item item = new Item(nextId++, title, state, date, venue, details);
            categories.add(category);
            all.add(item);
            return item;
        }

        void remove(long id) {
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).id() == id) {
                    all.remove(i);
                    categories.remove(i);
                    return;
                }
            }
        }

        @Override public List<Item> items(String category, String state) {
            requested.add(category + (state == null ? "" : "/" + state));
            if (down) throw new IllegalStateException("database down");
            List<Item> out = new ArrayList<>();
            for (int i = 0; i < all.size(); i++) {
                if (!categories.get(i).equals(category)) continue;
                if (state != null && !state.equalsIgnoreCase(all.get(i).state())) continue;
                out.add(all.get(i));
            }
            return out;
        }

        @Override public List<String> states() {
            if (down) throw new IllegalStateException("database down");
            Set<String> names = new TreeSet<>();
            for (int i = 0; i < all.size(); i++) {
                if (categories.get(i).equals(CbmActivitiesFlow.STATE)) names.add(all.get(i).state());
            }
            return new ArrayList<>(names);
        }

        @Override public Item item(long id) {
            if (down) throw new IllegalStateException("database down");
            for (Item item : all) if (item.id() == id) return item;
            return null;
        }
    }

    private final Map<String, String> store = new HashMap<>();
    private final Set<String> keysWritten = new HashSet<>();
    private MemoryStore db;
    private CbmActivitiesFlow flow;
    private final CbmActivitiesFlow.Session session = new CbmActivitiesFlow.Session() {
        @Override public String get(String key) { return store.get(key); }
        @Override public void set(String key, String value) {
            keysWritten.add(key);
            if (value == null) store.remove(key); else store.put(key, value);
        }
    };

    @BeforeEach void setup() {
        store.clear();
        keysWritten.clear();
        db = new MemoryStore();
        flow = new CbmActivitiesFlow(() -> db);
    }

    // ---- helpers ----

    private String start() { return flow.start(session); }

    /** Sends each key in turn and returns the last reply. */
    private String send(String... keys) {
        String reply = null;
        for (String key : keys) reply = flow.handle(session, key);
        return reply;
    }

    /** The characters the person sees on a "CON ..." reply. */
    private static int visible(String reply) {
        assertTrue(reply.startsWith("CON "), "not a CON reply: " + reply);
        return reply.length() - 4;
    }

    private static void assertFits(String reply) {
        assertTrue(visible(reply) <= 140, visible(reply) + " visible characters: " + reply);
    }

    /** The numbered lines of a screen, as label by number: {"1" -> "Peace Rally", ...}. */
    private static Map<String, String> lines(String reply) {
        Map<String, String> out = new java.util.LinkedHashMap<>();
        for (String line : reply.split("\n")) {
            int dot = line.indexOf(". ");
            if (dot == 1 && Character.isDigit(line.charAt(0))) out.put(line.substring(0, 1), line.substring(3));
        }
        return out;
    }

    /** The key of the line that has this label, or fails. */
    private static String keyOf(String reply, String label) {
        for (Map.Entry<String, String> e : lines(reply).entrySet()) {
            if (e.getValue().equals(label)) return e.getKey();
        }
        throw new AssertionError("no line '" + label + "' in: " + reply);
    }

    private Item event(String title) {
        return db.add(CbmActivitiesFlow.EVENT, title);
    }

    /** Walks to the Upcoming Events list. */
    private String openEvents() { start(); return send("3"); }

    // ---- the Activities menu ----

    @Test void startShowsTheActivitiesMenu() {
        String reply = start();
        assertEquals("CON 1. Nationwide Tours\n2. State Activities\n3. Upcoming Events\n4. Recent Engagements\n"
            + "5. Community and Humanitarian\n6. Activity Reports\n0. Back", reply);
        assertFits(reply);
    }

    @Test void zeroBacksOutToTheCbmMenuAndLeavesNothingInTheSession() {
        start();
        assertEquals(BACK, send("0"));
        assertTrue(store.isEmpty(), "left behind: " + store);
    }

    @Test void sevenIsAlsoBackBecauseThatIsTheNumberInTheOutline() {
        start();
        assertEquals(BACK, send("7"));
    }

    @Test void anythingElseOnTheMenuIsInvalidAndStaysOnTheMenu() {
        start();
        for (String bad : new String[] {"8", "9", "", "abc", "00", "10", "-1", "1x", null}) {
            String reply = flow.handle(session, bad);
            assertTrue(reply.startsWith("CON Invalid.\n1. Nationwide Tours"), "for '" + bad + "': " + reply);
            assertTrue(visible(reply) <= 150, reply);
        }
        assertEquals(BACK, send("0"));   // still on the menu
    }

    @Test void inputWithSpacesAroundADigitIsAccepted() {
        start();
        assertTrue(send(" 1 ").contains("NATIONWIDE TOURS"));
    }

    // ---- Nationwide Tours ----

    @Test void toursMenuListsTheFiveItems() {
        start();
        String reply = send("1");
        assertEquals("CON NATIONWIDE TOURS\n1. Current Tour Location\n2. Next Scheduled Location\n3. Tour Schedule\n"
            + "4. Previous Tour Locations\n5. Tour Reports\n0. Back", reply);
        assertFits(reply);
    }

    @Test void toursMenuBackGoesToTheActivitiesMenu() {
        start();
        send("1");
        assertTrue(send("0").startsWith("CON 1. Nationwide Tours"));
        send("1");
        assertTrue(send("6").startsWith("CON 1. Nationwide Tours"), "6 was the Back number in the outline");
    }

    @Test void toursMenuInvalidKeyStaysThere() {
        start();
        send("1");
        String reply = send("7");
        assertTrue(reply.startsWith("CON Invalid.\nNATIONWIDE TOURS"), reply);
        assertTrue(send("1").contains("Nothing published yet."));   // and the menu still works
    }

    @Test void currentTourOpensTheItemDirectlyWhenThereIsOne() {
        db.add(CbmActivitiesFlow.TOUR_CURRENT, "Kano Leg", null, LocalDate.of(2026, 12, 12), "Kano Central",
            "Meeting youth leaders.");
        start();
        String reply = send("1", "1");
        assertEquals("CON Kano Leg\nDate: 12 Dec 2026\nVenue: Kano Central\nMeeting youth leaders.\n0. Back", reply);
        assertTrue(send("0").startsWith("CON NATIONWIDE TOURS"), "0 goes back to the tours menu");
    }

    @Test void nextScheduledLocationOpensTheItemDirectlyToo() {
        db.add(CbmActivitiesFlow.TOUR_NEXT, "Kaduna Leg", null, null, "Kaduna", null);
        start();
        assertEquals("CON Kaduna Leg\nVenue: Kaduna\n0. Back", send("1", "2"));
    }

    @Test void currentTourWithSeveralItemsShowsAListFirst() {
        db.add(CbmActivitiesFlow.TOUR_CURRENT, "Kano Leg");
        db.add(CbmActivitiesFlow.TOUR_CURRENT, "Jigawa Leg");
        start();
        String list = send("1", "1");
        assertEquals("CON CURRENT TOUR\n1. Kano Leg\n2. Jigawa Leg\n0. Back", list);
        assertEquals("CON Jigawa Leg\n0. Back", send("2"));
        assertEquals(list, send("0"), "0 from the item goes back to the list");
        assertTrue(send("0").startsWith("CON NATIONWIDE TOURS"), "0 from the list goes to the tours menu");
    }

    @Test void tourScheduleListShowsTheDateBeforeTheTitle() {
        db.add(CbmActivitiesFlow.TOUR_SCHEDULE, "Kano", null, LocalDate.of(2026, 12, 12), null, null);
        db.add(CbmActivitiesFlow.TOUR_SCHEDULE, "Kaduna", null, LocalDate.of(2027, 1, 5), null, null);
        db.add(CbmActivitiesFlow.TOUR_SCHEDULE, "Lagos (date to follow)");
        start();
        assertEquals("CON TOUR SCHEDULE\n1. 12 Dec Kano\n2. 5 Jan Kaduna\n3. Lagos (date to follow)\n0. Back",
            send("1", "3"));
        assertEquals("CON Kaduna\nDate: 5 Jan 2027\n0. Back", send("2"));
    }

    @Test void eachTourItemAsksTheStoreForItsOwnCategory() {
        for (String key : new String[] {"1", "2", "3", "4", "5"}) {
            start();
            send("1", key);
        }
        assertEquals(List.of("TOUR_CURRENT", "TOUR_NEXT", "TOUR_SCHEDULE", "TOUR_PREVIOUS", "TOUR_REPORT"), db.requested);
    }

    @Test void previousTourLocationsAndTourReportsListTheirOwnItems() {
        db.add(CbmActivitiesFlow.TOUR_PREVIOUS, "Abuja Leg");
        db.add(CbmActivitiesFlow.TOUR_REPORT, "Abuja Leg Report");
        start();
        assertEquals("CON PREVIOUS TOURS\n1. Abuja Leg\n0. Back", send("1", "4"));
        send("0", "0");
        assertEquals("CON TOUR REPORTS\n1. Abuja Leg Report\n0. Back", send("1", "5"));
    }

    // ---- the other menu items ----

    @Test void upcomingEventsShowDateVenueAndDetails() {
        db.add(CbmActivitiesFlow.EVENT, "Youth Summit", null, LocalDate.of(2026, 12, 20), "Eagle Square, Abuja",
            "Open to all members.");
        start();
        assertEquals("CON UPCOMING EVENTS\n1. 20 Dec Youth Summit\n0. Back", send("3"));
        assertEquals("CON Youth Summit\nDate: 20 Dec 2026\nVenue: Eagle Square, Abuja\nOpen to all members.\n0. Back",
            send("1"));
    }

    @Test void anActivityNamedWithAnAmpersandOrApostropheShowsWithoutThem() {
        db.add(CbmActivitiesFlow.COMMUNITY, "Food & Farming drive", null, null, "Women's Hall", "Women's group & youth.");
        start();
        assertEquals("CON COMMUNITY AND HUMANITARIAN\n1. Food and Farming drive\n0. Back", send("5"));
        String detail = send("1");
        assertTrue(detail.contains("Food and Farming drive"), detail);
        assertTrue(detail.contains("Womens group and youth."), detail);
        assertFalse(detail.contains("&") || detail.contains("'"), detail);
    }

    @Test void recentEngagementsCommunityAndReportsEachOpenTheirOwnCategory() {
        db.add(CbmActivitiesFlow.ENGAGEMENT, "Met market women", null, null, null, "Summary text.");
        db.add(CbmActivitiesFlow.COMMUNITY, "Food drive", null, null, null, "Programme text.");
        db.add(CbmActivitiesFlow.REPORT, "Q3 report", null, null, null, "Report text.");
        start();
        assertEquals("CON RECENT ENGAGEMENTS\n1. Met market women\n0. Back", send("4"));
        assertEquals("CON Met market women\nSummary text.\n0. Back", send("1"));
        send("0", "0");
        assertEquals("CON COMMUNITY AND HUMANITARIAN\n1. Food drive\n0. Back", send("5"));
        assertEquals("CON Food drive\nProgramme text.\n0. Back", send("1"));
        send("0", "0");
        assertEquals("CON ACTIVITY REPORTS\n1. Q3 report\n0. Back", send("6"));
        assertEquals("CON Q3 report\nReport text.\n0. Back", send("1"));
    }

    @Test void anItemWithOnlyATitleShowsTheTitle() {
        event("Open day");
        openEvents();
        assertEquals("CON Open day\n0. Back", send("1"));
    }

    @Test void listBackGoesToTheActivitiesMenu() {
        event("Open day");
        openEvents();
        assertTrue(send("0").startsWith("CON 1. Nationwide Tours"));
    }

    @Test void nothingPublishedSaysSoAndAnyKeyGoesBack() {
        start();
        String reply = send("3");
        assertEquals("CON Nothing published yet.\n\n0. Back", reply);
        assertTrue(send("x").startsWith("CON 1. Nationwide Tours"));
        start();
        send("1", "3");
        assertTrue(send("0").startsWith("CON NATIONWIDE TOURS"), "an empty tour list goes back to the tours menu");
    }

    // ---- State Activities ----

    @Test void stateActivitiesListsOnlyStatesWithPublishedItems() {
        db.add(CbmActivitiesFlow.STATE, "Clean-up", "Lagos", null, null, "Lagos clean-up.");
        db.add(CbmActivitiesFlow.STATE, "Town hall", "Abia", null, null, "Abia town hall.");
        db.add(CbmActivitiesFlow.STATE, "Rally", "Lagos", null, null, "Lagos rally.");
        start();
        assertEquals("CON SELECT STATE\n1. Abia\n2. Lagos\n0. Back", send("2"));
    }

    @Test void pickingAStateListsThatStatesItemsThenTheItem() {
        db.add(CbmActivitiesFlow.STATE, "Clean-up", "Lagos", null, null, "Lagos clean-up.");
        db.add(CbmActivitiesFlow.STATE, "Town hall", "Abia", null, null, "Abia town hall.");
        db.add(CbmActivitiesFlow.STATE, "Rally", "Lagos", null, null, "Lagos rally.");
        start();
        send("2");
        assertEquals("CON LAGOS ACTIVITIES\n1. Clean-up\n2. Rally\n0. Back", send("2"));
        assertEquals("CON Rally\nLagos rally.\n0. Back", send("2"));
    }

    @Test void backFromAStateItemWalksBackThroughTheListTheStatesAndTheMenu() {
        db.add(CbmActivitiesFlow.STATE, "Clean-up", "Lagos", null, null, "Lagos clean-up.");
        db.add(CbmActivitiesFlow.STATE, "Town hall", "Abia", null, null, "Abia town hall.");
        start();
        send("2", "2", "1");
        assertTrue(send("0").startsWith("CON LAGOS ACTIVITIES"));
        assertTrue(send("0").startsWith("CON SELECT STATE"));
        assertTrue(send("0").startsWith("CON 1. Nationwide Tours"));
    }

    @Test void noStateActivitiesPublishedSaysSo() {
        start();
        assertEquals("CON Nothing published yet.\n\n0. Back", send("2"));
        assertTrue(send("1").startsWith("CON 1. Nationwide Tours"));
    }

    @Test void thirtySevenStatesArePagedAndEachOneCanBePicked() {
        String[] names = new String[37];
        for (int i = 0; i < 37; i++) {
            names[i] = "State " + String.format("%02d", i + 1);
            db.add(CbmActivitiesFlow.STATE, "Item of " + names[i], names[i], null, null, "Text of " + names[i] + ".");
        }
        start();
        String screen = send("2");
        List<String> seen = new ArrayList<>();
        int pages = 0;
        while (true) {
            pages++;
            assertFits(screen);
            seen.addAll(lines(screen).values());
            seen.removeIf(l -> l.startsWith("Next") || l.startsWith("Prev") || l.startsWith("Back"));
            if (!screen.contains("6. Next")) break;
            screen = send("6");
        }
        assertTrue(pages > 1);
        assertEquals(Arrays.asList(names), seen, "every state exactly once, in order");
        // go to page 2 and pick the second state on it: it must be the right one
        start();
        screen = send("2", "6");
        assertTrue(screen.contains("(2/" + pages + ")"), screen);
        String second = lines(screen).get("2");
        String list = send("2");
        assertTrue(list.contains(second.toUpperCase()) , list);
        assertTrue(send("1").contains("Item of " + second));
    }

    @Test void backFromAStatesListReturnsToTheStatesPageYouWereOn() {
        for (int i = 0; i < 20; i++) {
            db.add(CbmActivitiesFlow.STATE, "Item " + i, "State " + String.format("%02d", i), null, null, "x");
        }
        start();
        String page2 = send("2", "6");
        send("1");   // a state on page 2
        assertEquals(page2, send("0"));
    }

    @Test void stateNamesAreMatchedIgnoringCapitalLetters() {
        db.add(CbmActivitiesFlow.STATE, "A", "lagos", null, null, null);
        start();
        assertEquals("CON LAGOS ACTIVITIES\n1. A\n0. Back", send("2", "1"));
    }

    // ---- paged lists ----

    private List<String> eventTitles(int count) {
        List<String> titles = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            String title = "Peace Rally Zone " + String.format("%02d", i);
            titles.add(title);
            event(title);
        }
        return titles;
    }

    @Test void aLongListIsSplitIntoPagesThatEachFit() {
        List<String> titles = eventTitles(12);
        String screen = openEvents();
        List<String> seen = new ArrayList<>();
        int pages = 0;
        while (true) {
            pages++;
            assertFits(screen);
            assertTrue(screen.contains("(" + pages + "/"), screen);
            for (Map.Entry<String, String> e : lines(screen).entrySet()) {
                if (!e.getValue().startsWith("Next") && !e.getValue().startsWith("Prev") && !e.getValue().startsWith("Back")) {
                    seen.add(e.getValue());
                }
            }
            if (!screen.contains("6. Next")) break;
            screen = send("6");
        }
        assertTrue(pages >= 2 && pages <= 12, "pages: " + pages);
        assertEquals(titles, seen, "every item once, in order");
    }

    @Test void everyItemOnEveryPageOpensTheRightItemAndBackReturnsToThatPage() {
        eventTitles(12);
        String screen = openEvents();
        int checked = 0;
        while (true) {
            for (Map.Entry<String, String> e : lines(screen).entrySet()) {
                String label = e.getValue();
                if (label.startsWith("Next") || label.startsWith("Prev") || label.startsWith("Back")) continue;
                String detail = send(e.getKey());
                assertEquals("CON " + label + "\n0. Back", detail);
                assertEquals(screen, send("0"), "back lands on the same page");
                checked++;
            }
            if (!screen.contains("6. Next")) break;
            screen = send("6");
        }
        assertEquals(12, checked);
    }

    @Test void previousPageGoesBackAndTheFirstAndLastPageRejectTheWrongKey() {
        eventTitles(12);
        String first = openEvents();
        assertFalse(first.contains("7. Prev"));
        assertTrue(send("7").startsWith("CON Invalid.\nUPCOMING EVENTS (1/"), "7 on the first page");
        String second = send("6");
        assertTrue(second.contains("7. Prev") && second.contains("(2/"));
        assertEquals(first, send("7"));
        String screen = first;
        while (screen.contains("6. Next")) screen = send("6");
        assertTrue(send("6").startsWith("CON Invalid.\nUPCOMING EVENTS ("), "6 on the last page");
        assertTrue(send("1").startsWith("CON Peace Rally Zone"), "and the page still works");
    }

    @Test void aSingleScreenListHasNoPageKeys() {
        eventTitles(3);
        String screen = openEvents();
        assertFalse(screen.contains("Next") || screen.contains("Prev") || screen.contains("("), screen);
        assertTrue(send("6").startsWith("CON Invalid."));
        assertTrue(send("7").startsWith("CON Invalid."));
    }

    @Test void veryLongTitlesAreShortenedAndEveryPageStillFits() {
        for (int i = 1; i <= 25; i++) {
            db.add(CbmActivitiesFlow.COMMUNITY, "Community feeding and health outreach programme number " + i);
        }
        start();
        String screen = send("5");
        int pages = 0;
        Set<String> labels = new HashSet<>();
        while (true) {
            pages++;
            assertFits(screen);
            for (Map.Entry<String, String> e : lines(screen).entrySet()) {
                if (e.getValue().startsWith("Next") || e.getValue().startsWith("Prev") || e.getValue().startsWith("Back")) continue;
                assertTrue(e.getValue().length() <= CbmActivitiesFlow.LABEL_CHARS, e.getValue());
                labels.add(e.getKey() + "@" + pages);
            }
            if (!screen.contains("6. Next")) break;
            screen = send("6");
        }
        assertTrue(pages >= 7, "pages: " + pages);   // 25 long items cannot fit fewer pages
        assertEquals(25, labels.size());
    }

    @Test void titlesWithLineBreaksOrControlCharactersStayOnOneLine() {
        event("Rally\nin\tAbuja\r\n7. Fake line");
        String screen = openEvents();
        // one line, cut at a word end; the "7. Fake line" inside the title cannot pose as a menu line
        assertEquals("CON UPCOMING EVENTS\n1. Rally in Abuja 7.\n0. Back", screen);
        assertEquals(2, lines(screen).size(), "one item line plus the Back line");
    }

    @Test void aLongStateNameIsCutInTheHeading() {
        db.add(CbmActivitiesFlow.STATE, "Item", "Federal Capital Territory Abuja", null, null, null);
        start();
        String screen = send("2", "1");
        assertTrue(screen.startsWith("CON FEDERAL CAPITAL ACTIVITIES\n1. Item"), screen);
        assertFits(screen);
    }

    @Test void fiveLongTitlesDoNotShareOneScreenWhenTheyWouldNotFit() {
        for (int i = 1; i <= 5; i++) db.add(CbmActivitiesFlow.COMMUNITY, "Community programme number " + i + " of five");
        start();
        String screen = send("5");
        assertFits(screen);
        assertTrue(screen.contains("(1/") && screen.contains("6. Next"), screen);
    }

    @Test void onlyASingleDigitPicksAnItemInAList() {
        eventTitles(3);
        openEvents();
        for (String bad : new String[] {"11", "12", "1x", "10", "01", "66", "00"}) {
            String reply = send(bad);
            assertTrue(reply.startsWith("CON Invalid.\nUPCOMING EVENTS"), bad + ": " + reply);
        }
        assertEquals("CON Peace Rally Zone 01\n0. Back", send("1"));
    }

    @Test void onlyASingleDigitPicksAStateToo() {
        db.add(CbmActivitiesFlow.STATE, "Item", "Lagos", null, null, null);
        start();
        send("2");
        assertTrue(send("11").startsWith("CON Invalid.\nSELECT STATE"));
        assertTrue(send("1x").startsWith("CON Invalid.\nSELECT STATE"));
        assertTrue(send("1").startsWith("CON LAGOS ACTIVITIES"));
    }

    @Test void goingBackToTheMenuLeavesOnlyTheFlowStateInTheSession() {
        eventTitles(12);
        openEvents();
        send("6", "1", "0");
        assertTrue(send("0").startsWith("CON 1. Nationwide Tours"));
        assertEquals(1, store.size(), "left behind: " + store);
        db.add(CbmActivitiesFlow.STATE, "Item", "Lagos", null, null, null);
        send("2", "1", "0", "0");
        assertEquals(1, store.size(), "left behind: " + store);
    }

    // ---- long texts ----

    private static String words(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= n; i++) sb.append(i == 1 ? "" : " ").append("word").append(i);
        return sb.toString();
    }

    @Test void aLongTextIsSplitOverScreensWithPageNumbersAndKeys() {
        String details = words(120);
        db.add(CbmActivitiesFlow.ENGAGEMENT, "Town hall meeting", null, LocalDate.of(2026, 11, 2), "Ikeja Hall", details);
        start();
        send("4");
        String page = send("1");
        List<String> collected = new ArrayList<>();
        int n = 0;
        while (true) {
            n++;
            assertFits(page);
            assertTrue(page.contains("(" + n + "/"), page);
            assertEquals(n > 1, page.contains("7. Prev"), page);
            collected.add(page.substring(4, page.indexOf("\n(")));
            if (!page.contains("6. Next")) break;
            page = send("6");
        }
        assertTrue(n >= 5, "pages: " + n);
        assertTrue(collected.get(0).startsWith("Town hall meeting\nDate: 2 Nov 2026\nVenue: Ikeja Hall\nword1 word2"),
            "title, date, venue and details start on their own lines: " + collected.get(0));
        String all = String.join(" ", collected).replace("\n", " ");
        assertTrue(all.startsWith("Town hall meeting Date: 2 Nov 2026 Venue: Ikeja Hall word1 word2"), all);
        assertTrue(all.endsWith("word119 word120"), all);
        assertEquals(words(120), all.substring(all.indexOf("word1 ")), "no word lost or repeated");
    }

    @Test void previousAndNextWorkInsideALongText() {
        db.add(CbmActivitiesFlow.REPORT, "Report", null, null, null, words(80));
        start();
        send("6");
        String first = send("1");
        String second = send("6");
        assertTrue(second.contains("(2/") && second.contains("7. Prev"));
        assertEquals(first, send("7"));
        assertTrue(send("7").startsWith("CON Invalid.\nReport"), "7 on the first page of a text");
        String page = second;
        while (page.contains("6. Next")) page = send("6");
        assertFalse(page.contains("6. Next"));
        String beyond = send("6");   // beyond the end is rejected, and the last page stays
        assertTrue(beyond.startsWith("CON Invalid.\n"), beyond);
        assertEquals("CON " + page.substring(4), beyond.replace("Invalid.\n", ""));
    }

    @Test void backFromALongTextGoesStraightToTheList() {
        event("Open day");
        db.add(CbmActivitiesFlow.EVENT, "Long one", null, null, null, words(100));
        openEvents();
        send("2", "6", "6");
        assertEquals("CON UPCOMING EVENTS\n1. Open day\n2. Long one\n0. Back", send("0"));
    }

    @Test void aWordLongerThanAPageIsCutSoTheScreenStillFits() {
        db.add(CbmActivitiesFlow.REPORT, "Report", null, null, null, "x".repeat(400));
        start();
        String page = send("6", "1");
        int pages = 0;
        while (true) {
            pages++;
            assertFits(page);
            if (!page.contains("6. Next")) break;
            page = send("6");
        }
        assertTrue(pages >= 4, "pages: " + pages);
    }

    @Test void aTextThatJustFitsStaysOnOneScreen() {
        String body = "Report\n" + "y".repeat(132 - "Report\n".length());
        db.add(CbmActivitiesFlow.REPORT, "Report", null, null, null, "y".repeat(132 - "Report\n".length()));
        start();
        String page = send("6", "1");
        assertEquals("CON " + body + "\n0. Back", page);
        assertEquals(140, visible(page));
        assertFalse(page.contains("(1/"));
    }

    @Test void aTextOneCharacterOverIsSplit() {
        String details = "ab ".repeat(41) + "abc";   // 126 characters, no trailing space
        assertEquals(133 - "Report\n".length(), details.length());
        db.add(CbmActivitiesFlow.REPORT, "Report", null, null, null, details);
        start();
        String page = send("6", "1");
        assertTrue(page.contains("(1/2)") && page.contains("6. Next"), page);
        assertFits(page);
    }

    @Test void textPagesNeverExceedTheBudgetWhateverTheText() {
        String[] samples = {
            words(500), "a ".repeat(300), "Title\nDate: 1 Jan 2026\nVenue: " + "Long Venue Name ".repeat(8) + "\n" + words(60),
            "z".repeat(1000), "\n\n\n" + words(40), "one two\nthree four\n" + "five ".repeat(80)
        };
        for (String sample : samples) {
            for (String page : CbmActivitiesFlow.textPages(sample)) {
                assertTrue(page.length() <= CbmActivitiesFlow.TEXT_BUDGET || sample.length() + 8 <= 140,
                    page.length() + " chars: " + page);
            }
        }
    }

    @Test void invalidKeyInADetailKeepsThePage() {
        db.add(CbmActivitiesFlow.REPORT, "Report", null, null, null, words(60));
        start();
        send("6", "1", "6");
        String reply = send("x");
        assertTrue(reply.startsWith("CON Invalid.\n"), reply);
        assertTrue(reply.contains("(2/"), reply);
        assertTrue(visible(reply) <= 150);
    }

    // ---- when things go wrong ----

    @Test void noStoreSaysTryAgainLater() {
        CbmActivitiesFlow noStore = new CbmActivitiesFlow(() -> null);
        noStore.start(session);
        assertEquals("CON Service unavailable. Please try again later.\n\n0. Back", noStore.handle(session, "3"));
        assertTrue(noStore.handle(session, "0").startsWith("CON 1. Nationwide Tours"));
    }

    @Test void aDatabaseFailureIsReportedNotThrown() {
        event("Open day");
        start();
        db.down = true;
        assertEquals("CON Service unavailable. Please try again later.\n\n0. Back", send("3"));
        db.down = false;
        assertTrue(send("0").startsWith("CON 1. Nationwide Tours"));
        assertTrue(send("3").contains("Open day"), "works again once the database is back");
    }

    @Test void statesFailureIsReportedToo() {
        start();
        db.down = true;
        assertTrue(send("2").startsWith("CON Service unavailable."));
    }

    @Test void theDatabaseGoingDownInsideAnItemIsReportedAndBackWorks() {
        event("Open day");
        openEvents();
        send("1");
        db.down = true;
        assertTrue(send("6").startsWith("CON Service unavailable."));
        db.down = false;
        assertTrue(send("x").startsWith("CON UPCOMING EVENTS"), "any key goes back to the list");
    }

    @Test void theDatabaseGoingDownInsideAListIsReported() {
        event("Open day");
        openEvents();
        db.down = true;
        assertTrue(send("1").startsWith("CON Service unavailable."));
    }

    @Test void anItemUnpublishedWhileOpenIsReportedAndBackShowsTheUpdatedList() {
        Item a = event("Open day");
        event("Youth walk");
        openEvents();
        send("1");
        db.remove(a.id());
        assertEquals("CON No longer available.\n\n0. Back", send("6"));
        assertEquals("CON UPCOMING EVENTS\n1. Youth walk\n0. Back", send("0"));
    }

    @Test void aListEmptiedWhileOpenGoesBackToItsMenu() {
        Item a = event("Open day");
        openEvents();
        db.remove(a.id());
        assertEquals("CON Nothing published yet.\n\n0. Back", send("1"));
        assertTrue(send("0").startsWith("CON 1. Nationwide Tours"));
    }

    @Test void aShorterListAfterAnEditDoesNotLeaveYouOnAPageThatIsGone() {
        eventTitles(12);
        openEvents();
        send("6", "6");   // page 3
        for (Item item : new ArrayList<>(db.all)) if (item.id() > 3) db.remove(item.id());
        String reply = send("x");   // any key: the list is re-read
        assertTrue(reply.startsWith("CON Invalid.\nUPCOMING EVENTS"), reply);
        assertFalse(reply.contains("7. Prev"), reply);
        assertTrue(lines(reply).containsKey("1"), reply);
    }

    @Test void aStaleSessionKeyDoesNotTrapTheUser() {
        store.put(CbmActivitiesFlow.FLOW_KEY, "something-new");
        assertTrue(send("1").startsWith("CON 1. Nationwide Tours"));
    }

    @Test void aMissingStateRestartsAtTheMenu() {
        assertTrue(send("3").startsWith("CON 1. Nationwide Tours"));
    }

    @Test void aListWithItsCategoryLostRestartsAtTheMenu() {
        event("Open day");
        openEvents();
        store.remove(CbmActivitiesFlow.CAT_KEY);
        assertTrue(send("1").startsWith("CON 1. Nationwide Tours"));
    }

    @Test void anItemWithItsIdLostRestartsAtTheMenu() {
        event("Open day");
        openEvents();
        send("1");
        store.remove(CbmActivitiesFlow.ITEM_KEY);
        assertTrue(send("0").startsWith("CON 1. Nationwide Tours"));
    }

    // ---- session housekeeping ----

    @Test void onlyRegisteredKeysAreEverWritten() {
        eventTitles(8);
        db.add(CbmActivitiesFlow.STATE, "S", "Lagos", null, null, words(60));
        db.add(CbmActivitiesFlow.TOUR_CURRENT, "T", null, null, null, "x");
        start();
        send("3", "6", "1", "6", "0", "0", "0");
        send("2", "1", "1", "6", "0", "0", "0", "0");
        send("1", "1", "0", "5", "x", "0", "0");
        assertFalse(keysWritten.isEmpty());
        Set<String> registered = new HashSet<>(Arrays.asList(CbmActivitiesFlow.SESSION_KEYS));
        for (String key : keysWritten) assertTrue(registered.contains(key), "unregistered key " + key);
    }

    @Test void clearRemovesEveryKey() {
        event("Open day");
        openEvents();
        send("1");
        assertFalse(store.isEmpty());
        flow.clear(session);
        assertTrue(store.isEmpty(), "left behind: " + store);
    }

    @Test void theKeysAreDistinctFromTheOtherFlowsKeys() {
        Set<String> mine = new HashSet<>(Arrays.asList(CbmActivitiesFlow.SESSION_KEYS));
        assertEquals(CbmActivitiesFlow.SESSION_KEYS.length, mine.size());
        Set<String> others = new HashSet<>(Arrays.asList(CbmSurveyFlow.SESSION_KEYS));
        others.addAll(Arrays.asList(CbmElectionFlow.SESSION_KEYS));
        others.addAll(List.of("cbmFlow", "cbmContentPage"));
        for (String key : mine) assertFalse(others.contains(key), key);
    }

    @Test void startAgainAfterWanderingResetsToTheMenuWithCleanState() {
        eventTitles(12);
        openEvents();
        send("6", "1");
        String menu = start();
        assertTrue(menu.startsWith("CON 1. Nationwide Tours"));
        assertEquals(1, store.size(), "only the flow state is kept: " + store);
        assertNull(store.get(CbmActivitiesFlow.PAGE_KEY));
        assertNull(store.get(CbmActivitiesFlow.ITEM_KEY));
    }

    @Test void everyScreenOfAFullWalkFitsEvenWithTheInvalidNotice() {
        eventTitles(14);
        db.add(CbmActivitiesFlow.TOUR_CURRENT, "Kano Leg", null, LocalDate.of(2026, 12, 12), "Kano Central", words(70));
        db.add(CbmActivitiesFlow.STATE, "Clean-up", "Cross River", null, null, words(40));
        String[][] walks = {
            {"1", "1"}, {"1", "1", "x"}, {"1", "2"}, {"2"}, {"2", "1"}, {"2", "1", "1"}, {"3"}, {"3", "x"},
            {"3", "1"}, {"3", "6"}, {"3", "6", "1"}, {"3", "6", "1", "6"}, {"3", "6", "1", "x"}, {"4"}, {"5"}, {"6"},
            {"9"}, {"1", "9"}
        };
        for (String[] walk : walks) {
            start();
            String reply = send(walk);
            if (reply.startsWith("CON")) assertTrue(visible(reply) <= 150, Arrays.toString(walk) + ": " + reply);
        }
    }
}
