package com.example.tems.Tems.service;

import com.example.tems.Tems.cbm.CbmActivitiesFlow;
import com.example.tems.Tems.model.CbmActivity;
import com.example.tems.Tems.repository.CbmActivityRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads the published City Boy Activities from the database for the USSD flow (CbmActivitiesFlow). Nothing is
 * written here: the content is added and changed in the cbm_activity table.
 *
 * Order of each list: Upcoming Events and the Tour Schedule soonest first (and an item whose date has passed is left
 * out); Previous Tour Locations, Tour Reports, Recent Engagements and Activity Reports most recent first; the others
 * by sort_order, then most recent first. At most MAX_LIST items are shown per list.
 */
@Service
public class CbmActivityService implements CbmActivitiesFlow.Store {
    /** The most items one list returns (the newest or soonest ones). */
    static final int MAX_LIST = 60;
    private static final ZoneId NIGERIA = ZoneId.of("Africa/Lagos");

    private final CbmActivityRepository activities;
    private Clock clock = Clock.system(NIGERIA);

    public CbmActivityService(CbmActivityRepository activities) {
        this.activities = activities;
    }

    /** For tests: lets them choose "today". */
    void setClock(Clock clock) {
        this.clock = clock;
    }

    /** For tests: the clock in use (the real one runs on Nigerian time). */
    Clock clock() {
        return clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<CbmActivitiesFlow.Item> items(String category, String state) {
        List<CbmActivitiesFlow.Item> out = new ArrayList<>();
        if (category == null || category.isBlank()) return out;
        String cat = category.trim().toUpperCase(Locale.ROOT);
        LocalDate today = LocalDate.now(clock);
        List<CbmActivity> kept = new ArrayList<>();
        for (CbmActivity row : activities.findByCategoryIgnoreCaseAndPublishedTrue(cat)) {
            if (isBlank(row.getTitle())) continue;
            if (CbmActivitiesFlow.STATE.equals(cat) && !sameState(row.getState(), state)) continue;
            if (isUpcoming(cat) && row.getActivityDate() != null && row.getActivityDate().isBefore(today)) continue;
            kept.add(row);
        }
        kept.sort(order(cat));
        for (CbmActivity row : kept) {
            if (out.size() >= MAX_LIST) break;
            out.add(toItem(row));
        }
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> states() {
        Map<String, String> byName = new LinkedHashMap<>();
        for (CbmActivity row : activities.findByCategoryIgnoreCaseAndPublishedTrue(CbmActivitiesFlow.STATE)) {
            if (isBlank(row.getTitle()) || isBlank(row.getState())) continue;
            String name = row.getState().trim().replaceAll("\\s+", " ");
            byName.putIfAbsent(name.toLowerCase(Locale.ROOT), name);
        }
        List<String> out = new ArrayList<>(byName.values());
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public CbmActivitiesFlow.Item item(long id) {
        Optional<CbmActivity> found = activities.findByIdAndPublishedTrue(id);
        return found.isEmpty() ? null : toItem(found.get());
    }

    private static CbmActivitiesFlow.Item toItem(CbmActivity row) {
        return new CbmActivitiesFlow.Item(row.getId(), row.getTitle(), row.getState(), row.getActivityDate(),
            row.getVenue(), row.getDetails());
    }

    /** Categories whose items stop being shown once their date has passed. */
    private static boolean isUpcoming(String category) {
        return CbmActivitiesFlow.EVENT.equals(category) || CbmActivitiesFlow.TOUR_SCHEDULE.equals(category);
    }

    private static Comparator<CbmActivity> order(String category) {
        Comparator<CbmActivity> dateAsc = Comparator.comparing(CbmActivity::getActivityDate,
            Comparator.nullsLast(Comparator.<LocalDate>naturalOrder()));
        Comparator<CbmActivity> dateDesc = Comparator.comparing(CbmActivity::getActivityDate,
            Comparator.nullsLast(Comparator.<LocalDate>reverseOrder()));
        Comparator<CbmActivity> bySort = Comparator.comparingInt(CbmActivity::getSortOrder);
        Comparator<CbmActivity> newestId = Comparator.comparing(CbmActivity::getId, Comparator.reverseOrder());
        Comparator<CbmActivity> oldestId = Comparator.comparing(CbmActivity::getId);
        if (isUpcoming(category)) return dateAsc.thenComparing(bySort).thenComparing(oldestId);
        switch (category) {
            case CbmActivitiesFlow.TOUR_PREVIOUS:
            case CbmActivitiesFlow.TOUR_REPORT:
            case CbmActivitiesFlow.ENGAGEMENT:
            case CbmActivitiesFlow.REPORT:
                return dateDesc.thenComparing(bySort).thenComparing(newestId);
            default:
                return bySort.thenComparing(dateDesc).thenComparing(newestId);
        }
    }

    private static boolean sameState(String a, String b) {
        if (a == null || b == null) return false;
        return a.trim().replaceAll("\\s+", " ").equalsIgnoreCase(b.trim().replaceAll("\\s+", " "));
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
