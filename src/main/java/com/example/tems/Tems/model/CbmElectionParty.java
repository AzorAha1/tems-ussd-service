package com.example.tems.Tems.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A political party on an election's ballot, for the result figures a supervisor sends (Election Results > Send my
 * unit's result). CBM sets these up in the database:
 *
 *   election_type   one of PRESIDENTIAL, SENATORIAL, HOUSE_OF_REPS, GOVERNORSHIP, STATE_ASSEMBLY, OTHER, or ALL for
 *                   every election that has no rows of its own
 *   party_code      the short name shown on the phone, for example APC (letters and digits, at most 8)
 *   sort_order      the order the parties are asked in; the first four active parties are asked one by one and the
 *                   votes of the rest are asked for together as "other parties"
 *   active          false takes the party off the phone without deleting it
 *
 * With no rows at all the phone asks about APC, ADC and NDC.
 */
@Entity
@Table(name = "cbm_election_party")
public class CbmElectionParty {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "election_type", nullable = false, length = 30)
    private String electionType;

    @Column(name = "party_code", nullable = false, length = 10)
    private String partyCode;

    @Column(name = "party_name", length = 120)
    private String partyName;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    public CbmElectionParty() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getElectionType() { return electionType; }
    public void setElectionType(String electionType) { this.electionType = electionType; }
    public String getPartyCode() { return partyCode; }
    public void setPartyCode(String partyCode) { this.partyCode = partyCode; }
    public String getPartyName() { return partyName; }
    public void setPartyName(String partyName) { this.partyName = partyName; }
    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
