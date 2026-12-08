package com.example.tems.Tems.cbm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.tems.Tems.cbm.CbmElectionFlow.Incident;
import com.example.tems.Tems.cbm.CbmElectionFlow.MemberCheck;
import com.example.tems.Tems.cbm.CbmElectionFlow.Observation;
import com.example.tems.Tems.cbm.CbmElectionFlow.Party;
import com.example.tems.Tems.cbm.CbmElectionFlow.PublishedResult;
import com.example.tems.Tems.cbm.CbmElectionFlow.ResultSubmission;
import com.example.tems.Tems.cbm.CbmElectionFlow.Submission;
import com.example.tems.Tems.cbm.CbmElectionFlow.Supervisor;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CbmElectionFlowTest {
    private static final String ME = "07072603735";

    /** In-memory store that behaves like the real service: reference = CBM-SV + (1000 + id); one row per phone. */
    static class MemoryStore implements CbmElectionFlow.Store {
        final List<Supervisor> rows = new ArrayList<>();
        final List<String> checked = new ArrayList<>();
        boolean fail = false;            // the database is down
        boolean checkThrows = false;     // CBM's lookup blows up
        boolean idKnown = true;          // CBM knows the ID
        String memberStatus = "active";
        int offset = 0;                  // pushes the numbers up so a test can check the longest possible reference

        @Override public String save(Supervisor s) {
            if (fail) throw new IllegalStateException("database down");
            String reference = "CBM-SV" + (1000 + offset + rows.size() + 1);
            rows.add(new Supervisor(s.phone(), s.fullName(), s.memberId(), s.memberCheck(), s.memberStatus(), s.state(),
                s.lga(), s.ward(), s.puCode(), reference, s.status(), s.createdAt()));
            return reference;
        }
        @Override public Supervisor findByPhone(String phone) {
            if (fail) throw new IllegalStateException("database down");
            return rows.stream().filter(r -> r.phone().equals(phone)).findFirst().orElse(null);
        }
        @Override public MemberCheck checkMember(String memberId) {
            if (checkThrows) throw new IllegalStateException("cbm down");
            checked.add(memberId);
            return new MemberCheck(idKnown, idKnown ? memberStatus : null);
        }
        final List<Incident> incidents = new ArrayList<>();
        boolean failIncident = false;    // saving an incident fails (the lookups still work)

        @Override public String saveIncident(Incident i) {
            if (failIncident) throw new IllegalStateException("database down");
            incidents.add(i);
            return "CBM-INC" + (1000 + incidents.size());
        }
        final List<Observation> observations = new ArrayList<>();
        boolean failObservation = false;    // saving an observation fails
        @Override public String saveObservation(Observation o) {
            if (failObservation) throw new IllegalStateException("database down");
            observations.add(o);
            return "CBM-OBS" + (1000 + observations.size());
        }
        final Map<String, PublishedResult> published = new HashMap<>();
        final List<String> resultsAsked = new ArrayList<>();
        boolean failResult = false;         // reading a result fails
        @Override public PublishedResult publishedResult(String electionType) {
            if (failResult) throw new IllegalStateException("database down");
            resultsAsked.add(electionType);
            return published.get(electionType);
        }
        /** The parties set up in the backend for every election (empty: the flow uses its defaults). */
        final List<CbmElectionFlow.Party> parties = new ArrayList<>();
        final List<String> partiesAsked = new ArrayList<>();
        boolean failParties = false;        // reading the parties fails
        @Override public List<CbmElectionFlow.Party> listParties(String electionType) {
            if (failParties) throw new IllegalStateException("database down");
            partiesAsked.add(electionType);
            return new ArrayList<>(parties);
        }
        final List<CbmElectionFlow.ResultSubmission> sentResults = new ArrayList<>();
        boolean failSendResult = false;     // saving a result fails
        boolean failResultCheck = false;    // looking for an earlier result fails
        @Override public String saveResult(CbmElectionFlow.ResultSubmission r) {
            if (failSendResult) throw new IllegalStateException("database down");
            sentResults.add(r);
            String reference = "CBM-RES" + (1000 + sentResults.size());
            submissions.add(new Submission(CbmElectionFlow.KIND_RESULT, reference,
                r.flags() == null ? CbmElectionFlow.RESULT_NEW : CbmElectionFlow.RESULT_FLAGGED, r.createdAt()));
            return reference;
        }
        @Override public Submission findResult(String phone, String electionType) {
            if (failResultCheck) throw new IllegalStateException("database down");
            for (int i = 0; i < sentResults.size(); i++) {
                CbmElectionFlow.ResultSubmission r = sentResults.get(i);
                if (r.phone().equals(phone) && r.electionType().equals(electionType)) {
                    return new Submission(CbmElectionFlow.KIND_RESULT, "CBM-RES" + (1001 + i),
                        r.flags() == null ? CbmElectionFlow.RESULT_NEW : CbmElectionFlow.RESULT_FLAGGED, r.createdAt());
                }
            }
            return null;
        }
        final List<Submission> submissions = new ArrayList<>();
        final List<String> lookedUp = new ArrayList<>();
        boolean failSubmission = false;     // the lookup fails
        @Override public Submission findSubmission(String phone, String reference) {
            if (failSubmission) throw new IllegalStateException("database down");
            lookedUp.add(phone + "|" + reference);
            return submissions.stream().filter(x -> x.reference().equals(reference)).findFirst().orElse(null);
        }
        /** INEC's list, as the real service answers from the database. */
        final Map<String, CbmElectionFlow.PollingUnit> units = new HashMap<>();
        final List<String> unitsAsked = new ArrayList<>();
        boolean failUnit = false;        // the polling unit lookup blows up
        MemoryStore() {
            addUnit("19/02/03/004", "DALA", "GWALE", "GWALE PRIMARY SCHOOL I");
            addUnit("19/03/04/005", "FAGGE", "TUDUN WADA", "TUDUN WADA MARKET SQUARE");
            addUnit("24/01/01/001", "IKEJA", "ALAUSA", "ALAUSA PRIMARY SCHOOL");
            addUnit("25/01/01/001", "KEFFI", "KEFFI CENTRAL", "KEFFI MAIN MARKET");
            addUnit("37/01/01/001", "ABAJI", "ABAJI CENTRAL", "UNG. MAIKANO/KOFAR MAI UNGUWA I");
            addUnit("03/02/03/004", "IKOT EKPENE", "WARD 5", "IKOT EKPENE TOWN HALL");
        }
        final List<String> listsAsked = new ArrayList<>();
        boolean failList = false;        // reading a list blows up
        @Override public List<CbmElectionFlow.Place> listLgas(String stateCode) {
            if (fail || failList) throw new IllegalStateException("database down");
            listsAsked.add("lgas:" + stateCode);
            Map<String, String> found = new TreeMap<>();
            for (CbmElectionFlow.PollingUnit u : units.values()) {
                if (u.code().startsWith(stateCode + "/")) found.put(u.code().substring(3, 5), u.lga());
            }
            List<CbmElectionFlow.Place> out = new ArrayList<>();
            found.forEach((code, name) -> out.add(new CbmElectionFlow.Place(code, name)));
            return out;
        }
        @Override public List<CbmElectionFlow.Place> listWards(String stateCode, String lgaCode) {
            if (fail || failList) throw new IllegalStateException("database down");
            listsAsked.add("wards:" + stateCode + "/" + lgaCode);
            Map<String, String> found = new TreeMap<>();
            for (CbmElectionFlow.PollingUnit u : units.values()) {
                if (u.code().startsWith(stateCode + "/" + lgaCode + "/")) found.put(u.code().substring(6, 8), u.ward());
            }
            List<CbmElectionFlow.Place> out = new ArrayList<>();
            found.forEach((code, name) -> out.add(new CbmElectionFlow.Place(code, name)));
            return out;
        }
        @Override public List<CbmElectionFlow.PollingUnit> listUnits(String stateCode, String lgaCode, String wardCode) {
            if (fail || failList) throw new IllegalStateException("database down");
            listsAsked.add("units:" + stateCode + "/" + lgaCode + "/" + wardCode);
            Map<String, CbmElectionFlow.PollingUnit> found = new TreeMap<>();
            for (CbmElectionFlow.PollingUnit u : units.values()) {
                if (u.code().startsWith(stateCode + "/" + lgaCode + "/" + wardCode + "/")) found.put(u.code(), u);
            }
            return new ArrayList<>(found.values());
        }
        void addUnit(String code, String lga, String ward, String name) {
            units.put(code, new CbmElectionFlow.PollingUnit(code, lga, ward, name));
        }
        @Override public CbmElectionFlow.PollingUnit findPollingUnit(String code) {
            if (fail || failUnit) throw new IllegalStateException("database down");
            unitsAsked.add(code);
            return units.get(code);
        }
        void seed(String status) {
            rows.add(new Supervisor(ME, "Aminu Bello", "123456", "CONFIRMED", "active", "Kano", "Dala", "Gwale",
                "20/05/03/004", "CBM-SV1001", status, LocalDateTime.of(2026, 11, 20, 9, 0)));
        }
    }

    private final Map<String, String> store = new HashMap<>();
    private MemoryStore db;
    private CbmElectionFlow flow;
    private final CbmElectionFlow.Session session = new CbmElectionFlow.Session() {
        @Override public String get(String key) { return store.get(key); }
        @Override public void set(String key, String value) {
            if (value == null) store.remove(key); else store.put(key, value);
        }
        @Override public String phone() { return ME; }
    };

    @BeforeEach void setup() {
        store.clear();
        db = new MemoryStore();
        flow = new CbmElectionFlow(() -> db);
    }

    /** Sends each input in turn and returns the reply to the last one. */
    private String send(String... inputs) {
        String reply = null;
        for (String input : inputs) reply = flow.handle(session, input);
        return reply;
    }

    private static int visibleLength(String reply) {
        return reply.substring(4).length();   // without the "CON " / "END " prefix
    }

    /** Registers a Kano supervisor whose code is on INEC's list: name, ID, code, then "Yes, that is my unit". */
    private String registerUpToConfirm() {
        flow.start(session);
        return send("1", "1", "Aminu Bello", "123456", "190203004", "1");
    }

    // ---- the menu ----

    @Test void startShowsTheElectionMenu() {
        String reply = flow.start(session);
        assertTrue(reply.startsWith("CON ELECTION RESULT COLLECTION"));
        assertTrue(reply.contains("1. Authorized Access"));
        assertTrue(reply.contains("2. Observations"));
        assertTrue(reply.contains("3. Report Incident"));
        assertTrue(reply.contains("4. Election Results"));
        assertTrue(reply.contains("5. Check Status"));
        assertTrue(reply.contains("6. Guidelines"));
        assertTrue(reply.endsWith("0. Back"));
        assertFalse(reply.contains("Send Result"));
        assertTrue(visibleLength(reply) <= 140, visibleLength(reply) + " chars");
    }

    @Test void backFromTheMenuReturnsToCbmAndClearsTheElectionState() {
        flow.start(session);
        assertEquals(CbmElectionFlow.BACK_TO_CBM, send("0"));
        assertNull(store.get(CbmElectionFlow.FLOW_KEY));
        flow.start(session);
        assertEquals(CbmElectionFlow.BACK_TO_CBM, send("7"), "7 is the number the outline gives to Back");
        assertTrue(store.isEmpty());
    }

    @Test void anInvalidMenuChoiceStaysOnTheMenu() {
        flow.start(session);
        for (String bad : new String[] {"8", "9", "abc", "", "10", "+1"}) {
            String reply = send(bad);
            assertTrue(reply.startsWith("CON Invalid.\nELECTION RESULT COLLECTION"), bad + " -> " + reply);
            assertTrue(reply.contains("1. Authorized Access"));
        }
        assertEquals(CbmElectionFlow.BACK_TO_CBM, send("0"));
    }

    @Test void lostStateStartsAtTheMenu() {
        String reply = flow.handle(session, "1");   // nothing started yet
        assertTrue(reply.contains("ELECTION RESULT COLLECTION"));
        store.put(CbmElectionFlow.FLOW_KEY, "something_old");
        assertTrue(flow.handle(session, "1").contains("ELECTION RESULT COLLECTION"));
    }

    // ---- who may use Observations and Report Incident ----

    @Test void observationsAndReportIncidentNeedARegisteredSupervisor() {
        flow.start(session);
        String reply = send("2");
        assertTrue(reply.contains("Observations is for authorized supervisors."));
        assertTrue(reply.contains("Register first under Authorized Access."));
        assertTrue(send("5").contains("ELECTION RESULT COLLECTION"));   // any key returns to the menu
        reply = send("3");
        assertTrue(reply.contains("Report Incident is for authorized supervisors."));
        assertTrue(db.observations.isEmpty());
    }

    @Test void aPendingSupervisorIsToldTheirAccessIsPending() {
        db.seed(CbmElectionFlow.STATUS_PENDING);
        flow.start(session);
        String reply = send("2");
        assertTrue(reply.contains("pending authorization"));
        assertTrue(reply.contains("Ref: CBM-SV1001"));
    }

    @Test void aRejectedSupervisorIsToldToContactCbm() {
        db.seed(CbmElectionFlow.STATUS_REJECTED);
        flow.start(session);
        assertTrue(send("3").contains("not authorized. Contact CBM."));
        assertTrue(send("0", "2").contains("not authorized. Contact CBM."));
    }

    @Test void anAuthorizedSupervisorOpensObservationsAndReportIncident() {
        db.seed(CbmElectionFlow.STATUS_AUTHORISED);
        flow.start(session);
        assertTrue(send("2").startsWith("CON ELECTION DAY OBSERVATIONS"));
        assertTrue(send("0").contains("ELECTION RESULT COLLECTION"));
        assertTrue(send("3").startsWith("CON REPORT INCIDENT"));
    }

    @Test void whenTheDatabaseIsDownTheGateSaysTryAgainLater() {
        db.fail = true;
        flow.start(session);
        assertTrue(send("2").contains("Service unavailable. Please try again later."));
        assertTrue(send("1").contains("ELECTION RESULT COLLECTION"));
        assertTrue(send("1", "1").contains("Service unavailable."));
        assertTrue(send("0").startsWith("CON AUTHORIZED ACCESS REGISTRATION"));   // back to where they came from
        assertTrue(send("2").contains("Service unavailable."));                   // Check Authorization Status
    }

    // ---- registration ----

    @Test void registrationHappyPathSavesAPendingSupervisor() {
        String confirm = registerUpToConfirm();
        assertTrue(confirm.startsWith("CON Confirm details:"));
        assertTrue(confirm.contains("Aminu Bello"));
        assertTrue(confirm.contains("ID: 123456"));
        assertTrue(confirm.contains("Kano, DALA"));
        assertTrue(confirm.contains("Ward: GWALE"));
        assertTrue(confirm.contains("PU: 19/02/03/004"));

        String done = send("1");
        assertTrue(done.startsWith("END Registration received."));
        assertTrue(done.contains("Ref: CBM-SV1001"));
        assertTrue(done.contains("Status: Pending authorization"));

        assertEquals(1, db.rows.size());
        Supervisor saved = db.rows.get(0);
        assertEquals(ME, saved.phone());
        assertEquals("Aminu Bello", saved.fullName());
        assertEquals("123456", saved.memberId());
        assertEquals("CONFIRMED", saved.memberCheck());
        assertEquals("active", saved.memberStatus());
        assertEquals("Kano", saved.state());
        assertEquals("DALA", saved.lga());
        assertEquals("GWALE", saved.ward());
        assertEquals("19/02/03/004", saved.puCode());
        assertEquals("PENDING", saved.status());
        assertNotNull(saved.createdAt());
        assertTrue(store.isEmpty(), "the session is cleared when the registration is finished");
    }

    @Test void theFullFormIdIsSentToCbmInCapitals() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "cbm-2026-ng-123456");
        assertEquals(Arrays.asList("CBM-2026-NG-123456"), db.checked);
    }

    @Test void answersWithExtraSpacesAreCleaned() {
        flow.start(session);
        send("1", "1", "  Aminu    Bello ", "123456", "03 02 03 004", "1", "1");
        Supervisor saved = db.rows.get(0);
        assertEquals("Aminu Bello", saved.fullName());
        assertEquals("Akwa Ibom", saved.state());
        assertEquals("IKOT EKPENE", saved.lga());
        assertEquals("WARD 5", saved.ward());
        assertEquals("03/02/03/004", saved.puCode());
        assertEquals(Arrays.asList("03/02/03/004"), db.unitsAsked, "the list is asked with the slash form");
    }

    @Test void anIdCbmCannotConfirmOffersReEnterOrContinue() {
        db.idKnown = false;
        flow.start(session);
        String reply = send("1", "1", "Aminu Bello", "999999");
        assertTrue(reply.contains("We could not confirm that ID right now."));
        assertTrue(reply.contains("1. Re-enter ID"));
        assertTrue(reply.contains("2. Continue, CBM will check it"));

        reply = send("1");   // type the ID again
        assertTrue(reply.contains("Enter your City Boy Registration ID:"));
        db.idKnown = true;
        reply = send("123456");
        assertTrue(reply.contains("Enter your Polling Unit Code"));
        send("190203004", "1", "1");
        assertEquals("CONFIRMED", db.rows.get(0).memberCheck());
        assertEquals("123456", db.rows.get(0).memberId());
    }

    @Test void continuingWithoutAConfirmedIdIsRecordedAsNotConfirmed() {
        db.idKnown = false;
        flow.start(session);
        send("1", "1", "Aminu Bello", "999999");
        String reply = send("2");
        assertTrue(reply.contains("Enter your Polling Unit Code"));
        send("190203004", "1");
        String done = send("1");
        assertTrue(done.startsWith("END Registration received."));
        Supervisor saved = db.rows.get(0);
        assertEquals("NOT_CONFIRMED", saved.memberCheck());
        assertNull(saved.memberStatus());
        assertEquals("999999", saved.memberId());
        assertEquals("PENDING", saved.status());
    }

    @Test void aCbmLookupThatBlowsUpIsTreatedAsNotConfirmed() {
        db.checkThrows = true;
        flow.start(session);
        String reply = send("1", "1", "Aminu Bello", "123456");
        assertTrue(reply.contains("We could not confirm that ID right now."));
        assertTrue(send("5").contains("Invalid choice."));
        assertTrue(send("2").contains("Enter your Polling Unit Code"));
    }

    @Test void zeroOnTheIdDecisionScreenGoesBackToTheName() {
        db.idKnown = false;
        flow.start(session);
        send("1", "1", "Aminu Bello", "999999");
        assertTrue(send("0").contains("Enter your full name:"));
    }

    @Test void aSupervisorAlreadyRegisteredSeesTheirReferenceInsteadOfRegisteringTwice() {
        db.seed(CbmElectionFlow.STATUS_AUTHORISED);
        flow.start(session);
        String reply = send("1", "1");
        assertTrue(reply.contains("You are already registered."));
        assertTrue(reply.contains("Ref: CBM-SV1001"));
        assertTrue(reply.contains("Status: Authorized"));
        assertTrue(reply.contains("contact CBM"));
        assertTrue(send("0").startsWith("CON AUTHORIZED ACCESS REGISTRATION"));
        assertTrue(send("0").contains("ELECTION RESULT COLLECTION"));
        assertEquals(1, db.rows.size());
    }

    @Test void badAnswersAreRejectedAndTheQuestionIsAskedAgain() {
        flow.start(session);
        assertTrue(send("1", "1", "1234").contains("Please enter a valid name."));
        assertTrue(send("Aminu Bello").contains("Enter your City Boy Registration ID:"));
        assertTrue(send("AB&C=1").contains("Invalid ID. Enter it as 123456 or CBM-2026-NG-123456."));
        assertTrue(send("ab").contains("Invalid ID."));                 // too short
        assertTrue(send("a b c d").contains("Invalid ID."));            // spaces are not part of an ID
        assertTrue(send("123456").contains("Enter your Polling Unit Code"));
        for (String bad : new String[] {"123", "0102030", "01020304", "0102030405", "ABCDEFGHI", "01/02/03/AB4", "01*02#03"}) {
            String reply = send(bad);
            assertTrue(reply.contains("Enter 9 digits, e.g. 010203999."), bad);
            assertTrue(reply.contains("Enter your Polling Unit Code"), bad);
        }
        assertTrue(db.unitsAsked.isEmpty(), "a badly typed code is never looked up");
        // a code that is not on the list leads to the LGA and ward questions, which have their own checks
        assertTrue(send("190203999").contains("not on INEC's list"));
        assertTrue(send("2").contains("Enter your LGA:"));
        assertTrue(send("12345").contains("Please enter a valid LGA."));
        assertTrue(send("Dala").contains("Enter your Ward:"));
        assertTrue(send("!!").contains("Please enter a valid ward."));
        assertTrue(send("Gwale").contains("Confirm details:"));
        assertEquals(0, db.rows.size());
    }

    @Test void onlyRealLookingIdsAreAccepted() {
        flow.start(session);
        send("1", "1", "Aminu Bello");
        for (String bad : new String[] {"2222", "222", "12345678", "1234557890", "Jigawa", "LOG", "CBM-SUP-10784",
                "GBM-2026-NG-123318", "CBM-2026-NG-12", "CBM-12345"}) {
            assertTrue(send(bad).contains("Invalid ID. Enter it as 123456 or CBM-2026-NG-123456."), bad);
        }
        assertTrue(db.checked.isEmpty(), "a bad ID is never sent to CBM");
        assertTrue(send("123456").contains("Enter your Polling Unit Code"));
        send("0");   // back to the ID question
        assertTrue(send("1234567").contains("Enter your Polling Unit Code"));
        assertEquals(Arrays.asList("123456", "1234567"), db.checked);
    }

    @Test void theExampleCodeIsNeverAccepted() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456");
        for (String example : new String[] {"010203999", "01/02/03/999", "01 02 03 999"}) {
            assertTrue(send(example).contains("That is only an example."), example);
        }
        assertTrue(db.unitsAsked.isEmpty(), "the example is turned away before the list is asked");
        // the example is a code that cannot be a real unit, so a real Abia code such as 01/02/03/004 is not blocked
        assertTrue(send("010203004").contains("not on INEC's list"));
        assertEquals(Arrays.asList("01/02/03/004"), db.unitsAsked);
    }

    @Test void aCodeThatDoesNotStartWithAStateNumberIsRejected() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456");
        for (String bad : new String[] {"000101001", "380101001", "990101001"}) {
            String reply = send(bad);
            assertTrue(reply.contains("Codes start with 01 to 37."), bad);
            assertTrue(reply.contains("Enter your Polling Unit Code"), bad);
        }
        assertTrue(db.unitsAsked.isEmpty());
        assertTrue(send("370101001").contains("Your polling unit?"));   // 37 is the FCT
    }

    @Test void theStateComesFromTheFirstTwoDigitsOfTheCode() {
        assertEquals("Abia", CbmElectionFlow.stateName("01/02/03/004"));
        assertEquals("Benue", CbmElectionFlow.stateName("07/01/01/001"));
        assertEquals("Jigawa", CbmElectionFlow.stateName("17/01/01/001"));
        assertEquals("Kano", CbmElectionFlow.stateName("19/01/01/001"));
        assertEquals("Katsina", CbmElectionFlow.stateName("20/01/01/001"));
        assertEquals("Kwara", CbmElectionFlow.stateName("23/01/01/001"));
        assertEquals("Lagos", CbmElectionFlow.stateName("24/01/01/001"));
        assertEquals("Plateau", CbmElectionFlow.stateName("31/01/01/001"));
        assertEquals("Taraba", CbmElectionFlow.stateName("34/01/01/001"));
        assertEquals("Zamfara", CbmElectionFlow.stateName("36/01/01/001"));
        assertEquals("FCT Abuja", CbmElectionFlow.stateName("37/01/01/001"));
        assertNull(CbmElectionFlow.stateName("00/01/01/001"));
        assertNull(CbmElectionFlow.stateName("38/01/01/001"));
        assertNull(CbmElectionFlow.stateName("A1/01/01/001"));
        assertNull(CbmElectionFlow.stateName(null));
    }

    @Test void theFctAndNasarawaCodesGiveTheirOwnSpellings() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "370101001", "1", "1");
        assertEquals("FCT Abuja", db.rows.get(0).state());
        assertEquals("ABAJI", db.rows.get(0).lga());
        db.rows.clear();
        store.clear();
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "250101001", "1", "1");
        assertEquals("Nasarawa", db.rows.get(0).state());
    }

    @Test void pollingUnitCodesAreAcceptedInTheFormsPeopleTypeThem() {
        assertEquals("01/02/03/004", CbmElectionFlow.normalizePollingUnit("010203004"));
        assertEquals("01/02/03/004", CbmElectionFlow.normalizePollingUnit("01/02/03/004"));
        assertEquals("01/02/03/004", CbmElectionFlow.normalizePollingUnit("01-02-03-004"));
        assertEquals("01/02/03/004", CbmElectionFlow.normalizePollingUnit("01 02 03 004"));
        assertNull(CbmElectionFlow.normalizePollingUnit("01020304"));      // INEC's codes are nine digits
        assertNull(CbmElectionFlow.normalizePollingUnit("1/2/3/4"));
        assertNull(CbmElectionFlow.normalizePollingUnit("0102030"));
        assertNull(CbmElectionFlow.normalizePollingUnit("0102030405"));
        assertNull(CbmElectionFlow.normalizePollingUnit("01a203004"));
        assertNull(CbmElectionFlow.normalizePollingUnit("A190203004"));    // nine digits plus a letter
        assertNull(CbmElectionFlow.normalizePollingUnit("190203004X"));
        assertNull(CbmElectionFlow.normalizePollingUnit("19#02*03004"));
    }

    // ---- the polling unit lookup ----

    @Test void aCodeOnTheListShowsItsStateLgaWardAndNameToConfirm() {
        flow.start(session);
        String reply = send("1", "1", "Aminu Bello", "123456", "190203004");
        assertTrue(reply.startsWith("CON Your polling unit?"), reply);
        assertTrue(reply.contains("Kano, DALA"));
        assertTrue(reply.contains("Ward: GWALE"));
        assertTrue(reply.contains("GWALE PRIMARY SCHOOL I"));
        assertTrue(reply.contains("1. Yes"));
        assertTrue(reply.contains("2. Re-enter code"));
        assertTrue(reply.endsWith("0. Back"));
        assertTrue(visibleLength(reply) <= 140, visibleLength(reply) + " chars");
        assertEquals(Arrays.asList("19/02/03/004"), db.unitsAsked);
        assertEquals(0, db.rows.size(), "nothing is saved before the supervisor confirms");
    }

    @Test void theCodeCanBeTypedWithOrWithoutSeparators() {
        for (String typed : new String[] {"190203004", "19/02/03/004", "19-02-03-004", "19 02 03 004"}) {
            store.clear();
            flow.start(session);
            String reply = send("1", "1", "Aminu Bello", "123456", typed);
            assertTrue(reply.contains("Ward: GWALE"), typed);
        }
    }

    @Test void yesOnTheFoundScreenGoesToTheConfirmScreenWithoutAskingForTheLgaOrWard() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "190203004");
        String confirm = send("1");
        assertTrue(confirm.startsWith("CON Confirm details:"), confirm);
        assertTrue(confirm.contains("Kano, DALA"));
        assertTrue(confirm.contains("Ward: GWALE"));
        assertTrue(confirm.contains("PU: 19/02/03/004"));
        assertFalse(confirm.contains("Enter your LGA"));
    }

    @Test void reEnterCodeOnTheFoundScreenAsksForTheCodeAgainAndForgetsTheOldUnit() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "190203004");
        String reply = send("2");
        assertTrue(reply.contains("Enter your Polling Unit Code"));
        assertNull(store.get("cbmEsA2"));
        assertNull(store.get("cbmEsA3"));
        assertNull(store.get("cbmEsA4"));
        assertNull(store.get("cbmEsA5"));
        assertNull(store.get("cbmEsPuMode"));
        assertNull(store.get("cbmEsPuName"));
        String found = send("190304005");
        assertTrue(found.contains("FAGGE") && found.contains("TUDUN WADA"), found);
        assertFalse(found.contains("DALA"));
    }

    @Test void zeroOnTheFoundScreenGoesBackToTheIdQuestion() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "190203004");
        String reply = send("0");
        assertTrue(reply.contains("Enter your City Boy Registration ID:"), reply);
        assertNull(store.get("cbmEsPuMode"));
        assertTrue(send("123456").contains("Enter your Polling Unit Code"));
    }

    @Test void anInvalidChoiceOnTheFoundScreenStaysOnIt() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "190203004");
        String reply = send("9");
        assertTrue(reply.startsWith("CON Invalid choice."), reply);
        assertTrue(reply.contains("GWALE PRIMARY SCHOOL I"));
        assertTrue(reply.contains("1. Yes"));
        assertEquals(0, db.rows.size());
    }

    @Test void aCodeNotOnTheListIsAcceptedAndOnlyTheLgaAndWardAreTyped() {
        flow.start(session);
        String reply = send("1", "1", "Aminu Bello", "123456", "190203999");
        assertTrue(reply.startsWith("CON That code is not on INEC's list."), reply);
        assertTrue(reply.contains("1. Re-enter code"));
        assertTrue(reply.contains("2. Continue, CBM will check it"));
        assertTrue(reply.endsWith("0. Back"));
        assertTrue(visibleLength(reply) <= 140, visibleLength(reply) + " chars");

        assertTrue(send("2").contains("Enter your LGA:"));
        assertTrue(send("Dala").contains("Enter your Ward:"));
        String confirm = send("Gwale");
        assertTrue(confirm.contains("Kano, Dala"));          // the state comes from the code, the rest as typed
        assertTrue(confirm.contains("Ward: Gwale"));
        assertTrue(confirm.contains("PU: 19/02/03/999"));
        assertTrue(send("1").startsWith("END Registration received."));
        Supervisor saved = db.rows.get(0);
        assertEquals("Kano", saved.state());
        assertEquals("Dala", saved.lga());
        assertEquals("Gwale", saved.ward());
        assertEquals("19/02/03/999", saved.puCode());
        assertEquals("PENDING", saved.status());
    }

    @Test void reEnterCodeOnTheNotListedScreenAsksForTheCodeAgain() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "190203999");
        assertTrue(send("1").contains("Enter your Polling Unit Code"));
        assertNull(store.get("cbmEsPuMode"));
        assertTrue(send("190203004").contains("GWALE PRIMARY SCHOOL I"));
    }

    @Test void zeroOnTheNotListedScreenGoesBackToTheIdQuestion() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "190203999");
        assertTrue(send("0").contains("Enter your City Boy Registration ID:"));
    }

    @Test void anInvalidChoiceOnTheNotListedScreenStaysOnIt() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "190203999");
        String reply = send("9");
        assertTrue(reply.startsWith("CON Invalid choice."), reply);
        assertTrue(reply.contains("1. Re-enter code"));
    }

    @Test void ifTheListCannotBeReadTheSupervisorCanStillRegister() {
        db.failUnit = true;
        flow.start(session);
        String reply = send("1", "1", "Aminu Bello", "123456", "190203004");
        assertTrue(reply.contains("not on INEC's list"), reply);
        assertTrue(send("2").contains("Enter your LGA:"));
        send("Dala", "Gwale");
        assertTrue(send("1").startsWith("END Registration received."));
        assertEquals("19/02/03/004", db.rows.get(0).puCode());
    }

    @Test void backOnTheConfirmScreenGoesToTheWardWhenTheCodeWasNotOnTheList() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "190203999", "2", "Dala", "Gwale");
        String reply = send("0");
        assertTrue(reply.contains("Enter your Ward:"), reply);
        assertTrue(send("0").contains("Enter your LGA:"));
        assertTrue(send("0").contains("Enter your Polling Unit Code"));
    }

    @Test void damagedStateOnTheFoundOrNotListedScreenDoesNotTrapTheUser() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "190203004");
        store.remove("cbmEsA3");   // the state is gone
        assertTrue(send("1").contains("ELECTION RESULT COLLECTION"));
        store.clear();
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "190203999");
        store.remove("cbmEsA2");   // the code is gone
        assertTrue(send("2").contains("ELECTION RESULT COLLECTION"));
        assertEquals(0, db.rows.size());
    }

    @Test void aListedUnitWithNoLgaOrWardIsTreatedAsNotOnTheList() {
        db.addUnit("19/09/09/001", "", "SOME WARD", "SOME SCHOOL");
        db.addUnit("19/09/09/002", "SOME LGA", "  ", "SOME SCHOOL");
        db.addUnit("19/09/09/003", null, null, "SOME SCHOOL");
        for (String code : new String[] {"190909001", "190909002", "190909003"}) {
            store.clear();
            flow.start(session);
            String reply = send("1", "1", "Aminu Bello", "123456", code);
            assertTrue(reply.startsWith("CON That code is not on INEC's list."), code + ": " + reply);
            assertTrue(send("2").contains("Enter your LGA:"), code);
        }
    }

    @Test void aNewCodeForgetsWhatTheEarlierCodeFilledIn() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "190203004", "1");   // found, confirmed
        assertEquals("GWALE", store.get("cbmEsA5"));
        send("0");                                                    // back to the code question
        String reply = send("190203999");                             // a code that is not on the list
        assertTrue(reply.contains("not on INEC's list"), reply);
        assertNull(store.get("cbmEsA4"), "the LGA of the earlier unit is gone");
        assertNull(store.get("cbmEsA5"), "the ward of the earlier unit is gone");
        assertNull(store.get("cbmEsPuName"), "the name of the earlier unit is gone");
        assertEquals("UNLISTED", store.get("cbmEsPuMode"));
        assertEquals("Kano", store.get("cbmEsA3"));
    }

    // ---- finding the polling unit by name ----

    /** Lagos: nine LGAs, the first with two wards, and the first ward with five units. */
    private void seedLagosLists() {
        for (int lga = 1; lga <= 9; lga++) {
            String code = "24/0" + lga + "/01/001";
            if (!db.units.containsKey(code)) db.addUnit(code, "LGA " + lga, "WARD " + lga, "UNIT " + lga);
        }
        db.addUnit("24/01/01/002", "IKEJA", "ALAUSA", "ALAUSA SECRETARIAT");
        db.addUnit("24/01/01/003", "IKEJA", "ALAUSA", "OPEBI MARKET SQUARE");
        db.addUnit("24/01/01/004", "IKEJA", "ALAUSA", "ADEBOLA HALL");
        db.addUnit("24/01/01/005", "IKEJA", "ALAUSA", "THE GLORY CHURCH");
        db.addUnit("24/01/02/001", "IKEJA", "OJODU", "OJODU PRIMARY SCHOOL");
    }

    private String openStateList() {
        flow.start(session);
        return send("1", "1", "Aminu Bello", "123456", "1");
    }

    /** From the state list to the Lagos LGA list: three pages forward, then the sixth item on the fourth page. */
    private String openLagosLgas() {
        seedLagosLists();
        openStateList();
        return send("7", "7", "7", "6");
    }

    @Test void theCodeQuestionOffersToFindTheUnitByName() {
        flow.start(session);
        String reply = send("1", "1", "Aminu Bello", "123456");
        assertTrue(reply.contains("Enter your Polling Unit Code"), reply);
        assertTrue(reply.contains("1. I don't know my code"), reply);
        assertTrue(reply.endsWith("0. Back"), reply);
        assertTrue(visibleLength(reply) <= 140, visibleLength(reply) + " chars");
    }

    @Test void oneOnTheCodeQuestionOpensTheListOfStates() {
        String reply = openStateList();
        assertTrue(reply.startsWith("CON Your state 1/7"), reply);
        assertTrue(reply.contains("1. Abia") && reply.contains("2. Adamawa") && reply.contains("3. Akwa Ibom"), reply);
        assertTrue(reply.contains("4. Anambra") && reply.contains("5. Bauchi") && reply.contains("6. Bayelsa"), reply);
        assertTrue(reply.contains("7. Next"));
        assertFalse(reply.contains("8. Prev"), "there is no earlier page");
        assertTrue(reply.endsWith("0. Back"));
        assertTrue(visibleLength(reply) <= 140, visibleLength(reply) + " chars");
        assertTrue(db.unitsAsked.isEmpty(), "choosing from a list is not a code lookup");
    }

    @Test void theStateListPagesForwardAndBackAndTheLastPageHasNoNext() {
        openStateList();
        String page2 = send("7");
        assertTrue(page2.startsWith("CON Your state 2/7"), page2);
        assertTrue(page2.contains("1. Benue"), page2);
        assertTrue(page2.contains("7. Next") && page2.contains("8. Prev"), page2);
        assertTrue(send("8").startsWith("CON Your state 1/7"));
        String last = send("7", "7", "7", "7", "7", "7");
        assertTrue(last.startsWith("CON Your state 7/7"), last);
        assertTrue(last.contains("1. FCT Abuja"), last);
        assertFalse(last.contains("2."), "only one item on the last page");
        assertFalse(last.contains("7. Next"), last);
        assertTrue(last.contains("8. Prev"), last);
        assertTrue(send("7").startsWith("CON Invalid."), "Next on the last page is not a choice");
    }

    @Test void choosingAStateListsItsLgas() {
        String reply = openLagosLgas();
        assertTrue(reply.startsWith("CON LGA in Lagos 1/3"), reply);
        assertTrue(reply.contains("1. IKEJA"), reply);
        assertTrue(reply.contains("2. LGA 2") && reply.contains("4. LGA 4"), reply);
        assertTrue(reply.contains("7. Next"));
        assertEquals(Arrays.asList("lgas:24"), db.listsAsked);
        assertTrue(visibleLength(reply) <= 140, visibleLength(reply) + " chars");
        assertTrue(send("7").contains("1. LGA 5"), "second page of nine LGAs");
        assertTrue(send("7").startsWith("CON LGA in Lagos 3/3"));
    }

    @Test void theWholePathFromStateToUnitEndsOnTheFoundScreenAndSavesTheRegistration() {
        openLagosLgas();
        String wards = send("1");
        assertTrue(wards.startsWith("CON Ward in IKEJA 1/1"), wards);
        assertTrue(wards.contains("1. ALAUSA") && wards.contains("2. OJODU"), wards);
        String units = send("1");
        assertTrue(units.startsWith("CON Unit in ALAUSA 1/2"), units);
        assertTrue(units.contains("1. 001 ALAUSA PRIMARY SCHO."), units);   // 21 letters: shortened to 20 with a dot
        assertTrue(units.contains("2. 002 ALAUSA SECRETARIAT"), units);
        assertTrue(units.contains("3. 003 OPEBI MARKET SQUARE"), units);
        assertTrue(units.contains("7. Next"));
        assertTrue(visibleLength(units) <= 140, visibleLength(units) + " chars");
        String found = send("3");
        assertTrue(found.startsWith("CON Your polling unit?"), found);
        assertTrue(found.contains("Lagos, IKEJA"), found);
        assertTrue(found.contains("Ward: ALAUSA"), found);
        assertTrue(found.contains("OPEBI MARKET SQUARE"), found);
        String confirm = send("1");
        assertTrue(confirm.contains("PU: 24/01/01/003"), confirm);
        assertTrue(send("1").startsWith("END Registration received."));
        Supervisor saved = db.rows.get(0);
        assertEquals("Lagos", saved.state());
        assertEquals("IKEJA", saved.lga());
        assertEquals("ALAUSA", saved.ward());
        assertEquals("24/01/01/003", saved.puCode());
        // every choice reads the list it was made from again (the service keeps nothing between key presses), then
        // reads the next list to show it
        assertEquals(Arrays.asList("lgas:24", "lgas:24", "wards:24/01", "wards:24/01", "units:24/01/01",
            "units:24/01/01"), db.listsAsked);
        assertTrue(store.isEmpty(), "everything is forgotten when the registration is finished");
    }

    @Test void aUnitCanAlsoBeChosenByTypingItsThreeDigitNumber() {
        openLagosLgas();
        send("1", "1");
        String found = send("004");
        assertTrue(found.startsWith("CON Your polling unit?"), found);
        assertTrue(found.contains("ADEBOLA HALL"), found);
    }

    @Test void aUnitNumberThatIsNotInTheWardIsInvalid() {
        openLagosLgas();
        send("1", "1");
        String reply = send("099");
        assertTrue(reply.startsWith("CON Invalid."), reply);
        assertTrue(reply.contains("Unit in ALAUSA"));
    }

    @Test void flippingPagesReadsTheListOnceForEachKeyPress() {
        openLagosLgas();
        db.listsAsked.clear();
        send("7");
        assertEquals(Arrays.asList("lgas:24"), db.listsAsked);
        send("8");
        assertEquals(Arrays.asList("lgas:24", "lgas:24"), db.listsAsked);
        send("9");   // an invalid choice
        assertEquals(3, db.listsAsked.size());
    }

    @Test void aNumberBeyondTheLastItemOnAPageIsInvalid() {
        openLagosLgas();
        send("7", "7");   // the third page of nine LGAs holds only the ninth
        String lga = send("2");
        assertTrue(lga.startsWith("CON Invalid.\nLGA in Lagos 3/3"), lga);
        assertTrue(lga.contains("1. LGA 9"), lga);
        openStateList();
        send("7", "7", "7", "7", "7", "7");   // the last page of states holds only FCT Abuja
        String state = send("2");
        assertTrue(state.startsWith("CON Invalid.\nYour state 7/7"), state);
        assertTrue(state.contains("1. FCT Abuja"), state);
    }

    @Test void theListChoicesAreForgottenOnceAUnitIsChosen() {
        openLagosLgas();
        send("1", "1");
        assertNotNull(store.get(CbmElectionFlow.PICK_STATE_KEY));
        assertNotNull(store.get(CbmElectionFlow.PICK_LGA_KEY));
        assertNotNull(store.get(CbmElectionFlow.PICK_WARD_KEY));
        assertNotNull(store.get(CbmElectionFlow.PICK_PAGE_KEY));
        String found = send("3");
        assertTrue(found.startsWith("CON Your polling unit?"), found);
        assertNull(store.get(CbmElectionFlow.PICK_STATE_KEY));
        assertNull(store.get(CbmElectionFlow.PICK_LGA_KEY));
        assertNull(store.get(CbmElectionFlow.PICK_WARD_KEY));
        assertNull(store.get(CbmElectionFlow.PICK_PAGE_KEY));
    }

    @Test void aListLeftOpenIsForgottenWhenARegistrationStartsAgain() {
        openLagosLgas();
        assertNotNull(store.get(CbmElectionFlow.PICK_STATE_KEY));
        flow.start(session);
        send("1", "1");
        assertNull(store.get(CbmElectionFlow.PICK_STATE_KEY));
        assertNull(store.get(CbmElectionFlow.PICK_LGA_KEY));
        assertNull(store.get(CbmElectionFlow.PICK_WARD_KEY));
        assertNull(store.get(CbmElectionFlow.PICK_PAGE_KEY));
    }

    @Test void longNamesInTheListsAreShortenedWithADot() {
        db.addUnit("24/05/07/001", "ABCDEFGHIJKLMNOPQRSTUVWXY", "0123456789ABCDEFGHIJKLMNO",
            "UNIT NAME THAT IS MUCH TOO LONG");
        openStateList();
        String lgas = send("7", "7", "7", "6");
        assertEquals("CON LGA in Lagos 1/1\n1. IKEJA\n2. ABCDEFGHIJKLMNOPQ.\n0. Back", lgas);
        String wards = send("2");
        assertEquals("CON Ward in ABCDEFGHIJK. 1/1\n1. 0123456789ABCDEFG.\n0. Back", wards);
        String units = send("1");
        assertEquals("CON Unit in 0123456789A. 1/1\n1. 001 UNIT NAME THAT IS M.\n0. Back", units);
    }

    @Test void oneIsTheListShortcutOnlyOnTheCodeQuestion() {
        flow.start(session);
        String atName = send("1", "1", "1");
        assertTrue(atName.startsWith("CON Please enter a valid name."), atName);
        assertFalse(atName.contains("Your state"), atName);
        String atId = send("Aminu Bello", "1");
        assertTrue(atId.startsWith("CON Invalid ID."), atId);
        assertFalse(atId.contains("Your state"), atId);
    }

    @Test void goingBackShowsTheEarlierListFromItsFirstPage() {
        openLagosLgas();
        for (int w = 3; w <= 5; w++) db.addUnit("24/01/0" + w + "/001", "IKEJA", "WARD " + w, "SCHOOL " + w);
        // LGAs, second page, back to the states
        assertTrue(send("7").startsWith("CON LGA in Lagos 2/3"));
        assertTrue(send("0").startsWith("CON Your state 1/7"));
        // wards, second page, back to the LGAs
        send("7", "7", "7", "6");
        assertTrue(send("1").startsWith("CON Ward in IKEJA 1/2"));
        assertTrue(send("7").startsWith("CON Ward in IKEJA 2/2"));
        assertTrue(send("0").startsWith("CON LGA in Lagos 1/3"));
        // units, second page, back to the wards
        send("1");
        assertTrue(send("1").startsWith("CON Unit in ALAUSA 1/2"));
        assertTrue(send("7").startsWith("CON Unit in ALAUSA 2/2"));
        assertTrue(send("0").startsWith("CON Ward in IKEJA 1/2"));
    }

    // ---- long names that look alike ----

    @Test void namesThatWouldLookAlikeKeepTheirEnds() {
        List<String> shown = CbmElectionFlow.fitNames(Arrays.asList(
            "RAILWAY QUARTERS - RAILWAY QUARTERS I", "RAILWAY QUARTERS - RAILWAY QUARTERS II",
            "RAILWAY QUARTERS - RAILWAY QUARTERS III"), 20);
        assertEquals(Arrays.asList("RAILWAY QUART..ERS I", "RAILWAY QUART..RS II", "RAILWAY QUART..S III"), shown);
    }

    @Test void namesThatDoNotLookAlikeAreCutAtTheEnd() {
        List<String> shown = CbmElectionFlow.fitNames(Arrays.asList("ABCDEFGHIJKLMNOPQRSTUVWXY", "SHORT",
            "ABCDEFGHIJKLMNOPQRS"), 20);
        assertEquals(Arrays.asList("ABCDEFGHIJKLMNOPQRS.", "SHORT", "ABCDEFGHIJKLMNOPQRS"), shown);
    }

    @Test void onlyTheNamesThatLookAlikeAreChanged() {
        List<String> shown = CbmElectionFlow.fitNames(Arrays.asList("SCHOOL OF THE HOLY FAMILY NORTH",
            "SCHOOL OF THE HOLY FAMILY SOUTH", "TOWN HALL, OPPOSITE THE MARKET SQUARE"), 20);
        assertEquals(Arrays.asList("SCHOOL OF THE..NORTH", "SCHOOL OF THE..SOUTH",
            "TOWN HALL, OPPOSITE."), shown);
    }

    @Test void aLongerEndIsKeptWhenAShortOneDoesNotTellNamesApart() {
        List<String> shown = CbmElectionFlow.fitNames(Arrays.asList("XXXXXXXXXXXXXXXXXXXXXX1 PRIMARY",
            "XXXXXXXXXXXXXXXXXXXXXX2 PRIMARY"), 20);
        assertEquals(Arrays.asList("XXXXXXXXX..1 PRIMARY", "XXXXXXXXX..2 PRIMARY"), shown);
    }

    @Test void namesThatINECGaveIdenticallyAreCutAtTheEnd() {
        List<String> shown = CbmElectionFlow.fitNames(Arrays.asList("VILLAGE SQUARE, ODOT 1",
            "VILLAGE SQUARE, ODOT 1"), 20);
        assertEquals(Arrays.asList("VILLAGE SQUARE, ODO.", "VILLAGE SQUARE, ODO."), shown);
    }

    @Test void aNameThatOnlyDiffersInTheMiddleStillFitsTheWidth() {
        List<String> shown = CbmElectionFlow.fitNames(Arrays.asList("AAAAAAAAAAAAAAAAAAAA1BBBBBBBBBBBBBBB",
            "AAAAAAAAAAAAAAAAAAAA2BBBBBBBBBBBBBBB"), 20);
        assertEquals(Arrays.asList("AAAAAA..BBBBBBBBBBBB", "AAAAAA..BBBBBBBBBBBB"), shown);
    }

    @Test void cuttingInTheMiddleNeverLeavesNoStartAtAll() {
        assertEquals("ABCDEFGH.", CbmElectionFlow.shortenMiddle("ABCDEFGHIJKLMNOP", 9, 8));
        assertEquals("AB..MNOP", CbmElectionFlow.shortenMiddle("ABCDEFGHIJKLMNOP", 8, 4));
        assertEquals("SHORT", CbmElectionFlow.shortenMiddle("SHORT", 8, 4));
        assertEquals("", CbmElectionFlow.shortenMiddle(null, 8, 4));
    }

    @Test void theUnitListTellsLookAlikeUnitsApart() {
        db.addUnit("24/05/07/001", "SOMEWHERE", "SOME WARD", "RAILWAY QUARTERS - RAILWAY QUARTERS I");
        db.addUnit("24/05/07/002", "SOMEWHERE", "SOME WARD", "RAILWAY QUARTERS - RAILWAY QUARTERS II");
        db.addUnit("24/05/07/003", "SOMEWHERE", "SOME WARD", "RAILWAY QUARTERS - RAILWAY QUARTERS III");
        openStateList();
        send("7", "7", "7", "6", "2", "1");
        String units = send("0", "1");
        assertTrue(units.contains("1. 001 RAILWAY QUART..ERS I"), units);
        assertTrue(units.contains("2. 002 RAILWAY QUART..RS II"), units);
        assertTrue(units.contains("3. 003 RAILWAY QUART..S III"), units);
        assertTrue(visibleLength(units) <= 140, visibleLength(units) + " chars: " + units);
    }

    @Test void theWardListTellsLookAlikeWardsApart() {
        db.addUnit("24/05/01/001", "SOMEWHERE", "ABCDEFGHIJKLMNOPQRSTUV I", "ONE");
        db.addUnit("24/05/02/001", "SOMEWHERE", "ABCDEFGHIJKLMNOPQRSTUV II", "TWO");
        openStateList();
        String wards = send("7", "7", "7", "6", "2");
        assertTrue(wards.contains("1. ABCDEFGHIJK..TUV I"), wards);
        assertTrue(wards.contains("2. ABCDEFGHIJK..UV II"), wards);
    }

    @Test void theFoundScreenKeepsTheEndOfALongUnitName() {
        db.addUnit("24/05/07/001", "SOMEWHERE", "SOME WARD", "RAILWAY QUARTERS - RAILWAY QUARTERS I");
        flow.start(session);
        String found = send("1", "1", "Aminu Bello", "123456", "240507001");
        assertTrue(found.contains("\nRAILWAY QUARTERS ..UARTERS I\n"), found);
        assertTrue(visibleLength(found) <= 140, visibleLength(found) + " chars: " + found);
    }

    @Test void theUnitListPagesAndKeepsItsPlace() {
        openLagosLgas();
        send("1", "1");
        String page2 = send("7");
        assertTrue(page2.startsWith("CON Unit in ALAUSA 2/2"), page2);
        assertTrue(page2.contains("1. 004 ADEBOLA HALL") && page2.contains("2. 005 THE GLORY CHURCH"), page2);
        assertFalse(page2.contains("7. Next"));
        assertTrue(page2.contains("8. Prev"));
        String found = send("2");
        assertTrue(found.contains("THE GLORY CHURCH"), found);
    }

    @Test void invalidChoicesInTheListsKeepTheSameScreenWithANotice() {
        openLagosLgas();
        for (String bad : new String[] {"5", "9", "8", "abc", "07", "12"}) {
            String reply = send(bad);
            assertTrue(reply.startsWith("CON Invalid.\nLGA in Lagos 1/3"), bad + ": " + reply);
        }
        openStateList();   // the state list: choice 7 is Next, 8 is not there on the first page
        assertTrue(send("8").startsWith("CON Invalid.\nYour state 1/7"));
        assertTrue(send("0").contains("Enter your Polling Unit Code"));
    }

    @Test void zeroGoesBackOneListAtATime() {
        openLagosLgas();
        send("1", "1");                                              // now on the unit list
        assertTrue(send("0").startsWith("CON Ward in IKEJA"));
        assertTrue(send("0").startsWith("CON LGA in Lagos"));
        assertTrue(send("0").startsWith("CON Your state 1/7"));
        String code = send("0");
        assertTrue(code.contains("Enter your Polling Unit Code"), code);
        assertNull(store.get("cbmEsPkSt"));
        assertNull(store.get("cbmEsPkLg"));
        assertNull(store.get("cbmEsPkWd"));
        assertNull(store.get("cbmEsPkPg"));
        assertTrue(send("190203004").contains("GWALE PRIMARY SCHOOL I"), "a typed code works again");
    }

    @Test void goingBackAndChoosingAgainReplacesTheEarlierChoices() {
        openLagosLgas();
        send("1");                                                   // ward list of IKEJA
        send("0");                                                   // back to the LGAs
        String wards = send("2");                                    // LGA 2 this time
        assertTrue(wards.startsWith("CON Ward in LGA 2"), wards);
        assertTrue(wards.contains("1. WARD 2"), wards);
        assertFalse(wards.contains("ALAUSA"));
    }

    @Test void reEnterCodeOnTheFoundScreenAfterPickingAsksForTheCode() {
        openLagosLgas();
        send("1", "1", "1");
        String reply = send("2");
        assertTrue(reply.contains("Enter your Polling Unit Code"), reply);
        assertNull(store.get("cbmEsA2"));
        assertTrue(send("1").startsWith("CON Your state 1/7"), "the lists can be opened again");
    }

    @Test void aStateWithNothingOnTheListSendsTheSupervisorBackToTypeTheCode() {
        openStateList();
        String reply = send("1");   // Abia: the test list has no Abia units
        assertTrue(reply.startsWith("CON List not available. Enter your code."), reply);
        assertTrue(reply.contains("Enter your Polling Unit Code"));
        assertNull(store.get("cbmEsPkSt"));
        assertTrue(send("190203004").contains("GWALE PRIMARY SCHOOL I"));
    }

    @Test void ifTheListsCannotBeReadTheSupervisorCanStillTypeTheCode() {
        openStateList();
        db.failList = true;
        String reply = send("7", "7", "7", "6");
        assertTrue(reply.startsWith("CON List not available. Enter your code."), reply);
        db.failList = false;
        assertTrue(send("190203004").contains("GWALE PRIMARY SCHOOL I"));
    }

    @Test void withNoStoreTheListsAreNotAvailable() {
        openStateList();
        flow = new CbmElectionFlow(() -> null);
        String reply = send("1");
        assertTrue(reply.startsWith("CON List not available. Enter your code."), reply);
    }

    @Test void aDamagedListSessionStartsTheListsAgain() {
        openLagosLgas();
        store.remove("cbmEsPkSt");
        assertTrue(send("1").startsWith("CON Your state 1/7"));
        seedLagosLists();
        send("7", "7", "7", "6", "1");
        store.remove("cbmEsPkLg");
        assertTrue(send("1").startsWith("CON Your state 1/7"));
        seedLagosLists();
        send("7", "7", "7", "6", "1", "1");
        store.remove("cbmEsPkWd");
        assertTrue(send("1").startsWith("CON Your state 1/7"));
    }

    @Test void aBadPageNumberInTheSessionIsCorrected() {
        openLagosLgas();
        store.put("cbmEsPkPg", "99");
        String reply = send("7");
        assertTrue(reply.startsWith("CON Invalid.\nLGA in Lagos 3/3"), reply);
        store.put("cbmEsPkPg", "zzz");
        assertTrue(send("1").contains("Ward in"), "a page that cannot be read counts as the first page");
    }

    @Test void everyKeyTheListsUseIsDocumentedAndForgottenWhenTheFlowIsCleared() {
        Set<String> allowed = new HashSet<>(Arrays.asList(CbmElectionFlow.SESSION_KEYS));
        openLagosLgas();
        send("1", "1");
        for (String key : store.keySet()) assertTrue(allowed.contains(key), "undocumented session key: " + key);
        for (String key : new String[] {"cbmEsPkSt", "cbmEsPkLg", "cbmEsPkWd", "cbmEsPkPg"}) {
            assertTrue(allowed.contains(key), key);
            assertNotNull(store.get(key), key);
        }
        flow.clear(session);
        assertTrue(store.isEmpty());
    }

    @Test void listScreensWithINECsLongestNamesFitTheUssdLimit() {
        // Cross River (state 09) has the longest state name. INEC's longest names: LGA 20 characters, ward 89,
        // polling unit 124. Five LGAs (two pages) with one ward each, and five units (two pages) in the ward.
        for (int lga = 1; lga <= 5; lga++) {
            for (int unit = 1; unit <= 5; unit++) {
                db.addUnit("09/0" + lga + "/01/00" + unit, "L".repeat(20), "W".repeat(89), "P".repeat(124));
            }
        }
        flow.start(session);
        List<String> screens = new ArrayList<>();
        screens.add(send("1", "1", "Aminu Bello", "123456", "1"));   // states, first page
        screens.add(send("7"));                                      // second page: Cross River is the third item
        screens.add(send("3"));                                      // its LGAs, first page
        screens.add(send("7"));                                      // LGAs, second page
        screens.add(send("8"));
        screens.add(send("1"));                                      // wards
        screens.add(send("1"));                                      // units, first page
        screens.add(send("7"));                                      // units, second page
        for (String screen : screens) {
            assertTrue(visibleLength(screen) <= 140, visibleLength(screen) + " chars: " + screen);
        }
        assertTrue(screens.get(2).startsWith("CON LGA in Cross River 1/2"), screens.get(2));
        assertTrue(screens.get(7).startsWith("CON Unit in "), screens.get(7));
        String withNotice = send("9");                               // an invalid choice puts a notice on top
        assertTrue(withNotice.startsWith("CON Invalid.\nUnit in "), withNotice);
        assertTrue(visibleLength(withNotice) <= 150, visibleLength(withNotice) + " chars: " + withNotice);
    }

    // ---- going back ----

    @Test void zeroGoesBackOneQuestionAndFromTheFirstQuestionToTheMenu() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456");
        assertTrue(send("0").contains("Enter your City Boy Registration ID:"));   // from the polling unit question
        assertTrue(send("0").contains("Enter your full name:"));
        assertTrue(send("0").startsWith("CON AUTHORIZED ACCESS REGISTRATION"));
        assertTrue(send("1").contains("Enter your full name:"), "a new registration starts from the first question");
    }

    @Test void backOnTheConfirmScreenReturnsToThePollingUnitQuestionAndKeepsTheEarlierAnswers() {
        registerUpToConfirm();
        assertTrue(send("0").contains("Enter your Polling Unit Code"));
        assertTrue(send("190304005").contains("TUDUN WADA"));
        String confirm = send("1");
        assertTrue(confirm.contains("Aminu Bello"));
        assertTrue(confirm.contains("Kano, FAGGE"));
        assertTrue(confirm.contains("PU: 19/03/04/005"));
    }

    @Test void reEnterOnTheConfirmScreenStartsAgainFromTheName() {
        registerUpToConfirm();
        assertTrue(send("2").contains("Enter your full name:"));
        assertNull(store.get("cbmEsA0"));
        assertNull(store.get("cbmEsA5"));
        assertNull(store.get("cbmEsPuMode"));
        assertNull(store.get("cbmEsPuName"));
        send("Musa Danjuma", "777777", "240101001", "1", "1");
        assertEquals("Musa Danjuma", db.rows.get(0).fullName());
        assertEquals("24/01/01/001", db.rows.get(0).puCode());
        assertEquals("IKEJA", db.rows.get(0).lga());
    }

    @Test void anInvalidChoiceOnTheConfirmScreenStaysOnIt() {
        registerUpToConfirm();
        String reply = send("7");
        assertTrue(reply.startsWith("CON Invalid choice."));
        assertTrue(reply.contains("1. Confirm"));
        assertTrue(reply.contains("PU: 19/02/03/004"));
        assertEquals(0, db.rows.size());
        assertTrue(send("1").startsWith("END Registration received."));
    }

    @Test void damagedConfirmStateDoesNotTrapTheUser() {
        registerUpToConfirm();
        store.remove("cbmEsA2");   // one answer is gone
        assertTrue(send("1").contains("ELECTION RESULT COLLECTION"));
        assertEquals(0, db.rows.size());
    }

    // ---- failures ----

    @Test void ifTheSaveFailsTheUserIsToldAndTheSessionIsCleared() {
        registerUpToConfirm();
        db.fail = true;
        // the lookup before registration already passed, so only the save fails here
        String reply = send("1");
        assertEquals("END We could not save your registration. Please try again later.", reply);
        assertTrue(store.isEmpty());
        assertEquals(0, db.rows.size());
    }

    @Test void withNoStoreAtAllRegistrationSaysTryAgainLater() {
        flow = new CbmElectionFlow(() -> null);
        flow.start(session);
        assertTrue(send("1", "1").contains("Service unavailable."));
        assertTrue(send("0").startsWith("CON AUTHORIZED ACCESS REGISTRATION"));
        assertTrue(send("0").contains("ELECTION RESULT COLLECTION"));
        assertTrue(send("2").contains("Service unavailable."));
    }

    // ---- the USSD screen limit and the session keys ----

    @Test void everyScreenOnTheLongestPathFitsTheUssdLimit() {
        db.offset = 9000;   // five-digit id, so the longest possible reference: CBM-SV10001
        String name = "Abcdefghij Abcdefghij Abcdefghij Abcdefghij Abcdefghij";    // 54 characters
        String id = "CBM-2026-NG-1234567";                                         // the longest ID accepted
        String lga = "Abcdefghi Abcdefghi Abcdefghi Abcdefghi";                     // 39 characters
        String ward = "Abcdefghi Abcdefghi Abcdefghi Abcdefghi";                    // 39 characters
        // INEC's longest names: LGA 20 characters, ward 89, polling unit 124; the longest state name is Cross River
        db.addUnit("09/05/06/007", "ABCDEFGHIJKLMNOPQRST", "W".repeat(89), "P".repeat(124));
        List<String> screens = new ArrayList<>();
        screens.add(flow.start(session));
        screens.add(send("9"));                                   // invalid choice on the menu
        screens.add(send("1"));                                   // Authorized Access
        screens.add(send("9"));                                   // ... and its invalid choice
        screens.add(send("1"));                                   // Register
        screens.add(send("1234"));                                // invalid name, with its notice
        screens.add(send(name));
        screens.add(send("A&B"));                                 // invalid id, with its notice
        db.idKnown = false;
        screens.add(send(id));                                    // could-not-confirm screen
        screens.add(send("8"));                                   // ... with its notice
        screens.add(send("2"));
        screens.add(send("123"));                                 // polling unit prompt plus its longest notice
        screens.add(send("010203999"));                           // the example code, with its notice
        screens.add(send("380101001"));                           // not a state's number, with its notice
        screens.add(send("090506007"));                           // found screen with the longest names
        screens.add(send("7"));                                   // ... and with the invalid-choice notice
        screens.add(send("1"));                                   // confirm screen with the longest answers
        screens.add(send("7"));                                   // ... and with the invalid-choice notice
        for (String screen : screens) {
            assertTrue(visibleLength(screen) <= 170, visibleLength(screen) + " chars: " + screen);
        }
        String found = screens.get(screens.size() - 4);
        assertTrue(found.startsWith("CON Your polling unit?"), found);
        assertTrue(visibleLength(found) <= 140, visibleLength(found) + " chars (found screen, longest names)");
        String foundWithNotice = screens.get(screens.size() - 3);
        assertTrue(foundWithNotice.startsWith("CON Invalid choice."), foundWithNotice);
        assertTrue(visibleLength(foundWithNotice) <= 140, visibleLength(foundWithNotice) + " chars (with its notice)");
        // the other way: a code that is not on the list, then the longest LGA and ward typed by hand
        db.rows.clear();
        store.clear();
        flow.start(session);
        List<String> byHand = new ArrayList<>();
        byHand.add(send("1", "1", name, id));
        byHand.add(send("2"));
        byHand.add(send("090999999"));                            // not on the list
        byHand.add(send("8"));                                    // ... with its notice
        byHand.add(send("2"));
        byHand.add(send(lga));
        byHand.add(send(ward));                                   // confirm screen
        byHand.add(send("7"));
        byHand.add(send("1"));                                    // done
        for (String screen : byHand) {
            assertTrue(visibleLength(screen) <= 170, visibleLength(screen) + " chars: " + screen);
        }
        db.rows.clear();
        flow.start(session);
        assertTrue(visibleLength(send("2")) <= 170);              // gate screens
        db.seed(CbmElectionFlow.STATUS_PENDING);
        assertTrue(visibleLength(send("0", "3")) <= 170);
        assertTrue(visibleLength(send("0", "1", "1")) <= 170);    // already-registered screen
    }

    // ---- Report Incident ----

    private String openIncidentList() {
        db.seed(CbmElectionFlow.STATUS_AUTHORISED);
        flow.start(session);
        return send("3");
    }

    @Test void theIncidentMenuListsTheTypes() {
        String reply = openIncidentList();
        assertTrue(reply.startsWith("CON REPORT INCIDENT"));
        assertTrue(reply.contains("1. Violence/Threat"));
        assertTrue(reply.contains("2. Ballot Snatching"));
        assertTrue(reply.contains("3. No/Late Materials"));
        assertTrue(reply.contains("4. BVAS Fault"));
        assertTrue(reply.contains("5. IReV Fault"));
        assertTrue(reply.contains("6. Other Incidents"));
        assertTrue(reply.contains("0. Back"));
        assertFalse(reply.contains("7."));
        assertTrue(visibleLength(reply) <= 140, visibleLength(reply) + " chars");
    }

    @Test void onlyAuthorisedSupervisorsCanReportAnIncident() {
        flow.start(session);
        assertTrue(send("3").contains("Register first"));                // not registered
        db.seed(CbmElectionFlow.STATUS_PENDING);
        assertTrue(send("0", "3").contains("pending authorization"));
        db.rows.clear();
        db.seed(CbmElectionFlow.STATUS_REJECTED);
        assertTrue(send("0", "3").contains("not authorized. Contact CBM."));
        assertTrue(db.incidents.isEmpty());
    }

    @Test void aSupervisorReportsAnIncidentAndGetsAReference() {
        openIncidentList();
        String prompt = send("2");
        assertTrue(prompt.contains("Describe what happened"));
        assertTrue(prompt.contains("immediate danger"), "the danger note from the outline");
        assertTrue(prompt.contains("112"));
        String confirm = send("Men sharing money   at the gate");
        assertTrue(confirm.startsWith("CON Confirm report:"));
        assertTrue(confirm.contains("Ballot Snatching"));
        assertTrue(confirm.contains("Men sharing money at the gate"));   // spaces tidied
        String done = send("1");
        assertTrue(done.startsWith("END Incident received."));
        assertTrue(done.contains("Ref: CBM-INC1001"));
        assertTrue(done.contains("PU: 20/05/03/004"));
        assertEquals(1, db.incidents.size());
        Incident saved = db.incidents.get(0);
        assertEquals(ME, saved.phone());
        assertEquals("CBM-SV1001", saved.supervisorReference());
        assertEquals("Aminu Bello", saved.supervisorName());
        assertEquals("CONFIRMED", saved.memberCheck());
        assertEquals("Kano", saved.state());
        assertEquals("Dala", saved.lga());
        assertEquals("Gwale", saved.ward());
        assertEquals("20/05/03/004", saved.puCode());
        assertEquals("Ballot Snatching", saved.type());
        assertEquals("Men sharing money at the gate", saved.description());
        assertNotNull(saved.createdAt());
        assertTrue(store.isEmpty());   // the session is cleared
    }

    @Test void anInvalidTypeChoiceIsRefused() {
        openIncidentList();
        for (String bad : new String[] {"8", "9", "abc", "+1", "07", "", "10"}) {   // 7 is Back, so it is not here
            assertTrue(send(bad).startsWith("CON Invalid.\nREPORT INCIDENT"), bad);
        }
    }

    @Test void theDescriptionNeedsFiveToOneTwentyCharactersWithLetters() {
        openIncidentList();
        send("1");
        for (String bad : new String[] {"abcd", "12345", ".....", "x".repeat(121), "   "}) {
            assertTrue(send(bad).contains("Please enter 5 to 120 characters."), bad);
        }
        assertTrue(send("x".repeat(120)).startsWith("CON Confirm report:"));
        assertEquals("Men at the gate", CbmElectionFlow.cleanDescription("  Men\tat  the\ngate "));
        assertNull(CbmElectionFlow.cleanDescription(null));
    }

    @Test void backStepsThroughTheIncidentScreens() {
        openIncidentList();
        assertTrue(send("1").contains("Describe what happened"));
        assertTrue(send("0").startsWith("CON REPORT INCIDENT"));            // description -> types
        send("3");
        send("Ballot box taken at 3pm");
        assertTrue(send("0").contains("Describe what happened"));           // confirm -> description
        send("Ballot box taken at 3pm");
        assertTrue(send("2").startsWith("CON REPORT INCIDENT"));            // start again
        assertNull(store.get("cbmEsInType"));
        assertNull(store.get("cbmEsInText"));
        assertTrue(send("0").contains("ELECTION RESULT COLLECTION"));      // types -> election menu
        assertTrue(db.incidents.isEmpty());
        send("3");
        assertTrue(send("7").contains("ELECTION RESULT COLLECTION"), "7 is the number the outline gives to Back");
    }

    @Test void anInvalidChoiceOnTheConfirmScreenKeepsTheReport() {
        openIncidentList();
        send("4");
        send("BVAS would not read fingers");
        String reply = send("7");
        assertTrue(reply.startsWith("CON Invalid choice."));
        assertTrue(reply.contains("BVAS Fault"));
        assertTrue(reply.contains("BVAS would not read fingers"));
        assertTrue(db.incidents.isEmpty());
    }

    @Test void ifTheIncidentCannotBeSavedTheReportIsKeptSoTheyCanTryAgain() {
        openIncidentList();
        send("3");
        send("No ballot papers by 10am");
        db.failIncident = true;
        String reply = send("1");
        assertTrue(reply.startsWith("CON Not saved. Try again."));
        assertTrue(reply.contains("No ballot papers by 10am"));
        assertTrue(db.incidents.isEmpty());
        db.failIncident = false;
        assertTrue(send("1").contains("Ref: CBM-INC1001"));
        assertEquals(1, db.incidents.size());
    }

    @Test void ifTheSupervisorLookupFailsAtSubmitNothingIsSaved() {
        openIncidentList();
        send("1");
        send("Thugs at the unit");
        db.fail = true;
        assertTrue(send("1").startsWith("CON Not saved. Try again."));
        assertTrue(db.incidents.isEmpty());
    }

    @Test void accessWithdrawnBeforeSubmitStopsTheReport() {
        openIncidentList();
        send("1");
        send("Soldiers at the unit");
        db.rows.clear();
        db.seed(CbmElectionFlow.STATUS_REJECTED);
        String reply = send("1");
        assertTrue(reply.startsWith("END Your access is no longer authorized."));
        assertTrue(db.incidents.isEmpty());
        assertTrue(store.isEmpty());
    }

    @Test void lostIncidentStateReturnsToTheElectionMenu() {
        openIncidentList();
        send("1");
        send("Thugs at the unit");
        store.remove("cbmEsInText");
        assertTrue(send("1").contains("ELECTION RESULT COLLECTION"));
        assertTrue(db.incidents.isEmpty());
    }

    @Test void incidentScreensStayShort() {
        List<String> screens = new ArrayList<>();
        screens.add(openIncidentList());
        screens.add(send("9"));                       // invalid choice notice
        screens.add(send("6"));                       // the description prompt
        screens.add(send("abc"));                     // its notice
        screens.add(send("x".repeat(120)));           // the longest confirm screen
        screens.add(send("7"));                       // invalid choice on confirm
        db.failIncident = true;
        screens.add(send("1"));                       // could not save
        db.failIncident = false;
        screens.add(send("1"));                       // done
        for (String screen : screens) {
            assertTrue(visibleLength(screen) <= 150, visibleLength(screen) + " chars: " + screen);
        }
    }

    @Test void incidentSessionKeysAreInTheDocumentedList() {
        Set<String> allowed = new HashSet<>(Arrays.asList(CbmElectionFlow.SESSION_KEYS));
        openIncidentList();
        send("1");
        send("Violence at the unit");
        assertTrue(store.containsKey("cbmEsInType"));
        assertTrue(store.containsKey("cbmEsInText"));
        for (String key : store.keySet()) assertTrue(allowed.contains(key), "undocumented session key: " + key);
        flow.clear(session);
        assertTrue(store.isEmpty());
    }

    @Test void everySessionKeyTheFlowUsesIsInTheDocumentedList() {
        Set<String> allowed = new HashSet<>(Arrays.asList(CbmElectionFlow.SESSION_KEYS));
        db.idKnown = false;
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "2");
        assertFalse(store.isEmpty());
        for (String key : store.keySet()) assertTrue(allowed.contains(key), "undocumented session key: " + key);
        assertFalse(store.containsKey("cbmEsA5"));   // the ward is not known yet
        send("190203004");                            // found on the list: the state, LGA and ward are filled in
        for (String key : store.keySet()) assertTrue(allowed.contains(key), "undocumented session key: " + key);
        assertTrue(store.containsKey("cbmEsA5"));
        assertTrue(store.containsKey("cbmEsPuMode"));
        assertTrue(store.containsKey("cbmEsPuName"));
        assertTrue(allowed.contains("cbmEsPuMode") && allowed.contains("cbmEsPuName"));
        flow.clear(session);
        assertTrue(store.isEmpty());
    }

    // ================= Authorized Access =================

    @Test void theAuthorizedAccessMenuOffersRegisterCheckAndBack() {
        flow.start(session);
        String reply = send("1");
        assertTrue(reply.startsWith("CON AUTHORIZED ACCESS REGISTRATION"));
        assertTrue(reply.contains("1. Register"));
        assertTrue(reply.contains("2. Check Authorization Status"));
        assertTrue(reply.contains("0. Back"));
        assertTrue(reply.endsWith("Access subject to appropriate electoral authorization."));
        assertTrue(visibleLength(reply) <= 140, visibleLength(reply) + " chars");
        assertTrue(visibleLength(send("9")) <= 150);
        assertTrue(send("9").startsWith("CON Invalid.\nAUTHORIZED ACCESS REGISTRATION"));
        assertTrue(send("x").startsWith("CON Invalid.\nAUTHORIZED ACCESS REGISTRATION"));
    }

    @Test void backFromTheAuthorizedAccessMenuReturnsToTheElectionMenu() {
        flow.start(session);
        assertTrue(send("1", "0").contains("ELECTION RESULT COLLECTION"));
        assertTrue(send("1", "3").contains("ELECTION RESULT COLLECTION"), "3 is the number the outline gives to Back");
    }

    @Test void checkAuthorizationStatusForSomeoneNotRegistered() {
        flow.start(session);
        String reply = send("1", "2");
        assertTrue(reply.contains("No registration found for this phone number."));
        assertTrue(reply.contains("Register"));
        assertTrue(send("0").startsWith("CON AUTHORIZED ACCESS REGISTRATION"));   // any key goes back to the access menu
    }

    @Test void checkAuthorizationStatusShowsThePendingAuthorizedAndRejectedStates() {
        db.seed(CbmElectionFlow.STATUS_PENDING);
        flow.start(session);
        String reply = send("1", "2");
        assertTrue(reply.contains("Ref: CBM-SV1001"));
        assertTrue(reply.contains("Status: Pending authorization"));
        assertTrue(reply.contains("CBM will confirm your access."));

        db.rows.clear();
        db.seed(CbmElectionFlow.STATUS_AUTHORISED);
        reply = send("0", "2");
        assertTrue(reply.contains("Status: Authorized"));
        assertFalse(reply.contains("Contact CBM"));

        db.rows.clear();
        db.seed(CbmElectionFlow.STATUS_REJECTED);
        reply = send("0", "2");
        assertTrue(reply.contains("Status: Not authorized"));
        assertTrue(reply.contains("Contact CBM."));
    }

    @Test void checkAuthorizationStatusWhenTheDatabaseIsDown() {
        db.fail = true;
        flow.start(session);
        assertTrue(send("1", "2").contains("Service unavailable. Please try again later."));
    }

    @Test void theBackKeyOfAOneScreenMessageIsTidiedAwayAfterUse() {
        db.seed(CbmElectionFlow.STATUS_AUTHORISED);
        flow.start(session);
        send("1", "2", "0");
        assertNull(store.get("cbmEsBack"));
    }

    // ================= Observations =================

    private String openObservationList() {
        db.seed(CbmElectionFlow.STATUS_AUTHORISED);
        flow.start(session);
        return send("2");
    }

    @Test void theObservationMenuListsTheSixObservations() {
        String reply = openObservationList();
        assertTrue(reply.startsWith("CON ELECTION DAY OBSERVATIONS"));
        assertTrue(reply.contains("1. Materials Arrival"));
        assertTrue(reply.contains("2. Officials Arrival"));
        assertTrue(reply.contains("3. Accreditation Start"));
        assertTrue(reply.contains("4. Voting Start"));
        assertTrue(reply.contains("5. Voting End"));
        assertTrue(reply.contains("6. Other"));
        assertTrue(reply.endsWith("0. Back"));
        assertFalse(reply.contains("7."));
        assertTrue(visibleLength(reply) <= 140, visibleLength(reply) + " chars");
    }

    @Test void aSupervisorReportsATimeAndGetsAReference() {
        openObservationList();
        String prompt = send("1");
        assertTrue(prompt.contains("Time of Arrival of Materials"));
        assertTrue(prompt.contains("24-hour"));
        String confirm = send("8:30am");
        assertTrue(confirm.startsWith("CON Confirm observation:"));
        assertTrue(confirm.contains("Arrival of Materials"));
        assertTrue(confirm.contains("08:30"));
        String done = send("1");
        assertTrue(done.startsWith("END Observation received."));
        assertTrue(done.contains("Ref: CBM-OBS1001"));
        assertTrue(done.contains("PU: 20/05/03/004"));
        assertEquals(1, db.observations.size());
        Observation saved = db.observations.get(0);
        assertEquals(ME, saved.phone());
        assertEquals("CBM-SV1001", saved.supervisorReference());
        assertEquals("Aminu Bello", saved.supervisorName());
        assertEquals("CONFIRMED", saved.memberCheck());
        assertEquals("Kano", saved.state());
        assertEquals("Dala", saved.lga());
        assertEquals("Gwale", saved.ward());
        assertEquals("20/05/03/004", saved.puCode());
        assertEquals("Arrival of Materials", saved.type());
        assertEquals("08:30", saved.value());
        assertNotNull(saved.createdAt());
        assertTrue(store.isEmpty(), "the session is cleared when the observation is finished");
    }

    @Test void everyTimeObservationAsksItsOwnQuestionAndIsSavedUnderItsFullName() {
        String[][] expected = {
            {"1", "Time of Arrival of Materials", "Arrival of Materials"},
            {"2", "Time of Arrival of Officials", "Arrival of Electoral Officials"},
            {"3", "Time Accreditation Started", "Commencement of Accreditation"},
            {"4", "Time Voting Started", "Commencement of Voting"},
            {"5", "Time Voting Ended", "Close of Voting"}};
        for (String[] e : expected) {
            store.clear();
            db.observations.clear();
            openObservationListAgain();
            assertTrue(send(e[0]).contains(e[1]), e[0]);
            send("1400", "1");
            assertEquals(e[2], db.observations.get(0).type(), e[0]);
            assertEquals("14:00", db.observations.get(0).value());
        }
    }

    private void openObservationListAgain() {
        if (db.rows.isEmpty()) db.seed(CbmElectionFlow.STATUS_AUTHORISED);
        flow.start(session);
        send("2");
    }

    @Test void otherObservationsTakeATextOfFiveToOneTwentyCharacters() {
        openObservationList();
        String prompt = send("6");
        assertTrue(prompt.contains("Describe the observation"));
        assertTrue(prompt.contains("5 to 120"));
        for (String bad : new String[] {"abcd", "12345", "x".repeat(121), "   "}) {
            assertTrue(send(bad).contains("Please enter 5 to 120 characters."), bad);
        }
        String confirm = send("Long   queue at  the unit");
        assertTrue(confirm.startsWith("CON Confirm observation:"));
        assertTrue(confirm.contains("Other Observations"));
        assertTrue(confirm.contains("Long queue at the unit"));
        assertTrue(send("1").startsWith("END Observation received."));
        assertEquals("Other Observations", db.observations.get(0).type());
        assertEquals("Long queue at the unit", db.observations.get(0).value());
    }

    @Test void timesAreAcceptedInTheFormsPeopleTypeThem() {
        assertEquals("08:30", CbmElectionFlow.cleanTime("0830"));
        assertEquals("08:30", CbmElectionFlow.cleanTime("830"));
        assertEquals("08:30", CbmElectionFlow.cleanTime("8:30"));
        assertEquals("08:30", CbmElectionFlow.cleanTime("8.30"));
        assertEquals("08:30", CbmElectionFlow.cleanTime("08:30"));
        assertEquals("08:30", CbmElectionFlow.cleanTime("8:30am"));
        assertEquals("08:30", CbmElectionFlow.cleanTime(" 8 : 30 AM "));
        assertEquals("20:30", CbmElectionFlow.cleanTime("8:30pm"));
        assertEquals("20:30", CbmElectionFlow.cleanTime("830pm"));
        assertEquals("08:00", CbmElectionFlow.cleanTime("8am"));
        assertEquals("13:00", CbmElectionFlow.cleanTime("1pm"));
        assertEquals("00:00", CbmElectionFlow.cleanTime("12am"));
        assertEquals("12:00", CbmElectionFlow.cleanTime("12pm"));
        assertEquals("00:15", CbmElectionFlow.cleanTime("12:15am"));
        assertEquals("12:30", CbmElectionFlow.cleanTime("1230"));
        assertEquals("00:00", CbmElectionFlow.cleanTime("0000"));
        assertEquals("23:59", CbmElectionFlow.cleanTime("23:59"));
    }

    @Test void timesThatCannotBeRightAreRefused() {
        for (String bad : new String[] {"8", "24:00", "2400", "2530", "08:60", "0860", "13pm", "0pm", "0am", "99", "abc",
                "", "   ", "8:3", "8:30:15", "8:30 later", "noon", "-8:30", "0830 and 0900"}) {
            assertNull(CbmElectionFlow.cleanTime(bad), "should be refused: '" + bad + "'");
        }
        assertNull(CbmElectionFlow.cleanTime(null));
    }

    @Test void aBadTimeIsRefusedWithAHintAndAsksAgain() {
        openObservationList();
        send("4");
        String reply = send("25:00");
        assertTrue(reply.startsWith("CON Enter a time like 0830 or 8:30am."));
        assertTrue(reply.contains("Time Voting Started"));
        assertEquals(0, db.observations.size());
        assertTrue(send("9am").startsWith("CON Confirm observation:"));
    }

    @Test void invalidObservationChoicesAreRefusedAndSevenIsBack() {
        openObservationList();
        for (String bad : new String[] {"8", "9", "abc", "", "10", "+1", "07"}) {
            assertTrue(send(bad).startsWith("CON Invalid.\nELECTION DAY OBSERVATIONS"), bad);
        }
        assertTrue(send("7").contains("ELECTION RESULT COLLECTION"), "7 is the number the outline gives to Back");
        send("2");
        assertTrue(send("0").contains("ELECTION RESULT COLLECTION"));
    }

    @Test void backStepsThroughTheObservationScreens() {
        openObservationList();
        send("5");
        assertTrue(send("0").startsWith("CON ELECTION DAY OBSERVATIONS"));        // question -> list
        send("5", "6:45pm");
        assertTrue(send("0").contains("Time Voting Ended"));                      // confirm -> question
        assertNull(store.get("cbmEsObVal"));
        send("1830");
        assertTrue(send("2").startsWith("CON ELECTION DAY OBSERVATIONS"));        // start again
        assertNull(store.get("cbmEsObType"));
        assertNull(store.get("cbmEsObVal"));
        assertTrue(db.observations.isEmpty());
    }

    @Test void anInvalidChoiceOnTheObservationConfirmScreenKeepsTheReport() {
        openObservationList();
        send("3", "7am");
        String reply = send("7");
        assertTrue(reply.startsWith("CON Invalid choice."));
        assertTrue(reply.contains("Commencement of Accreditation"));
        assertTrue(reply.contains("07:00"));
        assertTrue(db.observations.isEmpty());
    }

    @Test void ifTheObservationCannotBeSavedItIsKeptSoTheyCanTryAgain() {
        openObservationList();
        send("4", "0800");
        db.failObservation = true;
        String reply = send("1");
        assertTrue(reply.startsWith("CON Not saved. Try again."));
        assertTrue(reply.contains("08:00"));
        assertTrue(db.observations.isEmpty());
        db.failObservation = false;
        assertTrue(send("1").contains("Ref: CBM-OBS1001"));
        assertEquals(1, db.observations.size());
    }

    @Test void ifTheSupervisorLookupFailsAtSubmitNothingIsSavedForAnObservation() {
        openObservationList();
        send("4", "0800");
        db.fail = true;
        assertTrue(send("1").startsWith("CON Not saved. Try again."));
        assertTrue(db.observations.isEmpty());
    }

    @Test void accessWithdrawnBeforeSubmitStopsTheObservation() {
        openObservationList();
        send("2", "0715");
        db.rows.clear();
        db.seed(CbmElectionFlow.STATUS_REJECTED);
        assertTrue(send("1").startsWith("END Your access is no longer authorized."));
        assertTrue(db.observations.isEmpty());
        assertTrue(store.isEmpty());
    }

    @Test void lostObservationStateReturnsToTheElectionMenu() {
        openObservationList();
        send("4", "0800");
        store.remove("cbmEsObVal");
        assertTrue(send("1").contains("ELECTION RESULT COLLECTION"));
        assertTrue(db.observations.isEmpty());
        openObservationListAgain();
        send("4");
        store.remove("cbmEsObType");
        assertTrue(send("0800").contains("ELECTION RESULT COLLECTION"));
    }

    @Test void observationScreensStayShort() {
        List<String> screens = new ArrayList<>();
        screens.add(openObservationList());
        screens.add(send("9"));                       // invalid choice notice
        screens.add(send("2"));                       // the longest time question
        screens.add(send("25"));                      // its notice
        screens.add(send("12:45 am"));                // confirm
        screens.add(send("7"));                       // invalid choice on confirm
        db.failObservation = true;
        screens.add(send("1"));                       // could not save
        db.failObservation = false;
        screens.add(send("2", "6"));                  // start again, then Other Observations
        screens.add(send("abc"));                     // its notice
        screens.add(send("x".repeat(120)));           // the longest confirm screen
        screens.add(send("7"));
        db.offset = 9000;
        screens.add(send("1"));                       // done, with the longest reference
        for (String screen : screens) {
            assertTrue(visibleLength(screen) <= 160, visibleLength(screen) + " chars: " + screen);
        }
        for (int i = 0; i < screens.size() - 1; i++) {
            if (screens.get(i).startsWith("CON ELECTION DAY OBSERVATIONS")) {
                assertTrue(visibleLength(screens.get(i)) <= 140);
            }
        }
    }

    @Test void observationSessionKeysAreInTheDocumentedList() {
        Set<String> allowed = new HashSet<>(Arrays.asList(CbmElectionFlow.SESSION_KEYS));
        openObservationList();
        send("1", "0830");
        assertTrue(store.containsKey("cbmEsObType"));
        assertTrue(store.containsKey("cbmEsObVal"));
        for (String key : store.keySet()) assertTrue(allowed.contains(key), "undocumented session key: " + key);
        flow.clear(session);
        assertTrue(store.isEmpty());
    }

    // ================= Election Results =================

    @Test void theElectionResultsMenuListsTheSixElections() {
        flow.start(session);
        String reply = send("4");
        assertTrue(reply.startsWith("CON ELECTION RESULTS"));
        assertTrue(reply.contains("1. Presidential"));
        assertTrue(reply.contains("2. Senatorial"));
        assertTrue(reply.contains("3. House of Reps"));
        assertTrue(reply.contains("4. Governorship"));
        assertTrue(reply.contains("5. State Assembly"));
        assertTrue(reply.contains("6. Other Elections"));
        assertTrue(reply.endsWith("0. Back"));
        assertTrue(visibleLength(reply) <= 140, visibleLength(reply) + " chars");
        assertTrue(send("9").startsWith("CON Invalid.\nELECTION RESULTS"));
        assertTrue(send("0").contains("ELECTION RESULT COLLECTION"));
        send("4");
        assertTrue(send("7").contains("ELECTION RESULT COLLECTION"), "7 is the number the outline gives to Back");
    }

    @Test void withNothingPublishedTheUserIsPointedToTheInecPortal() {
        flow.start(session);
        send("4");
        String[] names = {"Presidential Election", "Senatorial Election", "House of Representatives",
            "Governorship Election", "State House of Assembly", "Other Elections"};
        for (int i = 0; i < names.length; i++) {
            String action = send(String.valueOf(i + 1));
            assertTrue(action.startsWith("CON " + names[i] + "\n1. Send my unit's result\n2. Published result"), action);
            String reply = send("2");
            assertTrue(reply.contains(names[i]), names[i]);
            assertTrue(reply.contains("inecelectionresults.ng"), names[i]);
            assertTrue(reply.contains("No result published here yet."), names[i]);
            assertTrue(reply.endsWith("0. Back"));
            assertFalse(reply.contains("6. Next"), "it fits on one screen");
            assertTrue(visibleLength(reply) <= 140, visibleLength(reply) + " chars");
            assertTrue(send("0").startsWith("CON ELECTION RESULTS"), "back returns to the results menu");
        }
        assertEquals(Arrays.asList("PRESIDENTIAL", "SENATORIAL", "HOUSE_OF_REPS", "GOVERNORSHIP", "STATE_ASSEMBLY",
            "OTHER"), db.resultsAsked);
    }

    @Test void aPublishedResultIsShownInPlaceOfThePortalNote() {
        db.published.put("GOVERNORSHIP", new PublishedResult("Kogi Governorship 2026", "Candidate A 100. Candidate B 90."));
        flow.start(session);
        send("4");
        String reply = send("4", "2");
        assertTrue(reply.startsWith("CON Kogi Governorship 2026\nCandidate A 100. Candidate B 90."));
        assertFalse(reply.contains("inecelectionresults.ng"));
        assertTrue(reply.endsWith("0. Back"));
        assertTrue(send("0", "1", "2").contains("inecelectionresults.ng"), "another election has nothing published");
    }

    @Test void aLongPublishedResultIsPagedWithNextAndPrev() {
        String details = "Candidate A 1,200,345 votes. Candidate B 1,100,222 votes. Candidate C 800,111 votes. "
            + "Candidate D 400,000 votes. Candidate E 300,000 votes. Declared winner: Candidate A. Declared by the "
            + "returning officer at the collation centre.";
        db.published.put("PRESIDENTIAL", new PublishedResult("Presidential 2027", details));
        flow.start(session);
        send("4");
        String first = send("1", "2");
        assertTrue(first.contains("(1/"), first);
        assertTrue(first.contains("6. Next"));
        assertFalse(first.contains("7. Prev"));
        String second = send("6");
        assertTrue(second.contains("(2/"));
        assertTrue(second.contains("7. Prev"));
        assertEquals(first, send("7"), "Prev returns to the first page");
        String invalid = send("5");
        assertTrue(invalid.startsWith("CON Invalid.\nPresidential 2027"));
        assertFalse(send("7").contains("7. Prev"), "Prev on the first page does nothing but say invalid");
        String page = send("6");
        for (int i = 0; i < 10 && page.contains("6. Next"); i++) {
            assertTrue(visibleLength(page) <= 150, visibleLength(page) + " chars: " + page);
            page = send("6");
        }
        assertFalse(page.contains("6. Next"), "the last page has no Next");
        assertTrue(page.contains("collation centre."), page);
        assertTrue(send("6").startsWith("CON Invalid."), "there is no next page after the last one");
        assertTrue(send("0").startsWith("CON ELECTION RESULTS"));
    }

    @Test void aPublishedResultWithNoTitleIsNotShown() {
        db.published.put("SENATORIAL", new PublishedResult("   ", "Some text"));
        flow.start(session);
        send("4");
        assertTrue(send("2", "2").contains("inecelectionresults.ng"));
    }

    @Test void aResultWithNoDetailsShowsJustTheTitleAndMessyTextIsTidied() {
        db.published.put("OTHER", new PublishedResult("Bye-election   Result", null));
        db.published.put("PRESIDENTIAL", new PublishedResult("Result\n\tA", "A   won\nthe unit"));
        flow.start(session);
        send("4");
        assertTrue(send("6", "2").startsWith("CON Bye-election Result\n0. Back"));
        send("0");
        assertTrue(send("1", "2").startsWith("CON Result A\nA won the unit"));
    }

    @Test void ifTheResultCannotBeReadTheUserIsPointedToTheInecPortal() {
        db.failResult = true;
        flow.start(session);
        send("4");
        String reply = send("1", "2");
        assertTrue(reply.contains("inecelectionresults.ng"));
        assertTrue(reply.contains("Presidential Election"));
    }

    @Test void withNoStoreAtAllTheResultsMenuStillWorks() {
        flow = new CbmElectionFlow(() -> null);
        flow.start(session);
        send("4");
        assertTrue(send("3", "2").contains("inecelectionresults.ng"));
    }

    @Test void anyoneCanReadResultsEvenWithoutRegistering() {
        flow.start(session);
        assertTrue(send("4").startsWith("CON ELECTION RESULTS"));
        assertEquals(0, db.rows.size());
    }

    @Test void lostResultTextStateReturnsToTheElectionMenu() {
        flow.start(session);
        send("4", "1", "2");
        store.remove("cbmEsTxSrc");
        assertTrue(send("6").contains("ELECTION RESULT COLLECTION"));
    }

    // ================= Reporting Guidelines =================

    @Test void theGuidelinesMenuListsTheSixTopics() {
        flow.start(session);
        String reply = send("6");
        assertTrue(reply.startsWith("CON GUIDELINES"));
        assertTrue(reply.contains("1. Procedures"));
        assertTrue(reply.contains("2. Accreditation/Voting"));
        assertTrue(reply.contains("3. Counting/Collation"));
        assertTrue(reply.contains("4. Incident Reporting"));
        assertTrue(reply.contains("5. Result Verification"));
        assertTrue(reply.contains("6. INEC Contacts"));
        assertTrue(reply.endsWith("0. Back"));
        assertTrue(visibleLength(reply) <= 140, visibleLength(reply) + " chars");
        assertTrue(send("9").startsWith("CON Invalid.\nGUIDELINES"));
        assertTrue(send("0").contains("ELECTION RESULT COLLECTION"));
        send("6");
        assertTrue(send("7").contains("ELECTION RESULT COLLECTION"), "7 is the number the outline gives to Back");
    }

    @Test void everyGuidelineOpensItsOwnTextAndEveryPageFits() {
        String[] heads = {"Electoral Procedures", "Accreditation & Voting", "Counting & Collation", "Incident Reporting",
            "Official Result Verification", "INEC Contact Information"};
        flow.start(session);
        send("6");
        for (int i = 0; i < heads.length; i++) {
            String page = send(String.valueOf(i + 1));
            assertTrue(page.startsWith("CON " + heads[i]), heads[i] + " -> " + page);
            int pages = 1;
            while (true) {
                assertTrue(visibleLength(page) <= 140, visibleLength(page) + " chars: " + page);
                assertTrue(page.endsWith("0. Back"));
                if (!page.contains("6. Next")) break;
                page = send("6");
                pages++;
                assertTrue(pages <= 2, "more than two pages for " + heads[i]);
            }
            assertTrue(send("0").startsWith("CON GUIDELINES"), "back returns to the guidelines menu");
        }
    }

    @Test void theInecContactsAreTheVerifiedOnes() {
        flow.start(session);
        send("6");
        String text = readAllPages(send("6"));
        assertTrue(text.contains("0700-CALL-INEC"), text);
        assertTrue(text.contains("0700-2255-4632"));
        assertTrue(text.contains("inecnigeria.org"));
        assertTrue(text.contains("iccc@inec.gov.ng"));
    }

    @Test void theIncidentGuidelineTellsPeopleToAlertTheAuthoritiesFirst() {
        flow.start(session);
        send("6");
        String text = readAllPages(send("4"));
        assertTrue(text.contains("alert the authorities"), text);
        assertTrue(text.contains("112"));
    }

    /** Presses Next until the last page and joins the text of every page, without the page numbers and the keys. */
    private String readAllPages(String firstPage) {
        StringBuilder text = new StringBuilder();
        String page = firstPage;
        for (int i = 0; i < 10; i++) {
            text.append(' ').append(pageText(page));
            if (!page.contains("6. Next")) break;
            page = send("6");
        }
        return text.toString().trim().replaceAll("\\s+", " ");
    }

    private static String pageText(String page) {
        return page.substring(4).replaceAll("\\(\\d+/\\d+\\)", "").replace("6. Next", "").replace("7. Prev", "")
            .replace("0. Back", "");
    }

    @Test void guidelinePagingIgnoresKeysThatDoNothing() {
        flow.start(session);
        send("6", "1");
        assertTrue(send("7").startsWith("CON Invalid."), "no previous page on the first page");
        assertTrue(send("abc").startsWith("CON Invalid."));
        assertTrue(send("5").startsWith("CON Invalid."));
        assertTrue(send("6").contains("(2/"));
    }

    @Test void guidelinesNeedNeitherRegistrationNorTheDatabase() {
        db.fail = true;
        flow.start(session);
        assertTrue(send("6").startsWith("CON GUIDELINES"));
        assertTrue(send("1").startsWith("CON Electoral Procedures"));
    }

    // ================= Check Status =================

    @Test void theStatusPromptAsksForAReferenceNumber() {
        flow.start(session);
        String reply = send("5");
        assertTrue(reply.startsWith("CON CHECK SUBMISSION STATUS"));
        assertTrue(reply.contains("Enter your reference number"));
        assertTrue(reply.endsWith("0. Back"));
        assertTrue(visibleLength(reply) <= 140, visibleLength(reply) + " chars");
        assertTrue(send("0").contains("ELECTION RESULT COLLECTION"));
    }

    @Test void referencesThatCannotBeRightAreRefusedWithoutAskingTheDatabase() {
        flow.start(session);
        send("5");
        for (String bad : new String[] {"abc", "1001", "CBM-XX1001", "CBM-INC12", "CBM-INC", "CBM-INC1001; DROP TABLE",
                "CBM-INC10010010010", "INC1001", "CBM_INC1001", "", "CBM-SV 10 01 x"}) {
            String reply = send(bad);
            assertTrue(reply.startsWith("CON Invalid reference.\nCHECK SUBMISSION STATUS"), bad + " -> " + reply);
        }
        assertTrue(db.lookedUp.isEmpty());
    }

    @Test void anIncidentReferenceShowsItsStatus() {
        db.submissions.add(new Submission(CbmElectionFlow.KIND_INCIDENT, "CBM-INC1001", "NEW",
            LocalDateTime.of(2027, 2, 20, 11, 5)));
        flow.start(session);
        send("5");
        String reply = send("cbm-inc1001");
        assertTrue(reply.contains("Ref: CBM-INC1001"));
        assertTrue(reply.contains("Type: Incident report"));
        assertTrue(reply.contains("Status: Received"));
        assertTrue(reply.contains("Sent: 20 Feb 2027"));
        assertEquals(Arrays.asList(ME + "|CBM-INC1001"), db.lookedUp, "asked with this phone and the capitals form");
        assertTrue(send("0").contains("ELECTION RESULT COLLECTION"));
    }

    @Test void referencesAreFoundWhateverTheSpacingAndCase() {
        db.submissions.add(new Submission(CbmElectionFlow.KIND_INCIDENT, "CBM-INC1001", "NEW", null));
        flow.start(session);
        send("5");
        assertTrue(send(" Cbm-Inc 1001 ").contains("Ref: CBM-INC1001"));
        send("0");
        send("5");
        String noDate = send("CBM-INC1001");
        assertFalse(noDate.contains("Sent:"));
    }

    @Test void anObservationReferenceShowsItsStatus() {
        db.submissions.add(new Submission(CbmElectionFlow.KIND_OBSERVATION, "CBM-OBS1001", "NEW", null));
        db.submissions.add(new Submission(CbmElectionFlow.KIND_OBSERVATION, "CBM-OBS1002", "REVIEWED", null));
        flow.start(session);
        send("5");
        String one = send("CBM-OBS1001");
        assertTrue(one.contains("Type: Observation"));
        assertTrue(one.contains("Status: Received"));
        send("0");
        send("5");
        assertTrue(send("CBM-OBS1002").contains("Status: Reviewed by CBM"));
    }

    @Test void aRegistrationReferenceShowsTheAccessStatus() {
        db.submissions.add(new Submission(CbmElectionFlow.KIND_REGISTRATION, "CBM-SV1001",
            CbmElectionFlow.STATUS_PENDING, null));
        db.submissions.add(new Submission(CbmElectionFlow.KIND_REGISTRATION, "CBM-SV1002",
            CbmElectionFlow.STATUS_AUTHORISED, null));
        db.submissions.add(new Submission(CbmElectionFlow.KIND_REGISTRATION, "CBM-SV1003",
            CbmElectionFlow.STATUS_REJECTED, null));
        flow.start(session);
        send("5");
        String pending = send("CBM-SV1001");
        assertTrue(pending.contains("Type: Access registration"));
        assertTrue(pending.contains("Status: Pending authorization"));
        send("0");
        send("5");
        assertTrue(send("CBM-SV1002").contains("Status: Authorized"));
        send("0");
        send("5");
        assertTrue(send("CBM-SV1003").contains("Status: Not authorized"));
    }

    @Test void aReferenceThatIsNotFoundSaysSoAndReturnsToThePrompt() {
        flow.start(session);
        send("5");
        String reply = send("CBM-INC1009");
        assertTrue(reply.contains("No submission CBM-INC1009"));
        assertTrue(reply.contains("was found for this phone number."));
        assertTrue(send("0").startsWith("CON CHECK SUBMISSION STATUS"), "any key returns to the prompt");
    }

    @Test void ifTheStatusLookupFailsTheUserIsToldTryAgainLater() {
        db.failSubmission = true;
        flow.start(session);
        send("5");
        assertTrue(send("CBM-INC1001").contains("Service unavailable. Please try again later."));
        flow = new CbmElectionFlow(() -> null);
        store.clear();
        flow.start(session);
        send("5");
        assertTrue(send("CBM-INC1001").contains("Service unavailable."));
    }

    @Test void statusScreensStayShort() {
        db.offset = 9000;
        db.submissions.add(new Submission(CbmElectionFlow.KIND_REGISTRATION, "CBM-SV123456789",
            CbmElectionFlow.STATUS_AUTHORISED, LocalDateTime.of(2027, 12, 28, 23, 59)));
        List<String> screens = new ArrayList<>();
        screens.add(flow.start(session));
        screens.add(send("5"));
        screens.add(send("abc"));
        screens.add(send("CBM-SV123456789"));
        screens.add(send("0"));
        screens.add(send("CBM-INC1009"));
        for (String screen : screens) {
            assertTrue(visibleLength(screen) <= 150, visibleLength(screen) + " chars: " + screen);
        }
    }

    // ================= Election Results: sending a polling unit result =================

    /** Figures that add up: registered 1200, accredited 800, cast 790, valid 780, rejected 10, APC 400, ADC 200, NDC 150, other 30. */
    private static final String[] GOOD = {"1200", "800", "790", "780", "10", "400", "200", "150", "30"};
    private static final String[] FIGURE_LABELS = {"Total registered voters", "Total accredited voters",
        "Total votes cast", "Total valid votes", "Total rejected votes", "APC votes", "ADC votes", "NDC votes",
        "Other parties' votes"};
    private static final String START_SCREEN =
        "CON Presidential result\nPU: 20/05/03/004\n\n1. Enter the figures\n2. Poll was cancelled\n0. Back";
    private static final String CONFIRM_SCREEN = "CON Confirm Presidential\nReg 1200 Acc 800 Cast 790\n"
        + "Valid 780 Rej 10\nAPC 400 ADC 200 NDC 150 Other 30\n\n1. Send\n2. Start again\n0. Back";
    private static final String SENT_MESSAGE = "END Submission received.\nRef: CBM-RES1001\n\n"
        + "Dial *7447#, then Check Status, to confirm it and verify what you sent.";

    /** An authorized supervisor opens "Send my unit's result" for the nth election; returns the start screen. */
    private String startSending(int election) {
        db.seed(CbmElectionFlow.STATUS_AUTHORISED);
        flow.start(session);
        return send("4", String.valueOf(election), "1");
    }

    /** Presses "Enter the figures" and types the figures; returns the reply to the last one. */
    private String typeFigures(String... figures) {
        send("1");
        return send(figures);
    }

    @Test void anElectionOffersToSendTheUnitsResultOrShowThePublishedOne() {
        flow.start(session);
        String reply = send("4", "3");
        assertEquals("CON House of Representatives\n1. Send my unit's result\n2. Published result\n0. Back", reply);
        assertTrue(visibleLength(reply) <= 140);
        assertTrue(send("9").startsWith("CON Invalid.\nHouse of Representatives\n1. Send"));
        assertTrue(send("0").startsWith("CON ELECTION RESULTS"));
    }

    @Test void sendingAResultIsForRegisteredSupervisorsOnly() {
        flow.start(session);
        assertEquals("CON Sending results is for authorized supervisors.\nRegister first under Authorized Access.\n\n0. Back",
            send("4", "1", "1"));
        assertTrue(send("0").contains("ELECTION RESULT COLLECTION"));
    }

    @Test void aPendingOrRejectedSupervisorCannotSendAResult() {
        db.seed(CbmElectionFlow.STATUS_PENDING);
        flow.start(session);
        String pending = send("4", "1", "1");
        assertTrue(pending.contains("Your access is pending authorization.\nRef: CBM-SV1001"), pending);
        db.rows.clear();
        db.seed(CbmElectionFlow.STATUS_REJECTED);
        flow.start(session);
        String rejected = send("4", "1", "1");
        assertTrue(rejected.contains("Your access was not authorized. Contact CBM."), rejected);
        assertTrue(db.sentResults.isEmpty());
    }

    @Test void sendingAResultSaysSoWhenTheServiceIsDown() {
        db.seed(CbmElectionFlow.STATUS_AUTHORISED);
        flow.start(session);
        db.fail = true;
        assertEquals("CON Service unavailable. Please try again later.\n\n0. Back", send("4", "1", "1"));
        db.fail = false;
        db.failResultCheck = true;
        flow.start(session);
        assertEquals("CON Service unavailable. Please try again later.\n\n0. Back", send("4", "1", "1"));
        flow = new CbmElectionFlow(() -> null);
        flow.start(session);
        assertEquals("CON Service unavailable. Please try again later.\n\n0. Back", send("4", "1", "1"));
    }

    @Test void theStartScreenNamesTheElectionAndTheSupervisorsUnit() {
        String reply = startSending(1);
        assertEquals(START_SCREEN, reply);
        assertTrue(visibleLength(reply) <= 140);
        flow.start(session);
        assertTrue(send("4", "5", "1").startsWith("CON State Assembly result\nPU: 20/05/03/004"));
        assertTrue(send("9").startsWith("CON Invalid.\nState Assembly result"));
    }

    @Test void eachFigureIsAskedInTurnAndTheLastOneLeadsToTheConfirmScreen() {
        startSending(1);
        String reply = send("1");
        for (int i = 0; i < GOOD.length; i++) {
            String hint = i == 8 ? "All other parties together.\nEnter the number (00 if none):"
                : "Enter the number (00 if none):";
            assertEquals("CON " + FIGURE_LABELS[i] + " (" + (i + 1) + "/9)\n" + hint + "\n\n0. Back", reply);
            assertTrue(visibleLength(reply) <= 140, visibleLength(reply) + " chars");
            reply = send(GOOD[i]);
        }
        assertEquals(CONFIRM_SCREEN, reply);
        assertTrue(visibleLength(reply) <= 140, visibleLength(reply) + " chars");
    }

    @Test void aResultThatAddsUpIsSavedForTheSupervisorsOwnUnit() {
        startSending(1);
        typeFigures(GOOD);
        assertEquals(SENT_MESSAGE, send("1"));
        assertEquals(1, db.sentResults.size());
        ResultSubmission r = db.sentResults.get(0);
        assertEquals(ME, r.phone());
        assertEquals("CBM-SV1001", r.supervisorReference());
        assertEquals("Aminu Bello", r.supervisorName());
        assertEquals("CONFIRMED", r.memberCheck());
        assertEquals("Kano", r.state());
        assertEquals("Dala", r.lga());
        assertEquals("Gwale", r.ward());
        assertEquals("20/05/03/004", r.puCode());
        assertEquals("PRESIDENTIAL", r.electionType());
        assertFalse(r.cancelled());
        assertEquals(Integer.valueOf(1200), r.registered());
        assertEquals(Integer.valueOf(800), r.accredited());
        assertEquals(Integer.valueOf(790), r.votesCast());
        assertEquals(Integer.valueOf(780), r.validVotes());
        assertEquals(Integer.valueOf(10), r.rejectedVotes());
        assertEquals(Arrays.asList("APC", "ADC", "NDC"), new ArrayList<>(r.partyVotes().keySet()));
        assertEquals(Arrays.asList(400, 200, 150), new ArrayList<>(r.partyVotes().values()));
        assertEquals(Integer.valueOf(30), r.otherVotes());
        assertNull(r.flags());
        assertNotNull(r.createdAt());
        assertTrue(store.isEmpty(), "everything is forgotten when the result is sent");
        assertTrue(visibleLength(SENT_MESSAGE) <= 140);
    }

    @Test void theSixElectionsEachGetTheirOwnResult() {
        db.seed(CbmElectionFlow.STATUS_AUTHORISED);
        String[] codes = {"PRESIDENTIAL", "SENATORIAL", "HOUSE_OF_REPS", "GOVERNORSHIP", "STATE_ASSEMBLY", "OTHER"};
        for (int i = 0; i < codes.length; i++) {
            flow.start(session);
            send("4", String.valueOf(i + 1), "1", "1");
            send(GOOD);
            String end = send("1");
            assertTrue(end.startsWith("END Submission received.\nRef: CBM-RES" + (1001 + i)), end);
            assertEquals(codes[i], db.sentResults.get(i).electionType());
        }
        assertEquals(6, db.sentResults.size());
    }

    @Test void thePartiesComeFromTheBackendInTheirOrderAndAtMostFourAreAskedOneByOne() {
        db.parties.add(new Party("pdp", "Peoples Democratic Party"));
        db.parties.add(new Party(" LP ", "Labour Party"));
        db.parties.add(new Party("PDP", "listed twice"));
        db.parties.add(new Party("not a code!", "not a short code"));
        db.parties.add(new Party(null, "no code"));
        db.parties.add(new Party("", "empty code"));
        db.parties.add(null);
        db.parties.add(new Party("yPp", "Y"));
        db.parties.add(new Party("APGA", "A"));
        db.parties.add(new Party("SDP", "a fifth party is part of the others"));
        startSending(1);
        String first = send("1");
        assertTrue(first.startsWith("CON Total registered voters (1/10)"), first);
        String confirm = send("1200", "800", "790", "780", "10", "300", "250", "150", "50", "30");
        assertEquals("CON Confirm Presidential\nReg 1200 Acc 800 Cast 790\nValid 780 Rej 10\n"
            + "PDP 300 LP 250 YPP 150 APGA 50 Other 30\n\n1. Send\n2. Start again\n0. Back", confirm);
        send("1");
        assertEquals(Arrays.asList("PDP", "LP", "YPP", "APGA"), new ArrayList<>(db.sentResults.get(0).partyVotes().keySet()));
        assertEquals(Arrays.asList("PRESIDENTIAL"), db.partiesAsked);
    }

    @Test void theDefaultPartiesAreUsedWhenNoneAreSetUpOrTheyCannotBeRead() {
        startSending(1);
        assertTrue(send("1", "1200", "800", "790", "780", "10").contains("APC votes (6/9)"));
        db.failParties = true;
        flow.start(session);
        send("4", "1", "1");
        String reply = send("1", "1200", "800", "790", "780", "10", "400");
        assertTrue(reply.contains("ADC votes (7/9)"), reply);
        db.failParties = false;
        db.parties.add(new Party("???", "unusable"));
        flow.start(session);
        send("4", "1", "1");
        assertTrue(send("1", "1200", "800", "790", "780", "10").contains("APC votes (6/9)"));
    }

    @Test void thePartiesAreFixedWhenSendingStartsEvenIfTheBackendChangesLater() {
        startSending(1);
        send("1", "1200", "800", "790", "780", "10");
        db.parties.add(new Party("LP", "Labour Party"));
        assertTrue(send("400").contains("ADC votes (7/9)"));
        assertTrue(send("200").contains("NDC votes (8/9)"));
        assertEquals(Arrays.asList("PRESIDENTIAL"), db.partiesAsked);
    }

    @Test void figuresAreDigitsOnlyAndNoneIsTypedAsDoubleZero() {
        startSending(1);
        send("1");
        for (String bad : new String[] {"abc", "12a", "123456", "-5", "1,200", "1 2", "", "  ", "12.5"}) {
            String reply = send(bad);
            assertTrue(reply.startsWith("CON Digits only, up to 5. Use 00 for none.\nTotal registered voters (1/9)"),
                bad + " -> " + reply);
            assertTrue(visibleLength(reply) <= 170, visibleLength(reply) + " chars");
        }
        assertTrue(send("00").startsWith("CON Total accredited voters (2/9)"), "00 is a figure of none");
        assertTrue(send("0").startsWith("CON Total registered voters (1/9)"), "a single 0 is Back");
        assertTrue(send("99999").startsWith("CON Total accredited voters (2/9)"), "five digits are allowed");
        assertTrue(send("00000").startsWith("CON Total votes cast (3/9)"));
    }

    @Test void zeroGoesBackOneFigureAtATimeAndForgetsThatFigure() {
        startSending(1);
        send("1", "1200", "800");
        assertTrue(send("0").startsWith("CON Total accredited voters (2/9)"));
        assertTrue(send("0").startsWith("CON Total registered voters (1/9)"));
        assertEquals(START_SCREEN, send("0"));
        assertTrue(send("0").startsWith("CON Presidential Election\n1. Send"));
        send("1", "1", "1000", "900");
        assertEquals("1000,900", store.get("cbmEsRsA"), "only the new figures are kept");
    }

    @Test void aFigureThatCannotBeMoreThanTheOneBeforeItIsRefused() {
        startSending(1);
        send("1", "1200");
        assertTrue(send("1201").startsWith("CON More than registered (1200).\nTotal accredited voters (2/9)"));
        assertTrue(send("1200").startsWith("CON Total votes cast (3/9)"), "equal is allowed");
        assertTrue(send("1201").startsWith("CON More than accredited (1200).\nTotal votes cast (3/9)"));
        assertTrue(send("1200").startsWith("CON Total valid votes (4/9)"));
        assertTrue(send("1201").startsWith("CON More than votes cast (1200).\nTotal valid votes (4/9)"));
        assertTrue(send("1200").startsWith("CON Total rejected votes (5/9)"));
        assertEquals("1200,1200,1200,1200", store.get("cbmEsRsA"));
    }

    @Test void figuresThatDoNotAddUpAreShownAndCanBeSentFlagged() {
        startSending(1);
        String problems = typeFigures("1200", "800", "790", "780", "20", "400", "200", "150", "30");
        assertEquals("CON Figures don't add up:\nValid + rejected = 800, cast = 790\n\n1. Continue anyway\n2. Start again\n0. Back",
            problems);
        String confirm = send("1");
        assertTrue(confirm.startsWith("CON Confirm Presidential\nReg 1200 Acc 800 Cast 790\nValid 780 Rej 20\n"), confirm);
        String end = send("1");
        assertTrue(end.startsWith("END Submission received.\nRef: CBM-RES1001"), end);
        assertEquals(CbmElectionFlow.FLAG_COUNT, db.sentResults.get(0).flags());
        assertEquals(CbmElectionFlow.RESULT_FLAGGED, db.submissions.get(0).status());
    }

    @Test void partyVotesThatDoNotAddUpToTheValidVotesAreFlagged() {
        startSending(1);
        String problems = typeFigures("1200", "800", "790", "780", "10", "400", "200", "150", "40");
        assertEquals("CON Figures don't add up:\nParties + other = 790, valid = 780\n\n1. Continue anyway\n2. Start again\n0. Back",
            problems);
        send("1", "1");
        assertEquals(CbmElectionFlow.FLAG_PARTIES, db.sentResults.get(0).flags());
    }

    @Test void bothProblemsAreShownAndBothFlagsAreSaved() {
        startSending(1);
        String problems = typeFigures("1200", "800", "790", "780", "20", "400", "200", "150", "40");
        assertEquals("CON Figures don't add up:\nValid + rejected = 800, cast = 790\nParties + other = 790, valid = 780\n\n"
            + "1. Continue anyway\n2. Start again\n0. Back", problems);
        assertTrue(visibleLength(problems) <= 140, visibleLength(problems) + " chars");
        send("1", "1");
        assertEquals("VALID+REJECTED!=CAST;PARTIES!=VALID", db.sentResults.get(0).flags());
    }

    @Test void figuresShortOfTheVotesCastAreFlaggedToo() {
        startSending(1);
        String problems = typeFigures("1200", "800", "790", "780", "5", "400", "200", "150", "30");
        assertEquals("CON Figures don't add up:\nValid + rejected = 785, cast = 790\n\n1. Continue anyway\n2. Start again\n0. Back",
            problems);
    }

    @Test void partyVotesShortOfTheValidVotesAreFlaggedToo() {
        startSending(1);
        String problems = typeFigures("1200", "800", "790", "780", "10", "400", "200", "150", "20");
        assertEquals("CON Figures don't add up:\nParties + other = 770, valid = 780\n\n1. Continue anyway\n2. Start again\n0. Back",
            problems);
    }

    @Test void aHalfFinishedResultLeftInTheSessionNeverCarriesIntoANewOne() {
        startSending(1);
        send("1", "1200", "800");
        store.put("cbmElection", "res_action");   // as if the user had wandered off and come back to the election screen
        send("1");
        assertTrue(send("1").startsWith("CON Total registered voters (1/9)"));
        assertNull(store.get("cbmEsRsA"));
    }

    @Test void theProblemScreenCanStartAgainGoBackOrBeAnsweredWrongly() {
        startSending(1);
        typeFigures("1200", "800", "790", "780", "20", "400", "200", "150", "30");
        assertTrue(send("5").startsWith("CON Invalid choice.\nFigures don't add up:"));
        assertTrue(send("0").startsWith("CON Other parties' votes (9/9)"), "back to the last figure");
        assertEquals("1200,800,790,780,20,400,200,150", store.get("cbmEsRsA"));
        assertTrue(send("30").startsWith("CON Figures don't add up:"));
        assertEquals(START_SCREEN, send("2"));
        assertNull(store.get("cbmEsRsA"), "the figures are forgotten");
        assertTrue(db.sentResults.isEmpty());
    }

    @Test void theConfirmScreenGoesBackToTheProblemsOrTheLastFigure() {
        startSending(1);
        typeFigures("1200", "800", "790", "780", "20", "400", "200", "150", "30");
        send("1");
        assertTrue(send("0").startsWith("CON Figures don't add up:"), "figures that do not add up go back to the problems");
        send("0");
        send("30");
        send("0");
        send("1200");
        // a clean set of figures goes back to the last question
        flow.start(session);
        send("4", "1", "1");
        assertEquals(CONFIRM_SCREEN, typeFigures(GOOD));
        assertTrue(send("0").startsWith("CON Other parties' votes (9/9)"));
        assertEquals(CONFIRM_SCREEN, send("30"));
        assertTrue(send("7").startsWith("CON Invalid choice.\nReg 1200 Acc 800 Cast 790"));
        assertEquals(START_SCREEN, send("2"));
    }

    @Test void aCancelledPollIsSavedWithNoFiguresAndItsOwnMarker() {
        startSending(1);
        String confirm = send("2");
        assertEquals("CON Presidential: poll CANCELLED.\nNo figures will be sent.\n\n1. Send\n2. Start again\n0. Back", confirm);
        assertEquals(SENT_MESSAGE, send("1"));
        ResultSubmission r = db.sentResults.get(0);
        assertTrue(r.cancelled());
        assertEquals("PRESIDENTIAL", r.electionType());
        assertEquals("20/05/03/004", r.puCode());
        assertNull(r.registered());
        assertNull(r.accredited());
        assertNull(r.votesCast());
        assertNull(r.validVotes());
        assertNull(r.rejectedVotes());
        assertNull(r.partyVotes());
        assertNull(r.otherVotes());
        assertNull(r.flags());
        assertEquals(CbmElectionFlow.RESULT_NEW, db.submissions.get(0).status());
    }

    @Test void theCancelledPollScreenGoesBackOrStartsAgain() {
        startSending(1);
        send("2");
        assertEquals(START_SCREEN, send("0"));
        send("2");
        assertEquals(START_SCREEN, send("2"));
        send("2");
        assertTrue(send("5").startsWith("CON Invalid choice.\nPresidential: poll CANCELLED."));
        assertTrue(db.sentResults.isEmpty());
    }

    @Test void aSecondResultForTheSameElectionIsNotTaken() {
        startSending(1);
        typeFigures(GOOD);
        send("1");
        flow.start(session);
        String again = send("4", "1", "1");
        assertEquals("CON You already sent the Presidential result.\nRef: CBM-RES1001\nStatus: Received\n\n"
            + "To change it, contact CBM.\n\n0. Back", again);
        assertEquals(1, db.sentResults.size());
        send("0");
        assertTrue(send("4", "2", "1").startsWith("CON Senatorial result\nPU: 20/05/03/004"), "another election is fine");
    }

    @Test void aFlaggedResultSaysItIsBeingChecked() {
        startSending(1);
        typeFigures("1200", "800", "790", "780", "20", "400", "200", "150", "30");
        send("1", "1");
        flow.start(session);
        assertTrue(send("4", "1", "1").contains("Status: Received, being checked"));
    }

    @Test void aResultSentFromAnotherSessionInTheMeantimeIsNotSavedTwice() {
        startSending(1);
        typeFigures(GOOD);
        db.sentResults.add(new ResultSubmission(ME, "CBM-SV1001", "Aminu Bello", "CONFIRMED", "Kano", "Dala", "Gwale",
            "20/05/03/004", "PRESIDENTIAL", true, null, null, null, null, null, null, null, null, LocalDateTime.now()));
        String end = send("1");
        assertEquals("END You already sent the Presidential result.\nRef: CBM-RES1001", end);
        assertEquals(1, db.sentResults.size());
        assertTrue(store.isEmpty());
    }

    @Test void aResultThatCannotBeSavedStaysOnTheConfirmScreenToTryAgain() {
        startSending(1);
        typeFigures(GOOD);
        db.failSendResult = true;
        String reply = send("1");
        assertTrue(reply.startsWith("CON Not saved. Try again.\nReg 1200 Acc 800 Cast 790"), reply);
        assertTrue(visibleLength(reply) <= 170, visibleLength(reply) + " chars");
        db.failSendResult = false;
        assertEquals(SENT_MESSAGE, send("1"));
        assertEquals(1, db.sentResults.size());
    }

    @Test void aResultIsNotSavedWhenTheSupervisorCannotBeLookedUpOrTheCheckFails() {
        startSending(1);
        typeFigures(GOOD);
        db.fail = true;
        assertTrue(send("1").startsWith("CON Not saved. Try again."));
        db.fail = false;
        db.failResultCheck = true;
        assertTrue(send("1").startsWith("CON Not saved. Try again."));
        db.failResultCheck = false;
        assertEquals(SENT_MESSAGE, send("1"));
    }

    @Test void aSupervisorWhoLostAccessBeforeSendingIsTurnedAway() {
        startSending(1);
        typeFigures(GOOD);
        db.rows.set(0, new Supervisor(ME, "Aminu Bello", "123456", "CONFIRMED", "active", "Kano", "Dala", "Gwale",
            "20/05/03/004", "CBM-SV1001", CbmElectionFlow.STATUS_REJECTED, LocalDateTime.now()));
        assertEquals("END Your access is no longer authorized.\nContact CBM.", send("1"));
        assertTrue(db.sentResults.isEmpty());
        assertTrue(store.isEmpty());
    }

    @Test void backFromTheFirstFigureNeedsTheServiceToShowTheStartScreen() {
        startSending(1);
        send("1");
        db.fail = true;
        assertEquals("CON Service unavailable. Please try again later.\n\n0. Back", send("0"));
    }

    @Test void damagedResultStateNeverTrapsTheUser() {
        String menu = "ELECTION RESULT COLLECTION";
        String[][] damages = {
            {"cbmEsRsP", null}, {"cbmEsRsP", "A,B,C,D,E"}, {"cbmEsRsP", "APC,bad code"}, {"cbmEsRsP", "APC,,NDC"},
            {"cbmEsRsT", "9"}, {"cbmEsRsT", "x"}, {"cbmEsRsA", "12x"}, {"cbmEsRsA", "1,2,3,4,5,6,7,8,9,10"}};
        for (String[] damage : damages) {
            startSending(1);
            send("1", "1200");
            if (damage[1] == null) store.remove(damage[0]); else store.put(damage[0], damage[1]);
            assertTrue(send("800").contains(menu), damage[0] + "=" + damage[1] + " while asking");
            db.rows.clear();
        }
        // on the start screen, the problems screen and the confirm screen
        for (String screen : new String[] {"start", "problems", "confirm", "cancelled"}) {
            startSending(1);
            if (screen.equals("problems")) typeFigures("1200", "800", "790", "780", "20", "400", "200", "150", "30");
            if (screen.equals("confirm")) typeFigures(GOOD);
            if (screen.equals("cancelled")) send("2");
            store.remove("cbmEsRsP");
            assertTrue(send("1").contains(menu), screen + " without the parties");
            db.rows.clear();
        }
        for (String screen : new String[] {"problems", "confirm"}) {
            startSending(1);
            if (screen.equals("problems")) typeFigures("1200", "800", "790", "780", "20", "400", "200", "150", "30");
            else typeFigures(GOOD);
            store.put("cbmEsRsA", "1,2");
            assertTrue(send("1").contains(menu), screen + " with too few figures");
            db.rows.clear();
        }
        startSending(1);
        typeFigures(GOOD);
        store.remove("cbmEsRsA");
        assertTrue(send("1").contains(menu), "confirm with no figures at all");
        db.rows.clear();
        flow.start(session);
        send("4", "2");
        store.remove("cbmEsRsT");
        assertTrue(send("1").startsWith("CON ELECTION RESULTS"), "the action screen without its election");
    }

    @Test void aSentResultCanBeFoundByItsReferenceFromTheSamePhoneOnly() {
        startSending(1);
        typeFigures(GOOD);
        send("1");
        flow.start(session);
        String found = send("5", "CBM-RES1001");
        assertTrue(found.startsWith("CON Ref: CBM-RES1001\nType: Result submission\nStatus: Received"), found);
        flow.start(session);
        assertTrue(send("5", "CBM-RES1002").startsWith("CON No submission CBM-RES1002"));
    }

    @Test void statusLabelsForResultsReadInPlainWords() {
        db.submissions.add(new Submission(CbmElectionFlow.KIND_RESULT, "CBM-RES1001", CbmElectionFlow.RESULT_FLAGGED, null));
        db.submissions.add(new Submission(CbmElectionFlow.KIND_RESULT, "CBM-RES1002", "VERIFIED", null));
        flow.start(session);
        assertTrue(send("5", "CBM-RES1001").contains("Status: Received, being checked"));
        flow.start(session);
        assertTrue(send("5", "CBM-RES1002").contains("Status: Verified by CBM"));
    }

    @Test void theLongestResultScreensStillFit() {
        db.parties.add(new Party("APGA", "A"));
        db.parties.add(new Party("PDP", "P"));
        db.parties.add(new Party("YPP", "Y"));
        db.parties.add(new Party("LP", "L"));
        db.seed(CbmElectionFlow.STATUS_AUTHORISED);
        flow.start(session);
        send("4", "5", "1", "1");   // State Assembly: the longest election name
        String confirm = send("1500", "1200", "1100", "1090", "10", "500", "300", "200", "90", "00");
        assertTrue(confirm.startsWith("CON Confirm State Assembly\nReg 1500 Acc 1200 Cast 1100\nValid 1090 Rej 10\n"
            + "APGA 500 PDP 300 YPP 200 LP 90 Other 0\n"), confirm);
        assertTrue(visibleLength(confirm) <= 140, visibleLength(confirm) + " chars: " + confirm);
        // five-digit figures, the most the phone accepts
        flow.start(session);
        send("4", "5", "1", "1");
        String big = send("99999", "99999", "99999", "99999", "00", "99999", "00", "00", "00", "00");
        assertTrue(visibleLength(big) <= 165, visibleLength(big) + " chars: " + big);   // far more voters than any unit has
    }

    @Test void figuresAreCleanedAsFiveDigitCounts() {
        assertEquals(Integer.valueOf(0), CbmElectionFlow.cleanCount("00"));
        assertEquals(Integer.valueOf(0), CbmElectionFlow.cleanCount("0"));
        assertEquals(Integer.valueOf(12345), CbmElectionFlow.cleanCount("12345"));
        assertEquals(Integer.valueOf(7), CbmElectionFlow.cleanCount("007"));
        assertNull(CbmElectionFlow.cleanCount("123456"));
        assertNull(CbmElectionFlow.cleanCount(""));
        assertNull(CbmElectionFlow.cleanCount(null));
        assertNull(CbmElectionFlow.cleanCount("1a"));
        assertNull(CbmElectionFlow.cleanCount(" 1"));
        assertNull(CbmElectionFlow.cleanCount("-1"));
    }

    // ================= the whole election menu =================

    @Test void everyNewSessionKeyIsInTheDocumentedListAndClearedAtTheEnd() {
        Set<String> allowed = new HashSet<>(Arrays.asList(CbmElectionFlow.SESSION_KEYS));
        db.seed(CbmElectionFlow.STATUS_AUTHORISED);
        db.published.put("PRESIDENTIAL", new PublishedResult("Result", "Words ".repeat(60)));
        flow.start(session);
        for (String[] path : new String[][] {{"1", "2"}, {"2", "6", "Long queue at the gate"}, {"4", "1", "2", "6"}, {"4", "1", "1", "1", "1200", "800"}, {"4", "2", "1", "2"}, {"6", "2"},
                {"5"}, {"2", "1", "0830"}}) {
            send(path);
            for (String key : store.keySet()) assertTrue(allowed.contains(key), "undocumented session key: " + key);
            flow.clear(session);
            assertTrue(store.isEmpty());
            flow.start(session);
        }
    }

    @Test void sessionKeysDoNotClashWithOtherCbmFlows() {
        Set<String> seen = new HashSet<>();
        for (String key : CbmElectionFlow.SESSION_KEYS) assertTrue(seen.add(key), "duplicate key " + key);
        for (String key : CbmElectionFlow.SESSION_KEYS) {
            assertTrue(key.startsWith("cbmEl") || key.startsWith("cbmEs"), key);
        }
        for (String other : CbmSurveyFlow.SESSION_KEYS) assertFalse(seen.contains(other), other);
        for (String other : CbmActivitiesFlow.SESSION_KEYS) assertFalse(seen.contains(other), other);
    }

    @Test void anUnknownScreenStateStartsAtTheElectionMenu() {
        store.put(CbmElectionFlow.FLOW_KEY, "text");
        assertTrue(flow.handle(session, "6").contains("ELECTION RESULT COLLECTION"));
        store.put(CbmElectionFlow.FLOW_KEY, "something_new_that_is_not_here");
        assertTrue(flow.handle(session, "1").contains("ELECTION RESULT COLLECTION"));
    }
}
