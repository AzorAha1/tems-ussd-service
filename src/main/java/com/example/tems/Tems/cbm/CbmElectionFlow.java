package com.example.tems.Tems.cbm;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * City Boy Movement "Election Result Collection" module on *7447#. It is reached from the CBM main menu (option 7).
 *
 *   1. Authorized Access      Register as a polling-unit supervisor (saved as PENDING; CBM authorizes it by changing the
 *                             status in the database), or check the authorization status. The supervisor types their
 *                             polling unit code and confirms the state, LGA, ward and name found on INEC's list; a code
 *                             that is not on the list is accepted and CBM checks it later. A supervisor who does not
 *                             know the code presses 1 and picks the state, LGA, ward and unit from lists instead.
 *   2. Observations           An AUTHORIZED supervisor reports election day times (arrival of materials and officials,
 *                             start of accreditation and voting, end of voting) or another observation.
 *   3. Report Incident        An AUTHORIZED supervisor picks the kind of incident, describes it, confirms, and gets a
 *                             reference (CBM-INC1001). The kinds are INCIDENT_TYPES.
 *   4. Election Results       For an election type: an AUTHORIZED supervisor sends their polling unit's result (the
 *                             figures, the votes of each party, or that the poll was cancelled), or anyone reads the
 *                             officially published result CBM has entered, or a pointer to INEC's IReV result portal
 *                             when there is none. A sent result gets a reference (CBM-RES1001) and is only ever an
 *                             unverified submission from the unit, never shown as an official result.
 *   5. Check Status           Enter a reference number (CBM-SV..., CBM-INC..., CBM-OBS..., CBM-RES...) to see its status. Only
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
        /**
         * The polling unit with this code (State/LGA/Ward/Unit, for example 24/01/01/003) from INEC's list, or null
         * when the code is not on the list.
         */
        PollingUnit findPollingUnit(String code);
        /** The LGAs of a state from INEC's list, in code order. The state is its two-digit code, for example 24. */
        List<Place> listLgas(String stateCode);
        /** The wards of an LGA from INEC's list, in code order. */
        List<Place> listWards(String stateCode, String lgaCode);
        /** The polling units of a ward from INEC's list, in code order. */
        List<PollingUnit> listUnits(String stateCode, String lgaCode, String wardCode);
        /** Saves an incident report and returns its reference (for example CBM-INC1001). */
        String saveIncident(Incident incident);
        /** Saves an election day observation and returns its reference (for example CBM-OBS1001). */
        String saveObservation(Observation observation);
        /** The newest published result for an election type (a code from ELECTION_TYPES), or null if there is none. */
        PublishedResult publishedResult(String electionType);
        /** A submission with this reference, only if it was sent from this phone number; otherwise null. */
        Submission findSubmission(String phone, String reference);
        /** The parties to ask about for an election type, in order. Empty when none are set up. */
        List<Party> listParties(String electionType);
        /** Saves a supervisor's polling unit result and returns its reference (for example CBM-RES1001). */
        String saveResult(ResultSubmission result);
        /** The result this phone number already sent for the election type (a code from ELECTION_TYPES), or null. */
        Submission findResult(String phone, String electionType);
    }

    /** CBM's answer about a registration ID. {@code status} is CBM's own member status text, if it gave one. */
    public record MemberCheck(boolean confirmed, String status) {}

    /** A polling unit from INEC's list: its LGA, ward and name, as INEC writes them. */
    public record PollingUnit(String code, String lga, String ward, String name) {}

    /** An LGA or a ward from INEC's list: its two-digit code and its name. */
    public record Place(String code, String name) {}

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

    /** A party on an election's ballot: the short code shown on the phone, and its name. */
    public record Party(String code, String name) {}

    /**
     * A supervisor's polling unit result as the flow hands it to the Store: the supervisor's details are copied in. For
     * a cancelled poll every figure is null. {@code flags} says what did not add up (empty or null when all did).
     */
    public record ResultSubmission(String phone, String supervisorReference, String supervisorName, String memberCheck,
                                   String state, String lga, String ward, String puCode, String electionType,
                                   boolean cancelled, Integer registered, Integer accredited, Integer votesCast,
                                   Integer validVotes, Integer rejectedVotes, Map<String, Integer> partyVotes,
                                   Integer otherVotes, String flags, LocalDateTime createdAt) {}

    /** A result CBM has published: a heading line and the text. */
    public record PublishedResult(String title, String details) {}

    /** What the Store knows about a submission: its kind (KIND_...), reference, stored status and date. */
    public record Submission(String kind, String reference, String status, LocalDateTime createdAt) {}

    public static final String KIND_REGISTRATION = "REGISTRATION";
    public static final String KIND_INCIDENT = "INCIDENT";
    public static final String KIND_OBSERVATION = "OBSERVATION";
    public static final String KIND_RESULT = "RESULT";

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
    /** Status of a result whose figures add up, and of one that did not (CBM looks at those first). */
    public static final String RESULT_NEW = "NEW";
    public static final String RESULT_FLAGGED = "FLAGGED";
    /** What did not add up, as stored in a result's flags. */
    static final String FLAG_COUNT = "VALID+REJECTED!=CAST";
    static final String FLAG_PARTIES = "PARTIES!=VALID";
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
    /** LISTED when the supervisor's polling unit code was found on INEC's list, UNLISTED when they went on without it. */
    static final String PU_MODE_KEY = "cbmEsPuMode";
    /** The polling unit's name from INEC's list, kept while its confirm screen is up. */
    static final String PU_NAME_KEY = "cbmEsPuName";
    /** The state, LGA and ward chosen so far while the supervisor looks for their polling unit by name: "24|Lagos". */
    static final String PICK_STATE_KEY = "cbmEsPkSt";
    static final String PICK_LGA_KEY = "cbmEsPkLg";
    static final String PICK_WARD_KEY = "cbmEsPkWd";
    /** The page of the list on the screen, counting from 0. */
    static final String PICK_PAGE_KEY = "cbmEsPkPg";
    /** The election type being sent (an index in ELECTION_TYPES), the figures typed so far, and the parties asked about. */
    static final String RES_TYPE_KEY = "cbmEsRsT";
    static final String RES_ANS_KEY = "cbmEsRsA";
    static final String RES_PARTIES_KEY = "cbmEsRsP";
    static final String MODE_LISTED = "LISTED";
    static final String MODE_UNLISTED = "UNLISTED";
    /** Status of a newly saved incident report. */
    public static final String INCIDENT_NEW = "NEW";
    /** Answers to the registration questions, by position. */
    static final String[] ANSWER_KEYS = {"cbmEsA0", "cbmEsA1", "cbmEsA2", "cbmEsA3", "cbmEsA4", "cbmEsA5"};
    /** Every key this flow uses, so the caller can register them for session extension and reset. */
    public static final String[] SESSION_KEYS = {FLOW_KEY, STEP_KEY, CHECK_KEY, MEMBER_STATUS_KEY,
        "cbmEsA0", "cbmEsA1", "cbmEsA2", "cbmEsA3", "cbmEsA4", "cbmEsA5", INC_TYPE_KEY, INC_TEXT_KEY,
        OBS_TYPE_KEY, OBS_VALUE_KEY, TEXT_SRC_KEY, TEXT_PAGE_KEY, BACK_KEY, PU_MODE_KEY, PU_NAME_KEY,
        PICK_STATE_KEY, PICK_LGA_KEY, PICK_WARD_KEY, PICK_PAGE_KEY, RES_TYPE_KEY, RES_ANS_KEY, RES_PARTIES_KEY};

    private static final String S_MENU = "menu";
    private static final String S_INFO = "info";
    private static final String S_REGISTER = "register";
    private static final String S_ID_CHECK = "id_check";
    private static final String S_CONFIRM = "confirm";
    private static final String S_PU_FOUND = "pu_found";
    private static final String S_PU_UNLISTED = "pu_unlisted";
    private static final String S_PICK_STATE = "pick_state";
    private static final String S_PICK_LGA = "pick_lga";
    private static final String S_PICK_WARD = "pick_ward";
    private static final String S_PICK_UNIT = "pick_unit";
    private static final String S_INC_TYPE = "inc_type";
    private static final String S_INC_TEXT = "inc_text";
    private static final String S_INC_CONFIRM = "inc_confirm";
    private static final String S_ACCESS = "access";
    private static final String S_OBS_TYPE = "obs_type";
    private static final String S_OBS_VALUE = "obs_value";
    private static final String S_OBS_CONFIRM = "obs_confirm";
    private static final String S_RESULTS = "results";
    private static final String S_RES_ACTION = "res_action";
    private static final String S_RES_START = "res_start";
    private static final String S_RES_ASK = "res_ask";
    private static final String S_RES_PROBLEMS = "res_problems";
    private static final String S_RES_CONFIRM = "res_confirm";
    private static final String S_GUIDES = "guides";
    private static final String S_TEXT = "text";
    private static final String S_STATUS = "status";

    private static final String UNAVAILABLE = "Service unavailable. Please try again later.";

    // ---- the registration questions, in the order they are asked ----

    private enum Kind { NAME, MEMBER_ID, PU_CODE, LGA, WARD }

    /** {@code slot} says where the answer is kept: an index into ANSWER_KEYS. */
    private record Step(Kind kind, int slot, String prompt) {}

    // Answer slots. The state is never asked: it comes from the first two digits of the polling unit code.
    private static final int A_NAME = 0;
    private static final int A_ID = 1;
    private static final int A_PU = 2;
    private static final int A_STATE = 3;
    private static final int A_LGA = 4;
    private static final int A_WARD = 5;

    /**
     * The questions, in order. The LGA and the ward are only asked when the polling unit code is not on INEC's list;
     * when it is, they are filled in from the list.
     */
    private static final List<Step> STEPS = List.of(
        new Step(Kind.NAME, A_NAME, "Enter your full name:"),
        new Step(Kind.MEMBER_ID, A_ID, "Enter your City Boy Registration ID:"),
        new Step(Kind.PU_CODE, A_PU, "Enter your Polling Unit Code\n(9 digits, e.g. 010203999):"),
        new Step(Kind.LGA, A_LGA, "Enter your LGA:"),
        new Step(Kind.WARD, A_WARD, "Enter your Ward:"));

    private static final int ID_STEP = 1;
    private static final int PU_STEP = 2;
    private static final int LGA_STEP = 3;
    /**
     * The sample code printed on the screen. People copy it, so it is never accepted as an answer. It is a code that
     * cannot be a real polling unit (INEC's unit numbers stop far below 999), so no real supervisor is turned away.
     */
    private static final String EXAMPLE_PU = "01/02/03/999";

    // ---- Nigerian states, so the state is stored in one consistent spelling ----

    private static final String[] STATE_NAMES = {
        "Abia", "Adamawa", "Akwa Ibom", "Anambra", "Bauchi", "Bayelsa", "Benue", "Borno", "Cross River", "Delta",
        "Ebonyi", "Edo", "Ekiti", "Enugu", "Gombe", "Imo", "Jigawa", "Kaduna", "Kano", "Katsina", "Kebbi", "Kogi",
        "Kwara", "Lagos", "Nasarawa", "Niger", "Ogun", "Ondo", "Osun", "Oyo", "Plateau", "Rivers", "Sokoto",
        "Taraba", "Yobe", "Zamfara", "FCT Abuja"
    };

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
            case S_RES_ACTION:   return handleResultAction(s, choice);
            case S_RES_START:    return handleResultStart(s, choice);
            case S_RES_ASK:      return handleResultAsk(s, choice);
            case S_RES_PROBLEMS: return handleResultProblems(s, choice);
            case S_RES_CONFIRM:  return handleResultConfirm(s, choice);
            case S_GUIDES:      return handleGuidesMenu(s, choice);
            case S_TEXT:        return handleText(s, choice);
            case S_STATUS:      return handleStatus(s, choice);
            case S_REGISTER: return handleRegister(s, choice);
            case S_ID_CHECK: return handleIdCheck(s, choice);
            case S_CONFIRM:  return handleConfirm(s, choice);
            case S_PU_FOUND:    return handlePuFound(s, choice);
            case S_PU_UNLISTED: return handlePuUnlisted(s, choice);
            case S_PICK_STATE:  return handlePick(s, Level.STATE, choice);
            case S_PICK_LGA:    return handlePick(s, Level.LGA, choice);
            case S_PICK_WARD:   return handlePick(s, Level.WARD, choice);
            case S_PICK_UNIT:   return handlePick(s, Level.UNIT, choice);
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
        return resultActionScreen(s, Integer.parseInt(choice) - 1, null);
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

    // ---- Election Results: sending a polling unit result ----

    /** The most digits in any figure: no polling unit has 100,000 voters. */
    private static final int RESULT_MAX_DIGITS = 5;
    /** The most parties asked about one by one; the votes of every other party are asked for together. */
    static final int MAX_LISTED_PARTIES = 4;
    /** Asked about when no parties are set up for the election. */
    static final List<Party> DEFAULT_PARTIES = List.of(new Party("APC", "APC"), new Party("ADC", "ADC"),
        new Party("NDC", "NDC"));
    private static final String[] RESULT_FIGURES = {"Total registered voters", "Total accredited voters",
        "Total votes cast", "Total valid votes", "Total rejected votes"};
    private static final int R_REGISTERED = 0;
    private static final int R_ACCREDITED = 1;
    private static final int R_CAST = 2;
    private static final int R_VALID = 3;
    private static final int R_REJECTED = 4;
    private static final int R_FIRST_PARTY = 5;
    private static final String CANCELLED = "CANCELLED";
    private static final Pattern PARTY_CODE = Pattern.compile("^[A-Z0-9]{1,8}$");

    private String resultActionScreen(Session s, int index, String notice) {
        s.set(FLOW_KEY, S_RES_ACTION);
        s.set(RES_TYPE_KEY, String.valueOf(index));
        return "CON " + (notice == null ? "" : notice + "\n") + ELECTION_TYPES.get(index).label()
            + "\n1. Send my unit's result\n2. Published result\n0. Back";
    }

    private String handleResultAction(Session s, String choice) {
        int index = parseStep(s.get(RES_TYPE_KEY));
        if (index < 0 || index >= ELECTION_TYPES.size()) return resultsMenu(s, null);   // lost state: do not trap the user
        switch (choice) {
            case "1": return gate(s, "Sending results", supervisor -> startResult(s, index));
            case "2": return openText(s, "res:" + index);
            case "0": return resultsMenu(s, null);
            default:  return resultActionScreen(s, index, "Invalid.");
        }
    }

    /** The parties to ask about: the Store's, as clean upper-case codes without repeats, or the defaults. */
    private List<String> partyCodes(String electionType) {
        List<String> codes = new ArrayList<>();
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            List<Party> found = store == null ? null : store.listParties(electionType);
            if (found != null) {
                for (Party party : found) {
                    if (party == null || party.code() == null) continue;
                    String code = party.code().trim().toUpperCase(Locale.ROOT);
                    if (PARTY_CODE.matcher(code).matches() && !codes.contains(code)) codes.add(code);
                }
            }
        } catch (RuntimeException e) {
            LOG.warning("cbm_election parties_read_failed cause=" + e.getClass().getSimpleName());
        }
        if (codes.isEmpty()) for (Party party : DEFAULT_PARTIES) codes.add(party.code());
        return codes.size() > MAX_LISTED_PARTIES ? new ArrayList<>(codes.subList(0, MAX_LISTED_PARTIES)) : codes;
    }

    private String startResult(Session s, int index) {
        ElectionType type = ELECTION_TYPES.get(index);
        Submission sent;
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            if (store == null) return info(s, UNAVAILABLE);
            sent = store.findResult(s.phone(), type.code());
        } catch (RuntimeException e) {
            LOG.warning("cbm_election result_check_failed cause=" + e.getClass().getSimpleName());
            return info(s, UNAVAILABLE);
        }
        if (sent != null) {
            return info(s, "You already sent the " + type.listLabel() + " result.\nRef: " + sent.reference()
                + "\nStatus: " + submissionStatusLabel(sent) + "\n\nTo change it, contact CBM.");
        }
        s.set(RES_TYPE_KEY, String.valueOf(index));
        s.set(RES_PARTIES_KEY, String.join(",", partyCodes(type.code())));
        s.set(FLOW_KEY, S_RES_START);
        return resultStartScreen(s, null);
    }

    private String resultStartScreen(Session s, String notice) {
        Lookup found = lookup(s);
        if (!found.available() || found.supervisor() == null) return info(s, UNAVAILABLE);
        int index = parseStep(s.get(RES_TYPE_KEY));
        if (index < 0 || index >= ELECTION_TYPES.size()) return resultsMenu(s, null);
        return "CON " + (notice == null ? "" : notice + "\n") + ELECTION_TYPES.get(index).listLabel() + " result\nPU: "
            + shorten(found.supervisor().puCode(), 14) + "\n\n1. Enter the figures\n2. Poll was cancelled\n0. Back";
    }

    private void clearResult(Session s) {
        s.set(RES_TYPE_KEY, null);
        s.set(RES_ANS_KEY, null);
        s.set(RES_PARTIES_KEY, null);
    }

    /** The parties asked about in this session, or null when the session is damaged. */
    private List<String> resultParties(Session s) {
        String raw = s.get(RES_PARTIES_KEY);
        if (raw == null || raw.isBlank()) return null;
        List<String> codes = new ArrayList<>();
        for (String code : raw.split(",", -1)) {
            if (!PARTY_CODE.matcher(code).matches()) return null;
            codes.add(code);
        }
        return codes.size() > MAX_LISTED_PARTIES ? null : codes;
    }

    /** The figures typed so far (none when nothing is stored), or null when the stored text is damaged. */
    private static List<Integer> resultAnswers(String raw) {
        List<Integer> answers = new ArrayList<>();
        if (raw == null) return answers;
        for (String part : raw.split(",", -1)) {
            Integer value = cleanCount(part);
            if (value == null) return null;
            answers.add(value);
        }
        return answers;
    }

    private static String joinAnswers(List<Integer> answers) {
        if (answers.isEmpty()) return null;
        StringBuilder out = new StringBuilder();
        for (Integer answer : answers) out.append(out.length() == 0 ? "" : ",").append(answer);
        return out.toString();
    }

    /** A figure typed as 1 to 5 digits, or null. A single 0 is Back, so "none" is typed 00. */
    static Integer cleanCount(String raw) {
        if (raw == null || !raw.matches("^[0-9]{1," + RESULT_MAX_DIGITS + "}$")) return null;
        return Integer.parseInt(raw);
    }

    private static int resultQuestionCount(List<String> parties) {
        return R_FIRST_PARTY + parties.size() + 1;
    }

    private String handleResultStart(Session s, String choice) {
        int index = parseStep(s.get(RES_TYPE_KEY));
        if (index < 0 || index >= ELECTION_TYPES.size() || resultParties(s) == null) {   // lost or damaged state
            clearResult(s);
            return showMenu(s);
        }
        switch (choice) {
            case "1":
                s.set(RES_ANS_KEY, null);
                s.set(FLOW_KEY, S_RES_ASK);
                return resultAskScreen(s, null);
            case "2":
                s.set(RES_ANS_KEY, CANCELLED);
                s.set(FLOW_KEY, S_RES_CONFIRM);
                return resultConfirmScreen(s, null);
            case "0":
                return resultActionScreen(s, index, null);
            default:
                return resultStartScreen(s, "Invalid.");
        }
    }

    private String resultAskScreen(Session s, String notice) {
        List<String> parties = resultParties(s);
        List<Integer> answers = resultAnswers(s.get(RES_ANS_KEY));
        if (parties == null || answers == null || answers.size() >= resultQuestionCount(parties)) {
            clearResult(s);
            return showMenu(s);
        }
        int at = answers.size();
        String label;
        String hint = "Enter the number (00 if none):";
        if (at < R_FIRST_PARTY) {
            label = RESULT_FIGURES[at];
        } else if (at < R_FIRST_PARTY + parties.size()) {
            label = parties.get(at - R_FIRST_PARTY) + " votes";
        } else {
            label = "Other parties' votes";
            hint = "All other parties together.\n" + hint;
        }
        return "CON " + (notice == null ? "" : notice + "\n") + label + " (" + (at + 1) + "/"
            + resultQuestionCount(parties) + ")\n" + hint + "\n\n0. Back";
    }

    /** What is wrong with typing this figure next, or null. These are impossible, not just unusual. */
    private static String resultOrderProblem(List<Integer> answers, int value) {
        switch (answers.size()) {
            case R_ACCREDITED:
                return value > answers.get(R_REGISTERED) ? "More than registered (" + answers.get(R_REGISTERED) + ")." : null;
            case R_CAST:
                return value > answers.get(R_ACCREDITED) ? "More than accredited (" + answers.get(R_ACCREDITED) + ")." : null;
            case R_VALID:
                return value > answers.get(R_CAST) ? "More than votes cast (" + answers.get(R_CAST) + ")." : null;
            default:
                return null;
        }
    }

    private String handleResultAsk(Session s, String choice) {
        List<String> parties = resultParties(s);
        List<Integer> answers = resultAnswers(s.get(RES_ANS_KEY));
        int index = parseStep(s.get(RES_TYPE_KEY));
        if (parties == null || answers == null || index < 0 || index >= ELECTION_TYPES.size()
                || answers.size() >= resultQuestionCount(parties)) {   // lost or damaged state
            clearResult(s);
            return showMenu(s);
        }
        if (choice.equals("0")) {   // back one question; from the first, back to the start of the result
            if (answers.isEmpty()) {
                s.set(FLOW_KEY, S_RES_START);
                return resultStartScreen(s, null);
            }
            answers.remove(answers.size() - 1);
            s.set(RES_ANS_KEY, joinAnswers(answers));
            return resultAskScreen(s, null);
        }
        Integer value = cleanCount(choice);
        if (value == null) return resultAskScreen(s, "Digits only, up to " + RESULT_MAX_DIGITS + ". Use 00 for none.");
        String problem = resultOrderProblem(answers, value);
        if (problem != null) return resultAskScreen(s, problem);
        answers.add(value);
        s.set(RES_ANS_KEY, joinAnswers(answers));
        if (answers.size() < resultQuestionCount(parties)) return resultAskScreen(s, null);
        return resultProblemsOrConfirm(s);
    }

    /** What does not add up in a full set of figures (FLAG_... values, in the order they are shown). */
    private static List<String> resultFlags(List<Integer> a, int partyCount) {
        List<String> flags = new ArrayList<>();
        if (a.get(R_VALID) + a.get(R_REJECTED) != a.get(R_CAST)) flags.add(FLAG_COUNT);
        if (partySum(a, partyCount) != a.get(R_VALID)) flags.add(FLAG_PARTIES);
        return flags;
    }

    /** The votes of the listed parties and of all the others together. */
    private static int partySum(List<Integer> a, int partyCount) {
        int sum = 0;
        for (int i = R_FIRST_PARTY; i <= R_FIRST_PARTY + partyCount; i++) sum += a.get(i);
        return sum;
    }

    private String resultProblemsOrConfirm(Session s) {
        List<String> parties = resultParties(s);
        List<Integer> answers = resultAnswers(s.get(RES_ANS_KEY));
        if (parties == null || answers == null || answers.size() != resultQuestionCount(parties)) {
            clearResult(s);
            return showMenu(s);
        }
        if (resultFlags(answers, parties.size()).isEmpty()) {
            s.set(FLOW_KEY, S_RES_CONFIRM);
            return resultConfirmScreen(s, null);
        }
        s.set(FLOW_KEY, S_RES_PROBLEMS);
        return resultProblemsScreen(s, null);
    }

    private String resultProblemsScreen(Session s, String notice) {
        List<String> parties = resultParties(s);
        List<Integer> a = resultAnswers(s.get(RES_ANS_KEY));
        if (parties == null || a == null || a.size() != resultQuestionCount(parties)) {
            clearResult(s);
            return showMenu(s);
        }
        List<String> flags = resultFlags(a, parties.size());
        StringBuilder out = new StringBuilder("CON ").append(notice == null ? "" : notice + "\n")
            .append("Figures don't add up:");
        if (flags.contains(FLAG_COUNT)) {
            out.append("\nValid + rejected = ").append(a.get(R_VALID) + a.get(R_REJECTED))
                .append(", cast = ").append(a.get(R_CAST));
        }
        if (flags.contains(FLAG_PARTIES)) {
            out.append("\nParties + other = ").append(partySum(a, parties.size()))
                .append(", valid = ").append(a.get(R_VALID));
        }
        return out.append("\n\n1. Continue anyway\n2. Start again\n0. Back").toString();
    }

    private String handleResultProblems(Session s, String choice) {
        List<String> parties = resultParties(s);
        List<Integer> answers = resultAnswers(s.get(RES_ANS_KEY));
        if (parties == null || answers == null || answers.size() != resultQuestionCount(parties)) {
            clearResult(s);
            return showMenu(s);
        }
        switch (choice) {
            case "1":
                s.set(FLOW_KEY, S_RES_CONFIRM);
                return resultConfirmScreen(s, null);
            case "2":
                return resultRestart(s);
            case "0":   // back to the last question
                answers.remove(answers.size() - 1);
                s.set(RES_ANS_KEY, joinAnswers(answers));
                s.set(FLOW_KEY, S_RES_ASK);
                return resultAskScreen(s, null);
            default:
                return resultProblemsScreen(s, "Invalid choice.");
        }
    }

    private String resultRestart(Session s) {
        s.set(RES_ANS_KEY, null);
        s.set(FLOW_KEY, S_RES_START);
        return resultStartScreen(s, null);
    }

    private String resultConfirmScreen(Session s, String notice) {
        List<String> parties = resultParties(s);
        int index = parseStep(s.get(RES_TYPE_KEY));
        String raw = s.get(RES_ANS_KEY);
        if (parties == null || index < 0 || index >= ELECTION_TYPES.size() || raw == null) {
            clearResult(s);
            return showMenu(s);
        }
        String label = ELECTION_TYPES.get(index).listLabel();
        if (CANCELLED.equals(raw)) {
            return "CON " + (notice == null ? "" : notice + "\n") + label + ": poll CANCELLED.\nNo figures will be sent."
                + "\n\n1. Send\n2. Start again\n0. Back";
        }
        List<Integer> a = resultAnswers(raw);
        if (a == null || a.size() != resultQuestionCount(parties)) {
            clearResult(s);
            return showMenu(s);
        }
        StringBuilder out = new StringBuilder("CON ").append(notice == null ? "Confirm " + label : notice)
            .append("\nReg ").append(a.get(R_REGISTERED)).append(" Acc ").append(a.get(R_ACCREDITED))
            .append(" Cast ").append(a.get(R_CAST))
            .append("\nValid ").append(a.get(R_VALID)).append(" Rej ").append(a.get(R_REJECTED)).append('\n');
        for (int i = 0; i < parties.size(); i++) out.append(parties.get(i)).append(' ').append(a.get(R_FIRST_PARTY + i)).append(' ');
        out.append("Other ").append(a.get(R_FIRST_PARTY + parties.size()));
        return out.append("\n\n1. Send\n2. Start again\n0. Back").toString();
    }

    private String handleResultConfirm(Session s, String choice) {
        List<String> parties = resultParties(s);
        String raw = s.get(RES_ANS_KEY);
        List<Integer> answers = CANCELLED.equals(raw) ? new ArrayList<>() : resultAnswers(raw);
        boolean cancelled = CANCELLED.equals(raw);
        if (parties == null || raw == null || answers == null
                || (!cancelled && answers.size() != resultQuestionCount(parties))) {   // lost or damaged state
            clearResult(s);
            return showMenu(s);
        }
        switch (choice) {
            case "1":
                return finishResult(s);
            case "2":
                return resultRestart(s);
            case "0":
                if (cancelled) return resultRestart(s);
                if (!resultFlags(answers, parties.size()).isEmpty()) {
                    s.set(FLOW_KEY, S_RES_PROBLEMS);
                    return resultProblemsScreen(s, null);
                }
                answers.remove(answers.size() - 1);   // back to the last question
                s.set(RES_ANS_KEY, joinAnswers(answers));
                s.set(FLOW_KEY, S_RES_ASK);
                return resultAskScreen(s, null);
            default:
                return resultConfirmScreen(s, "Invalid choice.");
        }
    }

    /** Saves the result. The supervisor is looked up again, because their status may have changed. */
    private String finishResult(Session s) {
        List<String> parties = resultParties(s);
        int index = parseStep(s.get(RES_TYPE_KEY));
        String raw = s.get(RES_ANS_KEY);
        boolean cancelled = CANCELLED.equals(raw);
        List<Integer> a = cancelled ? new ArrayList<>() : resultAnswers(raw);
        if (parties == null || a == null || index < 0 || index >= ELECTION_TYPES.size()
                || (!cancelled && a.size() != resultQuestionCount(parties))) {
            clearResult(s);
            return showMenu(s);
        }
        Lookup found = lookup(s);
        if (!found.available()) return resultConfirmScreen(s, "Not saved. Try again.");
        Supervisor supervisor = found.supervisor();
        if (supervisor == null || !STATUS_AUTHORISED.equals(supervisor.status())) {
            clear(s);
            return "END Your access is no longer authorized.\nContact CBM.";
        }
        ElectionType type = ELECTION_TYPES.get(index);
        Map<String, Integer> partyVotes = new LinkedHashMap<>();
        String flags = null;
        if (!cancelled) {
            for (int i = 0; i < parties.size(); i++) partyVotes.put(parties.get(i), a.get(R_FIRST_PARTY + i));
            List<String> problems = resultFlags(a, parties.size());
            flags = problems.isEmpty() ? null : String.join(";", problems);
        }
        ResultSubmission draft = new ResultSubmission(s.phone(), supervisor.reference(), supervisor.fullName(),
            supervisor.memberCheck(), supervisor.state(), supervisor.lga(), supervisor.ward(), supervisor.puCode(),
            type.code(), cancelled,
            cancelled ? null : a.get(R_REGISTERED), cancelled ? null : a.get(R_ACCREDITED),
            cancelled ? null : a.get(R_CAST), cancelled ? null : a.get(R_VALID), cancelled ? null : a.get(R_REJECTED),
            cancelled ? null : partyVotes, cancelled ? null : a.get(R_FIRST_PARTY + parties.size()), flags,
            LocalDateTime.now());
        String reference = null;
        Submission already = null;
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            if (store != null) {
                already = store.findResult(s.phone(), type.code());
                if (already == null) reference = store.saveResult(draft);
            }
        } catch (RuntimeException e) {
            LOG.warning("cbm_election result_save_failed cause=" + e.getClass().getSimpleName());
            reference = null;
        }
        if (already != null) {   // sent in the meantime, for example from another session
            clear(s);
            return "END You already sent the " + type.listLabel() + " result.\nRef: " + already.reference();
        }
        if (reference == null) return resultConfirmScreen(s, "Not saved. Try again.");
        clear(s);
        return "END Submission received.\nRef: " + reference + "\n\nDial *7447#, then Check Status, to confirm it and"
            + " verify what you sent.";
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

    private static final Pattern REFERENCE = Pattern.compile("^CBM-(SV|INC|OBS|RES)[0-9]{4,9}$");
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
        if (KIND_RESULT.equals(kind)) return "Result submission";
        return "Submission";
    }

    private static String submissionStatusLabel(Submission submission) {
        if (KIND_REGISTRATION.equals(submission.kind())) return statusLabel(submission.status());
        if (INCIDENT_NEW.equals(submission.status())) return "Received";
        if (RESULT_FLAGGED.equals(submission.status())) return "Received, being checked";
        if ("VERIFIED".equals(submission.status())) return "Verified by CBM";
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
        if (current.kind() == Kind.PU_CODE && choice.equals("1")) return startPick(s);   // "I don't know my code"
        String value = validate(current.kind(), choice);
        if (value == null) return prompt(index, invalidNotice(current.kind()));
        if (current.kind() == Kind.PU_CODE) {
            String problem = puProblem(value);
            if (problem != null) return prompt(index, problem);
            return checkPollingUnit(s, value);
        }

        s.set(ANSWER_KEYS[current.slot()], value);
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

    /**
     * Looks the polling unit code up on INEC's list. The state always comes from the first two digits of the code.
     * Found: the LGA and ward are filled in from the list and the supervisor confirms them. Not found (or the lookup
     * itself fails): the supervisor may re-enter the code or carry on by typing the LGA and ward, and CBM checks the
     * code later - nobody is turned away because INEC's list is out of date.
     */
    private String checkPollingUnit(Session s, String code) {
        PollingUnit unit = null;
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            if (store != null) unit = store.findPollingUnit(code);
        } catch (RuntimeException e) {
            LOG.warning("cbm_election pu_lookup_failed cause=" + e.getClass().getSimpleName());
        }
        return resolveUnit(s, code, unit);
    }

    /**
     * Fills in the answers for a polling unit code and shows the next screen: the found screen when the unit from
     * INEC's list is usable, otherwise the not-on-the-list screen.
     */
    private String resolveUnit(Session s, String code, PollingUnit unit) {
        clearPollingUnit(s);
        s.set(ANSWER_KEYS[A_PU], code);
        s.set(ANSWER_KEYS[A_STATE], stateName(code));
        if (unit != null && !clean(unit.lga()).isEmpty() && !clean(unit.ward()).isEmpty()) {
            s.set(ANSWER_KEYS[A_LGA], clean(unit.lga()));
            s.set(ANSWER_KEYS[A_WARD], clean(unit.ward()));
            s.set(PU_NAME_KEY, clean(unit.name()));
            s.set(PU_MODE_KEY, MODE_LISTED);
            s.set(FLOW_KEY, S_PU_FOUND);
            return puFoundScreen(s, null);
        }
        s.set(PU_MODE_KEY, MODE_UNLISTED);
        s.set(FLOW_KEY, S_PU_UNLISTED);
        return puUnlistedScreen(null);
    }

    private String puFoundScreen(Session s, String notice) {
        return "CON " + (notice == null ? "Your polling unit?" : notice)
            + "\n" + shorten(s.get(ANSWER_KEYS[A_STATE]), 11) + ", " + shorten(s.get(ANSWER_KEYS[A_LGA]), 16)
            + "\nWard: " + shorten(s.get(ANSWER_KEYS[A_WARD]), 20)
            + "\n" + shortenMiddle(s.get(PU_NAME_KEY), 28, 9)
            + "\n\n1. Yes\n2. Re-enter code\n0. Back";
    }

    private String handlePuFound(Session s, String choice) {
        if (s.get(ANSWER_KEYS[A_PU]) == null || s.get(ANSWER_KEYS[A_STATE]) == null
                || s.get(ANSWER_KEYS[A_LGA]) == null || s.get(ANSWER_KEYS[A_WARD]) == null) {   // damaged state
            clearRegistration(s);
            s.set(FLOW_KEY, S_MENU);
            return menu(null);
        }
        switch (choice) {
            case "1":
                s.set(FLOW_KEY, S_CONFIRM);
                return confirmScreen(s, null);
            case "2":
                return askCodeAgain(s);
            case "0":
                return backToId(s);
            default:
                return puFoundScreen(s, "Invalid choice.");
        }
    }

    private String puUnlistedScreen(String notice) {
        return "CON " + (notice == null ? "That code is not on INEC's list." : notice)
            + "\n\n1. Re-enter code\n2. Continue, CBM will check it\n0. Back";
    }

    private String handlePuUnlisted(Session s, String choice) {
        if (s.get(ANSWER_KEYS[A_PU]) == null || s.get(ANSWER_KEYS[A_STATE]) == null) {   // damaged state
            clearRegistration(s);
            s.set(FLOW_KEY, S_MENU);
            return menu(null);
        }
        switch (choice) {
            case "1":
                return askCodeAgain(s);
            case "2":   // the LGA and the ward are typed by hand
                s.set(FLOW_KEY, S_REGISTER);
                s.set(STEP_KEY, String.valueOf(LGA_STEP));
                return prompt(LGA_STEP, null);
            case "0":
                return backToId(s);
            default:
                return puUnlistedScreen("Invalid choice.");
        }
    }

    // ---- finding the polling unit by name (for a supervisor who does not know the code) ----

    private enum Level { STATE, LGA, WARD, UNIT }

    /** Items per screen at each level, so that a screen stays under about 140 characters. */
    private static final int[] PAGE_SIZE = {6, 4, 4, 3};
    private static final int NAME_WIDTH = 18;        // an LGA or ward name in a list
    private static final int UNIT_NAME_WIDTH = 20;   // a polling unit name in a list, after its 3-digit number
    private static final int CONTEXT_WIDTH = 12;     // the state, LGA or ward named in a list's heading
    private static final String SEP = "|";

    /** One line of a list: what identifies it, the text shown, and, for a polling unit, the unit itself. */
    private record Item(String code, String label, PollingUnit unit) {}

    private String startPick(Session s) {
        clearPick(s);
        s.set(FLOW_KEY, S_PICK_STATE);
        s.set(PICK_PAGE_KEY, "0");
        return pickScreen(s, Level.STATE, null);
    }

    private void clearPick(Session s) {
        s.set(PICK_STATE_KEY, null);
        s.set(PICK_LGA_KEY, null);
        s.set(PICK_WARD_KEY, null);
        s.set(PICK_PAGE_KEY, null);
    }

    private static String pickCode(String value) {
        if (value == null) return null;
        int at = value.indexOf(SEP);
        return at < 0 ? value : value.substring(0, at);
    }

    private static String pickName(String value) {
        if (value == null) return "";
        int at = value.indexOf(SEP);
        return at < 0 ? "" : value.substring(at + 1);
    }

    /** The earlier choices this level needs are all still in the session. */
    private static boolean pickKeysPresent(Session s, Level level) {
        if (level == Level.STATE) return true;
        if (s.get(PICK_STATE_KEY) == null) return false;
        if (level == Level.LGA) return true;
        if (s.get(PICK_LGA_KEY) == null) return false;
        return level == Level.WARD || s.get(PICK_WARD_KEY) != null;
    }

    private void addPlaces(List<Item> items, List<Place> places) {
        List<String> names = new ArrayList<>();
        for (Place p : places) names.add(clean(p.name()));
        List<String> shown = fitNames(names, NAME_WIDTH);
        for (int i = 0; i < places.size(); i++) items.add(new Item(places.get(i).code(), shown.get(i), null));
    }

    private static final int MIN_TAIL = 5;    // fewest letters kept from the end of a name that looks like another
    private static final int MAX_TAIL = 12;   // most letters kept from the end

    /**
     * Fits every name of one list into the width. A long name is cut at its end ("RAILWAY QUARTERS -."), unless that
     * would make it look like another name in the same list. Those keep their start and their end instead
     * ("RAILWAY QUARTER..S II"), with just enough of the end to tell them apart. Names that INEC itself gave
     * identically cannot be told apart and are cut at the end.
     */
    static List<String> fitNames(List<String> names, int width) {
        List<String> shown = new ArrayList<>();
        for (String name : names) shown.add(shorten(name, width));
        Map<String, List<Integer>> sameLook = new HashMap<>();
        for (int i = 0; i < shown.size(); i++) sameLook.computeIfAbsent(shown.get(i), k -> new ArrayList<>()).add(i);
        for (List<Integer> group : sameLook.values()) {
            Set<String> different = new LinkedHashSet<>();
            for (int i : group) different.add(names.get(i));
            if (different.size() < 2) continue;
            int tail = MIN_TAIL;
            while (tail < MAX_TAIL && !tellsApart(different, width, tail)) tail++;
            for (int i : group) shown.set(i, shortenMiddle(names.get(i), width, tail));
        }
        return shown;
    }

    private static boolean tellsApart(Set<String> names, int width, int tail) {
        Set<String> forms = new LinkedHashSet<>();
        for (String name : names) forms.add(shortenMiddle(name, width, tail));
        return forms.size() == names.size();
    }

    /** The items of this level's list, or null when the list cannot be read. */
    private List<Item> pickItems(Session s, Level level) {
        List<Item> items = new ArrayList<>();
        if (level == Level.STATE) {
            for (int i = 0; i < STATE_NAMES.length; i++) {
                items.add(new Item(String.format("%02d", i + 1), STATE_NAMES[i], null));
            }
            return items;
        }
        String state = pickCode(s.get(PICK_STATE_KEY));
        String lga = pickCode(s.get(PICK_LGA_KEY));
        String ward = pickCode(s.get(PICK_WARD_KEY));
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            if (store == null) return null;
            if (level == Level.LGA) {
                List<Place> places = store.listLgas(state);
                if (places == null) return null;
                addPlaces(items, places);
            } else if (level == Level.WARD) {
                List<Place> places = store.listWards(state, lga);
                if (places == null) return null;
                addPlaces(items, places);
            } else {
                List<PollingUnit> units = store.listUnits(state, lga, ward);
                if (units == null) return null;
                List<String> names = new ArrayList<>();
                for (PollingUnit u : units) names.add(clean(u.name()));
                List<String> shown = fitNames(names, UNIT_NAME_WIDTH);
                for (int i = 0; i < units.size(); i++) {
                    PollingUnit u = units.get(i);
                    String number = u.code().substring(u.code().lastIndexOf('/') + 1);
                    items.add(new Item(number, number + " " + shown.get(i), u));
                }
            }
            return items;
        } catch (RuntimeException e) {
            LOG.warning("cbm_election pu_list_failed cause=" + e.getClass().getSimpleName());
            return null;
        }
    }

    private String pickHeader(Session s, Level level, int page, int pages) {
        String where;
        switch (level) {
            case STATE: where = "Your state"; break;
            case LGA:   where = "LGA in " + shorten(pickName(s.get(PICK_STATE_KEY)), CONTEXT_WIDTH); break;
            case WARD:  where = "Ward in " + shorten(pickName(s.get(PICK_LGA_KEY)), CONTEXT_WIDTH); break;
            default:    where = "Unit in " + shorten(pickName(s.get(PICK_WARD_KEY)), CONTEXT_WIDTH); break;
        }
        return where + " " + page + "/" + pages;
    }

    private static int pickPage(Session s, int pages) {
        return Math.max(0, Math.min(parseStep(s.get(PICK_PAGE_KEY)), pages - 1));
    }

    private String pickScreen(Session s, Level level, String notice) {
        return renderPick(s, level, notice, pickItems(s, level));
    }

    /** The screen for a list that has already been read. */
    private String renderPick(Session s, Level level, String notice, List<Item> items) {
        if (items == null || items.isEmpty()) return pickUnavailable(s);
        int size = PAGE_SIZE[level.ordinal()];
        int pages = (items.size() + size - 1) / size;
        int page = pickPage(s, pages);
        s.set(PICK_PAGE_KEY, String.valueOf(page));
        StringBuilder out = new StringBuilder("CON ");
        if (notice != null) out.append(notice).append('\n');
        out.append(pickHeader(s, level, page + 1, pages));
        for (int i = 0; i < size && page * size + i < items.size(); i++) {
            out.append('\n').append(i + 1).append(". ").append(items.get(page * size + i).label());
        }
        if (page < pages - 1) out.append("\n7. Next");
        if (page > 0) out.append("\n8. Prev");
        out.append("\n0. Back");
        return out.toString();
    }

    private String handlePick(Session s, Level level, String choice) {
        if (!pickKeysPresent(s, level)) return startPick(s);   // lost or damaged state: begin the list again
        List<Item> items = pickItems(s, level);
        if (items == null || items.isEmpty()) return pickUnavailable(s);
        int size = PAGE_SIZE[level.ordinal()];
        int pages = (items.size() + size - 1) / size;
        int page = pickPage(s, pages);

        if (choice.equals("0")) return pickBack(s, level);
        if (choice.equals("7") && page < pages - 1) {
            s.set(PICK_PAGE_KEY, String.valueOf(page + 1));
            return renderPick(s, level, null, items);
        }
        if (choice.equals("8") && page > 0) {
            s.set(PICK_PAGE_KEY, String.valueOf(page - 1));
            return renderPick(s, level, null, items);
        }
        Item picked = null;
        if (choice.matches("^[1-9]$")) {
            int index = Integer.parseInt(choice) - 1;
            if (index < size && page * size + index < items.size()) picked = items.get(page * size + index);
        } else if (level == Level.UNIT && choice.matches("^[0-9]{3}$")) {   // the unit's own number, as listed
            for (Item item : items) if (item.code().equals(choice)) picked = item;
        }
        if (picked == null) return renderPick(s, level, "Invalid.", items);
        return pickChosen(s, level, picked);
    }

    private String pickChosen(Session s, Level level, Item picked) {
        String value = picked.code() + SEP + picked.label();
        Level next;
        String nextState;
        switch (level) {
            case STATE:
                s.set(PICK_STATE_KEY, value);
                s.set(PICK_LGA_KEY, null);
                s.set(PICK_WARD_KEY, null);
                next = Level.LGA;
                nextState = S_PICK_LGA;
                break;
            case LGA:
                s.set(PICK_LGA_KEY, value);
                s.set(PICK_WARD_KEY, null);
                next = Level.WARD;
                nextState = S_PICK_WARD;
                break;
            case WARD:
                s.set(PICK_WARD_KEY, value);
                next = Level.UNIT;
                nextState = S_PICK_UNIT;
                break;
            default: {   // a polling unit: the same screen as when the code was typed
                PollingUnit unit = picked.unit();
                clearPick(s);
                return resolveUnit(s, unit.code(), unit);
            }
        }
        s.set(FLOW_KEY, nextState);
        s.set(PICK_PAGE_KEY, "0");
        return pickScreen(s, next, null);
    }

    private String pickBack(Session s, Level level) {
        switch (level) {
            case STATE:   // out of the lists, back to the code question
                clearPick(s);
                s.set(FLOW_KEY, S_REGISTER);
                s.set(STEP_KEY, String.valueOf(PU_STEP));
                return prompt(PU_STEP, null);
            case LGA:
                s.set(PICK_STATE_KEY, null);
                s.set(FLOW_KEY, S_PICK_STATE);
                s.set(PICK_PAGE_KEY, "0");
                return pickScreen(s, Level.STATE, null);
            case WARD:
                s.set(PICK_LGA_KEY, null);
                s.set(FLOW_KEY, S_PICK_LGA);
                s.set(PICK_PAGE_KEY, "0");
                return pickScreen(s, Level.LGA, null);
            default:
                s.set(PICK_WARD_KEY, null);
                s.set(FLOW_KEY, S_PICK_WARD);
                s.set(PICK_PAGE_KEY, "0");
                return pickScreen(s, Level.WARD, null);
        }
    }

    /** INEC's list could not be read (or has nothing there): back to the code question, where a typed code still works. */
    private String pickUnavailable(Session s) {
        clearPick(s);
        s.set(FLOW_KEY, S_REGISTER);
        s.set(STEP_KEY, String.valueOf(PU_STEP));
        return prompt(PU_STEP, "List not available. Enter your code.");
    }

    private String askCodeAgain(Session s) {
        clearPollingUnit(s);
        s.set(FLOW_KEY, S_REGISTER);
        s.set(STEP_KEY, String.valueOf(PU_STEP));
        return prompt(PU_STEP, null);
    }

    private String backToId(Session s) {
        clearPollingUnit(s);
        s.set(FLOW_KEY, S_REGISTER);
        s.set(STEP_KEY, String.valueOf(PU_STEP - 1));
        return prompt(PU_STEP - 1, null);
    }

    private String confirmScreen(Session s, String notice) {
        String header = notice == null ? "Confirm details:" : notice;
        return "CON " + header
            + "\n" + shorten(s.get(ANSWER_KEYS[A_NAME]), 22)
            + "\nID: " + shorten(s.get(ANSWER_KEYS[A_ID]), 16)
            + "\n" + shorten(s.get(ANSWER_KEYS[A_STATE]), 11) + ", " + shorten(s.get(ANSWER_KEYS[A_LGA]), 16)
            + "\nWard: " + shorten(s.get(ANSWER_KEYS[A_WARD]), 16)
            + "\nPU: " + shorten(s.get(ANSWER_KEYS[A_PU]), 14)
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
            case "0": { // back to the last question: the code when it was on INEC's list, otherwise the ward
                int last = MODE_UNLISTED.equals(s.get(PU_MODE_KEY)) ? STEPS.size() - 1 : PU_STEP;
                s.set(FLOW_KEY, S_REGISTER);
                s.set(STEP_KEY, String.valueOf(last));
                return prompt(last, null);
            }
            default:
                return confirmScreen(s, "Invalid choice.");
        }
    }

    private String finishRegistration(Session s) {
        String check = CHECK_CONFIRMED.equals(s.get(CHECK_KEY)) ? CHECK_CONFIRMED : CHECK_NOT_CONFIRMED;
        Supervisor draft = new Supervisor(s.phone(), s.get(ANSWER_KEYS[A_NAME]), s.get(ANSWER_KEYS[A_ID]), check,
            s.get(MEMBER_STATUS_KEY), s.get(ANSWER_KEYS[A_STATE]), s.get(ANSWER_KEYS[A_LGA]),
            s.get(ANSWER_KEYS[A_WARD]), s.get(ANSWER_KEYS[A_PU]), null, STATUS_PENDING, LocalDateTime.now());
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

    /** Forgets the polling unit and everything that came from it (state, LGA, ward), so the code can be asked again. */
    private void clearPollingUnit(Session s) {
        s.set(ANSWER_KEYS[A_PU], null);
        s.set(ANSWER_KEYS[A_STATE], null);
        s.set(ANSWER_KEYS[A_LGA], null);
        s.set(ANSWER_KEYS[A_WARD], null);
        s.set(PU_MODE_KEY, null);
        s.set(PU_NAME_KEY, null);
    }

    private void clearRegistration(Session s) {
        s.set(STEP_KEY, null);
        s.set(CHECK_KEY, null);
        s.set(MEMBER_STATUS_KEY, null);
        for (String key : ANSWER_KEYS) s.set(key, null);
        s.set(PU_MODE_KEY, null);
        s.set(PU_NAME_KEY, null);
        clearPick(s);
    }

    private String prompt(int index, String notice) {
        Step step = STEPS.get(index);
        // 1 can never be a polling unit code, so on that question it is free to mean "I don't know my code"
        String options = step.kind() == Kind.PU_CODE ? "\n\n1. I don't know my code\n0. Back" : "\n\n0. Back";
        return "CON " + (notice == null ? "" : notice + "\n") + step.prompt() + options;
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
            case LGA:       return "Please enter a valid LGA.";
            case WARD:      return "Please enter a valid ward.";
            default:        return "Enter 9 digits, e.g. 010203999.";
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
     * INEC polling unit codes are State/LGA/Ward/Unit with 2, 2, 2 and 3 digits, for example 24/01/01/003, which is
     * 240101003 on a phone. People cannot type slashes on a USSD pad, so the nine digits alone are accepted (separators
     * too) and the code is stored in the slash form.
     */
    static String normalizePollingUnit(String v) {
        if (!v.matches("^[0-9 /.\\-]+$")) return null;
        String digits = v.replaceAll("[^0-9]", "");
        if (!digits.matches("^[0-9]{9}$")) return null;
        return digits.substring(0, 2) + "/" + digits.substring(2, 4) + "/" + digits.substring(4, 6) + "/"
            + digits.substring(6);
    }

    /** Why a polling unit code cannot be right, or null if it can be. */
    static String puProblem(String code) {
        if (EXAMPLE_PU.equals(code)) return "That is only an example. Enter your own polling unit code.";
        if (stateName(code) == null) return "Codes start with 01 to 37. Check and try again.";
        return null;
    }

    /**
     * The state a polling unit code belongs to, from its first two digits: INEC numbers the states alphabetically,
     * 01 Abia to 36 Zamfara, and 37 is FCT. Null when the code does not start with 01 to 37.
     */
    static String stateName(String code) {
        if (code == null || !code.matches("^[0-9]{2}.*")) return null;
        int number = Integer.parseInt(code.substring(0, 2));
        return number >= 1 && number <= STATE_NAMES.length ? STATE_NAMES[number - 1] : null;
    }

    /** Text shown to the supervisor for a stored status. */
    public static String statusLabel(String status) {
        if (STATUS_AUTHORISED.equals(status)) return "Authorized";
        if (STATUS_REJECTED.equals(status)) return "Not authorized";
        return "Pending authorization";
    }

    /** Wording from the database on one line: no control characters, single spaces. */
    private static String clean(String raw) {
        return raw == null ? "" : raw.replaceAll("\\p{Cntrl}", " ").trim().replaceAll("\\s+", " ");
    }

    private static String shorten(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max - 1) + ".";
    }

    /** A long value cut in the middle: its start, "..", and its last {@code tail} letters. */
    static String shortenMiddle(String value, int max, int tail) {
        if (value == null) return "";
        if (value.length() <= max) return value;
        if (max - 2 - tail < 1) return shorten(value, max);
        return value.substring(0, max - 2 - tail) + ".." + value.substring(value.length() - tail);
    }
}
