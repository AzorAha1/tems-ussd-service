package com.example.tems.Tems.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.tems.Tems.cbm.CbmSurveyDefaults;
import com.example.tems.Tems.cbm.CbmSurveyFlow;
import com.example.tems.Tems.model.SurveyAnswer;
import com.example.tems.Tems.model.SurveyForm;
import com.example.tems.Tems.model.SurveyOption;
import com.example.tems.Tems.model.SurveyQuestion;
import com.example.tems.Tems.model.SurveyResponse;
import com.example.tems.Tems.repository.SurveyAnswerRepository;
import com.example.tems.Tems.repository.SurveyFormRepository;
import com.example.tems.Tems.repository.SurveyOptionRepository;
import com.example.tems.Tems.repository.SurveyQuestionRepository;
import com.example.tems.Tems.repository.SurveyResponseRepository;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Tests the service against small in-memory stand-ins for the five repositories (a real database is not needed): each
 * stand-in stores what is saved, hands out ids like the database does, and answers the few query methods the service
 * uses.
 */
class CbmSurveyServiceTest {
    private static final String ME = "07072603735";

    /** Gives a row an id (1, 2, 3 ...) the way the database does on the first save. */
    private static <T> void assignId(T row, long id) {
        try {
            Method getter = row.getClass().getMethod("getId");
            if (getter.invoke(row) == null) row.getClass().getMethod("setId", Long.class).invoke(row, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A repository that keeps rows in a list and lets each test spell out only the query methods it needs. */
    private static class Rows<T> {
        final List<T> all = new ArrayList<>();
        long nextId = 1;

        T save(T row) {
            assignId(row, nextId++);
            if (!all.contains(row)) all.add(row);
            return row;
        }
    }

    @SuppressWarnings("unchecked")
    private static <R> R repository(Class<R> type, Rows<?> rows, Handler handler) {
        InvocationHandler h = (proxy, method, args) -> {
            switch (method.getName()) {
                case "save": return ((Rows<Object>) rows).save(args[0]);
                case "saveAll": {
                    List<Object> saved = new ArrayList<>();
                    for (Object row : (Iterable<Object>) args[0]) saved.add(((Rows<Object>) rows).save(row));
                    return saved;
                }
                case "hashCode": return System.identityHashCode(proxy);
                case "equals": return proxy == args[0];
                case "toString": return type.getSimpleName() + " stand-in";
                default: return handler.handle(method.getName(), args);
            }
        };
        return (R) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, h);
    }

    private interface Handler { Object handle(String method, Object[] args); }

    private final Rows<SurveyForm> formRows = new Rows<>();
    private final Rows<SurveyQuestion> questionRows = new Rows<>();
    private final Rows<SurveyOption> optionRows = new Rows<>();
    private final Rows<SurveyResponse> responseRows = new Rows<>();
    private final Rows<SurveyAnswer> answerRows = new Rows<>();
    private CbmSurveyService service;

    @BeforeEach void setup() {
        SurveyFormRepository forms = repository(SurveyFormRepository.class, formRows, (m, a) -> {
            switch (m) {
                case "findById": {
                    Long id = (Long) a[0];
                    return formRows.all.stream().filter(f -> f.getId().equals(id)).findFirst();
                }
                case "findByActiveTrueOrderBySortOrderAscIdAsc":
                    return formRows.all.stream().filter(SurveyForm::isActive)
                        .sorted(Comparator.comparingInt(SurveyForm::getSortOrder).thenComparing(SurveyForm::getId))
                        .toList();
                case "existsByCode": return formRows.all.stream().anyMatch(f -> f.getCode().equals(a[0]));
                default: throw new UnsupportedOperationException(m);
            }
        });
        SurveyQuestionRepository questions = repository(SurveyQuestionRepository.class, questionRows, (m, a) -> {
            if (!m.equals("findByFormIdOrderByPositionAscIdAsc")) throw new UnsupportedOperationException(m);
            return questionRows.all.stream().filter(q -> q.getFormId().equals(a[0]))
                .sorted(Comparator.comparingInt(SurveyQuestion::getPosition).thenComparing(SurveyQuestion::getId))
                .toList();
        });
        SurveyOptionRepository options = repository(SurveyOptionRepository.class, optionRows, (m, a) -> {
            if (!m.equals("findByQuestionIdInOrderByPositionAscIdAsc")) throw new UnsupportedOperationException(m);
            Collection<?> ids = (Collection<?>) a[0];
            return optionRows.all.stream().filter(o -> ids.contains(o.getQuestionId()))
                .sorted(Comparator.comparingInt(SurveyOption::getPosition).thenComparing(SurveyOption::getId))
                .toList();
        });
        SurveyResponseRepository responses = repository(SurveyResponseRepository.class, responseRows, (m, a) -> {
            if (!m.equals("existsByFormIdAndPhoneNumber")) throw new UnsupportedOperationException(m);
            return responseRows.all.stream().anyMatch(r -> r.getFormId().equals(a[0]) && r.getPhoneNumber().equals(a[1]));
        });
        SurveyAnswerRepository answers = repository(SurveyAnswerRepository.class, answerRows, (m, a) -> {
            throw new UnsupportedOperationException(m);
        });
        service = new CbmSurveyService(forms, questions, options, responses, answers);
    }

    // ---- helpers to set up forms by hand ----

    private SurveyForm form(String code, String title, boolean active, int order) {
        SurveyForm f = new SurveyForm();
        f.setCode(code);
        f.setTitle(title);
        f.setKind("SURVEY");
        f.setActive(active);
        f.setSortOrder(order);
        return formRows.save(f);
    }

    private SurveyQuestion question(SurveyForm form, int position, String text, String... labels) {
        SurveyQuestion q = new SurveyQuestion();
        q.setFormId(form.getId());
        q.setPosition(position);
        q.setQuestionText(text);
        questionRows.save(q);
        for (int i = 0; i < labels.length; i++) {
            SurveyOption o = new SurveyOption();
            o.setQuestionId(q.getId());
            o.setPosition(i + 1);
            o.setLabel(labels[i]);
            optionRows.save(o);
        }
        return q;
    }

    // ---- reading ----

    @Test void openFormsAreTheActiveOnesInMenuOrder() {
        form("C", "Third", true, 3);
        form("B", "Hidden", false, 2);
        form("A", "First", true, 1);
        form("D", "Second", true, 1);   // same order as "First": the older row (lower id) goes first
        List<String> titles = new ArrayList<>();
        for (CbmSurveyFlow.FormInfo info : service.openForms()) titles.add(info.title());
        assertEquals(List.of("First", "Second", "Third"), titles);
    }

    @Test void loadFormGivesQuestionsAndOptionsInPositionOrder() {
        SurveyForm f = form("A", "Poll", true, 1);
        question(f, 2, "Second?", "Yes", "No");
        question(f, 1, "First?", "Red", "Green", "Blue");
        CbmSurveyFlow.Form loaded = service.loadForm(f.getId());
        assertEquals("Poll", loaded.title());
        assertEquals(2, loaded.questions().size());
        assertEquals("First?", loaded.questions().get(0).text());
        assertEquals(List.of("Red", "Green", "Blue"),
            loaded.questions().get(0).options().stream().map(CbmSurveyFlow.Option::label).toList());
        assertEquals("Second?", loaded.questions().get(1).text());
    }

    @Test void optionsKeepTheirPositionOrderNotTheOrderTheyWereSaved() {
        SurveyForm f = form("A", "Poll", true, 1);
        SurveyQuestion q = new SurveyQuestion();
        q.setFormId(f.getId());
        q.setPosition(1);
        q.setQuestionText("Pick?");
        questionRows.save(q);
        String[] labels = {"Third", "First", "Second"};
        int[] positions = {3, 1, 2};
        for (int i = 0; i < labels.length; i++) {
            SurveyOption o = new SurveyOption();
            o.setQuestionId(q.getId());
            o.setPosition(positions[i]);
            o.setLabel(labels[i]);
            optionRows.save(o);
        }
        assertEquals(List.of("First", "Second", "Third"),
            service.loadForm(f.getId()).questions().get(0).options().stream().map(CbmSurveyFlow.Option::label).toList());
    }

    @Test void aClosedOrMissingFormIsNull() {
        SurveyForm closed = form("A", "Closed", false, 1);
        question(closed, 1, "Q?", "Yes", "No");
        assertNull(service.loadForm(closed.getId()));
        assertNull(service.loadForm(999));
    }

    @Test void aQuestionWithFewerThanTwoOptionsIsLeftOut() {
        SurveyForm f = form("A", "Poll", true, 1);
        question(f, 1, "No choices", new String[0]);
        question(f, 2, "One choice", "Only");
        SurveyQuestion good = question(f, 3, "Good one", "Yes", "No");
        CbmSurveyFlow.Form loaded = service.loadForm(f.getId());
        assertEquals(1, loaded.questions().size());
        assertEquals(good.getId().longValue(), loaded.questions().get(0).id());
    }

    @Test void aFormWithNoUsableQuestionIsNull() {
        SurveyForm empty = form("A", "Empty", true, 1);
        assertNull(service.loadForm(empty.getId()));
        SurveyForm bad = form("B", "Bad", true, 2);
        question(bad, 1, "One choice", "Only");
        assertNull(service.loadForm(bad.getId()));
    }

    @Test void atMostNineOptionsAreUsed() {
        SurveyForm f = form("A", "Poll", true, 1);
        String[] labels = new String[12];
        for (int i = 0; i < labels.length; i++) labels[i] = "Opt" + (i + 1);
        question(f, 1, "Pick", labels);
        List<CbmSurveyFlow.Option> options = service.loadForm(f.getId()).questions().get(0).options();
        assertEquals(9, options.size());
        assertEquals("Opt9", options.get(8).label());
    }

    // ---- saving ----

    private CbmSurveyFlow.Response response(SurveyForm f, String phone) {
        CbmSurveyFlow.Form loaded = service.loadForm(f.getId());
        List<CbmSurveyFlow.Pick> picks = new ArrayList<>();
        for (CbmSurveyFlow.Question q : loaded.questions()) {
            CbmSurveyFlow.Option o = q.options().get(0);
            picks.add(new CbmSurveyFlow.Pick(q.id(), o.id(), q.text(), o.label()));
        }
        return new CbmSurveyFlow.Response(phone, f.getId(), picks, LocalDateTime.of(2026, 12, 7, 10, 30));
    }

    @Test void saveResponseStoresTheSubmissionAndEveryAnswerWithItsWording() {
        SurveyForm f = form("A", "Poll", true, 1);
        question(f, 1, "First?", "Red", "Green");
        question(f, 2, "Second?", "Yes", "No");
        assertTrue(service.saveResponse(response(f, ME)));

        assertEquals(1, responseRows.all.size());
        SurveyResponse saved = responseRows.all.get(0);
        assertEquals(f.getId(), saved.getFormId());
        assertEquals(ME, saved.getPhoneNumber());
        assertEquals(LocalDateTime.of(2026, 12, 7, 10, 30), saved.getCreatedAt());

        assertEquals(2, answerRows.all.size());
        SurveyAnswer first = answerRows.all.get(0);
        assertEquals(saved.getId(), first.getResponseId());
        assertEquals("First?", first.getQuestionText());
        assertEquals("Red", first.getOptionLabel());
        assertNotNull(first.getQuestionId());
        assertNotNull(first.getOptionId());
        assertEquals("Yes", answerRows.all.get(1).getOptionLabel());
        assertEquals(saved.getId(), answerRows.all.get(1).getResponseId());
    }

    @Test void theSamePhoneCannotAnswerTheSameFormTwice() {
        SurveyForm f = form("A", "Poll", true, 1);
        question(f, 1, "First?", "Red", "Green");
        assertFalse(service.hasResponded(ME, f.getId()));
        assertTrue(service.saveResponse(response(f, ME)));
        assertTrue(service.hasResponded(ME, f.getId()));
        assertFalse(service.saveResponse(response(f, ME)));
        assertEquals(1, responseRows.all.size());
        assertEquals(1, answerRows.all.size());
    }

    @Test void aDifferentPhoneOrADifferentFormIsStillAllowed() {
        SurveyForm a = form("A", "One", true, 1);
        SurveyForm b = form("B", "Two", true, 2);
        question(a, 1, "Q?", "Yes", "No");
        question(b, 1, "Q?", "Yes", "No");
        assertTrue(service.saveResponse(response(a, ME)));
        assertTrue(service.saveResponse(response(a, "08031234567")));
        assertTrue(service.saveResponse(response(b, ME)));
        assertFalse(service.hasResponded("08031234567", b.getId()));
        assertEquals(3, responseRows.all.size());
    }

    @Test void veryLongWordingIsCutToTheColumnSize() {
        SurveyForm f = form("A", "Poll", true, 1);
        question(f, 1, "Q?", "Yes", "No");
        CbmSurveyFlow.Response r = response(f, ME);
        CbmSurveyFlow.Pick p = r.picks().get(0);
        CbmSurveyFlow.Pick wide = new CbmSurveyFlow.Pick(p.questionId(), p.optionId(), "q".repeat(400), "o".repeat(150));
        assertTrue(service.saveResponse(new CbmSurveyFlow.Response(ME, f.getId(), List.of(wide), null)));
        assertEquals(300, answerRows.all.get(0).getQuestionText().length());
        assertEquals(100, answerRows.all.get(0).getOptionLabel().length());
        assertNotNull(responseRows.all.get(0).getCreatedAt());   // a missing time is filled in
    }

    // ---- the default forms ----

    @Test void seedingSavesTheDefaultFormsOnce() {
        assertEquals(2, service.seedDefaults());
        assertEquals(2, formRows.all.size());
        assertEquals(0, service.seedDefaults());       // second start: nothing new
        assertEquals(2, formRows.all.size());

        List<CbmSurveyFlow.FormInfo> open = service.openForms();
        assertEquals(List.of("Questionnaire", "Quick Survey"), open.stream().map(CbmSurveyFlow.FormInfo::title).toList());
        CbmSurveyFlow.Form questionnaire = service.loadForm(open.get(0).id());
        CbmSurveyFlow.Form quick = service.loadForm(open.get(1).id());
        assertEquals(6, questionnaire.questions().size());
        assertEquals(5, quick.questions().size());
        assertEquals("Biggest economic challenge?", questionnaire.questions().get(0).text());
        assertEquals(List.of("Cost of Living", "Unemployment", "Business Funding", "Accommodation", "Others"),
            questionnaire.questions().get(0).options().stream().map(CbmSurveyFlow.Option::label).toList());
        assertEquals("Community Centres", quick.questions().get(4).options().get(4).label());
    }

    @Test void seedingNeverOverwritesEditedOrHiddenForms() {
        SurveyForm edited = form("QUESTIONNAIRE", "Our own title", false, 5);
        question(edited, 1, "Our own question?", "A", "B");
        assertEquals(1, service.seedDefaults());       // only QUICK_SURVEY was missing
        assertEquals("Our own title", formRows.all.get(0).getTitle());
        assertFalse(formRows.all.get(0).isActive());
        assertEquals(1, questionRows.all.stream().filter(q -> q.getFormId().equals(edited.getId())).count());
        assertEquals(2, formRows.all.size());
    }

    @Test void aWholeVisitThroughTheRealFlowAndServiceSavesTheAnswers() {
        service.seedDefaults();
        java.util.Map<String, String> memory = new java.util.HashMap<>();
        CbmSurveyFlow.Session session = new CbmSurveyFlow.Session() {
            @Override public String get(String key) { return memory.get(key); }
            @Override public void set(String key, String value) {
                if (value == null) memory.remove(key); else memory.put(key, value);
            }
            @Override public String phone() { return ME; }
        };
        CbmSurveyFlow flow = new CbmSurveyFlow(() -> service);

        assertEquals("CON SURVEYS\n1. Questionnaire\n2. Quick Survey\n0. Back", flow.start(session));
        String last = null;
        for (String key : new String[] {"2", "1", "4", "3", "2", "1", "5", "1"}) last = flow.handle(session, key);
        assertEquals("END Thank you. Your answers were received.", last);

        assertEquals(1, responseRows.all.size());
        assertEquals(5, answerRows.all.size());
        assertEquals(ME, responseRows.all.get(0).getPhoneNumber());
        assertEquals(List.of("Not Accessible", "Fair", "Partially Aware", "Employment", "Community Centres"),
            answerRows.all.stream().map(SurveyAnswer::getOptionLabel).toList());
        assertEquals("How accessible are government services locally?", answerRows.all.get(0).getQuestionText());
        assertTrue(answerRows.all.stream().allMatch(a -> a.getResponseId().equals(responseRows.all.get(0).getId())));
        assertTrue(memory.isEmpty(), memory.toString());

        // the same phone, a second time: the form is closed to it, the other form is not
        flow.start(session);
        assertEquals("CON You have already answered this.\n\n0. Back", flow.handle(session, "2"));
        assertTrue(flow.handle(session, "0").startsWith("CON SURVEYS"));
        assertTrue(flow.handle(session, "1").startsWith("CON Questionnaire\n6 questions."));
    }

    @Test void everyDefaultFormIsUsableByTheFlow() {
        for (CbmSurveyDefaults.FormDef def : CbmSurveyDefaults.FORMS) {
            assertFalse(def.title().isBlank());
            assertTrue(def.title().length() <= 22, def.title());
            for (CbmSurveyDefaults.QuestionDef q : def.questions()) {
                assertTrue(q.options().size() >= 2 && q.options().size() <= 9, q.text());
            }
        }
    }
}
