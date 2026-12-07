package com.example.tems.Tems.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/** A question of a SurveyForm. Questions are asked in position_no order, lowest first. */
@Entity
@Table(name = "cbm_survey_question", indexes = {
    @Index(name = "idx_cbm_survey_question_form", columnList = "form_id")
})
public class SurveyQuestion {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "form_id", nullable = false)
    private Long formId;

    @Column(name = "position_no", nullable = false)
    private int position;

    /** Keep it short: the whole phone screen is only about 140 characters, options included. */
    @Column(name = "question_text", nullable = false, length = 300)
    private String questionText;

    public SurveyQuestion() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getFormId() { return formId; }
    public void setFormId(Long formId) { this.formId = formId; }
    public int getPosition() { return position; }
    public void setPosition(int position) { this.position = position; }
    public String getQuestionText() { return questionText; }
    public void setQuestionText(String questionText) { this.questionText = questionText; }
}
