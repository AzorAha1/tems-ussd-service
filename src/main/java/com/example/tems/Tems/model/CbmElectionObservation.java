package com.example.tems.Tems.model;

import java.time.LocalDateTime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/**
 * An election day observation sent over USSD by an AUTHORIZED City Boy Movement polling-unit supervisor (Election
 * Result Collection, "Observations"): when materials or officials arrived, when accreditation and voting started and
 * ended, or a free-text observation. The supervisor's registered details are copied in, so the record still reads
 * correctly if the supervisor row is later changed. New observations are NEW; CBM can set status to REVIEWED.
 */
@Entity
@Table(name = "cbm_election_observation", indexes = {
    @Index(name = "idx_cbm_election_observation_phone", columnList = "phone_number")
})
public class CbmElectionObservation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** For example CBM-OBS1001. */
    @Column(name = "reference", unique = true)
    private String reference;

    @Column(name = "phone_number", nullable = false)
    private String phoneNumber;

    /** The reporting supervisor's own reference, for example CBM-SV1001. */
    @Column(name = "supervisor_reference")
    private String supervisorReference;

    @Column(name = "supervisor_name")
    private String supervisorName;

    /** CONFIRMED or NOT_CONFIRMED, as it was on the supervisor's registration. */
    @Column(name = "member_check")
    private String memberCheck;

    @Column(name = "state")
    private String state;

    @Column(name = "lga")
    private String lga;

    @Column(name = "ward")
    private String ward;

    /** The supervisor's registered polling unit, State/LGA/Ward/Unit. */
    @Column(name = "pu_code")
    private String puCode;

    /** What was observed, for example "Arrival of Materials" or "Close of Voting". */
    @Column(name = "observation_type", nullable = false)
    private String observationType;

    /** The time (24-hour HH:mm, for example 08:30) for the time observations, or the text for Other Observations. */
    @Column(name = "observation_value", length = 500)
    private String observationValue;

    /** NEW or REVIEWED. */
    @Column(name = "status", nullable = false)
    private String status;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    /** Set by whoever changes the status. */
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public CbmElectionObservation() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getReference() { return reference; }
    public void setReference(String reference) { this.reference = reference; }
    public String getPhoneNumber() { return phoneNumber; }
    public void setPhoneNumber(String phoneNumber) { this.phoneNumber = phoneNumber; }
    public String getSupervisorReference() { return supervisorReference; }
    public void setSupervisorReference(String supervisorReference) { this.supervisorReference = supervisorReference; }
    public String getSupervisorName() { return supervisorName; }
    public void setSupervisorName(String supervisorName) { this.supervisorName = supervisorName; }
    public String getMemberCheck() { return memberCheck; }
    public void setMemberCheck(String memberCheck) { this.memberCheck = memberCheck; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public String getLga() { return lga; }
    public void setLga(String lga) { this.lga = lga; }
    public String getWard() { return ward; }
    public void setWard(String ward) { this.ward = ward; }
    public String getPuCode() { return puCode; }
    public void setPuCode(String puCode) { this.puCode = puCode; }
    public String getObservationType() { return observationType; }
    public void setObservationType(String observationType) { this.observationType = observationType; }
    public String getObservationValue() { return observationValue; }
    public void setObservationValue(String observationValue) { this.observationValue = observationValue; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
