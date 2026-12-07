package com.example.tems.Tems.model;

import java.time.LocalDateTime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One questionnaire or quick survey offered on the CBM USSD menu ("Survey"). Only forms with active = true are shown.
 * To hide a form, set active = false (do not delete it: its answers are kept against it). The questions and options
 * are in cbm_survey_question and cbm_survey_option.
 */
@Entity
@Table(name = "cbm_survey_form")
public class SurveyForm {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** A short unique name used by the seeder, for example QUESTIONNAIRE or QUICK_SURVEY. */
    @Column(name = "code", nullable = false, unique = true, length = 40)
    private String code;

    /** Shown on the menu. Keep it under about 22 characters. */
    @Column(name = "title", nullable = false, length = 60)
    private String title;

    /** QUESTIONNAIRE or SURVEY. Informational. */
    @Column(name = "kind", length = 20)
    private String kind;

    @Column(name = "active", nullable = false)
    private boolean active;

    /** Menu order, lowest first. */
    @Column(name = "sort_order")
    private int sortOrder;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    public SurveyForm() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getKind() { return kind; }
    public void setKind(String kind) { this.kind = kind; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
