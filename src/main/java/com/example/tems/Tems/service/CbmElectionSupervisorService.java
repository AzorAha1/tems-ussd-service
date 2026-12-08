package com.example.tems.Tems.service;

import com.example.tems.Tems.cbm.CbmElectionFlow;
import com.example.tems.Tems.client.CbmApiClient;
import com.example.tems.Tems.model.CbmElectionIncident;
import com.example.tems.Tems.model.CbmElectionObservation;
import com.example.tems.Tems.model.CbmElectionParty;
import com.example.tems.Tems.model.CbmElectionResult;
import com.example.tems.Tems.model.CbmElectionResultSubmission;
import com.example.tems.Tems.model.CbmElectionSupervisor;
import com.example.tems.Tems.model.CbmPollingUnit;
import com.example.tems.Tems.repository.CbmElectionIncidentRepository;
import com.example.tems.Tems.repository.CbmElectionObservationRepository;
import com.example.tems.Tems.repository.CbmElectionPartyRepository;
import com.example.tems.Tems.repository.CbmElectionResultRepository;
import com.example.tems.Tems.repository.CbmElectionResultSubmissionRepository;
import com.example.tems.Tems.repository.CbmElectionSupervisorRepository;
import com.example.tems.Tems.repository.CbmPollingUnitRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Saves and looks up CBM polling-unit supervisors, their incident reports and election day observations for the USSD
 * flow (CbmElectionFlow), reads the published election results, and asks CBM whether a City Boy Registration ID
 * exists. Reference numbers are built from the row's id, so they are unique without any extra counter:
 * CBM-SV1001 (supervisor), CBM-INC1001 (incident), CBM-OBS1001 (observation), CBM-RES1001 (polling unit result).
 */
@Service
public class CbmElectionSupervisorService implements CbmElectionFlow.Store {
    private final CbmElectionSupervisorRepository repository;
    private final CbmApiClient cbmApiClient;
    private final CbmElectionIncidentRepository incidentRepository;
    private final CbmElectionObservationRepository observationRepository;
    private final CbmElectionResultRepository resultRepository;
    private final CbmPollingUnitRepository pollingUnitRepository;
    private final CbmElectionPartyRepository partyRepository;
    private final CbmElectionResultSubmissionRepository resultSubmissionRepository;

    /** Without an incident repository (as built in older tests), saving an incident fails instead of guessing. */
    public CbmElectionSupervisorService(CbmElectionSupervisorRepository repository, CbmApiClient cbmApiClient) {
        this(repository, cbmApiClient, null, null, null);
    }

    public CbmElectionSupervisorService(CbmElectionSupervisorRepository repository, CbmApiClient cbmApiClient,
                                        CbmElectionIncidentRepository incidentRepository) {
        this(repository, cbmApiClient, incidentRepository, null, null);
    }

    public CbmElectionSupervisorService(CbmElectionSupervisorRepository repository, CbmApiClient cbmApiClient,
                                        CbmElectionIncidentRepository incidentRepository,
                                        CbmElectionObservationRepository observationRepository,
                                        CbmElectionResultRepository resultRepository) {
        this(repository, cbmApiClient, incidentRepository, observationRepository, resultRepository, null);
    }

    public CbmElectionSupervisorService(CbmElectionSupervisorRepository repository, CbmApiClient cbmApiClient,
                                        CbmElectionIncidentRepository incidentRepository,
                                        CbmElectionObservationRepository observationRepository,
                                        CbmElectionResultRepository resultRepository,
                                        CbmPollingUnitRepository pollingUnitRepository) {
        this(repository, cbmApiClient, incidentRepository, observationRepository, resultRepository,
            pollingUnitRepository, null, null);
    }

    @Autowired
    public CbmElectionSupervisorService(CbmElectionSupervisorRepository repository, CbmApiClient cbmApiClient,
                                        CbmElectionIncidentRepository incidentRepository,
                                        CbmElectionObservationRepository observationRepository,
                                        CbmElectionResultRepository resultRepository,
                                        CbmPollingUnitRepository pollingUnitRepository,
                                        CbmElectionPartyRepository partyRepository,
                                        CbmElectionResultSubmissionRepository resultSubmissionRepository) {
        this.partyRepository = partyRepository;
        this.resultSubmissionRepository = resultSubmissionRepository;
        this.repository = repository;
        this.cbmApiClient = cbmApiClient;
        this.incidentRepository = incidentRepository;
        this.observationRepository = observationRepository;
        this.resultRepository = resultRepository;
        this.pollingUnitRepository = pollingUnitRepository;
    }

    /**
     * The polling unit with this code (24/01/01/003 form) from INEC's list, or null when it is not on the list. Without
     * the polling unit table wired in, nothing is on the list, so the supervisor carries on by typing the LGA and ward.
     */
    @Override
    @Transactional(readOnly = true)
    public CbmElectionFlow.PollingUnit findPollingUnit(String code) {
        if (pollingUnitRepository == null || code == null) return null;
        return pollingUnitRepository.findByFullCode(code.trim())
            .map((CbmPollingUnit p) -> new CbmElectionFlow.PollingUnit(p.getFullCode(), p.getLgaName(), p.getWardName(),
                p.getPuName()))
            .orElse(null);
    }

    /** Saves the registration and returns its reference. Both writes happen in one transaction. */
    @Override
    @Transactional
    public String save(CbmElectionFlow.Supervisor s) {
        CbmElectionSupervisor entity = new CbmElectionSupervisor();
        entity.setPhoneNumber(s.phone());
        entity.setFullName(s.fullName());
        entity.setMemberId(s.memberId());
        entity.setMemberCheck(s.memberCheck());
        entity.setMemberStatus(s.memberStatus());
        entity.setState(s.state());
        entity.setLga(s.lga());
        entity.setWard(s.ward());
        entity.setPuCode(s.puCode());
        entity.setStatus(s.status() == null ? CbmElectionFlow.STATUS_PENDING : s.status());
        entity.setCreatedAt(s.createdAt());

        CbmElectionSupervisor saved = repository.save(entity);
        String reference = "CBM-SV" + (1000 + saved.getId());
        saved.setReference(reference);
        repository.save(saved);
        return reference;
    }

    /** Saves an incident report and returns its reference (CBM-INC1001 ...). Both writes happen in one transaction. */
    @Override
    @Transactional
    public String saveIncident(CbmElectionFlow.Incident incident) {
        if (incidentRepository == null) throw new IllegalStateException("incident repository is not available");
        CbmElectionIncident entity = new CbmElectionIncident();
        entity.setPhoneNumber(incident.phone());
        entity.setSupervisorReference(incident.supervisorReference());
        entity.setSupervisorName(incident.supervisorName());
        entity.setMemberCheck(incident.memberCheck());
        entity.setState(incident.state());
        entity.setLga(incident.lga());
        entity.setWard(incident.ward());
        entity.setPuCode(incident.puCode());
        entity.setIncidentType(incident.type());
        entity.setDescription(incident.description());
        entity.setStatus(CbmElectionFlow.INCIDENT_NEW);
        entity.setCreatedAt(incident.createdAt());

        CbmElectionIncident saved = incidentRepository.save(entity);
        String reference = "CBM-INC" + (1000 + saved.getId());
        saved.setReference(reference);
        incidentRepository.save(saved);
        return reference;
    }

    /** Saves an election day observation and returns its reference (CBM-OBS1001 ...). Both writes are one transaction. */
    @Override
    @Transactional
    public String saveObservation(CbmElectionFlow.Observation observation) {
        if (observationRepository == null) throw new IllegalStateException("observation repository is not available");
        CbmElectionObservation entity = new CbmElectionObservation();
        entity.setPhoneNumber(observation.phone());
        entity.setSupervisorReference(observation.supervisorReference());
        entity.setSupervisorName(observation.supervisorName());
        entity.setMemberCheck(observation.memberCheck());
        entity.setState(observation.state());
        entity.setLga(observation.lga());
        entity.setWard(observation.ward());
        entity.setPuCode(observation.puCode());
        entity.setObservationType(observation.type());
        entity.setObservationValue(observation.value());
        entity.setStatus(CbmElectionFlow.OBSERVATION_NEW);
        entity.setCreatedAt(observation.createdAt());

        CbmElectionObservation saved = observationRepository.save(entity);
        String reference = "CBM-OBS" + (1000 + saved.getId());
        saved.setReference(reference);
        observationRepository.save(saved);
        return reference;
    }

    /**
     * The parties to ask about for an election type, in order: the active rows for that type, or, when it has none, the
     * active rows for ALL. Empty when nothing is set up (the flow then asks about its default parties).
     */
    @Override
    @Transactional(readOnly = true)
    public List<CbmElectionFlow.Party> listParties(String electionType) {
        List<CbmElectionFlow.Party> out = new ArrayList<>();
        if (partyRepository == null || electionType == null) return out;
        List<CbmElectionParty> rows = partyRepository
            .findByElectionTypeIgnoreCaseAndActiveTrueOrderBySortOrderAscIdAsc(electionType.trim().toUpperCase(Locale.ROOT));
        if (rows == null || rows.isEmpty()) {
            rows = partyRepository.findByElectionTypeIgnoreCaseAndActiveTrueOrderBySortOrderAscIdAsc("ALL");
        }
        if (rows == null) return out;
        for (CbmElectionParty row : rows) {
            if (row.getPartyCode() == null || row.getPartyCode().isBlank()) continue;
            String code = row.getPartyCode().trim();
            String name = row.getPartyName() == null || row.getPartyName().isBlank() ? code : row.getPartyName();
            out.add(new CbmElectionFlow.Party(code, name));
        }
        return out;
    }

    /** Saves a supervisor's result and returns its reference (CBM-RES1001 ...). Both writes are one transaction. */
    @Override
    @Transactional
    public String saveResult(CbmElectionFlow.ResultSubmission result) {
        if (resultSubmissionRepository == null) throw new IllegalStateException("result repository is not available");
        CbmElectionResultSubmission entity = new CbmElectionResultSubmission();
        entity.setPhoneNumber(result.phone());
        entity.setSupervisorReference(result.supervisorReference());
        entity.setSupervisorName(result.supervisorName());
        entity.setMemberCheck(result.memberCheck());
        entity.setState(result.state());
        entity.setLga(result.lga());
        entity.setWard(result.ward());
        entity.setPuCode(result.puCode());
        entity.setElectionType(result.electionType());
        entity.setSource("SUPERVISOR");
        entity.setCancelled(result.cancelled());
        entity.setRegisteredVoters(result.registered());
        entity.setAccreditedVoters(result.accredited());
        entity.setVotesCast(result.votesCast());
        entity.setValidVotes(result.validVotes());
        entity.setRejectedVotes(result.rejectedVotes());
        if (result.partyVotes() != null && !result.partyVotes().isEmpty()) {
            StringBuilder parties = new StringBuilder();
            for (Map.Entry<String, Integer> vote : result.partyVotes().entrySet()) {
                if (parties.length() > 0) parties.append(';');
                parties.append(vote.getKey()).append('=').append(vote.getValue());
            }
            entity.setPartyVotes(parties.toString());
        }
        entity.setOtherVotes(result.otherVotes());
        boolean flagged = result.flags() != null && !result.flags().isBlank();
        entity.setFlags(flagged ? result.flags() : null);
        entity.setStatus(flagged ? CbmElectionFlow.RESULT_FLAGGED : CbmElectionFlow.RESULT_NEW);
        entity.setCreatedAt(result.createdAt());

        CbmElectionResultSubmission saved = resultSubmissionRepository.save(entity);
        String reference = "CBM-RES" + (1000 + saved.getId());
        saved.setReference(reference);
        resultSubmissionRepository.save(saved);
        return reference;
    }

    /** The result this phone number already sent for the election type (PRESIDENTIAL ...), or null. */
    @Override
    @Transactional(readOnly = true)
    public CbmElectionFlow.Submission findResult(String phone, String electionType) {
        if (resultSubmissionRepository == null || phone == null || electionType == null) return null;
        return resultSubmissionRepository
            .findFirstByPhoneNumberAndElectionTypeOrderByIdAsc(phone, electionType.trim().toUpperCase(Locale.ROOT))
            .map(e -> new CbmElectionFlow.Submission(CbmElectionFlow.KIND_RESULT, e.getReference(), e.getStatus(),
                e.getCreatedAt()))
            .orElse(null);
    }

    /** The newest published result for an election type (PRESIDENTIAL ...), or null if there is none. */
    @Override
    @Transactional(readOnly = true)
    public CbmElectionFlow.PublishedResult publishedResult(String electionType) {
        if (resultRepository == null || electionType == null) return null;
        CbmElectionResult newest = null;
        for (CbmElectionResult row : resultRepository
                .findByElectionTypeIgnoreCaseAndPublishedTrue(electionType.trim().toUpperCase(Locale.ROOT))) {
            if (row.getTitle() == null || row.getTitle().isBlank()) continue;
            if (newest == null || row.getId() > newest.getId()) newest = row;
        }
        return newest == null ? null : new CbmElectionFlow.PublishedResult(newest.getTitle(), newest.getDetails());
    }

    /**
     * A submission (registration, incident report, observation or result) looked up by its reference. It is only found when it
     * was sent from this phone number, so a reference alone does not show anyone else's submission.
     */
    @Override
    @Transactional(readOnly = true)
    public CbmElectionFlow.Submission findSubmission(String phone, String reference) {
        if (phone == null || reference == null) return null;
        String ref = reference.trim().toUpperCase(Locale.ROOT);
        if (ref.startsWith("CBM-SV")) {
            return repository.findByPhoneNumber(phone).filter(e -> ref.equals(e.getReference()))
                .map(e -> new CbmElectionFlow.Submission(CbmElectionFlow.KIND_REGISTRATION, e.getReference(),
                    e.getStatus(), e.getCreatedAt()))
                .orElse(null);
        }
        if (ref.startsWith("CBM-INC")) {
            if (incidentRepository == null) return null;
            return incidentRepository.findByReferenceAndPhoneNumber(ref, phone)
                .map(e -> new CbmElectionFlow.Submission(CbmElectionFlow.KIND_INCIDENT, e.getReference(),
                    e.getStatus(), e.getCreatedAt()))
                .orElse(null);
        }
        if (ref.startsWith("CBM-RES")) {
            if (resultSubmissionRepository == null) return null;
            return resultSubmissionRepository.findByReferenceAndPhoneNumber(ref, phone)
                .map(e -> new CbmElectionFlow.Submission(CbmElectionFlow.KIND_RESULT, e.getReference(),
                    e.getStatus(), e.getCreatedAt()))
                .orElse(null);
        }
        if (ref.startsWith("CBM-OBS")) {
            if (observationRepository == null) return null;
            return observationRepository.findByReferenceAndPhoneNumber(ref, phone)
                .map(e -> new CbmElectionFlow.Submission(CbmElectionFlow.KIND_OBSERVATION, e.getReference(),
                    e.getStatus(), e.getCreatedAt()))
                .orElse(null);
        }
        return null;
    }

    /** The LGAs of a state (two-digit code) from INEC's list, in code order. Empty when there is nothing to list. */
    @Override
    @Transactional(readOnly = true)
    public List<CbmElectionFlow.Place> listLgas(String stateCode) {
        if (pollingUnitRepository == null || stateCode == null) return new ArrayList<>();
        return places(pollingUnitRepository.findLgas(stateCode.trim()));
    }

    /** The wards of an LGA from INEC's list, in code order. Empty when there is nothing to list. */
    @Override
    @Transactional(readOnly = true)
    public List<CbmElectionFlow.Place> listWards(String stateCode, String lgaCode) {
        if (pollingUnitRepository == null || stateCode == null || lgaCode == null) return new ArrayList<>();
        return places(pollingUnitRepository.findWards(stateCode.trim(), lgaCode.trim()));
    }

    /** The polling units of a ward from INEC's list, in code order. Empty when there is nothing to list. */
    @Override
    @Transactional(readOnly = true)
    public List<CbmElectionFlow.PollingUnit> listUnits(String stateCode, String lgaCode, String wardCode) {
        List<CbmElectionFlow.PollingUnit> out = new ArrayList<>();
        if (pollingUnitRepository == null || stateCode == null || lgaCode == null || wardCode == null) return out;
        for (CbmPollingUnit p : pollingUnitRepository.findByStateCodeAndLgaCodeAndWardCodeOrderByPuCode(
                stateCode.trim(), lgaCode.trim(), wardCode.trim())) {
            out.add(new CbmElectionFlow.PollingUnit(p.getFullCode(), p.getLgaName(), p.getWardName(), p.getPuName()));
        }
        return out;
    }

    private static List<CbmElectionFlow.Place> places(List<Object[]> rows) {
        List<CbmElectionFlow.Place> out = new ArrayList<>();
        if (rows == null) return out;
        for (Object[] row : rows) {
            out.add(new CbmElectionFlow.Place(String.valueOf(row[0]), row[1] == null ? "" : String.valueOf(row[1])));
        }
        return out;
    }

    /** The supervisor registered from this phone number, or null. */
    @Override
    @Transactional(readOnly = true)
    public CbmElectionFlow.Supervisor findByPhone(String phone) {
        if (phone == null) return null;
        return repository.findByPhoneNumber(phone).map(CbmElectionSupervisorService::toRecord).orElse(null);
    }

    /**
     * Asks CBM whether the ID exists. CBM's client returns "empty" both for an unknown ID and when CBM cannot be
     * reached, so "not confirmed" can mean either; the flow lets the supervisor continue and CBM check it later.
     */
    @Override
    public CbmElectionFlow.MemberCheck checkMember(String memberId) {
        try {
            Optional<Map<String, Object>> found = cbmApiClient.verifyMemberById(memberId);
            if (found == null || found.isEmpty()) return new CbmElectionFlow.MemberCheck(false, null);
            Object status = found.get().get("status");
            return new CbmElectionFlow.MemberCheck(true, status == null ? null : String.valueOf(status));
        } catch (RuntimeException e) {
            return new CbmElectionFlow.MemberCheck(false, null);
        }
    }

    private static CbmElectionFlow.Supervisor toRecord(CbmElectionSupervisor e) {
        return new CbmElectionFlow.Supervisor(e.getPhoneNumber(), e.getFullName(), e.getMemberId(), e.getMemberCheck(),
            e.getMemberStatus(), e.getState(), e.getLga(), e.getWard(), e.getPuCode(), e.getReference(),
            e.getStatus(), e.getCreatedAt());
    }
}
