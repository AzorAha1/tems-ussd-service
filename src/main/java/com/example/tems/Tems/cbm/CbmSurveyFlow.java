package com.example.tems.Tems.cbm;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * City Boy Movement "Questionnaire & Survey" on *7447#. It is reached from the CBM main menu.
 *
 * The forms are not in the code. The menu lists every active form in the database, each form's questions are asked
 * one screen at a time, and the answers are saved when the person confirms. Adding or changing a questionnaire is a
 * database change, not a deployment.
 *
 * It is voluntary: nothing is saved until the person chooses Submit, and 0 (Back) is always available. A phone number
 * can answer a form once. The class keeps no state of its own: the position and answers so far live in the caller's
 * session (per phone number), and the forms and answers go through the Store, so it has no dependency on Spring or the
 * database and can be tested on its own.
 *
 * Every screen is held to about 140 visible characters, because the network cuts a USSD screen off at roughly 160 to
 * 182 characters (a 168-character CBM menu failed on MTN and Glo). Since the questions are editable, an over-long
 * question or option is shortened here instead of breaking the screen.
 */
public final class CbmSurveyFlow {
    private static final Logger LOG = Logger.getLogger(CbmSurveyFlow.class.getName());

    /** The caller's per-phone session store. Setting a null value removes the key. */
    public interface Session {
        String get(String key);
        void set(String key, String value);
        /** The caller's phone number in local format (07012345678). */
        String phone();
    }

    /** Where forms are read from and answers are saved. Implemented by CbmSurveyService. */
    public interface Store {
        /** The active forms, in menu order. */
        List<FormInfo> openForms();
        /** One active form with its questions and options, or null if it is missing, closed or has no usable question. */
        Form loadForm(long formId);
        /** Whether this phone number has already submitted this form. */
        boolean hasResponded(String phone, long formId);
        /** Saves a submission. Returns false (and saves nothing) if this phone number already submitted the form. */
        boolean saveResponse(Response response);
    }

    public record FormInfo(long id, String title) {}
    public record Option(long id, String label) {}
    public record Question(long id, String text, List<Option> options) {}
    public record Form(long id, String title, List<Question> questions) {}
    /** One chosen answer, with the wording as it was shown. */
    public record Pick(long questionId, long optionId, String questionText, String optionLabel) {}
    public record Response(String phone, long formId, List<Pick> picks, LocalDateTime createdAt) {}

    /** Returned by handle() when the user backs out of the survey menu. The caller then shows the CBM main menu. */
    public static final String BACK_TO_CBM = "@CBM_MENU";

    public static final String FLOW_KEY = "cbmSurvey";
    static final String FORM_KEY = "cbmSvForm";
    static final String COUNT_KEY = "cbmSvN";
    static final String POS_KEY = "cbmSvPos";
    static final String ANS_KEY = "cbmSvAns";
    /** Every key this flow uses, so the caller can register them for session extension and reset. */
    public static final String[] SESSION_KEYS = {FLOW_KEY, FORM_KEY, COUNT_KEY, POS_KEY, ANS_KEY};

    private static final String S_MENU = "menu";
    private static final String S_INFO = "info";
    private static final String S_INTRO = "intro";
    private static final String S_QUESTION = "question";
    private static final String S_SUBMIT = "submit";

    private static final String UNAVAILABLE = "Service unavailable. Please try again later.";

    /** A screen is shortened to this many visible characters (a notice such as "Invalid." comes on top of it). */
    static final int MAX_SCREEN = 140;
    /** A question keeps at least this many characters of its text when it has to be shortened. */
    private static final int MIN_TEXT = 12;
    /** An option label is cut to this when shortening the question was not enough. */
    private static final int LABEL_CUT = 14;
    /** Choices are single keypresses, so a question has at most 9 options. */
    public static final int MAX_OPTIONS = 9;
    private static final int MENU_TITLE_CHARS = 22;
    private static final int HEAD_TITLE_CHARS = 30;

    private final Supplier<Store> storeSupplier;

    /**
     * @param storeSupplier gives the Store when it is needed (the controller's service is injected after the flow is
     *                      constructed, so it is read lazily). It may return null; the flow then says "try again later".
     */
    public CbmSurveyFlow(Supplier<Store> storeSupplier) {
        this.storeSupplier = storeSupplier;
    }

    /** Entry from the CBM main menu: always starts at the survey menu with a clean state. */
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
            case S_MENU:     return handleMenu(s, choice);
            case S_INFO:     // a one-screen message: any key returns to the survey menu
                return menuState(s, null);
            case S_INTRO:    return withForm(s, form -> handleIntro(s, form, choice));
            case S_QUESTION: return withForm(s, form -> handleQuestion(s, form, choice));
            case S_SUBMIT:   return withForm(s, form -> handleSubmit(s, form, choice));
            default:         return start(s);   // unknown state: do not trap the user
        }
    }

    // ---- the survey menu ----

    /** Shows the menu of open forms and sets the state to menu. */
    private String menuState(Session s, String notice) {
        dropForm(s);
        s.set(FLOW_KEY, S_MENU);
        List<FormInfo> forms = openForms();
        if (forms == null) return info(s, UNAVAILABLE);
        return menuScreen(shown(forms), notice);
    }

    private String menuScreen(List<FormInfo> shown, String notice) {
        StringBuilder sb = new StringBuilder("CON ");
        if (notice != null) sb.append(notice).append('\n');
        sb.append("SURVEYS\n");
        if (shown.isEmpty()) sb.append("No surveys are open now.\n");
        for (int i = 0; i < shown.size(); i++) {
            sb.append(i + 1).append(". ").append(cut(clean(shown.get(i).title()), MENU_TITLE_CHARS)).append('\n');
        }
        sb.append("0. Back");
        return sb.toString();
    }

    /** The forms that fit on the menu screen, in order. The number a person presses indexes this list. */
    private List<FormInfo> shown(List<FormInfo> forms) {
        List<FormInfo> fits = new ArrayList<>();
        for (FormInfo form : forms) {
            if (fits.size() >= MAX_OPTIONS) break;
            fits.add(form);
            if (menuScreen(fits, null).length() - 4 > MAX_SCREEN) {   // - 4: the "CON " prefix is not shown
                fits.remove(fits.size() - 1);
                break;
            }
        }
        return fits;
    }

    private String handleMenu(Session s, String choice) {
        if ("0".equals(choice)) {
            clear(s);
            return BACK_TO_CBM;
        }
        List<FormInfo> forms = openForms();
        if (forms == null) return info(s, UNAVAILABLE);
        List<FormInfo> shown = shown(forms);
        int n = digit(choice);
        if (n < 1 || n > shown.size()) return menuScreen(shown, "Invalid.");
        return openForm(s, shown.get(n - 1).id());
    }

    private String openForm(Session s, long formId) {
        Loaded loaded = load(formId);
        if (!loaded.available()) return info(s, UNAVAILABLE);
        Form form = loaded.form();
        if (form == null || form.questions().isEmpty()) return menuState(s, "Not open.");
        boolean done;
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            if (store == null) return info(s, UNAVAILABLE);
            done = store.hasResponded(s.phone(), formId);
        } catch (Exception e) {
            LOG.warning("Survey lookup failed: " + e);
            return info(s, UNAVAILABLE);
        }
        if (done) return info(s, "You have already answered this.");
        s.set(FORM_KEY, String.valueOf(formId));
        s.set(COUNT_KEY, String.valueOf(form.questions().size()));
        s.set(POS_KEY, "0");
        s.set(ANS_KEY, "");
        s.set(FLOW_KEY, S_INTRO);
        return introScreen(form, null);
    }

    // ---- the form: intro, questions, submit ----

    private String introScreen(Form form, String notice) {
        return "CON " + (notice == null ? "" : notice + "\n")
            + cut(clean(form.title()), HEAD_TITLE_CHARS) + "\n"
            + form.questions().size() + (form.questions().size() == 1 ? " question" : " questions") + ". Voluntary.\n"
            + "Used to assess public services.\n"
            + "1. Start\n"
            + "0. Back";
    }

    private String handleIntro(Session s, Form form, String choice) {
        switch (choice) {
            case "1": return ask(s, form, new ArrayList<>(), null);
            case "0": return menuState(s, null);
            default:  return introScreen(form, "Invalid.");
        }
    }

    /** Shows question number answers.size() + 1, remembering the answers so far. */
    private String ask(Session s, Form form, List<Integer> answers, String notice) {
        s.set(FLOW_KEY, S_QUESTION);
        s.set(POS_KEY, String.valueOf(answers.size()));
        s.set(ANS_KEY, join(answers));
        return questionScreen(form, answers.size(), notice);
    }

    private String handleQuestion(Session s, Form form, String choice) {
        List<Integer> answers = answers(s);
        int pos = intOr(s.get(POS_KEY), -1);
        int total = form.questions().size();
        if (pos < 0 || pos >= total || answers.size() != pos) return menuState(s, "Updated. Try again.");
        if ("0".equals(choice)) {
            if (pos == 0) {
                s.set(FLOW_KEY, S_INTRO);
                return introScreen(form, null);
            }
            return ask(s, form, new ArrayList<>(answers.subList(0, pos - 1)), null);
        }
        Question question = form.questions().get(pos);
        int n = digit(choice);
        if (n < 1 || n > Math.min(MAX_OPTIONS, question.options().size())) {
            return questionScreen(form, pos, "Invalid.");
        }
        answers.add(n);
        if (answers.size() < total) return ask(s, form, answers, null);
        return submitScreenState(s, form, answers, null);
    }

    private String submitScreenState(Session s, Form form, List<Integer> answers, String notice) {
        s.set(FLOW_KEY, S_SUBMIT);
        s.set(POS_KEY, String.valueOf(answers.size()));
        s.set(ANS_KEY, join(answers));
        return submitScreen(form, notice);
    }

    private String submitScreen(Form form, String notice) {
        return "CON " + (notice == null ? "" : notice + "\n")
            + cut(clean(form.title()), HEAD_TITLE_CHARS) + "\n"
            + "Submit your answers?\n"
            + "1. Submit\n"
            + "2. Start again\n"
            + "0. Back";
    }

    private String handleSubmit(Session s, Form form, String choice) {
        List<Integer> answers = answers(s);
        int total = form.questions().size();
        if (answers.size() != total) return menuState(s, "Updated. Try again.");
        switch (choice) {
            case "1": return submit(s, form, answers);
            case "2": return ask(s, form, new ArrayList<>(), null);
            case "0": return ask(s, form, new ArrayList<>(answers.subList(0, total - 1)), null);
            default:  return submitScreen(form, "Invalid.");
        }
    }

    private String submit(Session s, Form form, List<Integer> answers) {
        List<Pick> picks = new ArrayList<>();
        for (int i = 0; i < answers.size(); i++) {
            Question question = form.questions().get(i);
            int n = answers.get(i);
            if (n < 1 || n > Math.min(MAX_OPTIONS, question.options().size())) {
                return menuState(s, "Updated. Try again.");   // the options changed while the person was answering
            }
            Option option = question.options().get(n - 1);
            picks.add(new Pick(question.id(), option.id(), question.text(), option.label()));
        }
        boolean saved;
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            if (store == null) return submitScreen(form, "Not saved. Try again.");
            saved = store.saveResponse(new Response(s.phone(), form.id(), picks, LocalDateTime.now()));
        } catch (Exception e) {
            LOG.warning("Survey answers were not saved: " + e);
            return submitScreen(form, "Not saved. Try again.");   // the answers stay in the session
        }
        clear(s);
        return saved ? "END Thank you. Your answers were received."
                     : "END You have already answered this.";
    }

    // ---- screens that must fit ----

    /** Question screen, shortened if the (editable) wording would not fit. */
    private String questionScreen(Form form, int pos, String notice) {
        Question question = form.questions().get(pos);
        String head = "Q" + (pos + 1) + "/" + form.questions().size() + ". ";
        String text = clean(question.text());
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < Math.min(MAX_OPTIONS, question.options().size()); i++) {
            labels.add(clean(question.options().get(i).label()));
        }
        String body = questionBody(head, text, labels);
        if (body.length() > MAX_SCREEN) {
            int keep = Math.max(MIN_TEXT, text.length() - (body.length() - MAX_SCREEN) - 3);
            if (keep < text.length()) {
                text = cut(text, keep) + "...";
                body = questionBody(head, text, labels);
            }
        }
        if (body.length() > MAX_SCREEN) {
            List<String> cutLabels = new ArrayList<>();
            for (String label : labels) cutLabels.add(cut(label, LABEL_CUT));
            body = questionBody(head, text, cutLabels);
        }
        return "CON " + (notice == null ? "" : notice + "\n") + body;
    }

    private static String questionBody(String head, String text, List<String> labels) {
        StringBuilder sb = new StringBuilder(head).append(text);
        for (int i = 0; i < labels.size(); i++) sb.append('\n').append(i + 1).append(". ").append(labels.get(i));
        return sb.append("\n0. Back").toString();
    }

    private String info(Session s, String text) {
        s.set(FLOW_KEY, S_INFO);
        return "CON " + text + "\n\n0. Back";
    }

    // ---- store access ----

    /** The active forms, or null if they could not be read. */
    private List<FormInfo> openForms() {
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            if (store == null) return null;
            List<FormInfo> forms = store.openForms();
            return forms == null ? new ArrayList<>() : forms;
        } catch (Exception e) {
            LOG.warning("Survey forms could not be read: " + e);
            return null;
        }
    }

    private record Loaded(boolean available, Form form) {}

    private Loaded load(long formId) {
        try {
            Store store = storeSupplier == null ? null : storeSupplier.get();
            if (store == null) return new Loaded(false, null);
            return new Loaded(true, store.loadForm(formId));
        } catch (Exception e) {
            LOG.warning("Survey form " + formId + " could not be read: " + e);
            return new Loaded(false, null);
        }
    }

    /**
     * Runs a keypress against the form the person is in, read fresh from the store so edits made by CBM are seen. If
     * the form was closed, or its number of questions changed since the person started, they go back to the menu
     * instead of answering questions that no longer match.
     */
    private String withForm(Session s, Function<Form, String> action) {
        long formId = longOr(s.get(FORM_KEY), -1);
        int count = intOr(s.get(COUNT_KEY), -1);
        if (formId < 0 || count < 0) return start(s);
        Loaded loaded = load(formId);
        if (!loaded.available()) return info(s, UNAVAILABLE);
        Form form = loaded.form();
        if (form == null || form.questions().size() != count) return menuState(s, "Updated. Try again.");
        return action.apply(form);
    }

    private void dropForm(Session s) {
        s.set(FORM_KEY, null);
        s.set(COUNT_KEY, null);
        s.set(POS_KEY, null);
        s.set(ANS_KEY, null);
    }

    // ---- small helpers ----

    /** A single digit 1-9, or -1. Anything else (00, 01, 10, text, empty) is not a choice. */
    private static int digit(String choice) {
        return choice.length() == 1 && choice.charAt(0) >= '1' && choice.charAt(0) <= '9' ? choice.charAt(0) - '0' : -1;
    }

    private List<Integer> answers(Session s) {
        List<Integer> out = new ArrayList<>();
        String raw = s.get(ANS_KEY);
        if (raw == null || raw.isBlank()) return out;
        for (String part : raw.split(",")) {
            int n = intOr(part, -1);
            if (n > 0) out.add(n);
        }
        return out;
    }

    private static String join(List<Integer> answers) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < answers.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(answers.get(i));
        }
        return sb.toString();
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
