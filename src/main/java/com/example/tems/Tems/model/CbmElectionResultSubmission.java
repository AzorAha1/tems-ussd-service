package com.example.tems.Tems.model;

import java.time.LocalDateTime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * A polling unit result sent over USSD by an AUTHORIZED City Boy Movement supervisor (Election Results > Send my
 * unit's result). It is an independent submission from the unit, not an official result: nothing here is ever shown
 * as one. Rows are never changed by the phone. A correction, when it exists, is a new row that points at this one, so
 * the original stays.
 *
 * status:  NEW      received, and the figures add up
 *          FLAGGED  received, but the figures did not add up (see flags): CBM should look at it first
 *          VERIFIED set by CBM after comparing it with the official result
 *
 * A cancelled poll is recorded as cancelled = true with no figures, separately from rejected votes.
 * One submission per phone number per election type.
 */
@Entity
@Table(name = "cbm_election_result_submission",
    uniqueConstraints = {@UniqueConstraint(name = "uq_cbm_result_phone_election",
        columnNames = {"phone_number", "election_type"})},
    indexes = {@Index(name = "idx_cbm_result_pu", columnList = "pu_code")})
public class CbmElectionResultSubmission {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** For example CBM-RES1001. */
    @Column(name = "reference", unique = true)
    private String reference;

    @Column(name = "phone_number", nullable = false)
    private String phoneNumber;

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
    @Column(name = "pu_code", nullable = false)
    private String puCode;

    /** PRESIDENTIAL, SENATORIAL, HOUSE_OF_REPS, GOVERNORSHIP, STATE_ASSEMBLY or OTHER. */
    @Column(name = "election_type", nullable = false, length = 30)
    private String electionType;

    /** Always SUPERVISOR: this table never holds official results. */
    @Column(name = "source", nullable = false, length = 30)
    private String source;

    @Column(name = "cancelled", nullable = false)
    private boolean cancelled;

    @Column(name = "registered_voters")
    private Integer registeredVoters;

    @Column(name = "accredited_voters")
    private Integer accreditedVoters;

    @Column(name = "votes_cast")
    private Integer votesCast;

    @Column(name = "valid_votes")
    private Integer validVotes;

    @Column(name = "rejected_votes")
    private Integer rejectedVotes;

    /** The listed parties' votes, for example APC=400;ADC=200;NDC=150. */
    @Column(name = "party_votes", length = 300)
    private String partyVotes;

    /** The votes of every party that was not listed, together. */
    @Column(name = "other_votes")
    private Integer otherVotes;

    /** What did not add up, for example VALID+REJECTED!=CAST;PARTIES!=VALID. Empty when everything did. */
    @Column(name = "flags", length = 200)
    private String flags;

    @Column(name = "status", nullable = false)
    private String status;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    /** Set by whoever changes the status. */
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public CbmElectionResultSubmission() {}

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
    public String getElectionType() { return electionType; }
    public void setElectionType(String electionType) { this.electionType = electionType; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public boolean isCancelled() { return cancelled; }
    public void setCancelled(boolean cancelled) { this.cancelled = cancelled; }
    public Integer getRegisteredVoters() { return registeredVoters; }
    public void setRegisteredVoters(Integer registeredVoters) { this.registeredVoters = registeredVoters; }
    public Integer getAccreditedVoters() { return accreditedVoters; }
    public void setAccreditedVoters(Integer accreditedVoters) { this.accreditedVoters = accreditedVoters; }
    public Integer getVotesCast() { return votesCast; }
    public void setVotesCast(Integer votesCast) { this.votesCast = votesCast; }
    public Integer getValidVotes() { return validVotes; }
    public void setValidVotes(Integer validVotes) { this.validVotes = validVotes; }
    public Integer getRejectedVotes() { return rejectedVotes; }
    public void setRejectedVotes(Integer rejectedVotes) { this.rejectedVotes = rejectedVotes; }
    public String getPartyVotes() { return partyVotes; }
    public void setPartyVotes(String partyVotes) { this.partyVotes = partyVotes; }
    public Integer getOtherVotes() { return otherVotes; }
    public void setOtherVotes(Integer otherVotes) { this.otherVotes = otherVotes; }
    public String getFlags() { return flags; }
    public void setFlags(String flags) { this.flags = flags; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
