package com.example.tems.Tems.cbm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.tems.Tems.cbm.CbmElectionFlow.Incident;
import com.example.tems.Tems.cbm.CbmElectionFlow.MemberCheck;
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
        return send("1", "Aminu Bello", "123456", "kano state", "Dala", "Gwale", "190203004");
    }

    // ---- the menu ----

    @Test void startShowsTheElectionMenu() {
        String reply = flow.start(session);
        assertTrue(reply.startsWith("CON ELECTION RESULTS COLLECTION"));
        assertTrue(reply.contains("1. Authorised Access Registration"));
        assertTrue(reply.contains("2. Send Result"));
        assertTrue(reply.contains("3. Report Incident"));
        assertTrue(reply.endsWith("4. Back"));
    }

    @Test void backFromTheMenuReturnsToCbmAndClearsTheElectionState() {
        flow.start(session);
        assertEquals(CbmElectionFlow.BACK_TO_CBM, send("4"));
        assertNull(store.get(CbmElectionFlow.FLOW_KEY));
        flow.start(session);
        assertEquals(CbmElectionFlow.BACK_TO_CBM, send("0"));
    }

    @Test void anInvalidMenuChoiceStaysOnTheMenu() {
        flow.start(session);
        String reply = send("9");
        assertTrue(reply.startsWith("CON Invalid choice."));
        assertTrue(reply.contains("1. Authorised Access Registration"));
        assertEquals(CbmElectionFlow.BACK_TO_CBM, send("4"));
    }

    @Test void lostStateStartsAtTheMenu() {
        String reply = flow.handle(session, "1");   // nothing started yet
        assertTrue(reply.contains("ELECTION RESULTS COLLECTION"));
        store.put(CbmElectionFlow.FLOW_KEY, "something_old");
        assertTrue(flow.handle(session, "1").contains("ELECTION RESULTS COLLECTION"));
    }

    // ---- who may use Send Result and Report Incident ----

    @Test void sendResultAndReportIncidentNeedARegisteredSupervisor() {
        flow.start(session);
        String reply = send("2");
        assertTrue(reply.contains("Send Result is for authorised supervisors."));
        assertTrue(reply.contains("Register first under Authorised Access Registration."));
        assertTrue(send("5").contains("ELECTION RESULTS COLLECTION"));   // any key returns to the menu
        reply = send("3");
        assertTrue(reply.contains("Report Incident is for authorised supervisors."));
    }

    @Test void aPendingSupervisorIsToldTheirAccessIsPending() {
        db.seed(CbmElectionFlow.STATUS_PENDING);
        flow.start(session);
        String reply = send("2");
        assertTrue(reply.contains("pending authorisation"));
        assertTrue(reply.contains("Ref: CBM-SV1001"));
    }

    @Test void aRejectedSupervisorIsToldToContactCbm() {
        db.seed(CbmElectionFlow.STATUS_REJECTED);
        flow.start(session);
        assertTrue(send("3").contains("not authorised. Contact CBM."));
    }

    @Test void anAuthorisedSupervisorOpensReportIncidentButSendResultIsNotBuiltYet() {
        db.seed(CbmElectionFlow.STATUS_AUTHORISED);
        flow.start(session);
        String reply = send("2");
        assertTrue(reply.contains("Your access is authorised."));
        assertTrue(reply.contains("Send Result is not open yet."));
        assertTrue(send("0").contains("ELECTION RESULTS COLLECTION"));
        assertTrue(send("3").startsWith("CON REPORT INCIDENT"));
    }

    @Test void whenTheDatabaseIsDownTheGateSaysTryAgainLater() {
        db.fail = true;
        flow.start(session);
        assertTrue(send("2").contains("Service unavailable. Please try again later."));
        assertTrue(send("1").contains("ELECTION RESULTS COLLECTION"));
        assertTrue(send("1").contains("Service unavailable."));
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
        assertTrue(done.contains("Status: Pending authorisation"));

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
        send("1", "Aminu Bello", "cbm-2026-ng-123456");
        assertEquals(Arrays.asList("CBM-2026-NG-123456"), db.checked);
    }

    @Test void answersWithExtraSpacesAreCleaned() {
        flow.start(session);
        send("1", "  Aminu    Bello ", "123456", "  Akwa   Ibom ", " Ikot  Ekpene", "  Ward 5 ", "03 02 03 004", "1");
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
        String reply = send("1", "Aminu Bello", "999999");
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
        send("1", "Aminu Bello", "999999");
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
        String reply = send("1", "Aminu Bello", "123456");
        assertTrue(reply.contains("We could not confirm that ID right now."));
        assertTrue(send("5").contains("Invalid choice."));
        assertTrue(send("2").contains("Enter your state of voting"));
    }

    @Test void zeroOnTheIdDecisionScreenGoesBackToTheName() {
        db.idKnown = false;
        flow.start(session);
        send("1", "Aminu Bello", "999999");
        assertTrue(send("0").contains("Enter your full name:"));
    }

    @Test void aSupervisorAlreadyRegisteredSeesTheirReferenceInsteadOfRegisteringTwice() {
        db.seed(CbmElectionFlow.STATUS_AUTHORISED);
        flow.start(session);
        String reply = send("1");
        assertTrue(reply.contains("You are already registered."));
        assertTrue(reply.contains("Ref: CBM-SV1001"));
        assertTrue(reply.contains("Status: Authorised"));
        assertTrue(reply.contains("contact CBM"));
        assertTrue(send("0").contains("ELECTION RESULTS COLLECTION"));
        assertEquals(1, db.rows.size());
    }

    @Test void badAnswersAreRejectedAndTheQuestionIsAskedAgain() {
        flow.start(session);
        assertTrue(send("1", "1234").contains("Please enter a valid name."));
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
        send("1", "Aminu Bello");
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
        send("1", "Aminu Bello", "123456", "Abia", "Umuahia North", "Ward 1");   // 01 is Abia's own number
        for (String example : new String[] {"010203004", "01/02/03/004", "01 02 03 004"}) {
            assertTrue(send(example).contains("That is only an example."), example);
        }
        assertTrue(send("010203005").contains("Confirm details:"));
    }

    @Test void thePollingUnitCodeMustStartWithTheNumberOfTheChosenState() {
        flow.start(session);
        send("1", "Aminu Bello", "123456", "Kano", "Dala", "Gwale");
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
        send("1", "Aminu Bello", "123456", "Kano", "Dala", "Gwale");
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
            send("1", "Aminu Bello", "123456", typed, "Garki", "Ward 1", "370101001", "1");
            assertEquals("FCT Abuja", db.rows.get(db.rows.size() - 1).state(), typed);
            db.rows.clear();
        }
        store.clear();
        flow.start(session);
        send("1", "Aminu Bello", "123456", "Nassarawa State", "Keffi", "Ward 1", "250101001", "1");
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
        send("1", "Aminu Bello", "123456", "Kano");
        assertTrue(send("0").contains("Enter your state of voting"));      // from the LGA question
        assertTrue(send("0").contains("Enter your City Boy Registration ID:"));
        assertTrue(send("0").contains("Enter your full name:"));
        assertTrue(send("0").contains("ELECTION RESULTS COLLECTION"));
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
        assertTrue(send("1").contains("ELECTION RESULTS COLLECTION"));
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
        assertTrue(send("1").contains("Service unavailable."));
        assertTrue(send("0").contains("ELECTION RESULTS COLLECTION"));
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
        screens.add(send("1"));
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
        assertTrue(visibleLength(send("0", "1")) <= 170);         // already-registered screen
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
        assertTrue(reply.contains("1. Violence/threat"));
        assertTrue(reply.contains("2. Vote buying"));
        assertTrue(reply.contains("7. Other"));
        assertTrue(reply.contains("0. Back"));
        assertFalse(reply.contains("8."));
        assertTrue(visibleLength(reply) <= 150, visibleLength(reply) + " chars");
    }

    @Test void onlyAuthorisedSupervisorsCanReportAnIncident() {
        flow.start(session);
        assertTrue(send("3").contains("Register first"));                // not registered
        db.seed(CbmElectionFlow.STATUS_PENDING);
        assertTrue(send("0", "3").contains("pending authorisation"));
        db.rows.clear();
        db.seed(CbmElectionFlow.STATUS_REJECTED);
        assertTrue(send("0", "3").contains("not authorised. Contact CBM."));
        assertTrue(db.incidents.isEmpty());
    }

    @Test void aSupervisorReportsAnIncidentAndGetsAReference() {
        openIncidentList();
        assertTrue(send("2").contains("Describe what happened"));
        String confirm = send("Men sharing money   at the gate");
        assertTrue(confirm.startsWith("CON Confirm report:"));
        assertTrue(confirm.contains("Vote buying"));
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
        assertEquals("Vote buying", saved.type());
        assertEquals("Men sharing money at the gate", saved.description());
        assertNotNull(saved.createdAt());
        assertTrue(store.isEmpty());   // the session is cleared
    }

    @Test void anInvalidTypeChoiceIsRefused() {
        openIncidentList();
        for (String bad : new String[] {"8", "9", "abc", "+1", "07", "", "10"}) {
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
        assertTrue(send("0").contains("ELECTION RESULTS COLLECTION"));      // types -> election menu
        assertTrue(db.incidents.isEmpty());
    }

    @Test void anInvalidChoiceOnTheConfirmScreenKeepsTheReport() {
        openIncidentList();
        send("5");
        send("BVAS would not read fingers");
        String reply = send("7");
        assertTrue(reply.startsWith("CON Invalid choice."));
        assertTrue(reply.contains("BVAS/IReV fault"));
        assertTrue(reply.contains("BVAS would not read fingers"));
        assertTrue(db.incidents.isEmpty());
    }

    @Test void ifTheIncidentCannotBeSavedTheReportIsKeptSoTheyCanTryAgain() {
        openIncidentList();
        send("4");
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
        assertTrue(reply.startsWith("END Your access is no longer authorised."));
        assertTrue(db.incidents.isEmpty());
        assertTrue(store.isEmpty());
    }

    @Test void lostIncidentStateReturnsToTheElectionMenu() {
        openIncidentList();
        send("1");
        send("Thugs at the unit");
        store.remove("cbmEsInText");
        assertTrue(send("1").contains("ELECTION RESULTS COLLECTION"));
        assertTrue(db.incidents.isEmpty());
    }

    @Test void incidentScreensStayShort() {
        List<String> screens = new ArrayList<>();
        screens.add(openIncidentList());
        screens.add(send("9"));                       // invalid choice notice
        screens.add(send("4"));                       // the description prompt
        screens.add(send("abc"));                     // its notice
        screens.add(send("x".repeat(120)));           // the longest confirm screen
        screens.add(send("7"));                       // invalid choice on confirm
        db.failIncident = true;
        screens.add(send("1"));                       // could not save
        db.failIncident = false;
        screens.add(send("1"));                       // done
        for (String screen : screens) {
            assertTrue(visibleLength(screen) <= 160, visibleLength(screen) + " chars: " + screen);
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
        send("1", "Aminu Bello", "123456", "2", "Kano", "Dala", "Gwale");
        assertFalse(store.isEmpty());
        for (String key : store.keySet()) assertTrue(allowed.contains(key), "undocumented session key: " + key);
        assertTrue(store.containsKey("cbmEsA5") == false);   // the last answer is not typed yet
        send("190203004");
        for (String key : store.keySet()) assertTrue(allowed.contains(key), "undocumented session key: " + key);
        assertTrue(store.containsKey("cbmEsA5"));
        flow.clear(session);
        assertTrue(store.isEmpty());
    }
}
