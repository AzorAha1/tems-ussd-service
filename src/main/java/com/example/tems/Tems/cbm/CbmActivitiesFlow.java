package com.example.tems.Tems.cbm;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * City Boy Movement "City Boy Activities" on *7447#. It is reached from the CBM main menu.
 *
 * Everything people read here is published content kept in the database (see CbmActivity), not text in the code.
 * Adding, changing or removing an item is a database change, not a deployment:
 *
 *   Nationwide Tours: Current Tour Location, Next Scheduled Location, Tour Schedule, Previous Tour Locations,
 *                     Tour Reports
 *   State Activities: pick a state, then an item
 *   Upcoming Events, Recent Engagements, Community & Humanitarian, Activity Reports: pick an item
 *
 * A list that does not fit on one screen is split into pages (6 = next page, 7 = previous page), and so is a long
 * piece of text. 0 is always Back. The class keeps no state of its own: where the person is lives in the caller's
 * session (per phone number), and the content comes through the Store, so it has no dependency on Spring or the
 * database and can be tested on its own.
 *
 * Every screen is held to about 140 visible characters, because the network cuts a USSD screen off at roughly 160 to
 * 182 characters (a 168-character CBM menu failed on MTN and Glo). A notice such as "Invalid." comes on top of that.
 */
public final class CbmActivitiesFlow {
    private static final Logger LOG = Logger.getLogger(CbmActivitiesFlow.class.getName());

    /** The caller's per-phone session store. Setting a null value removes the key. */
    public interface Session {
        String get(String key);
        void set(String key, String value);
    }

    /** Where the published content is read from. Implemented by CbmActivityService. */
    public interface Store {
        /**
         * The published items of one category, in the order to show them. For STATE, only the items of the given
         * state (state is null for every other category).
         */
        List<Item> items(String category, String state);
        /** The states that have at least one published STATE item, A to Z. */
        List<String> states();
        /** One item, or null if it was unpublished or removed. */
        Item item(long id);
    }

    /** One published item. Everything except the id and the title can be empty. */
    public record Item(long id, String title, String state, LocalDate date, String venue, String details) {}

    // ---- the categories (the values of cbm_activity.category) ----
    public static final String TOUR_CURRENT = "TOUR_CURRENT";
    public static final String TOUR_NEXT = "TOUR_NEXT";
    public static final String TOUR_SCHEDULE = "TOUR_SCHEDULE";
    public static final String TOUR_PREVIOUS = "TOUR_PREVIOUS";
    public static final String TOUR_REPORT = "TOUR_REPORT";
    public static final String STATE = "STATE";
    public static final String EVENT = "EVENT";
    public static final String ENGAGEMENT = "ENGAGEMENT";
    public static final String COMMUNITY = "COMMUNITY";
    public static final String REPORT = "REPORT";

    /** Returned by handle() when the user backs out of the Activities menu. The caller then shows the CBM main menu. */
    public static final String BACK_TO_CBM = "@CBM_MENU";

    public static final String FLOW_KEY = "cbmAct";
    static final String CAT_KEY = "cbmActCat";
    static final String STATE_KEY = "cbmActSt";
    static final String ITEM_KEY = "cbmActItem";
    static final String PAGE_KEY = "cbmActPg";
    static final String STATES_PAGE_KEY = "cbmActSp";
    static final String TEXT_KEY = "cbmActTx";
    static final String BACK_KEY = "cbmActBk";
    /** Every key this flow uses, so the caller can register them for session extension and reset. */
    public static final String[] SESSION_KEYS = {
        FLOW_KEY, CAT_KEY, STATE_KEY, ITEM_KEY, PAGE_KEY, STATES_PAGE_KEY, TEXT_KEY, BACK_KEY
    };

    private static final String S_MENU = "menu";
    private static final String S_TOURS = "tours";
    private static final String S_STATES = "states";
    private static final String S_LIST = "list";
    private static final String S_DETAIL = "detail";
    private static final String S_INFO = "info";

    private static final String UNAVAILABLE = "Service unavailable. Please try again later.";
    private static final String NOTHING = "Nothing published yet.";

    /** A screen is held to this many visible characters (a notice such as "Invalid." comes on top of it). */
    static final int MAX_SCREEN = 140;
    /** A list page shows at most this many items, so 6 and 7 are always free for next and previous page. */
    static final int PAGE_ITEMS = 5;
    /** A list line is cut to this many characters of its label. */
    static final int LABEL_CHARS = 22;
    /** The most characters of text on one page of a long text (leaves room for the page number and the keys). */
    static final int TEXT_BUDGET = 108;

    private static final DateTimeFormatter LONG_DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);

    private final Supplier<Store> storeSupplier;

    /**
     * @param storeSupplier gives the Store when it is needed (the controller's service is injected after the flow is
     *                      constructed, so it is read lazily). It may return null; the flow then says "try again later".
     */
    public CbmActivitiesFlow(Supplier<Store> storeSupplier) {
        this.storeSupplier = storeSupplier;
    }

    /** Entry from the CBM main menu: always starts at the Activities menu with a clean state. */
    public String start(Session s) {
        clear(s);
        return UssdText.plain(menuState(s, null));
    }

    public void clear(Session s) {
        for (String key : SESSION_KEYS) s.set(key, null);
    }

    /** Every keypress after the entry. Returns "CON ...", "END ..." or BACK_TO_CBM. */
    public String handle(Session s, String input) {
        return UssdText.plain(route(s, input));
    }

    private String route(Session s, String input) {
        String choice = input == null ? "" : input.trim();
        String state = s.get(FLOW_KEY);
        if (state == null) return start(s);
        switch (state) {
            case S_MENU:   return handleMenu(s, choice);
            case S_TOURS:  return handleTours(s, choice);
            case S_STATES: return handleStates(s, choice);
            case S_LIST:   return handleList(s, choice);
            case S_DETAIL: return handleDetail(s, choice);
            case S_INFO:   return goTo(s, s.get(BACK_KEY));   // a one-screen message: any key goes back
            default:       return start(s);                    // unknown state: do not trap the user
        }
    }

    // ---- the Activities menu ----

    private String menuState(Session s, String notice) {
        dropList(s);
        s.set(STATES_PAGE_KEY, null);
        s.set(FLOW_KEY, S_MENU);
        return menuScreen(notice);
    }

    /** No heading: with one the six items would not fit in 140 characters. */
    private static String menuScreen(String notice) {
        return "CON " + (notice == null ? "" : notice + "\n")
            + "1. Nationwide Tours\n"
            + "2. State Activities\n"
            + "3. Upcoming Events\n"
            + "4. Recent Engagements\n"
            + "5. Community and Humanitarian\n"
            + "6. Activity Reports\n"
            + "0. Back";
    }

    private String handleMenu(Session s, String choice) {
        switch (choice) {
            case "1": return toursState(s, null);
            case "2": return statesState(s, 0, null);
            case "3": return openCategory(s, EVENT, null);
            case "4": return openCategory(s, ENGAGEMENT, null);
            case "5": return openCategory(s, COMMUNITY, null);
            case "6": return openCategory(s, REPORT, null);
            case "0":
            case "7":   // the number the Back line had in the outline; the screen shows 0
                clear(s);
                return BACK_TO_CBM;
            default:  return menuScreen("Invalid.");
        }
    }

    // ---- Nationwide Tours ----

    private String toursState(Session s, String notice) {
        dropList(s);
        s.set(STATES_PAGE_KEY, null);
        s.set(FLOW_KEY, S_TOURS);
        return toursScreen(notice);
    }

    private static String toursScreen(String notice) {
        return "CON " + (notice == null ? "" : notice + "\n")
            + "NATIONWIDE TOURS\n"
            + "1. Current Tour Location\n"
            + "2. Next Scheduled Location\n"
            + "3. Tour Schedule\n"
            + "4. Previous Tour Locations\n"
            + "5. Tour Reports\n"
            + "0. Back";
    }

    private String handleTours(Session s, String choice) {
        switch (choice) {
            case "1": return openCategory(s, TOUR_CURRENT, null);
            case "2": return openCategory(s, TOUR_NEXT, null);
            case "3": return openCategory(s, TOUR_SCHEDULE, null);
            case "4": return openCategory(s, TOUR_PREVIOUS, null);
            case "5": return openCategory(s, TOUR_REPORT, null);
            case "0":
            case "6": return menuState(s, null);   // 6 is the number the Back line had in the outline
            default:  return toursScreen("Invalid.");
        }
    }

    // ---- State Activities: pick a state ----

    private String statesState(Session s, int page, String notice) {
        dropList(s);
        s.set(FLOW_KEY, S_STATES);
        List<String> names = states();
        if (names == null) return info(s, UNAVAILABLE, "menu");
        if (names.isEmpty()) return info(s, NOTHING, "menu");
        List<String> labels = new ArrayList<>();
        for (String name : names) labels.add(cut(clean(name), LABEL_CHARS));
        List<int[]> pages = pages("SELECT STATE", labels);
        int p = clampPage(page, pages.size());
        s.set(STATES_PAGE_KEY, String.valueOf(p));
        return listScreen("SELECT STATE", labels, pages, p, notice);
    }

    private String handleStates(Session s, String choice) {
        List<String> names = states();
        if (names == null) return info(s, UNAVAILABLE, "menu");
        if (names.isEmpty()) return info(s, NOTHING, "menu");
        List<String> labels = new ArrayList<>();
        for (String name : names) labels.add(cut(clean(name), LABEL_CHARS));
        List<int[]> pages = pages("SELECT STATE", labels);
        int p = clampPage(intOr(s.get(STATES_PAGE_KEY), 0), pages.size());
        if ("0".equals(choice)) return menuState(s, null);
        if ("6".equals(choice) && p < pages.size() - 1) return statesState(s, p + 1, null);
        if ("7".equals(choice) && p > 0) return statesState(s, p - 1, null);
        int[] range = pages.get(p);
        int n = digit(choice);
        if (n >= 1 && n <= range[1] - range[0]) {
            return openCategory(s, STATE, names.get(range[0] + n - 1));
        }
        s.set(STATES_PAGE_KEY, String.valueOf(p));
        return listScreen("SELECT STATE", labels, pages, p, "Invalid.");
    }

    // ---- a list of items ----

    /** Opens a category. The two single-answer ones (current and next tour location) open the item itself. */
    private String openCategory(Session s, String category, String state) {
        List<Item> items = items(category, state);
        String parent = parentOf(category);
        if (items == null) return info(s, UNAVAILABLE, parent);
        if (items.isEmpty()) return info(s, NOTHING, parent);
        s.set(CAT_KEY, category);
        s.set(STATE_KEY, state);
        s.set(PAGE_KEY, "0");
        s.set(ITEM_KEY, null);
        s.set(TEXT_KEY, null);
        if ((TOUR_CURRENT.equals(category) || TOUR_NEXT.equals(category)) && items.size() == 1) {
            return openItem(s, items.get(0), "up");
        }
        return listState(s, 0, null);
    }

    private String listState(Session s, int page, String notice) {
        String category = s.get(CAT_KEY);
        if (category == null) return start(s);
        List<Item> items = items(category, s.get(STATE_KEY));
        if (items == null) return info(s, UNAVAILABLE, parentOf(category));
        if (items.isEmpty()) return info(s, NOTHING, parentOf(category));
        String head = headingOf(category, s.get(STATE_KEY));
        List<String> labels = labels(items, category);
        List<int[]> pages = pages(head, labels);
        int p = clampPage(page, pages.size());
        s.set(FLOW_KEY, S_LIST);
        s.set(PAGE_KEY, String.valueOf(p));
        s.set(ITEM_KEY, null);
        s.set(TEXT_KEY, null);
        s.set(BACK_KEY, null);
        return listScreen(head, labels, pages, p, notice);
    }

    private String handleList(Session s, String choice) {
        String category = s.get(CAT_KEY);
        if (category == null) return start(s);
        List<Item> items = items(category, s.get(STATE_KEY));
        if (items == null) return info(s, UNAVAILABLE, parentOf(category));
        if (items.isEmpty()) return info(s, NOTHING, parentOf(category));
        String head = headingOf(category, s.get(STATE_KEY));
        List<String> labels = labels(items, category);
        List<int[]> pages = pages(head, labels);
        int p = clampPage(intOr(s.get(PAGE_KEY), 0), pages.size());
        if ("0".equals(choice)) return goTo(s, parentOf(category));
        if ("6".equals(choice) && p < pages.size() - 1) return listState(s, p + 1, null);
        if ("7".equals(choice) && p > 0) return listState(s, p - 1, null);
        int[] range = pages.get(p);
        int n = digit(choice);
        if (n >= 1 && n <= range[1] - range[0]) {
            return openItem(s, items.get(range[0] + n - 1), "list");
        }
        return listState(s, p, "Invalid.");
    }

    // ---- one item ----

    /** Shows an item. back is where 0 goes: "list" (the list it came from) or "up" (the menu above the list). */
    private String openItem(Session s, Item item, String back) {
        s.set(FLOW_KEY, S_DETAIL);
        s.set(ITEM_KEY, String.valueOf(item.id()));
        s.set(TEXT_KEY, "0");
        s.set(BACK_KEY, back);
        return detailScreen(item, 0, null);
    }

    private String handleDetail(Session s, String choice) {
        long id = longOr(s.get(ITEM_KEY), -1);
        String back = s.get(BACK_KEY) == null ? "up" : s.get(BACK_KEY);
        if (id < 0) return start(s);
        Found found = find(id);
        if (!found.available()) return info(s, UNAVAILABLE, back);
        if (found.item() == null) return info(s, "No longer available.", back);
        Item item = found.item();
        List<String> pages = textPages(detailBody(item));
        int p = clampPage(intOr(s.get(TEXT_KEY), 0), pages.size());
        if ("0".equals(choice)) return goTo(s, back);
        if ("6".equals(choice) && p < pages.size() - 1) {
            s.set(TEXT_KEY, String.valueOf(p + 1));
            return detailScreen(item, p + 1, null);
        }
        if ("7".equals(choice) && p > 0) {
            s.set(TEXT_KEY, String.valueOf(p - 1));
            return detailScreen(item, p - 1, null);
        }
        return detailScreen(item, p, "Invalid.");
    }

    private String detailScreen(Item item, int page, String notice) {
        List<String> pages = textPages(detailBody(item));
        int p = clampPage(page, pages.size());
        StringBuilder sb = new StringBuilder("CON ");
        if (notice != null) sb.append(notice).append('\n');
        sb.append(pages.get(p));
        if (pages.size() > 1) sb.append("\n(").append(p + 1).append('/').append(pages.size()).append(')');
        if (p < pages.size() - 1) sb.append("\n6. Next");
        if (p > 0) sb.append("\n7. Prev");
        return sb.append("\n0. Back").toString();
    }

    /** The text of an item: title, then date and venue when there are some, then the details. One line each. */
    private static String detailBody(Item item) {
        StringBuilder sb = new StringBuilder(clean(item.title()));
        if (item.date() != null) sb.append("\nDate: ").append(LONG_DATE.format(item.date()));
        String venue = clean(item.venue());
        if (!venue.isEmpty()) sb.append("\nVenue: ").append(venue);
        String details = clean(item.details());
        if (!details.isEmpty()) sb.append('\n').append(details);
        return sb.toString();
    }

    /**
     * Splits a text over screens at word ends. A text that fits one screen with its Back line stays whole; a longer
     * one is cut into pages of at most TEXT_BUDGET characters, which leaves room for "(2/5)" and the three keys.
     */
    static List<String> textPages(String body) {
        List<String> pages = new ArrayList<>();
        if (body.length() + "\n0. Back".length() <= MAX_SCREEN) {
            pages.add(body);
            return pages;
        }
        StringBuilder cur = new StringBuilder();
        for (String line : body.split("\n")) {
            boolean lineStart = true;
            for (String word : line.split(" ")) {
                for (String piece : pieces(word, TEXT_BUDGET)) {
                    String sep = cur.length() == 0 ? "" : (lineStart ? "\n" : " ");
                    if (cur.length() + sep.length() + piece.length() > TEXT_BUDGET) {
                        pages.add(cur.toString());
                        cur = new StringBuilder(piece);
                    } else {
                        cur.append(sep).append(piece);
                    }
                    lineStart = false;
                }
            }
        }
        if (cur.length() > 0) pages.add(cur.toString());
        if (pages.isEmpty()) pages.add("");
        return pages;
    }

    /** A word cut into pieces of at most max characters (a very long word with no spaces would not fit a page). */
    private static List<String> pieces(String word, int max) {
        List<String> out = new ArrayList<>();
        if (word.isEmpty()) return out;
        for (int i = 0; i < word.length(); i += max) out.add(word.substring(i, Math.min(word.length(), i + max)));
        return out;
    }

    // ---- list screens and pages ----

    private static String listScreen(String head, List<String> labels, List<int[]> pages, int page, String notice) {
        int[] range = pages.get(page);
        StringBuilder sb = new StringBuilder("CON ");
        if (notice != null) sb.append(notice).append('\n');
        sb.append(head);
        if (pages.size() > 1) sb.append(" (").append(page + 1).append('/').append(pages.size()).append(')');
        sb.append('\n');
        for (int i = range[0]; i < range[1]; i++) {
            sb.append(i - range[0] + 1).append(". ").append(labels.get(i)).append('\n');
        }
        if (page < pages.size() - 1) sb.append("6. Next\n");
        if (page > 0) sb.append("7. Prev\n");
        return sb.append("0. Back").toString();
    }

    /**
     * The pages of a list as [first, end) index ranges. One page when everything fits with just the Back line;
     * otherwise each page takes as many items as fit (at most PAGE_ITEMS) with room for the heading, "(9/9)" and all
     * of the next, previous and Back lines, so a page never grows when it gets a neighbour.
     */
    static List<int[]> pages(String head, List<String> labels) {
        List<int[]> out = new ArrayList<>();
        if (labels.isEmpty()) return out;
        if (labels.size() <= PAGE_ITEMS && visible(listScreen(head, labels, List.of(new int[] {0, labels.size()}), 0, null)) <= MAX_SCREEN) {
            out.add(new int[] {0, labels.size()});
            return out;
        }
        int i = 0;
        while (i < labels.size()) {
            int j = i + 1;   // a page always has at least one item
            while (j < labels.size() && j - i < PAGE_ITEMS
                   && worstCase(head, labels.subList(i, j + 1)) <= MAX_SCREEN) {
                j++;
            }
            out.add(new int[] {i, j});
            i = j;
        }
        return out;
    }

    private static int worstCase(String head, List<String> labels) {
        StringBuilder sb = new StringBuilder(head).append(" (99/99)\n");
        for (int i = 0; i < labels.size(); i++) sb.append(i + 1).append(". ").append(labels.get(i)).append('\n');
        return sb.append("6. Next\n7. Prev\n0. Back").length();
    }

    private static int visible(String screen) {
        return screen.length() - 4;   // the "CON " prefix is not shown
    }

    private static int clampPage(int page, int count) {
        return Math.max(0, Math.min(page, Math.max(0, count - 1)));
    }

    private static List<String> labels(List<Item> items, String category) {
        boolean dated = EVENT.equals(category) || TOUR_SCHEDULE.equals(category) || TOUR_PREVIOUS.equals(category);
        List<String> out = new ArrayList<>();
        for (Item item : items) {
            String title = clean(item.title());
            if (title.isEmpty()) title = "Item";
            String label = dated && item.date() != null ? SHORT_DATE.format(item.date()) + " " + title : title;
            out.add(cut(label, LABEL_CHARS));
        }
        return out;
    }

    private static String headingOf(String category, String state) {
        switch (category) {
            case TOUR_CURRENT:  return "CURRENT TOUR";
            case TOUR_NEXT:     return "NEXT TOUR STOP";
            case TOUR_SCHEDULE: return "TOUR SCHEDULE";
            case TOUR_PREVIOUS: return "PREVIOUS TOURS";
            case TOUR_REPORT:   return "TOUR REPORTS";
            case STATE:         return cut(clean(state).toUpperCase(Locale.ENGLISH), 16) + " ACTIVITIES";
            case EVENT:         return "UPCOMING EVENTS";
            case ENGAGEMENT:    return "RECENT ENGAGEMENTS";
            case COMMUNITY:     return "COMMUNITY AND HUMANITARIAN";
            case REPORT:        return "ACTIVITY REPORTS";
            default:            return "ACTIVITIES";
        }
    }

    /** The screen that 0 goes back to from a list (or from an item that was opened without a list). */
    private static String parentOf(String category) {
        if (category == null) return "menu";
        switch (category) {
            case STATE: return "states";
            case TOUR_CURRENT:
            case TOUR_NEXT:
            case TOUR_SCHEDULE:
            case TOUR_PREVIOUS:
            case TOUR_REPORT:   return "tours";
            default:            return "menu";
        }
    }

    // ---- going back, and one-screen messages ----

    private String goTo(Session s, String target) {
        if (target == null) return start(s);
        switch (target) {
            case "menu":   return menuState(s, null);
            case "tours":  return toursState(s, null);
            case "states": return statesState(s, intOr(s.get(STATES_PAGE_KEY), 0), null);
            case "list":   return listState(s, intOr(s.get(PAGE_KEY), 0), null);
            case "up":     return goTo(s, parentOf(s.get(CAT_KEY)));
            default:       return start(s);
        }
    }

    /** A one-screen message. Any key after it goes to target. */
    private String info(Session s, String text, String target) {
        s.set(FLOW_KEY, S_INFO);
        s.set(BACK_KEY, target);
        return "CON " + text + "\n\n0. Back";
    }

    private void dropList(Session s) {
        s.set(CAT_KEY, null);
        s.set(STATE_KEY, null);
        s.set(ITEM_KEY, null);
        s.set(PAGE_KEY, null);
        s.set(TEXT_KEY, null);
        s.set(BACK_KEY, null);
    }

    // ---- store access ----

    /** The items, or null if they could not be read. */
    private List<Item> items(String category, String state) {
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            if (store == null) return null;
            List<Item> items = store.items(category, state);
            return items == null ? new ArrayList<>() : items;
        } catch (Exception e) {
            LOG.warning("Activities could not be read: " + e);
            return null;
        }
    }

    /** The states, or null if they could not be read. */
    private List<String> states() {
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            if (store == null) return null;
            List<String> states = store.states();
            return states == null ? new ArrayList<>() : states;
        } catch (Exception e) {
            LOG.warning("Activity states could not be read: " + e);
            return null;
        }
    }

    private record Found(boolean available, Item item) {}

    private Found find(long id) {
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            if (store == null) return new Found(false, null);
            return new Found(true, store.item(id));
        } catch (Exception e) {
            LOG.warning("Activity " + id + " could not be read: " + e);
            return new Found(false, null);
        }
    }

    // ---- small helpers ----

    /** A single digit 1-9, or -1. Anything else (00, 01, 10, text, empty) is not a choice. */
    private static int digit(String choice) {
        return choice.length() == 1 && choice.charAt(0) >= '1' && choice.charAt(0) <= '9' ? choice.charAt(0) - '0' : -1;
    }

    private static int intOr(String raw, int fallback) {
        try { return raw == null ? fallback : Integer.parseInt(raw.trim()); } catch (NumberFormatException e) { return fallback; }
    }

    private static long longOr(String raw, long fallback) {
        try { return raw == null ? fallback : Long.parseLong(raw.trim()); } catch (NumberFormatException e) { return fallback; }
    }

    /** Wording from the database on one line: no line breaks or control characters, single spaces. */
    private static String clean(String raw) {
        return raw == null ? "" : raw.replaceAll("\\p{Cntrl}", " ").trim().replaceAll("\\s+", " ");
    }

    /** At most {@code max} characters, cut at a word end when there is one in the second half. */
    private static String cut(String text, int max) {
        if (text.length() <= max) return text;
        String head = text.substring(0, max);
        int space = head.lastIndexOf(' ');
        return (space >= max / 2 ? head.substring(0, space) : head).trim();
    }
}
