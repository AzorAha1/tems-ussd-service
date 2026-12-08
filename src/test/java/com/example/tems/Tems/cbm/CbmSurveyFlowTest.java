package com.example.tems.Tems.cbm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.tems.Tems.cbm.CbmSurveyFlow.Form;
import com.example.tems.Tems.cbm.CbmSurveyFlow.FormInfo;
import com.example.tems.Tems.cbm.CbmSurveyFlow.Option;
import com.example.tems.Tems.cbm.CbmSurveyFlow.Question;
import com.example.tems.Tems.cbm.CbmSurveyFlow.Response;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CbmSurveyFlowTest {
    private static final String ME = "07072603735";

    /** In-memory store that behaves like the real service: ids are handed out in order, one answer per phone per form. */
    static class MemoryStore implements CbmSurveyFlow.Store {
        final Map<Long, Form> forms = new LinkedHashMap<>();
        final Set<Long> closed = new HashSet<>();
        final List<Response> saved = new ArrayList<>();
        boolean down = false;          // the database is down
        boolean failSave = false;      // only saving fails
        long nextId = 1;

        long add(String title, List<String[]> questions) {
            long formId = nextId++;
            List<Question> qs = new ArrayList<>();
            for (String[] q : questions) {
                List<Option> options = new ArrayList<>();
                for (int i = 1; i < q.length; i++) options.add(new Option(nextId++, q[i]));
                qs.add(new Question(nextId++, q[0], options));
            }
            forms.put(formId, new Form(formId, title, qs));
            return formId;
        }

        /** Loads the real default content, so the tests check what CBM will actually see. */
        void addDefaults() {
            for (CbmSurveyDefaults.FormDef def : CbmSurveyDefaults.FORMS) {
                List<String[]> qs = new ArrayList<>();
                for (CbmSurveyDefaults.QuestionDef q : def.questions()) {
                    List<String> row = new ArrayList<>();
                    row.add(q.text());
                    row.addAll(q.options());
                    qs.add(row.toArray(new String[0]));
                }
                add(def.title(), qs);
            }
        }

        @Override public List<FormInfo> openForms() {
            if (down) throw new IllegalStateException("database down");
            List<FormInfo> out = new ArrayList<>();
            for (Form f : forms.values()) if (!closed.contains(f.id())) out.add(new FormInfo(f.id(), f.title()));
            return out;
        }
        @Override public Form loadForm(long formId) {
            if (down) throw new IllegalStateException("database down");
            return closed.contains(formId) ? null : forms.get(formId);
        }
        @Override public boolean hasResponded(String phone, long formId) {
            if (down) throw new IllegalStateException("database down");
            return saved.stream().anyMatch(r -> r.phone().equals(phone) && r.formId() == formId);
        }
        @Override public boolean saveResponse(Response response) {
            if (down || failSave) throw new IllegalStateException("database down");
            if (hasResponded(response.phone(), response.formId())) return false;
            saved.add(response);
            return true;
        }
    }

    private final Map<String, String> store = new HashMap<>();
    private final Set<String> keysWritten = new HashSet<>();
    private MemoryStore db;
    private CbmSurveyFlow flow;
    private final CbmSurveyFlow.Session session = new CbmSurveyFlow.Session() {
        @Override public String get(String key) { return store.get(key); }
        @Override public void set(String key, String value) {
            keysWritten.add(key);
            if (value == null) store.remove(key); else store.put(key, value);
        }
        @Override public String phone() { return ME; }
    };

    @BeforeEach void setup() {
        store.clear();
        keysWritten.clear();
        db = new MemoryStore();
        db.addDefaults();
        flow = new CbmSurveyFlow(() -> db);
    }

    // ---- helpers ----

    private String start() { return flow.start(session); }

    /** Sends each key in turn and returns the last reply. */
    private String send(String... keys) {
        String reply = null;
        for (String key : keys) reply = flow.handle(session, key);
        return reply;
    }

    private long formId(int number) { return new ArrayList<>(db.forms.keySet()).get(number - 1); }

    private static List<String> labels(Response response) {
        List<String> out = new ArrayList<>();
        for (CbmSurveyFlow.Pick pick : response.picks()) out.add(pick.optionLabel());
        return out;
    }

    private static int visible(String reply) { return reply.substring(4).length(); }   // without "CON " / "END "

    private static void assertFits(String screen) {
        assertTrue(screen.startsWith("CON ") || screen.startsWith("END "), screen);
        int limit = screen.startsWith("CON Invalid.") || screen.startsWith("CON Not") || screen.startsWith("CON Updated")
            ? CbmSurveyFlow.MAX_SCREEN + 22 : CbmSurveyFlow.MAX_SCREEN;
        assertTrue(visible(screen) <= limit, visible(screen) + " chars: " + screen);
    }

    /** Opens form number 1 or 2 from the menu and presses Start. */
    private String startForm(String number) {
        start();
        return send(number, "1");
    }

    // ---- the menu ----

    @Test void menuListsTheOpenForms() {
        String menu = start();
        assertEquals("CON SURVEYS\n1. Questionnaire\n2. Quick Survey\n0. Back", menu);
    }

    @Test void aQuestionAndItsAnswersWithAnAmpersandOrApostropheShowWithoutThem() {
        db.add("Jobs & Skills", Arrays.asList(new String[][] {{"Do you rent & farm? It's common.", "Yes & no", "I don't know"}}));
        String question = startForm("3");
        assertTrue(question.contains("Do you rent and farm? Its common."), question);
        assertTrue(question.contains("Yes and no") && question.contains("I dont know"), question);
        assertFalse(question.contains("&") || question.contains("'"), question);
    }

    @Test void aFormTitleWithAnAmpersandShowsWithoutIt() {
        db.add("Jobs & Skills", Arrays.asList(new String[][] {{"Question one?", "Yes", "No"}}));
        String menu = start();
        assertTrue(menu.contains("3. Jobs and Skills"), menu);
        assertFalse(menu.contains("&"), menu);
    }

    @Test void menuHidesClosedFormsAndRenumbers() {
        db.closed.add(1L);
        assertEquals("CON SURVEYS\n1. Quick Survey\n0. Back", start());
        assertTrue(send("1").contains("Quick Survey"));
    }

    @Test void menuWithNoFormsStillHasBack() {
        db.forms.clear();
        String menu = start();
        assertTrue(menu.contains("No surveys are open now."), menu);
        assertTrue(menu.endsWith("0. Back"));
        assertTrue(send("1").startsWith("CON Invalid."));
        assertEquals(CbmSurveyFlow.BACK_TO_CBM, send("0"));
    }

    @Test void backFromTheMenuReturnsToCbmAndClearsTheSession() {
        start();
        assertEquals(CbmSurveyFlow.BACK_TO_CBM, send("0"));
        assertTrue(store.isEmpty(), store.toString());
    }

    @Test void badMenuChoicesAreRejectedWithoutLeavingTheMenu() {
        start();
        for (String bad : new String[] {"3", "9", "10", "11", "00", "01", "x", "", "1 2", "-1"}) {
            String reply = send(bad);
            assertTrue(reply.startsWith("CON Invalid.\nSURVEYS"), bad + " -> " + reply);
            assertEquals("menu", store.get(CbmSurveyFlow.FLOW_KEY));
        }
    }

    @Test void nullInputIsTreatedAsEmpty() {
        start();
        assertTrue(flow.handle(session, null).startsWith("CON Invalid."));
    }

    @Test void aDeadSessionRestartsAtTheMenu() {
        assertEquals("CON SURVEYS\n1. Questionnaire\n2. Quick Survey\n0. Back", flow.handle(session, "1"));
        store.put(CbmSurveyFlow.FLOW_KEY, "something-old");
        assertTrue(flow.handle(session, "1").startsWith("CON SURVEYS"));
    }

    // ---- the intro ----

    @Test void introSaysHowManyQuestionsAndThatItIsVoluntary() {
        start();
        String intro = send("1");
        assertEquals("CON Questionnaire\n6 questions. Voluntary.\nUsed to assess public services.\n1. Start\n0. Back", intro);
        assertTrue(send("2").startsWith("CON Invalid.\nQuestionnaire"));
    }

    @Test void backFromTheIntroReturnsToTheMenuAndSavesNothing() {
        start();
        send("2");
        assertTrue(send("0").startsWith("CON SURVEYS"));
        assertTrue(db.saved.isEmpty());
        assertNull(store.get(CbmSurveyFlow.FORM_KEY));
    }

    // ---- answering ----

    @Test void questionScreensShowTheNumberAndTheOptions() {
        String q1 = startForm("1");
        assertEquals("CON Q1/6. Biggest economic challenge?\n1. Cost of Living\n2. Unemployment\n3. Business Funding\n"
            + "4. Accommodation\n5. Others\n0. Back", q1);
        String q2 = send("2");
        assertTrue(q2.startsWith("CON Q2/6. Have you benefited from a government support programme?\n1. Yes\n2. No\n"), q2);
    }

    @Test void aWholeQuestionnaireIsSavedWithTheRightOptions() {
        startForm("1");
        send("2", "1", "5", "3", "4");     // questions 1 to 5
        String submit = send("2");         // question 6, "No"
        assertEquals("CON Questionnaire\nSubmit your answers?\n1. Submit\n2. Start again\n0. Back", submit);
        assertEquals("END Thank you. Your answers were received.", send("1"));

        assertEquals(1, db.saved.size());
        Response r = db.saved.get(0);
        assertEquals(ME, r.phone());
        assertEquals(formId(1), r.formId());
        assertEquals(Arrays.asList("Unemployment", "Yes", "Others", "Education", "Access to services", "No"), labels(r));
    }

    @Test void theQuickSurveyIsSavedWithTheRightQuestionAndOptionIds() {
        startForm("2");
        send("1", "2", "3", "4");
        send("5");
        String done = send("1");
        assertEquals("END Thank you. Your answers were received.", done);
        Response r = db.saved.get(0);
        Form form = db.forms.get(r.formId());
        assertEquals(5, r.picks().size());
        int[] chosen = {1, 2, 3, 4, 5};
        for (int i = 0; i < 5; i++) {
            Question q = form.questions().get(i);
            Option o = q.options().get(chosen[i] - 1);
            assertEquals(q.id(), r.picks().get(i).questionId());
            assertEquals(o.id(), r.picks().get(i).optionId());
            assertEquals(q.text(), r.picks().get(i).questionText());
            assertEquals(o.label(), r.picks().get(i).optionLabel());
        }
        assertEquals("Community Centres", r.picks().get(4).optionLabel());
    }

    @Test void nothingIsSavedUntilSubmit() {
        startForm("2");
        send("1", "1", "1", "1", "1");
        assertTrue(db.saved.isEmpty());
        assertEquals("submit", store.get(CbmSurveyFlow.FLOW_KEY));
    }

    @Test void theSessionIsClearedAfterSubmit() {
        startForm("2");
        send("1", "1", "1", "1", "1", "1");
        assertTrue(store.isEmpty(), store.toString());
    }

    @Test void wrongAnswersAreRejectedAndTheQuestionStays() {
        startForm("2");   // question 1 has 4 options
        for (String bad : new String[] {"5", "9", "10", "00", "01", "a", "", "1,2", "-1"}) {
            String reply = send(bad);
            assertTrue(reply.startsWith("CON Invalid.\nQ1/5. How accessible"), bad + " -> " + reply);
            assertEquals("0", store.get(CbmSurveyFlow.POS_KEY));
            assertEquals("", store.get(CbmSurveyFlow.ANS_KEY));
        }
        assertTrue(send("4").startsWith("CON Q2/5."));
    }

    @Test void backGoesToThePreviousQuestionAndTheAnswerCanBeChanged() {
        startForm("2");
        send("1");                                         // Q1 = 1
        assertTrue(send("2").startsWith("CON Q3/5."));     // Q2 = 2
        String back = send("0");                           // back to Q2: its answer is dropped
        assertTrue(back.startsWith("CON Q2/5."), back);
        assertEquals("1", store.get(CbmSurveyFlow.ANS_KEY));
        send("4");                                         // Q2 = 4 (Poor)
        send("1", "1", "1");                               // Q3, Q4, Q5
        send("1");
        assertEquals("Poor", db.saved.get(0).picks().get(1).optionLabel());
        assertEquals(5, db.saved.get(0).picks().size());
    }

    @Test void backFromTheFirstQuestionReturnsToTheIntro() {
        startForm("2");
        String reply = send("0");
        assertTrue(reply.startsWith("CON Quick Survey\n5 questions. Voluntary."), reply);
        assertTrue(send("1").startsWith("CON Q1/5."));
    }

    @Test void startAgainOnTheSubmitScreenForgetsTheAnswers() {
        startForm("2");
        send("1", "1", "1", "1", "1");
        String again = send("2");
        assertTrue(again.startsWith("CON Q1/5."), again);
        assertEquals("", store.get(CbmSurveyFlow.ANS_KEY));
        send("4", "4", "3", "5", "5");
        send("1");
        assertEquals("Not Accessible", db.saved.get(0).picks().get(0).optionLabel());
    }

    @Test void backFromTheSubmitScreenReasksTheLastQuestion() {
        startForm("2");
        send("1", "1", "1", "1", "1");
        String back = send("0");
        assertTrue(back.startsWith("CON Q5/5."), back);
        assertEquals("1,1,1,1", store.get(CbmSurveyFlow.ANS_KEY));
        send("3");
        send("1");
        assertEquals("Social Media", db.saved.get(0).picks().get(4).optionLabel());
    }

    @Test void anInvalidKeyOnTheSubmitScreenReshowsIt() {
        startForm("2");
        send("1", "1", "1", "1", "1");
        assertTrue(send("7").startsWith("CON Invalid.\nQuick Survey\nSubmit your answers?"));
        assertTrue(db.saved.isEmpty());
    }

    // ---- once only, failures ----

    @Test void aPhoneCanAnswerAFormOnlyOnce() {
        startForm("2");
        send("1", "1", "1", "1", "1", "1");
        String second = send("0");   // session was cleared: starts again at the menu
        assertTrue(second.startsWith("CON SURVEYS"), second);
        start();
        String again = send("2");
        assertEquals("CON You have already answered this.\n\n0. Back", again);
        assertTrue(send("0").startsWith("CON SURVEYS"));
        assertTrue(send("1").startsWith("CON Questionnaire\n6 questions."));   // the other form is still open
        assertEquals(1, db.saved.size());
    }

    @Test void ifAnotherSessionSavedFirstTheAnswerIsNotSavedTwice() {
        startForm("2");
        send("1", "1", "1", "1", "1");
        db.saved.add(new Response(ME, formId(2), new ArrayList<>(), null));   // submitted from another session meanwhile
        assertEquals("END You have already answered this.", send("1"));
        assertEquals(1, db.saved.size());
    }

    @Test void aFailedSaveKeepsTheAnswersAndSaysSo() {
        startForm("2");
        send("2", "3", "1", "4");
        send("5");
        db.failSave = true;
        String reply = send("1");
        assertEquals("CON Not saved. Try again.\nQuick Survey\nSubmit your answers?\n1. Submit\n2. Start again\n0. Back", reply);
        assertEquals("2,3,1,4,5", store.get(CbmSurveyFlow.ANS_KEY));
        assertTrue(db.saved.isEmpty());
        db.failSave = false;
        assertEquals("END Thank you. Your answers were received.", send("1"));
        assertEquals(Arrays.asList("Accessible", "Fair", "Fully Aware", "Food Security", "Community Centres"),
            labels(db.saved.get(0)));
    }

    @Test void whenTheDatabaseIsDownTheMenuSaysSo() {
        db.down = true;
        String reply = start();
        assertEquals("CON Service unavailable. Please try again later.\n\n0. Back", reply);
        db.down = false;
        assertTrue(send("0").startsWith("CON SURVEYS"));    // any key tries again
    }

    @Test void withoutAStoreTheMenuSaysSo() {
        flow = new CbmSurveyFlow(() -> null);
        assertTrue(start().startsWith("CON Service unavailable."));
        flow = new CbmSurveyFlow(null);
        assertTrue(start().startsWith("CON Service unavailable."));
    }

    @Test void theDatabaseGoingDownMidwayShowsUnavailableAndRecovers() {
        startForm("2");
        send("1");
        db.down = true;
        assertTrue(send("1").startsWith("CON Service unavailable."));
        db.down = false;
        assertTrue(send("0").startsWith("CON SURVEYS"));
        assertTrue(send("2", "1").startsWith("CON Q1/5."));
    }

    // ---- the form being edited while someone answers ----

    @Test void aFormClosedMidwayReturnsToTheMenu() {
        startForm("2");
        send("1");
        db.closed.add(formId(2));
        assertEquals("CON Updated. Try again.\nSURVEYS\n1. Questionnaire\n0. Back", send("1"));
        assertTrue(db.saved.isEmpty());
    }

    @Test void aChangedNumberOfQuestionsReturnsToTheMenu() {
        startForm("2");
        send("1", "1");
        Form old = db.forms.get(formId(2));
        db.forms.put(old.id(), new Form(old.id(), old.title(), old.questions().subList(0, 4)));
        String reply = send("1");
        assertTrue(reply.startsWith("CON Updated. Try again.\nSURVEYS"), reply);
        assertTrue(db.saved.isEmpty());
    }

    @Test void fewerOptionsThanThePersonPickedAreNotSaved() {
        startForm("2");
        send("1", "1", "1", "1", "5");   // question 5 had 5 options, and the person picked the last
        Form old = db.forms.get(formId(2));
        List<Question> qs = new ArrayList<>(old.questions());
        Question q5 = qs.get(4);
        qs.set(4, new Question(q5.id(), q5.text(), q5.options().subList(0, 3)));
        db.forms.put(old.id(), new Form(old.id(), old.title(), qs));
        String reply = send("1");
        assertTrue(reply.startsWith("CON Updated. Try again.\nSURVEYS"), reply);
        assertTrue(db.saved.isEmpty());
    }

    // ---- every screen fits ----

    @Test void everyDefaultScreenFitsWithAndWithoutTheInvalidNotice() {
        int[] questions = {6, 5};
        for (int form = 1; form <= 2; form++) {
            assertFits(startForm(String.valueOf(form)));
            for (int i = 1; i <= questions[form - 1]; i++) {
                String invalid = send("99");                        // shows the same question again, with a notice
                assertTrue(invalid.startsWith("CON Invalid.\nQ" + i + "/"), invalid);
                assertTrue(visible(invalid) <= 150, visible(invalid) + " chars: " + invalid);
                assertTrue(visible(invalid) - "Invalid.\n".length() <= 140, invalid);
                assertFits(send("1"));                              // answer 1 and move on
            }
            assertFits(send("7"));                                  // the submit screen with a notice
        }
    }

    @Test void aLongQuestionIsShortenedToFit() {
        db.forms.clear();
        db.add("Long", List.of(new String[] {
            "What is the single most important thing that the government should urgently do about the cost of living and jobs in your community this year?",
            "Lower food prices", "Create more jobs", "Cut fuel prices", "Fix electricity"}, new String[] {"Second one fits", "Yes", "No"}));
        start();
        String q1 = send("1", "1");
        assertTrue(visible(q1) <= CbmSurveyFlow.MAX_SCREEN, visible(q1) + ": " + q1);
        assertTrue(q1.contains("..."), q1);
        assertTrue(q1.contains("4. Fix electricity\n0. Back"), q1);
        assertTrue(visible(send("9")) <= CbmSurveyFlow.MAX_SCREEN + 9);
    }

    @Test void veryLongOptionsAreCutToo() {
        db.forms.clear();
        String longOption = "A really quite long option label that goes on";
        db.add("Long options", List.of(new String[] {"Pick one", longOption, longOption, longOption, longOption,
            longOption, longOption}, new String[] {"Other", "Yes", "No"}));
        start();
        String q1 = send("1", "1");
        assertTrue(visible(q1) <= CbmSurveyFlow.MAX_SCREEN, visible(q1) + ": " + q1);
        assertTrue(q1.contains("6. "), q1);
        assertTrue(send("6").startsWith("CON Q2/2."));
        send("1", "1");                                             // Q2 = Yes, then Submit
        assertEquals(longOption, db.saved.get(0).picks().get(0).optionLabel());   // the saved wording is the full one
    }

    @Test void moreThanNineOptionsOnlyTheFirstNineCanBePicked() {
        db.forms.clear();
        String[] q = new String[12];
        q[0] = "Pick";
        for (int i = 1; i < q.length; i++) q[i] = "Opt" + i;
        db.add("Many", List.<String[]>of(q, new String[] {"Second", "Yes", "No"}));
        start();
        String q1 = send("1", "1");
        assertTrue(q1.contains("9. Opt9\n0. Back"), q1);
        assertFalse(q1.contains("10. "));
        assertTrue(send("9").startsWith("CON Q2/2."));
    }

    @Test void awkwardWordingFromTheDatabaseIsTidied() {
        db.forms.clear();
        db.add("  Messy\n title  ", List.<String[]>of(new String[] {"Line one\nLine   two\t?", "A\nB", " C "}));
        String menu = start();
        assertEquals("CON SURVEYS\n1. Messy title\n0. Back", menu);
        String intro = send("1");
        assertTrue(intro.startsWith("CON Messy title\n1 question. Voluntary."), intro);
        String q1 = send("1");
        assertEquals("CON Q1/1. Line one Line two ?\n1. A B\n2. C\n0. Back", q1);
    }

    @Test void aLongListOfFormsOnlyShowsWhatFits() {
        db.forms.clear();
        String[] titles = {"Jobs and Employment", "Health Care Services", "Education and Skills", "Roads and Transport",
            "Water and Sanitation", "Power and Energy", "Food and Farming", "Safety and Security", "Markets and Trade",
            "Housing and Land", "Youth Programmes", "Women Programmes"};
        for (String title : titles) db.add(title, List.<String[]>of(new String[] {"Q", "Yes", "No"}));
        String menu = start();
        assertTrue(visible(menu) <= CbmSurveyFlow.MAX_SCREEN, visible(menu) + ": " + menu);
        long shown = menu.lines().filter(l -> l.matches("[1-9]\\. .*")).count();
        assertTrue(shown >= 4 && shown < titles.length, shown + ": " + menu);
        assertTrue(send(String.valueOf(shown + 1)).startsWith("CON Invalid."));   // a hidden form cannot be picked
        assertTrue(send(String.valueOf(shown)).contains(titles[(int) shown - 1]));
    }

    @Test void aFormWithNoQuestionsIsNotOpened() {
        db.forms.clear();
        long id = db.add("Empty", List.<String[]>of(new String[] {"Q", "Yes", "No"}));
        db.forms.put(id, new Form(id, "Empty", List.of()));
        start();
        assertTrue(send("1").startsWith("CON Not open.\nSURVEYS"));
    }

    // ---- the session ----

    @Test void everyKeyTheFlowWritesIsRegistered() {
        Set<String> allowed = new HashSet<>(Arrays.asList(CbmSurveyFlow.SESSION_KEYS));
        startForm("1");
        send("1", "1", "1", "1", "1", "1", "2", "0", "0", "1");
        keysWritten.removeAll(allowed);
        assertTrue(keysWritten.isEmpty(), "keys written but not in SESSION_KEYS: " + keysWritten);
    }

    @Test void clearRemovesEverything() {
        startForm("1");
        send("1", "2");
        flow.clear(session);
        assertTrue(store.isEmpty(), store.toString());
    }
}
