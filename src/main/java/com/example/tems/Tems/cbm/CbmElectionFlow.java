package com.example.tems.Tems.cbm;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * City Boy Movement "Election Result Collection" module on *7447#. It is reached from the CBM main menu (option 7).
 *
 *   1. Authorized Access      Register as a polling-unit supervisor (saved as PENDING; CBM authorizes it by changing the
 *                             status in the database), or check the authorization status.
 *   2. Observations           An AUTHORIZED supervisor reports election day times (arrival of materials and officials,
 *                             start of accreditation and voting, end of voting) or another observation.
 *   3. Report Incident        An AUTHORIZED supervisor picks the kind of incident, describes it, confirms, and gets a
 *                             reference (CBM-INC1001). The kinds are INCIDENT_TYPES.
 *   4. Election Results       Officially published results CBM has entered for an election type, or a pointer to INEC's
 *                             IReV result portal when there are none.
 *   5. Check Status           Enter a reference number (CBM-SV..., CBM-INC..., CBM-OBS...) to see its status. Only
 *                             submissions sent from the caller's own phone number are found.
 *   6. Guidelines             Short reporting guidelines, and INEC's contact details.
 *
 * This class keeps no state of its own. The user's position and answers live in the caller's session (the controller's
 * Redis session, per phone number), and everything saved or read comes through the Store, so the class has no
 * dependency on Spring or the database and can be tested on its own.
 *
 * Every screen is held to about 140 visible characters (a notice such as "Invalid." comes on top), because a USSD
 * screen is cut off at roughly 160 to 182 characters depending on the network. That is why the menu lines are shorter
 * than the full names: each sub-menu's heading carries the full name.
 */
public final class CbmElectionFlow {
    private static final Logger LOG = Logger.getLogger(CbmElectionFlow.class.getName());

    /** The caller's per-phone session store. Setting a null value removes the key. */
    public interface Session {
        String get(String key);
        void set(String key, String value);
        /** The caller's phone number in local format (07012345678). */
        String phone();
    }

    /** Where supervisors are saved and looked up. Implemented by CbmElectionSupervisorService. */
    public interface Store {
        /** Saves a new supervisor registration and returns its reference (for example CBM-SV1001). */
        String save(Supervisor supervisor);
        /** The supervisor registered from this phone number, or null. */
        Supervisor findByPhone(String phone);
        /** Asks CBM whether this City Boy Registration ID exists. Never throws for "not found". */
        MemberCheck checkMember(String memberId);
        /** Saves an incident report and returns its reference (for example CBM-INC1001). */
        String saveIncident(Incident incident);
        /** Saves an election day observation and returns its reference (for example CBM-OBS1001). */
        String saveObservation(Observation observation);
        /** The newest published result for an election type (a code from ELECTION_TYPES), or null if there is none. */
        PublishedResult publishedResult(String electionType);
        /** A submission with this reference, only if it was sent from this phone number; otherwise null. */
        Submission findSubmission(String phone, String reference);
    }

    /** CBM's answer about a registration ID. {@code status} is CBM's own member status text, if it gave one. */
    public record MemberCheck(boolean confirmed, String status) {}

    /** A supervisor registration as the flow sees it. */
    public record Supervisor(String phone, String fullName, String memberId, String memberCheck, String memberStatus,
                             String state, String lga, String ward, String puCode,
                             String reference, String status, LocalDateTime createdAt) {}

    /** An incident report as the flow hands it to the Store: the supervisor's details are copied in. */
    public record Incident(String phone, String supervisorReference, String supervisorName, String memberCheck,
                           String state, String lga, String ward, String puCode,
                           String type, String description, LocalDateTime createdAt) {}

    /** An election day observation as the flow hands it to the Store: the supervisor's details are copied in. */
    public record Observation(String phone, String supervisorReference, String supervisorName, String memberCheck,
                              String state, String lga, String ward, String puCode,
                              String type, String value, LocalDateTime createdAt) {}

    /** A result CBM has published: a heading line and the text. */
    public record PublishedResult(String title, String details) {}

    /** What the Store knows about a submission: its kind (KIND_...), reference, stored status and date. */
    public record Submission(String kind, String reference, String status, LocalDateTime createdAt) {}

    public static final String KIND_REGISTRATION = "REGISTRATION";
    public static final String KIND_INCIDENT = "INCIDENT";
    public static final String KIND_OBSERVATION = "OBSERVATION";

    /** Returned by handle() when the user backs out of the election menu. The caller then shows the CBM main menu. */
    public static final String BACK_TO_CBM = "@CBM_MENU";

    /** Supervisor status, as stored. CBM changes it in the database: PENDING -> AUTHORISED or REJECTED. */
    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_AUTHORISED = "AUTHORISED";
    public static final String STATUS_REJECTED = "REJECTED";

    /** Whether CBM could confirm the registration ID when the supervisor registered. */
    public static final String CHECK_CONFIRMED = "CONFIRMED";
    public static final String CHECK_NOT_CONFIRMED = "NOT_CONFIRMED";

    public static final String FLOW_KEY = "cbmElection";
    static final String STEP_KEY = "cbmEsStep";
    static final String CHECK_KEY = "cbmEsCheck";
    static final String MEMBER_STATUS_KEY = "cbmEsMStatus";
    /** The incident type and description being reported. */
    static final String INC_TYPE_KEY = "cbmEsInType";
    static final String INC_TEXT_KEY = "cbmEsInText";
    /** Status of a newly saved observation. */
    public static final String OBSERVATION_NEW = "NEW";
    /** The observation being reported: the index in OBSERVATION_TYPES, and the time or text typed. */
    static final String OBS_TYPE_KEY = "cbmEsObType";
    static final String OBS_VALUE_KEY = "cbmEsObVal";
    /** A long text on screen (a result or a guideline): what it is, and the page. */
    static final String TEXT_SRC_KEY = "cbmEsTxSrc";
    static final String TEXT_PAGE_KEY = "cbmEsTxPg";
    /** Where "any key" goes after a one-screen message. */
    static final String BACK_KEY = "cbmEsBack";
    /** Status of a newly saved incident report. */
    public static final String INCIDENT_NEW = "NEW";
    /** Answers to the registration questions, by position. */
    static final String[] ANSWER_KEYS = {"cbmEsA0", "cbmEsA1", "cbmEsA2", "cbmEsA3", "cbmEsA4", "cbmEsA5"};
    /** Every key this flow uses, so the caller can register them for session extension and reset. */
    public static final String[] SESSION_KEYS = {FLOW_KEY, STEP_KEY, CHECK_KEY, MEMBER_STATUS_KEY,
        "cbmEsA0", "cbmEsA1", "cbmEsA2", "cbmEsA3", "cbmEsA4", "cbmEsA5", INC_TYPE_KEY, INC_TEXT_KEY,
        OBS_TYPE_KEY, OBS_VALUE_KEY, TEXT_SRC_KEY, TEXT_PAGE_KEY, BACK_KEY};

    private static final String S_MENU = "menu";
    private static final String S_INFO = "info";
    private static final String S_REGISTER = "register";
    private static final String S_ID_CHECK = "id_check";
    private static final String S_CONFIRM = "confirm";
    private static final String S_INC_TYPE = "inc_type";
    private static final String S_INC_TEXT = "inc_text";
    private static final String S_INC_CONFIRM = "inc_confirm";
    private static final String S_ACCESS = "access";
    private static final String S_OBS_TYPE = "obs_type";
    private static final String S_OBS_VALUE = "obs_value";
    private static final String S_OBS_CONFIRM = "obs_confirm";
    private static final String S_RESULTS = "results";
    private static final String S_GUIDES = "guides";
    private static final String S_TEXT = "text";
    private static final String S_STATUS = "status";

    private static final String UNAVAILABLE = "Service unavailable. Please try again later.";

    // ---- the registration questions, in the order they are asked ----

    private enum Kind { NAME, MEMBER_ID, STATE, LGA, WARD, PU_CODE }

    private record Step(String field, Kind kind, String prompt) {}

    private static final List<Step> STEPS = List.of(
        new Step("name", Kind.NAME, "Enter your full name:"),
        new Step("memberId", Kind.MEMBER_ID, "Enter your City Boy Registration ID:"),
        new Step("state", Kind.STATE, "Enter your state of voting (e.g. Kano):"),
        new Step("lga", Kind.LGA, "Enter your LGA:"),
        new Step("ward", Kind.WARD, "Enter your Ward:"),
        new Step("pu", Kind.PU_CODE, "Enter your Polling Unit Code\n(8 or 9 digits, e.g. 010203004):"));

    private static final int ID_STEP = 1;
    private static final int STATE_STEP = 2;
    /** The sample code printed on the screen. People copy it, so it is never accepted as an answer. */
    private static final String EXAMPLE_PU = "01/02/03/004";

    // ---- Nigerian states, so the state is stored in one consistent spelling ----

    private static final String[] STATE_NAMES = {
        "Abia", "Adamawa", "Akwa Ibom", "Anambra", "Bauchi", "Bayelsa", "Benue", "Borno", "Cross River", "Delta",
        "Ebonyi", "Edo", "Ekiti", "Enugu", "Gombe", "Imo", "Jigawa", "Kaduna", "Kano", "Katsina", "Kebbi", "Kogi",
        "Kwara", "Lagos", "Nasarawa", "Niger", "Ogun", "Ondo", "Osun", "Oyo", "Plateau", "Rivers", "Sokoto",
        "Taraba", "Yobe", "Zamfara", "FCT Abuja"
    };
    private static final Map<String, String> STATES = new HashMap<>();
    static {
        for (String name : STATE_NAMES) STATES.put(lettersOnly(name), name);
        STATES.put("fct", "FCT Abuja");
        STATES.put("abuja", "FCT Abuja");
        STATES.put("federalcapitalterritory", "FCT Abuja");
        STATES.put("nassarawa", "Nasarawa");
        STATES.put("abujafct", "FCT Abuja");
    }

    private final Supplier<Store> storeSupplier;

    /**
     * @param storeSupplier gives the Store when it is needed (the controller's service is injected after the flow is
     *                      constructed, so it is read lazily). It may return null; the flow then says "try again later".
     */
    public CbmElectionFlow(Supplier<Store> storeSupplier) {
        this.storeSupplier = storeSupplier;
    }

    /** Entry from the CBM main menu: always starts at the election menu with a clean state. */
    public String start(Session s) {
        clear(s);
        s.set(FLOW_KEY, S_MENU);
        return menu(null);
    }

    public void clear(Session s) {
        for (String key : SESSION_KEYS) s.set(key, null);
    }

    /** Every keypress after the entry. Returns "CON ...", "END ..." or BACK_TO_CBM. */
    public String handle(Session s, String input) {
        String choice = input == null ? "" : input.trim();
        String state = s.get(FLOW_KEY);
        if (state == null) return start(s);
        switch (state) {
            case S_MENU:     return handleMenu(s, choice);
            case S_INFO: {   // a one-screen message: any key goes back to where BACK_KEY says (default: the menu)
                String target = s.get(BACK_KEY);
                s.set(BACK_KEY, null);
                return backTo(s, target);
            }
            case S_ACCESS:      return handleAccess(s, choice);
            case S_OBS_TYPE:    return handleObservationType(s, choice);
            case S_OBS_VALUE:   return handleObservationValue(s, choice);
            case S_OBS_CONFIRM: return handleObservationConfirm(s, choice);
            case S_RESULTS:     return handleResultsMenu(s, choice);
            case S_GUIDES:      return handleGuidesMenu(s, choice);
            case S_TEXT:        return handleText(s, choice);
            case S_STATUS:      return handleStatus(s, choice);
            case S_REGISTER: return handleRegister(s, choice);
            case S_ID_CHECK: return handleIdCheck(s, choice);
            case S_CONFIRM:  return handleConfirm(s, choice);
            case S_INC_TYPE:    return handleIncidentType(s, choice);
            case S_INC_TEXT:    return handleIncidentText(s, choice);
            case S_INC_CONFIRM: return handleIncidentConfirm(s, choice);
            default:         return start(s);   // unknown state: do not trap the user
        }
    }

    // ---- the election menu ----

    private String menu(String notice) {
        return "CON " + (notice == null ? "" : notice + "\n")
            + "ELECTION RESULT COLLECTION\n"
            + "1. Authorized Access\n"
            + "2. Observations\n"
            + "3. Report Incident\n"
            + "4. Election Results\n"
            + "5. Check Status\n"
            + "6. Guidelines\n"
            + "0. Back";
    }

    private String handleMenu(Session s, String choice) {
        switch (choice) {
            case "1": return accessMenu(s, null);
            case "2": return gate(s, "Observations", supervisor -> startObservation(s));
            case "3": return gate(s, "Report Incident", supervisor -> startIncident(s));
            case "4": return resultsMenu(s, null);
            case "5": return statusPrompt(s, null);
            case "6": return guidesMenu(s, null);
            case "0":
            case "7":   // the number the Back line had in the outline; the screen shows 0
                clear(s);
                return BACK_TO_CBM;
            default:
                return menu("Invalid.");
        }
    }

    private String showMenu(Session s) {
        s.set(FLOW_KEY, S_MENU);
        return menu(null);
    }

    /** A one-screen message; any key afterwards returns to the election menu. */
    private String info(Session s, String text) {
        return info(s, text, "menu");
    }

    /** A one-screen message; any key afterwards goes to {@code backTarget} ("menu", "access" or "status"). */
    private String info(Session s, String text, String backTarget) {
        s.set(FLOW_KEY, S_INFO);
        s.set(BACK_KEY, backTarget);
        return "CON " + text + "\n\n0. Back";
    }

    private String backTo(Session s, String target) {
        if ("access".equals(target)) return accessMenu(s, null);
        if ("status".equals(target)) return statusPrompt(s, null);
        return showMenu(s);
    }

    // ---- who may use Observations and Report Incident ----

    private record Lookup(boolean available, Supervisor supervisor) {}

    private Lookup lookup(Session s) {
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            if (store == null) return new Lookup(false, null);
            return new Lookup(true, store.findByPhone(s.phone()));
        } catch (RuntimeException e) {
            LOG.warning("cbm_election lookup_failed cause=" + e.getClass().getSimpleName());
            return new Lookup(false, null);
        }
    }

    /** Only an AUTHORIZED supervisor gets past here; what they then see is up to {@code whenAuthorised}. */
    private String gate(Session s, String label, Function<Supervisor, String> whenAuthorised) {
        Lookup found = lookup(s);
        if (!found.available()) return info(s, UNAVAILABLE);
        Supervisor supervisor = found.supervisor();
        if (supervisor == null) {
            return info(s, label + " is for authorized supervisors.\nRegister first under Authorized Access.");
        }
        String status = supervisor.status() == null ? "" : supervisor.status();
        switch (status) {
            case STATUS_AUTHORISED:
                return whenAuthorised.apply(supervisor);
            case STATUS_REJECTED:
                return info(s, label + " is for authorized supervisors.\nYour access was not authorized. Contact CBM.");
            default:
                return info(s, label + " is for authorized supervisors.\nYour access is pending authorization.\nRef: "
                    + supervisor.reference());
        }
    }

    // ---- Report Incident ----

    /** The kinds of incident on the menu. To change the menu, change this list; keep each label short. */
    static final List<String> INCIDENT_TYPES = List.of(
        "Violence/Threat", "Ballot Snatching", "No/Late Materials", "BVAS Fault", "IReV Fault", "Other Incidents");

    private static final int INCIDENT_MIN_CHARS = 5;
    private static final int INCIDENT_MAX_CHARS = 120;

    private String incidentTypeScreen(String notice) {
        StringBuilder screen = new StringBuilder("CON ");
        if (notice != null) screen.append(notice).append('\n');
        screen.append("REPORT INCIDENT");
        for (int i = 0; i < INCIDENT_TYPES.size(); i++) {
            screen.append('\n').append(i + 1).append(". ").append(INCIDENT_TYPES.get(i));
        }
        return screen.append("\n0. Back").toString();
    }

    private String incidentTextPrompt(String notice) {
        return "CON " + (notice == null ? "" : notice + "\n")
            + "Describe what happened\n(" + INCIDENT_MIN_CHARS + " to " + INCIDENT_MAX_CHARS + " characters).\n"
            + "In immediate danger? Alert the authorities (112) first.\n\n0. Back";
    }

    private String incidentConfirmScreen(Session s, String notice) {
        return "CON " + (notice == null ? "Confirm report:" : notice)
            + "\n" + shorten(s.get(INC_TYPE_KEY), 22)
            + "\n" + shorten(s.get(INC_TEXT_KEY), 70)
            + "\n\n1. Submit\n2. Start again\n0. Back";
    }

    private void clearIncident(Session s) {
        s.set(INC_TYPE_KEY, null);
        s.set(INC_TEXT_KEY, null);
    }

    private String startIncident(Session s) {
        clearIncident(s);
        s.set(FLOW_KEY, S_INC_TYPE);
        return incidentTypeScreen(null);
    }

    private String handleIncidentType(Session s, String choice) {
        if (choice.equals("0") || choice.equals("7")) {   // back to the election menu (7 is the number in the outline)
            clearIncident(s);
            s.set(FLOW_KEY, S_MENU);
            return menu(null);
        }
        if (!choice.matches("^[1-9]$") || Integer.parseInt(choice) > INCIDENT_TYPES.size()) {
            return incidentTypeScreen("Invalid.");
        }
        s.set(INC_TYPE_KEY, INCIDENT_TYPES.get(Integer.parseInt(choice) - 1));
        s.set(FLOW_KEY, S_INC_TEXT);
        return incidentTextPrompt(null);
    }

    private String handleIncidentText(Session s, String choice) {
        if (choice.equals("0")) {   // back to the list of types
            clearIncident(s);
            s.set(FLOW_KEY, S_INC_TYPE);
            return incidentTypeScreen(null);
        }
        String text = cleanDescription(choice);
        if (text == null) {
            return incidentTextPrompt("Please enter " + INCIDENT_MIN_CHARS + " to " + INCIDENT_MAX_CHARS + " characters.");
        }
        s.set(INC_TEXT_KEY, text);
        s.set(FLOW_KEY, S_INC_CONFIRM);
        return incidentConfirmScreen(s, null);
    }

    private String handleIncidentConfirm(Session s, String choice) {
        if (s.get(INC_TYPE_KEY) == null || s.get(INC_TEXT_KEY) == null) {   // lost or damaged state: do not trap the user
            clearIncident(s);
            s.set(FLOW_KEY, S_MENU);
            return menu(null);
        }
        switch (choice) {
            case "1":
                return finishIncident(s);
            case "2":   // start again from the types
                return startIncident(s);
            case "0":   // back to the description
                s.set(INC_TEXT_KEY, null);
                s.set(FLOW_KEY, S_INC_TEXT);
                return incidentTextPrompt(null);
            default:
                return incidentConfirmScreen(s, "Invalid choice.");
        }
    }

    /**
     * Saves the report. The supervisor is looked up again, because their status may have changed since the menu. If the
     * lookup or the save fails the report is kept on screen so the supervisor can simply press 1 again.
     */
    private String finishIncident(Session s) {
        Lookup found = lookup(s);
        if (!found.available()) return incidentConfirmScreen(s, "Not saved. Try again.");
        Supervisor supervisor = found.supervisor();
        if (supervisor == null || !STATUS_AUTHORISED.equals(supervisor.status())) {
            clear(s);
            return "END Your access is no longer authorized.\nContact CBM.";
        }
        Incident draft = new Incident(s.phone(), supervisor.reference(), supervisor.fullName(), supervisor.memberCheck(),
            supervisor.state(), supervisor.lga(), supervisor.ward(), supervisor.puCode(),
            s.get(INC_TYPE_KEY), s.get(INC_TEXT_KEY), LocalDateTime.now());
        String reference = saveIncident(draft);
        if (reference == null) return incidentConfirmScreen(s, "Not saved. Try again.");
        clear(s);
        return "END Incident received.\n\nRef: " + reference + "\nPU: " + supervisor.puCode()
            + "\n\nCBM will review it.\nImmediate danger? Alert the authorities (112).";
    }

    private String saveIncident(Incident draft) {
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            return store == null ? null : store.saveIncident(draft);
        } catch (RuntimeException e) {
            LOG.warning("cbm_election incident_save_failed cause=" + e.getClass().getSimpleName());
            return null;
        }
    }

    /** The description with spaces tidied, or null if it is too short, too long, or has no two letters in a row. */
    static String cleanDescription(String raw) {
        if (raw == null) return null;
        String v = raw.replaceAll("\\p{Cntrl}", " ").trim().replaceAll("\\s+", " ");
        if (v.length() < INCIDENT_MIN_CHARS || v.length() > INCIDENT_MAX_CHARS) return null;
        return v.matches(".*\\p{L}{2}.*") ? v : null;   // "12345" and "....." are not descriptions
    }

    // ---- Authorized Access: register, or check the status ----

    private String accessMenu(Session s, String notice) {
        s.set(FLOW_KEY, S_ACCESS);
        return "CON " + (notice == null ? "" : notice + "\n")
            + "AUTHORIZED ACCESS REGISTRATION\n"
            + "1. Register\n"
            + "2. Check Authorization Status\n"
            + "0. Back\n\n"
            + "Access subject to appropriate electoral authorization.";
    }

    private String handleAccess(Session s, String choice) {
        switch (choice) {
            case "1": return startRegistration(s);
            case "2": return authorizationStatus(s);
            case "0":
            case "3":   // the number the Back line had in the outline; the screen shows 0
                return showMenu(s);
            default:
                return accessMenu(s, "Invalid.");
        }
    }

    private String authorizationStatus(Session s) {
        Lookup found = lookup(s);
        if (!found.available()) return info(s, UNAVAILABLE, "access");
        Supervisor supervisor = found.supervisor();
        if (supervisor == null) {
            return info(s, "No registration found for this phone number.\nChoose Register to apply.", "access");
        }
        String status = supervisor.status() == null ? "" : supervisor.status();
        String next = STATUS_AUTHORISED.equals(status) ? ""
            : STATUS_REJECTED.equals(status) ? "\n\nContact CBM."
            : "\n\nCBM will confirm your access.";
        return info(s, "Ref: " + supervisor.reference() + "\nStatus: " + statusLabel(status) + next, "access");
    }

    // ---- Observations (election day times and notes) ----

    /** One kind of observation. {@code label} is what is stored; {@code listLabel} is the short line on the menu. */
    record ObservationType(String label, String listLabel, boolean isTime, String prompt) {}

    /** The observations on the menu. To change the menu, change this list; keep each list label short. */
    static final List<ObservationType> OBSERVATION_TYPES = List.of(
        new ObservationType("Arrival of Materials", "Materials Arrival", true, "Time of Arrival of Materials"),
        new ObservationType("Arrival of Electoral Officials", "Officials Arrival", true, "Time of Arrival of Officials"),
        new ObservationType("Commencement of Accreditation", "Accreditation Start", true, "Time Accreditation Started"),
        new ObservationType("Commencement of Voting", "Voting Start", true, "Time Voting Started"),
        new ObservationType("Close of Voting", "Voting End", true, "Time Voting Ended"),
        new ObservationType("Other Observations", "Other", false, "Other Observations"));

    private String observationTypeScreen(String notice) {
        StringBuilder screen = new StringBuilder("CON ");
        if (notice != null) screen.append(notice).append('\n');
        screen.append("ELECTION DAY OBSERVATIONS");
        for (int i = 0; i < OBSERVATION_TYPES.size(); i++) {
            screen.append('\n').append(i + 1).append(". ").append(OBSERVATION_TYPES.get(i).listLabel());
        }
        return screen.append("\n0. Back").toString();
    }

    private String observationValuePrompt(Session s, String notice) {
        ObservationType type = observationType(s);
        String ask = type.isTime()
            ? type.prompt() + "\n(24-hour, e.g. 0830, or 8:30am):"
            : "Describe the observation\n(" + INCIDENT_MIN_CHARS + " to " + INCIDENT_MAX_CHARS + " characters):";
        return "CON " + (notice == null ? "" : notice + "\n") + ask + "\n\n0. Back";
    }

    private String observationConfirmScreen(Session s, String notice) {
        ObservationType type = observationType(s);
        String value = s.get(OBS_VALUE_KEY);
        return "CON " + (notice == null ? "Confirm observation:" : notice)
            + "\n" + shorten(type.label(), 30)
            + "\n" + shorten(value, 70)
            + "\n\n1. Submit\n2. Start again\n0. Back";
    }

    /** The observation type in the session, or the last one if the session is damaged (callers check first). */
    private ObservationType observationType(Session s) {
        int index = parseStep(s.get(OBS_TYPE_KEY));
        return OBSERVATION_TYPES.get(index >= 0 && index < OBSERVATION_TYPES.size() ? index : 0);
    }

    private boolean observationStateOk(Session s) {
        int index = parseStep(s.get(OBS_TYPE_KEY));
        return index >= 0 && index < OBSERVATION_TYPES.size();
    }

    private void clearObservation(Session s) {
        s.set(OBS_TYPE_KEY, null);
        s.set(OBS_VALUE_KEY, null);
    }

    private String startObservation(Session s) {
        clearObservation(s);
        s.set(FLOW_KEY, S_OBS_TYPE);
        return observationTypeScreen(null);
    }

    private String handleObservationType(Session s, String choice) {
        if (choice.equals("0") || choice.equals("7")) {   // back to the election menu
            clearObservation(s);
            return showMenu(s);
        }
        if (!choice.matches("^[1-9]$") || Integer.parseInt(choice) > OBSERVATION_TYPES.size()) {
            return observationTypeScreen("Invalid.");
        }
        s.set(OBS_TYPE_KEY, String.valueOf(Integer.parseInt(choice) - 1));
        s.set(OBS_VALUE_KEY, null);
        s.set(FLOW_KEY, S_OBS_VALUE);
        return observationValuePrompt(s, null);
    }

    private String handleObservationValue(Session s, String choice) {
        if (!observationStateOk(s)) {   // lost or damaged state: do not trap the user
            clearObservation(s);
            return showMenu(s);
        }
        if (choice.equals("0")) {   // back to the list of observations
            return startObservation(s);
        }
        ObservationType type = observationType(s);
        String value = type.isTime() ? cleanTime(choice) : cleanDescription(choice);
        if (value == null) {
            return observationValuePrompt(s, type.isTime() ? "Enter a time like 0830 or 8:30am."
                : "Please enter " + INCIDENT_MIN_CHARS + " to " + INCIDENT_MAX_CHARS + " characters.");
        }
        s.set(OBS_VALUE_KEY, value);
        s.set(FLOW_KEY, S_OBS_CONFIRM);
        return observationConfirmScreen(s, null);
    }

    private String handleObservationConfirm(Session s, String choice) {
        if (!observationStateOk(s) || s.get(OBS_VALUE_KEY) == null) {   // lost or damaged state
            clearObservation(s);
            return showMenu(s);
        }
        switch (choice) {
            case "1":
                return finishObservation(s);
            case "2":   // start again from the list
                return startObservation(s);
            case "0":   // back to the question
                s.set(OBS_VALUE_KEY, null);
                s.set(FLOW_KEY, S_OBS_VALUE);
                return observationValuePrompt(s, null);
            default:
                return observationConfirmScreen(s, "Invalid choice.");
        }
    }

    /** Saves the observation. The supervisor is looked up again, because their status may have changed. */
    private String finishObservation(Session s) {
        Lookup found = lookup(s);
        if (!found.available()) return observationConfirmScreen(s, "Not saved. Try again.");
        Supervisor supervisor = found.supervisor();
        if (supervisor == null || !STATUS_AUTHORISED.equals(supervisor.status())) {
            clear(s);
            return "END Your access is no longer authorized.\nContact CBM.";
        }
        Observation draft = new Observation(s.phone(), supervisor.reference(), supervisor.fullName(),
            supervisor.memberCheck(), supervisor.state(), supervisor.lga(), supervisor.ward(), supervisor.puCode(),
            observationType(s).label(), s.get(OBS_VALUE_KEY), LocalDateTime.now());
        String reference = saveObservation(draft);
        if (reference == null) return observationConfirmScreen(s, "Not saved. Try again.");
        clear(s);
        return "END Observation received.\n\nRef: " + reference + "\nPU: " + supervisor.puCode()
            + "\n\nThank you. CBM will review it.";
    }

    private String saveObservation(Observation draft) {
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            return store == null ? null : store.saveObservation(draft);
        } catch (RuntimeException e) {
            LOG.warning("cbm_election observation_save_failed cause=" + e.getClass().getSimpleName());
            return null;
        }
    }

    private static final Pattern TIME = Pattern.compile("^(\\d{1,2})(?:[:.]?(\\d{2}))?(am|pm)?$");

    /**
     * A time typed on a phone pad as HH:mm, "0830", "830", "8:30am" or "8am", returned as 24-hour HH:mm, or null.
     * A bare hour with no am/pm ("8") is refused because it could mean either 8 in the morning or 8 in the evening.
     */
    static String cleanTime(String raw) {
        if (raw == null) return null;
        Matcher m = TIME.matcher(raw.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", ""));
        if (!m.matches()) return null;
        String ampm = m.group(3);
        if (m.group(2) == null && ampm == null) return null;
        int hour = Integer.parseInt(m.group(1));
        int minute = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
        if (minute > 59) return null;
        if (ampm != null) {
            if (hour < 1 || hour > 12) return null;
            if (hour == 12) hour = 0;
            if (ampm.equals("pm")) hour += 12;
        } else if (hour > 23) {
            return null;
        }
        return String.format(Locale.ROOT, "%02d:%02d", hour, minute);
    }

    // ---- Election Results: published results, or INEC's portal ----

    /** One kind of election. {@code code} is what is stored with a published result. */
    record ElectionType(String code, String label, String listLabel) {}

    static final List<ElectionType> ELECTION_TYPES = List.of(
        new ElectionType("PRESIDENTIAL", "Presidential Election", "Presidential"),
        new ElectionType("SENATORIAL", "Senatorial Election", "Senatorial"),
        new ElectionType("HOUSE_OF_REPS", "House of Representatives", "House of Reps"),
        new ElectionType("GOVERNORSHIP", "Governorship Election", "Governorship"),
        new ElectionType("STATE_ASSEMBLY", "State House of Assembly", "State Assembly"),
        new ElectionType("OTHER", "Other Elections", "Other Elections"));

    /** Shown when CBM has published nothing for the election. */
    private static final String INEC_PORTAL_NOTE =
        "No result published here yet.\nOfficial results are on INEC's IReV portal:\ninecelectionresults.ng";

    private String resultsMenu(Session s, String notice) {
        s.set(FLOW_KEY, S_RESULTS);
        s.set(TEXT_SRC_KEY, null);
        s.set(TEXT_PAGE_KEY, null);
        StringBuilder screen = new StringBuilder("CON ");
        if (notice != null) screen.append(notice).append('\n');
        screen.append("ELECTION RESULTS");
        for (int i = 0; i < ELECTION_TYPES.size(); i++) {
            screen.append('\n').append(i + 1).append(". ").append(ELECTION_TYPES.get(i).listLabel());
        }
        return screen.append("\n0. Back").toString();
    }

    private String handleResultsMenu(Session s, String choice) {
        if (choice.equals("0") || choice.equals("7")) return showMenu(s);
        if (!choice.matches("^[1-9]$") || Integer.parseInt(choice) > ELECTION_TYPES.size()) {
            return resultsMenu(s, "Invalid.");
        }
        return openText(s, "res:" + (Integer.parseInt(choice) - 1));
    }

    /** The text of an election's published result, or the pointer to INEC's portal when there is none. */
    private String resultText(int index) {
        ElectionType type = ELECTION_TYPES.get(index);
        PublishedResult published = null;
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            if (store != null) published = store.publishedResult(type.code());
        } catch (RuntimeException e) {
            LOG.warning("cbm_election result_read_failed cause=" + e.getClass().getSimpleName());
        }
        if (published == null || published.title() == null || published.title().isBlank()) {
            return type.label() + "\n" + INEC_PORTAL_NOTE;
        }
        String details = clean(published.details());
        return clean(published.title()) + (details.isEmpty() ? "" : "\n" + details);
    }

    // ---- Guidelines ----

    /** One guideline: the short line on the menu and the text. Official wording is CBM's to approve. */
    record Guide(String listLabel, String text) {}

    static final List<Guide> GUIDES = List.of(
        new Guide("Procedures",
            "Electoral Procedures\nArrive early with your CBM ID. Observe only: never interfere with INEC officials, "
            + "voters or security agents. Note when materials and officials arrive, and report problems here."),
        new Guide("Accreditation/Voting",
            "Accreditation & Voting\nVoters are accredited with the BVAS before they vote. Watch that each voter is "
            + "accredited and votes in secret. Note when accreditation and voting start and end."),
        new Guide("Counting/Collation",
            "Counting & Collation\nVotes are counted openly at the polling unit. The result is announced, recorded on "
            + "the result sheet and uploaded to INEC's IReV portal, then collated at ward, LGA and state levels."),
        new Guide("Incident Reporting",
            "Incident Reporting\nUse Report Incident for violence, ballot snatching, missing materials and BVAS or "
            + "IReV faults. Be brief and clear. In immediate danger, alert the authorities first (call 112)."),
        new Guide("Result Verification",
            "Official Result Verification\nOnly results declared by INEC are official. View polling unit results on "
            + "INEC's IReV portal: inecelectionresults.ng. Do not share unverified results."),
        new Guide("INEC Contacts",
            "INEC Contact Information\nCall: 0700-CALL-INEC (0700-2255-4632)\nWeb: inecnigeria.org\n"
            + "Email: iccc@inec.gov.ng"));

    private String guidesMenu(Session s, String notice) {
        s.set(FLOW_KEY, S_GUIDES);
        s.set(TEXT_SRC_KEY, null);
        s.set(TEXT_PAGE_KEY, null);
        StringBuilder screen = new StringBuilder("CON ");
        if (notice != null) screen.append(notice).append('\n');
        screen.append("GUIDELINES");
        for (int i = 0; i < GUIDES.size(); i++) {
            screen.append('\n').append(i + 1).append(". ").append(GUIDES.get(i).listLabel());
        }
        return screen.append("\n0. Back").toString();
    }

    private String handleGuidesMenu(Session s, String choice) {
        if (choice.equals("0") || choice.equals("7")) return showMenu(s);
        if (!choice.matches("^[1-9]$") || Integer.parseInt(choice) > GUIDES.size()) {
            return guidesMenu(s, "Invalid.");
        }
        return openText(s, "guide:" + (Integer.parseInt(choice) - 1));
    }

    // ---- a long text on screen (a result or a guideline), paged ----

    private String openText(Session s, String source) {
        s.set(FLOW_KEY, S_TEXT);
        s.set(TEXT_SRC_KEY, source);
        s.set(TEXT_PAGE_KEY, "0");
        return textScreen(s, 0, null);
    }

    /** The text for a source such as "res:3" or "guide:1", or null if the source is not understood. */
    private String textOf(String source) {
        if (source == null) return null;
        int colon = source.indexOf(':');
        if (colon < 0) return null;
        int index = parseStep(source.substring(colon + 1));
        if (index < 0) return null;
        if (source.startsWith("res:") && index < ELECTION_TYPES.size()) return resultText(index);
        if (source.startsWith("guide:") && index < GUIDES.size()) return GUIDES.get(index).text();
        return null;
    }

    private String textScreen(Session s, int page, String notice) {
        String body = textOf(s.get(TEXT_SRC_KEY));
        if (body == null) return showMenu(s);   // lost or damaged state: do not trap the user
        List<String> pages = CbmActivitiesFlow.textPages(body);
        int p = Math.max(0, Math.min(page, pages.size() - 1));
        s.set(TEXT_PAGE_KEY, String.valueOf(p));
        StringBuilder sb = new StringBuilder("CON ");
        if (notice != null) sb.append(notice).append('\n');
        sb.append(pages.get(p));
        if (pages.size() > 1) sb.append("\n(").append(p + 1).append('/').append(pages.size()).append(')');
        if (p < pages.size() - 1) sb.append("\n6. Next");
        if (p > 0) sb.append("\n7. Prev");
        return sb.append("\n0. Back").toString();
    }

    private String handleText(Session s, String choice) {
        String source = s.get(TEXT_SRC_KEY);
        if (source == null) return showMenu(s);   // lost state: do not trap the user
        if (choice.equals("0")) return source.startsWith("res:") ? resultsMenu(s, null) : guidesMenu(s, null);
        String body = textOf(source);
        if (body == null) return showMenu(s);
        int pageCount = CbmActivitiesFlow.textPages(body).size();
        int page = Math.max(0, Math.min(parseStep(s.get(TEXT_PAGE_KEY)), pageCount - 1));
        if (choice.equals("6") && page < pageCount - 1) return textScreen(s, page + 1, null);
        if (choice.equals("7") && page > 0) return textScreen(s, page - 1, null);
        return textScreen(s, page, "Invalid.");
    }

    // ---- Check Status: a reference number in, its status out ----

    private static final Pattern REFERENCE = Pattern.compile("^CBM-(SV|INC|OBS)[0-9]{4,9}$");
    private static final DateTimeFormatter SUBMITTED = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private String statusPrompt(Session s, String notice) {
        s.set(FLOW_KEY, S_STATUS);
        return "CON " + (notice == null ? "" : notice + "\n")
            + "CHECK SUBMISSION STATUS\nEnter your reference number\n(e.g. CBM-INC1001):\n\n0. Back";
    }

    private String handleStatus(Session s, String choice) {
        if (choice.equals("0")) return showMenu(s);
        String reference = choice.toUpperCase(Locale.ROOT).replaceAll("\\s+", "");
        if (!REFERENCE.matcher(reference).matches()) return statusPrompt(s, "Invalid reference.");
        Submission found;
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            if (store == null) return info(s, UNAVAILABLE, "status");
            found = store.findSubmission(s.phone(), reference);
        } catch (RuntimeException e) {
            LOG.warning("cbm_election status_lookup_failed cause=" + e.getClass().getSimpleName());
            return info(s, UNAVAILABLE, "status");
        }
        if (found == null) {
            return info(s, "No submission " + reference + "\nwas found for this phone number.", "status");
        }
        return info(s, "Ref: " + found.reference() + "\nType: " + kindLabel(found.kind()) + "\nStatus: "
            + submissionStatusLabel(found) + (found.createdAt() == null ? "" : "\nSent: " + SUBMITTED.format(found.createdAt())),
            "menu");
    }

    private static String kindLabel(String kind) {
        if (KIND_REGISTRATION.equals(kind)) return "Access registration";
        if (KIND_INCIDENT.equals(kind)) return "Incident report";
        if (KIND_OBSERVATION.equals(kind)) return "Observation";
        return "Submission";
    }

    private static String submissionStatusLabel(Submission submission) {
        if (KIND_REGISTRATION.equals(submission.kind())) return statusLabel(submission.status());
        if (INCIDENT_NEW.equals(submission.status())) return "Received";
        if ("REVIEWED".equals(submission.status())) return "Reviewed by CBM";
        return submission.status() == null ? "Received" : submission.status();
    }

    // ---- Authorized Access Registration ----

    private String startRegistration(Session s) {
        Lookup found = lookup(s);
        if (!found.available()) return info(s, UNAVAILABLE, "access");
        Supervisor existing = found.supervisor();
        if (existing != null) {   // one registration per phone number: show it instead of making a second
            return info(s, "You are already registered.\nRef: " + existing.reference() + "\nStatus: "
                + statusLabel(existing.status()) + "\n\nTo change your details, contact CBM.", "access");
        }
        clearRegistration(s);
        s.set(FLOW_KEY, S_REGISTER);
        s.set(STEP_KEY, "0");
        return prompt(0, null);
    }

    private String handleRegister(Session s, String choice) {
        int index = parseStep(s.get(STEP_KEY));
        if (index < 0 || index >= STEPS.size()) {   // lost or damaged state: do not trap the user
            clearRegistration(s);
            s.set(FLOW_KEY, S_MENU);
            return menu(null);
        }

        if (choice.equals("0")) {   // back one question; from the first question, back to the Authorized Access menu
            if (index == 0) {
                clearRegistration(s);
                return accessMenu(s, null);
            }
            s.set(STEP_KEY, String.valueOf(index - 1));
            return prompt(index - 1, null);
        }

        Step current = STEPS.get(index);
        String value = validate(current.kind(), choice);
        if (value == null) return prompt(index, invalidNotice(current.kind()));
        if (current.kind() == Kind.PU_CODE) {
            String problem = puProblem(s.get(ANSWER_KEYS[STATE_STEP]), value);
            if (problem != null) return prompt(index, problem);
        }

        s.set(ANSWER_KEYS[index], value);
        if (current.kind() == Kind.MEMBER_ID) return checkMemberId(s, value);
        return advance(s, index);
    }

    /** Moves to the next question, or to the confirm screen after the last one. */
    private String advance(Session s, int index) {
        if (index + 1 < STEPS.size()) {
            s.set(STEP_KEY, String.valueOf(index + 1));
            return prompt(index + 1, null);
        }
        s.set(FLOW_KEY, S_CONFIRM);
        return confirmScreen(s, null);
    }

    /**
     * Asks CBM about the ID as soon as it is typed. If CBM cannot confirm it (wrong ID, or CBM is unreachable - the two
     * look the same from here) the supervisor chooses: type it again, or continue and let CBM check it later.
     */
    private String checkMemberId(Session s, String memberId) {
        MemberCheck check = null;
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            if (store != null) check = store.checkMember(memberId);
        } catch (RuntimeException e) {
            LOG.warning("cbm_election member_check_failed cause=" + e.getClass().getSimpleName());
        }
        if (check != null && check.confirmed()) {
            s.set(CHECK_KEY, CHECK_CONFIRMED);
            s.set(MEMBER_STATUS_KEY, check.status());
            return advance(s, ID_STEP);
        }
        s.set(CHECK_KEY, null);
        s.set(MEMBER_STATUS_KEY, null);
        s.set(FLOW_KEY, S_ID_CHECK);
        return idCheckScreen(null);
    }

    private String idCheckScreen(String notice) {
        return "CON " + (notice == null ? "" : notice + "\n")
            + "We could not confirm that ID right now.\n\n1. Re-enter ID\n2. Continue, CBM will check it\n0. Back";
    }

    private String handleIdCheck(Session s, String choice) {
        switch (choice) {
            case "1":
                s.set(FLOW_KEY, S_REGISTER);
                s.set(STEP_KEY, String.valueOf(ID_STEP));
                return prompt(ID_STEP, null);
            case "2":
                s.set(CHECK_KEY, CHECK_NOT_CONFIRMED);
                s.set(FLOW_KEY, S_REGISTER);
                return advance(s, ID_STEP);
            case "0":
                s.set(FLOW_KEY, S_REGISTER);
                s.set(STEP_KEY, String.valueOf(ID_STEP - 1));
                return prompt(ID_STEP - 1, null);
            default:
                return idCheckScreen("Invalid choice.");
        }
    }

    private String confirmScreen(Session s, String notice) {
        String header = notice == null ? "Confirm details:" : notice;
        return "CON " + header
            + "\n" + shorten(s.get(ANSWER_KEYS[0]), 22)
            + "\nID: " + shorten(s.get(ANSWER_KEYS[1]), 16)
            + "\n" + shorten(s.get(ANSWER_KEYS[2]), 11) + ", " + shorten(s.get(ANSWER_KEYS[3]), 16)
            + "\nWard: " + shorten(s.get(ANSWER_KEYS[4]), 16)
            + "\nPU: " + shorten(s.get(ANSWER_KEYS[5]), 14)
            + "\n\n1. Confirm\n2. Re-enter\n0. Back";
    }

    private String handleConfirm(Session s, String choice) {
        if (!allAnswered(s)) {   // lost or damaged state: do not trap the user
            clearRegistration(s);
            s.set(FLOW_KEY, S_MENU);
            return menu(null);
        }
        switch (choice) {
            case "1":
                return finishRegistration(s);
            case "2":   // start the questions again
                clearRegistration(s);
                s.set(FLOW_KEY, S_REGISTER);
                s.set(STEP_KEY, "0");
                return prompt(0, null);
            case "0":   // back to the last question
                s.set(FLOW_KEY, S_REGISTER);
                s.set(STEP_KEY, String.valueOf(STEPS.size() - 1));
                return prompt(STEPS.size() - 1, null);
            default:
                return confirmScreen(s, "Invalid choice.");
        }
    }

    private String finishRegistration(Session s) {
        String check = CHECK_CONFIRMED.equals(s.get(CHECK_KEY)) ? CHECK_CONFIRMED : CHECK_NOT_CONFIRMED;
        Supervisor draft = new Supervisor(s.phone(), s.get(ANSWER_KEYS[0]), s.get(ANSWER_KEYS[1]), check,
            s.get(MEMBER_STATUS_KEY), s.get(ANSWER_KEYS[2]), s.get(ANSWER_KEYS[3]), s.get(ANSWER_KEYS[4]),
            s.get(ANSWER_KEYS[5]), null, STATUS_PENDING, LocalDateTime.now());
        clear(s);   // the answers are copied into the draft; the session is finished either way

        String reference = save(draft);
        if (reference == null) {
            return "END We could not save your registration. Please try again later.";
        }
        return "END Registration received.\n\nRef: " + reference + "\nStatus: " + statusLabel(STATUS_PENDING)
            + "\n\nCBM will review and confirm your access.\n\nKeep your reference number.";
    }

    private String save(Supervisor draft) {
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            return store == null ? null : store.save(draft);
        } catch (RuntimeException e) {
            LOG.warning("cbm_election save_failed cause=" + e.getClass().getSimpleName());
            return null;
        }
    }

    private boolean allAnswered(Session s) {
        for (String key : ANSWER_KEYS) if (s.get(key) == null) return false;
        return true;
    }

    private void clearRegistration(Session s) {
        s.set(STEP_KEY, null);
        s.set(CHECK_KEY, null);
        s.set(MEMBER_STATUS_KEY, null);
        for (String key : ANSWER_KEYS) s.set(key, null);
    }

    private String prompt(int index, String notice) {
        return "CON " + (notice == null ? "" : notice + "\n") + STEPS.get(index).prompt() + "\n\n0. Back";
    }

    private static int parseStep(String value) {
        if (value == null) return -1;
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String invalidNotice(Kind kind) {
        switch (kind) {
            case NAME:      return "Please enter a valid name.";
            case MEMBER_ID: return "Invalid ID. Enter it as 123456 or CBM-2026-NG-123456.";
            case STATE:     return "State not recognised.";
            case LGA:       return "Please enter a valid LGA.";
            case WARD:      return "Please enter a valid ward.";
            default:        return "Enter 8 or 9 digits, e.g. 010203004.";
        }
    }

    /** The cleaned value to store, or null if the input is not acceptable for this question. */
    private static String validate(Kind kind, String raw) {
        String v = raw.trim().replaceAll("\\s+", " ");
        switch (kind) {
            case NAME:
                return v.matches("^[\\p{L}][\\p{L} .'\\-]{1,59}$") ? v : null;
            case MEMBER_ID: {   // a City Boy ID: 5 to 7 digits, or the full form CBM-2026-NG-123456 (kept in capitals)
                if (v.matches("^[0-9]{5,7}$")) return v;
                return v.matches("(?i)^CBM-[0-9]{4}-NG-[0-9]{5,7}$") ? v.toUpperCase(java.util.Locale.ROOT) : null;
            }
            case STATE: {     // accepts "Kano", "kano state", "FCT", "Abuja" ...
                String key = lettersOnly(v);
                String found = STATES.get(key);
                if (found == null && key.endsWith("state")) found = STATES.get(key.substring(0, key.length() - 5));
                return found;
            }
            case LGA:
                return v.matches("^[\\p{L}][\\p{L} .'\\-/()]{1,39}$") ? v : null;
            case WARD:
                return v.matches("^[\\p{L}\\p{N}][\\p{L}\\p{N} .'\\-/()]{0,39}$") ? v : null;
            case PU_CODE:
                return normalizePollingUnit(v);
            default:
                return null;
        }
    }

    /**
     * INEC polling unit codes are State/LGA/Ward/Unit, for example 01/02/03/004, printed as an 8 or 9 digit number.
     * People cannot type slashes on a USSD pad, so the digits alone are accepted (separators too) and the code is
     * stored in the slash form.
     */
    static String normalizePollingUnit(String v) {
        if (!v.matches("^[0-9 /.\\-]+$")) return null;
        String digits = v.replaceAll("[^0-9]", "");
        if (!digits.matches("^[0-9]{8,9}$")) return null;
        return digits.substring(0, 2) + "/" + digits.substring(2, 4) + "/" + digits.substring(4, 6) + "/"
            + digits.substring(6);
    }

    /** Why a polling unit code cannot be right for this state, or null if it can be. */
    static String puProblem(String state, String code) {
        if (EXAMPLE_PU.equals(code)) return "That is only an example. Enter your own polling unit code.";
        int number = stateNumber(state);
        if (number > 0) {
            String prefix = String.format("%02d", number);
            if (!code.startsWith(prefix + "/")) return state + " codes start with " + prefix + ". Check and try again.";
        }
        return null;
    }

    /** INEC's number for a state: alphabetical, 1 for Abia to 36 for Zamfara, 37 for FCT. -1 if unknown. */
    static int stateNumber(String state) {
        for (int i = 0; i < STATE_NAMES.length; i++) {
            if (STATE_NAMES[i].equals(state)) return i + 1;
        }
        return -1;
    }

    /** Text shown to the supervisor for a stored status. */
    public static String statusLabel(String status) {
        if (STATUS_AUTHORISED.equals(status)) return "Authorized";
        if (STATUS_REJECTED.equals(status)) return "Not authorized";
        return "Pending authorization";
    }

    private static String lettersOnly(String value) {
        return value.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /** Wording from the database on one line: no control characters, single spaces. */
    private static String clean(String raw) {
        return raw == null ? "" : raw.replaceAll("\\p{Cntrl}", " ").trim().replaceAll("\\s+", " ");
    }

    private static String shorten(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max - 1) + ".";
    }
}
