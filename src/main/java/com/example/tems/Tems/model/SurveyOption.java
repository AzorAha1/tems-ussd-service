package com.example.tems.Tems.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/** An answer choice of a SurveyQuestion. Shown as 1, 2, 3 ... in position_no order (at most 9 are used). */
@Entity
@Table(name = "cbm_survey_option", indexes = {
    @Index(name = "idx_cbm_survey_option_question", columnList = "question_id")
})
public class SurveyOption {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "question_id", nullable = false)
    private Long questionId;

    @Column(name = "position_no", nullable = false)
    private int position;

    @Column(name = "label", nullable = false, length = 100)
    private String label;

    public SurveyOption() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getQuestionId() { return questionId; }
    public void setQuestionId(Long questionId) { this.questionId = questionId; }
    public int getPosition() { return position; }
    public void setPosition(int position) { this.position = position; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
}
