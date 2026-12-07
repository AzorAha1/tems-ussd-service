package com.example.tems.Tems.service;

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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads the CBM questionnaires and quick surveys from the database for the USSD flow (CbmSurveyFlow) and saves what
 * people answer. The first start also saves the default questionnaire and quick survey (CbmSurveyDefaults).
 */
@Service
public class CbmSurveyService implements CbmSurveyFlow.Store {
    private final SurveyFormRepository forms;
    private final SurveyQuestionRepository questions;
    private final SurveyOptionRepository options;
    private final SurveyResponseRepository responses;
    private final SurveyAnswerRepository answers;

    public CbmSurveyService(SurveyFormRepository forms, SurveyQuestionRepository questions,
                            SurveyOptionRepository options, SurveyResponseRepository responses,
                            SurveyAnswerRepository answers) {
        this.forms = forms;
        this.questions = questions;
        this.options = options;
        this.responses = responses;
        this.answers = answers;
    }

    @Override
    @Transactional(readOnly = true)
    public List<CbmSurveyFlow.FormInfo> openForms() {
        List<CbmSurveyFlow.FormInfo> out = new ArrayList<>();
        for (SurveyForm form : forms.findByActiveTrueOrderBySortOrderAscIdAsc()) {
            out.add(new CbmSurveyFlow.FormInfo(form.getId(), form.getTitle()));
        }
        return out;
    }

    /**
     * The form with its questions and options in order. A question needs at least two options to be a choice, so
     * one with fewer is left out; a form left with no question is treated as closed. At most 9 options are used.
     */
    @Override
    @Transactional(readOnly = true)
    public CbmSurveyFlow.Form loadForm(long formId) {
        Optional<SurveyForm> found = forms.findById(formId);
        if (found.isEmpty() || !found.get().isActive()) return null;
        List<SurveyQuestion> rows = questions.findByFormIdOrderByPositionAscIdAsc(formId);
        if (rows.isEmpty()) return null;

        List<Long> ids = new ArrayList<>();
        for (SurveyQuestion q : rows) ids.add(q.getId());
        Map<Long, List<CbmSurveyFlow.Option>> byQuestion = new LinkedHashMap<>();
        for (SurveyOption o : options.findByQuestionIdInOrderByPositionAscIdAsc(ids)) {
            byQuestion.computeIfAbsent(o.getQuestionId(), k -> new ArrayList<>())
                .add(new CbmSurveyFlow.Option(o.getId(), o.getLabel()));
        }

        List<CbmSurveyFlow.Question> usable = new ArrayList<>();
        for (SurveyQuestion q : rows) {
            List<CbmSurveyFlow.Option> choices = byQuestion.getOrDefault(q.getId(), List.of());
            if (choices.size() < 2) continue;
            if (choices.size() > CbmSurveyFlow.MAX_OPTIONS) choices = choices.subList(0, CbmSurveyFlow.MAX_OPTIONS);
            usable.add(new CbmSurveyFlow.Question(q.getId(), q.getQuestionText(), List.copyOf(choices)));
        }
        if (usable.isEmpty()) return null;
        return new CbmSurveyFlow.Form(formId, found.get().getTitle(), List.copyOf(usable));
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasResponded(String phone, long formId) {
        return responses.existsByFormIdAndPhoneNumber(formId, phone);
    }

    /** Saves the submission and its answers in one transaction. False (nothing saved) if the phone already answered. */
    @Override
    @Transactional
    public boolean saveResponse(CbmSurveyFlow.Response response) {
        if (responses.existsByFormIdAndPhoneNumber(response.formId(), response.phone())) return false;

        SurveyResponse entity = new SurveyResponse();
        entity.setFormId(response.formId());
        entity.setPhoneNumber(response.phone());
        entity.setCreatedAt(response.createdAt() == null ? LocalDateTime.now() : response.createdAt());
        SurveyResponse saved = responses.save(entity);

        List<SurveyAnswer> rows = new ArrayList<>();
        for (CbmSurveyFlow.Pick pick : response.picks()) {
            SurveyAnswer answer = new SurveyAnswer();
            answer.setResponseId(saved.getId());
            answer.setQuestionId(pick.questionId());
            answer.setOptionId(pick.optionId());
            answer.setQuestionText(limit(pick.questionText(), 300));
            answer.setOptionLabel(limit(pick.optionLabel(), 100));
            rows.add(answer);
        }
        answers.saveAll(rows);
        return true;
    }

    /**
     * Saves the default forms that are missing (matched by code) and returns how many it created. Forms already in
     * the database are left exactly as they are, so edits made there are never overwritten.
     */
    @Transactional
    public int seedDefaults() {
        int created = 0;
        for (CbmSurveyDefaults.FormDef def : CbmSurveyDefaults.FORMS) {
            if (forms.existsByCode(def.code())) continue;
            SurveyForm form = new SurveyForm();
            form.setCode(def.code());
            form.setTitle(def.title());
            form.setKind(def.kind());
            form.setActive(true);
            form.setSortOrder(def.sortOrder());
            form.setCreatedAt(LocalDateTime.now());
            SurveyForm savedForm = forms.save(form);

            int qn = 1;
            for (CbmSurveyDefaults.QuestionDef qd : def.questions()) {
                SurveyQuestion question = new SurveyQuestion();
                question.setFormId(savedForm.getId());
                question.setPosition(qn++);
                question.setQuestionText(qd.text());
                SurveyQuestion savedQuestion = questions.save(question);

                int on = 1;
                for (String label : qd.options()) {
                    SurveyOption option = new SurveyOption();
                    option.setQuestionId(savedQuestion.getId());
                    option.setPosition(on++);
                    option.setLabel(label);
                    options.save(option);
                }
            }
            created++;
        }
        return created;
    }

    private static String limit(String text, int max) {
        if (text == null) return null;
        return text.length() <= max ? text : text.substring(0, max);
    }
}
