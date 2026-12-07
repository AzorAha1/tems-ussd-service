package com.example.tems.Tems.model;

import java.time.LocalDateTime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Officially published election results that CBM wants shown under Election Result Collection > Election Results.
 * The election type says which menu item shows it:
 *
 *   PRESIDENTIAL, SENATORIAL, HOUSE_OF_REPS, GOVERNORSHIP, STATE_ASSEMBLY, OTHER
 *
 * For each election type the newest PUBLISHED row is shown. When there is none, the phone points people to INEC's
 * result portal instead. To take a result off the phone set published = false.
 */
@Entity
@Table(name = "cbm_election_result")
public class CbmElectionResult {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** One of the election types above (capital letters). */
    @Column(name = "election_type", nullable = false, length = 30)
    private String electionType;

    /** First line of the screen, for example "Kogi Governorship 2026". */
    @Column(name = "title", nullable = false, length = 120)
    private String title;

    /** The result text. Long text is split over several screens. */
    @Column(name = "details", length = 1500)
    private String details;

    /** Only published rows are shown. */
    @Column(name = "published", nullable = false)
    private boolean published;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    public CbmElectionResult() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getElectionType() { return electionType; }
    public void setElectionType(String electionType) { this.electionType = electionType; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDetails() { return details; }
    public void setDetails(String details) { this.details = details; }
    public boolean isPublished() { return published; }
    public void setPublished(boolean published) { this.published = published; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
