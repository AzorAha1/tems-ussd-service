package com.example.tems.Tems.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One INEC polling unit (table cbm_polling_unit, loaded once from INEC's list by load_polling_units.sql). The service
 * only reads it. The code is State/LGA/Ward/Unit, for example 24/01/01/003.
 */
@Entity
@Table(name = "cbm_polling_unit")
public class CbmPollingUnit {
    @Id
    private Long id;

    @Column(name = "zone")
    private String zone;

    @Column(name = "state_code")
    private String stateCode;

    @Column(name = "state_name")
    private String stateName;

    @Column(name = "lga_code")
    private String lgaCode;

    @Column(name = "lga_name")
    private String lgaName;

    @Column(name = "ward_code")
    private String wardCode;

    @Column(name = "ward_name")
    private String wardName;

    @Column(name = "pu_code")
    private String puCode;

    @Column(name = "pu_name")
    private String puName;

    /** As INEC writes it: 24/01/01/003. */
    @Column(name = "full_code")
    private String fullCode;

    /** The same code as typed on a phone keypad: 240101003. */
    @Column(name = "digits_code")
    private String digitsCode;

    public CbmPollingUnit() {}

    public Long getId() { return id; }
    public String getZone() { return zone; }
    public String getStateCode() { return stateCode; }
    public String getStateName() { return stateName; }
    public String getLgaCode() { return lgaCode; }
    public String getLgaName() { return lgaName; }
    public String getWardCode() { return wardCode; }
    public String getWardName() { return wardName; }
    public String getPuCode() { return puCode; }
    public String getPuName() { return puName; }
    public String getFullCode() { return fullCode; }
    public String getDigitsCode() { return digitsCode; }

    public void setId(Long id) { this.id = id; }
    public void setZone(String zone) { this.zone = zone; }
    public void setStateCode(String stateCode) { this.stateCode = stateCode; }
    public void setStateName(String stateName) { this.stateName = stateName; }
    public void setLgaCode(String lgaCode) { this.lgaCode = lgaCode; }
    public void setLgaName(String lgaName) { this.lgaName = lgaName; }
    public void setWardCode(String wardCode) { this.wardCode = wardCode; }
    public void setWardName(String wardName) { this.wardName = wardName; }
    public void setPuCode(String puCode) { this.puCode = puCode; }
    public void setPuName(String puName) { this.puName = puName; }
    public void setFullCode(String fullCode) { this.fullCode = fullCode; }
    public void setDigitsCode(String digitsCode) { this.digitsCode = digitsCode; }
}
