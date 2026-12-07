package com.example.tems.Tems.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One published item shown under "City Boy Activities" on the CBM USSD menu. The kind of item is the category:
 *
 *   TOUR_CURRENT   Nationwide Tours > Current Tour Location
 *   TOUR_NEXT      Nationwide Tours > Next Scheduled Location
 *   TOUR_SCHEDULE  Nationwide Tours > Tour Schedule (a date in the past is hidden automatically)
 *   TOUR_PREVIOUS  Nationwide Tours > Previous Tour Locations
 *   TOUR_REPORT    Nationwide Tours > Tour Reports
 *   STATE          State Activities (the state column says which state)
 *   EVENT          Upcoming Events (a date in the past is hidden automatically)
 *   ENGAGEMENT     Recent Engagements
 *   COMMUNITY      Community & Humanitarian Activities
 *   REPORT         Activity Reports
 *
 * Only rows with published = true are shown. To take an item off the menu set published = false (do not delete it).
 */
@Entity
@Table(name = "cbm_activity")
public class CbmActivity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** One of the category names above (capital letters). */
    @Column(name = "category", nullable = false, length = 30)
    private String category;

    /** Shown in the lists. Keep it under about 20 characters; longer titles are shortened on the phone. */
    @Column(name = "title", nullable = false, length = 120)
    private String title;

    /** Only for category STATE: the state name, for example Lagos. */
    @Column(name = "state", length = 40)
    private String state;

    /** The date of the event, tour stop or engagement. Optional. */
    @Column(name = "activity_date")
    private LocalDate activityDate;

    @Column(name = "venue", length = 150)
    private String venue;

    /** The text people read. Optional. Long text is split over several screens. */
    @Column(name = "details", length = 1500)
    private String details;

    /** Only published items are shown. */
    @Column(name = "published", nullable = false)
    private boolean published;

    /** Order within a list (lowest first) for categories that are not sorted by date. */
    @Column(name = "sort_order")
    private int sortOrder;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    public CbmActivity() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public LocalDate getActivityDate() { return activityDate; }
    public void setActivityDate(LocalDate activityDate) { this.activityDate = activityDate; }
    public String getVenue() { return venue; }
    public void setVenue(String venue) { this.venue = venue; }
    public String getDetails() { return details; }
    public void setDetails(String details) { this.details = details; }
    public boolean isPublished() { return published; }
    public void setPublished(boolean published) { this.published = published; }
    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
