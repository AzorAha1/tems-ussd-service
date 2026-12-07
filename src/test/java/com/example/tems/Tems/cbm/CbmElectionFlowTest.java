package com.example.tems.Tems.cbm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.tems.Tems.cbm.CbmElectionFlow.Incident;
import com.example.tems.Tems.cbm.CbmElectionFlow.MemberCheck;
import com.example.tems.Tems.cbm.CbmElectionFlow.Observation;
import com.example.tems.Tems.cbm.CbmElectionFlow.PublishedResult;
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
        final List<Submission> submissions = new ArrayList<>();
        final List<String> lookedUp = new ArrayList<>();
        boolean failSubmission = false;     // the lookup fails
        @Override public Submission findSubmission(String phone, String reference) {
            if (failSubmission) throw new IllegalStateException("database down");
            lookedUp.add(phone + "|" + reference);
            return submissions.stream().filter(x -> x.reference().equals(reference)).findFirst().orElse(null);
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

    private static final String[] FULL_REGISTRATION = {"Aminu Bello", "123456", "kano state", "Dala", "Gwale", "190203004"};

    private String registerUpToConfirm() {
        flow.start(session);
        return send("1", "1", "Aminu Bello", "123456", "kano state", "Dala", "Gwale", "190203004");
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
        assertTrue(confirm.contains("Kano, Dala"));
        assertTrue(confirm.contains("Ward: Gwale"));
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
        assertEquals("Dala", saved.lga());
        assertEquals("Gwale", saved.ward());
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
        send("1", "1", "  Aminu    Bello ", "123456", "  Akwa   Ibom ", " Ikot  Ekpene", "  Ward 5 ", "03 02 03 004", "1");
        Supervisor saved = db.rows.get(0);
        assertEquals("Aminu Bello", saved.fullName());
        assertEquals("Akwa Ibom", saved.state());
        assertEquals("Ikot Ekpene", saved.lga());
        assertEquals("Ward 5", saved.ward());
        assertEquals("03/02/03/004", saved.puCode());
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
        assertTrue(reply.contains("Enter your state of voting"));
        send("Kano", "Dala", "Gwale", "190203004", "1");
        assertEquals("CONFIRMED", db.rows.get(0).memberCheck());
        assertEquals("123456", db.rows.get(0).memberId());
    }

    @Test void continuingWithoutAConfirmedIdIsRecordedAsNotConfirmed() {
        db.idKnown = false;
        flow.start(session);
        send("1", "1", "Aminu Bello", "999999");
        String reply = send("2");
        assertTrue(reply.contains("Enter your state of voting"));
        send("Kano", "Dala", "Gwale", "190203004");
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
        assertTrue(send("2").contains("Enter your state of voting"));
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
        assertTrue(send("123456").contains("Enter your state of voting"));
        assertTrue(send("Atlantis").contains("State not recognised."));
        assertTrue(send("Kano").contains("Enter your LGA:"));
        assertTrue(send("12345").contains("Please enter a valid LGA."));
        assertTrue(send("Dala").contains("Enter your Ward:"));
        assertTrue(send("!!").contains("Please enter a valid ward."));
        assertTrue(send("Gwale").contains("Enter your Polling Unit Code"));
        for (String bad : new String[] {"123", "0102030", "0102030405", "ABCDEFGHI", "01/02/03/AB4", "01*02#03"}) {
            String reply = send(bad);
            assertTrue(reply.contains("Enter 8 or 9 digits, e.g. 010203004."), bad);
        }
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
        assertTrue(send("123456").contains("Enter your state of voting"));
        send("0");   // back to the ID question
        assertTrue(send("1234567").contains("Enter your state of voting"));
        assertEquals(Arrays.asList("123456", "1234567"), db.checked);
    }

    @Test void theExampleCodeIsNeverAccepted() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "Abia", "Umuahia North", "Ward 1");   // 01 is Abia's own number
        for (String example : new String[] {"010203004", "01/02/03/004", "01 02 03 004"}) {
            assertTrue(send(example).contains("That is only an example."), example);
        }
        assertTrue(send("010203005").contains("Confirm details:"));
    }

    @Test void thePollingUnitCodeMustStartWithTheNumberOfTheChosenState() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "Kano", "Dala", "Gwale");
        String reply = send("240101001");   // 24 is Lagos
        assertTrue(reply.contains("Kano codes start with 19."), reply);
        assertTrue(reply.contains("Enter your Polling Unit Code"));
        assertEquals(0, db.rows.size());
        assertTrue(send("19 01 01 001").contains("Confirm details:"));
        assertTrue(send("1").startsWith("END Registration received."));
        assertEquals("19/01/01/001", db.rows.get(0).puCode());
    }

    @Test void goingBackToChangeTheStateChecksTheCodeAgain() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "Kano", "Dala", "Gwale");
        send("0", "0", "0");   // back to the state question
        send("Lagos", "Ikeja", "Alausa");
        assertTrue(send("190101001").contains("Lagos codes start with 24."));
        assertTrue(send("240101001").contains("Confirm details:"));
    }

    @Test void everyStateHasItsInecNumber() {
        assertEquals(1, CbmElectionFlow.stateNumber("Abia"));
        assertEquals(7, CbmElectionFlow.stateNumber("Benue"));
        assertEquals(17, CbmElectionFlow.stateNumber("Jigawa"));
        assertEquals(19, CbmElectionFlow.stateNumber("Kano"));
        assertEquals(20, CbmElectionFlow.stateNumber("Katsina"));
        assertEquals(23, CbmElectionFlow.stateNumber("Kwara"));
        assertEquals(24, CbmElectionFlow.stateNumber("Lagos"));
        assertEquals(31, CbmElectionFlow.stateNumber("Plateau"));
        assertEquals(34, CbmElectionFlow.stateNumber("Taraba"));
        assertEquals(36, CbmElectionFlow.stateNumber("Zamfara"));
        assertEquals(37, CbmElectionFlow.stateNumber("FCT Abuja"));
        assertEquals(-1, CbmElectionFlow.stateNumber("Atlantis"));
    }

    @Test void statesAreRecognisedInTheWaysPeopleTypeThem() {
        for (String typed : new String[] {"FCT", "abuja", "Federal Capital Territory", "FCT Abuja"}) {
            store.clear();
            flow.start(session);
            send("1", "1", "Aminu Bello", "123456", typed, "Garki", "Ward 1", "370101001", "1");
            assertEquals("FCT Abuja", db.rows.get(db.rows.size() - 1).state(), typed);
            db.rows.clear();
        }
        store.clear();
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "Nassarawa State", "Keffi", "Ward 1", "250101001", "1");
        assertEquals("Nasarawa", db.rows.get(0).state());
    }

    @Test void pollingUnitCodesAreAcceptedInTheFormsPeopleTypeThem() {
        assertEquals("01/02/03/004", CbmElectionFlow.normalizePollingUnit("010203004"));
        assertEquals("01/02/03/004", CbmElectionFlow.normalizePollingUnit("01/02/03/004"));
        assertEquals("01/02/03/004", CbmElectionFlow.normalizePollingUnit("01-02-03-004"));
        assertEquals("01/02/03/004", CbmElectionFlow.normalizePollingUnit("01 02 03 004"));
        assertEquals("01/02/03/04", CbmElectionFlow.normalizePollingUnit("01020304"));
        assertNull(CbmElectionFlow.normalizePollingUnit("1/2/3/4"));
        assertNull(CbmElectionFlow.normalizePollingUnit("0102030"));
        assertNull(CbmElectionFlow.normalizePollingUnit("0102030405"));
        assertNull(CbmElectionFlow.normalizePollingUnit("01a203004"));
    }

    // ---- going back ----

    @Test void zeroGoesBackOneQuestionAndFromTheFirstQuestionToTheMenu() {
        flow.start(session);
        send("1", "1", "Aminu Bello", "123456", "Kano");
        assertTrue(send("0").contains("Enter your state of voting"));      // from the LGA question
        assertTrue(send("0").contains("Enter your City Boy Registration ID:"));
        assertTrue(send("0").contains("Enter your full name:"));
        assertTrue(send("0").startsWith("CON AUTHORIZED ACCESS REGISTRATION"));
        assertTrue(send("1").contains("Enter your full name:"), "a new registration starts from the first question");
    }

    @Test void backOnTheConfirmScreenReturnsToThePollingUnitQuestionAndKeepsTheEarlierAnswers() {
        registerUpToConfirm();
        assertTrue(send("0").contains("Enter your Polling Unit Code"));
        String confirm = send("190304005");
        assertTrue(confirm.contains("Aminu Bello"));
        assertTrue(confirm.contains("PU: 19/03/04/005"));
    }

    @Test void reEnterOnTheConfirmScreenStartsAgainFromTheName() {
        registerUpToConfirm();
        assertTrue(send("2").contains("Enter your full name:"));
        assertNull(store.get("cbmEsA0"));
        assertNull(store.get("cbmEsA5"));
        send("Musa Danjuma", "777777", "Lagos", "Ikeja", "Alausa", "240101001");
        send("1");
        assertEquals("Musa Danjuma", db.rows.get(0).fullName());
        assertEquals("24/01/01/001", db.rows.get(0).puCode());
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
        screens.add(send("Atlantis"));                            // invalid state, with its notice
        screens.add(send("Cross River"));
        screens.add(send(lga));
        screens.add(send(ward));
        screens.add(send("123"));                                 // polling unit prompt plus its longest notice
        screens.add(send("010203004"));                           // the example code, with its notice
        screens.add(send("190203004"));                           // another state's number, with its notice
        screens.add(send("090203004"));                           // confirm screen with the longest answers
        screens.add(send("7"));                                   // ... and with the invalid-choice notice
        screens.add(send("1"));                                   // done
        for (String screen : screens) {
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
        send("1", "1", "Aminu Bello", "123456", "2", "Kano", "Dala", "Gwale");
        assertFalse(store.isEmpty());
        for (String key : store.keySet()) assertTrue(allowed.contains(key), "undocumented session key: " + key);
        assertTrue(store.containsKey("cbmEsA5") == false);   // the last answer is not typed yet
        send("190203004");
        for (String key : store.keySet()) assertTrue(allowed.contains(key), "undocumented session key: " + key);
        assertTrue(store.containsKey("cbmEsA5"));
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
            String reply = send(String.valueOf(i + 1));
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
        String reply = send("4");
        assertTrue(reply.startsWith("CON Kogi Governorship 2026\nCandidate A 100. Candidate B 90."));
        assertFalse(reply.contains("inecelectionresults.ng"));
        assertTrue(reply.endsWith("0. Back"));
        assertTrue(send("0", "1").contains("inecelectionresults.ng"), "another election has nothing published");
    }

    @Test void aLongPublishedResultIsPagedWithNextAndPrev() {
        String details = "Candidate A 1,200,345 votes. Candidate B 1,100,222 votes. Candidate C 800,111 votes. "
            + "Candidate D 400,000 votes. Candidate E 300,000 votes. Declared winner: Candidate A. Declared by the "
            + "returning officer at the collation centre.";
        db.published.put("PRESIDENTIAL", new PublishedResult("Presidential 2027", details));
        flow.start(session);
        send("4");
        String first = send("1");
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
        assertTrue(send("2").contains("inecelectionresults.ng"));
    }

    @Test void aResultWithNoDetailsShowsJustTheTitleAndMessyTextIsTidied() {
        db.published.put("OTHER", new PublishedResult("Bye-election   Result", null));
        db.published.put("PRESIDENTIAL", new PublishedResult("Result\n\tA", "A   won\nthe unit"));
        flow.start(session);
        send("4");
        assertTrue(send("6").startsWith("CON Bye-election Result\n0. Back"));
        send("0");
        assertTrue(send("1").startsWith("CON Result A\nA won the unit"));
    }

    @Test void ifTheResultCannotBeReadTheUserIsPointedToTheInecPortal() {
        db.failResult = true;
        flow.start(session);
        send("4");
        String reply = send("1");
        assertTrue(reply.contains("inecelectionresults.ng"));
        assertTrue(reply.contains("Presidential Election"));
    }

    @Test void withNoStoreAtAllTheResultsMenuStillWorks() {
        flow = new CbmElectionFlow(() -> null);
        flow.start(session);
        send("4");
        assertTrue(send("3").contains("inecelectionresults.ng"));
    }

    @Test void anyoneCanReadResultsEvenWithoutRegistering() {
        flow.start(session);
        assertTrue(send("4").startsWith("CON ELECTION RESULTS"));
        assertEquals(0, db.rows.size());
    }

    @Test void lostResultTextStateReturnsToTheElectionMenu() {
        flow.start(session);
        send("4", "1");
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

    // ================= the whole election menu =================

    @Test void everyNewSessionKeyIsInTheDocumentedListAndClearedAtTheEnd() {
        Set<String> allowed = new HashSet<>(Arrays.asList(CbmElectionFlow.SESSION_KEYS));
        db.seed(CbmElectionFlow.STATUS_AUTHORISED);
        db.published.put("PRESIDENTIAL", new PublishedResult("Result", "Words ".repeat(60)));
        flow.start(session);
        for (String[] path : new String[][] {{"1", "2"}, {"2", "6", "Long queue at the gate"}, {"4", "1", "6"}, {"6", "2"},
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
