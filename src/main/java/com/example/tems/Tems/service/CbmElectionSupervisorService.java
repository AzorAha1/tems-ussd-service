package com.example.tems.Tems.service;

import com.example.tems.Tems.cbm.CbmElectionFlow;
import com.example.tems.Tems.client.CbmApiClient;
import com.example.tems.Tems.model.CbmElectionIncident;
import com.example.tems.Tems.model.CbmElectionObservation;
import com.example.tems.Tems.model.CbmElectionResult;
import com.example.tems.Tems.model.CbmElectionSupervisor;
import com.example.tems.Tems.repository.CbmElectionIncidentRepository;
import com.example.tems.Tems.repository.CbmElectionObservationRepository;
import com.example.tems.Tems.repository.CbmElectionResultRepository;
import com.example.tems.Tems.repository.CbmElectionSupervisorRepository;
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
 * CBM-SV1001 (supervisor), CBM-INC1001 (incident), CBM-OBS1001 (observation).
 */
@Service
public class CbmElectionSupervisorService implements CbmElectionFlow.Store {
    private final CbmElectionSupervisorRepository repository;
    private final CbmApiClient cbmApiClient;
    private final CbmElectionIncidentRepository incidentRepository;
    private final CbmElectionObservationRepository observationRepository;
    private final CbmElectionResultRepository resultRepository;

    /** Without an incident repository (as built in older tests), saving an incident fails instead of guessing. */
    public CbmElectionSupervisorService(CbmElectionSupervisorRepository repository, CbmApiClient cbmApiClient) {
        this(repository, cbmApiClient, null, null, null);
    }

    public CbmElectionSupervisorService(CbmElectionSupervisorRepository repository, CbmApiClient cbmApiClient,
                                        CbmElectionIncidentRepository incidentRepository) {
        this(repository, cbmApiClient, incidentRepository, null, null);
    }

    @Autowired
    public CbmElectionSupervisorService(CbmElectionSupervisorRepository repository, CbmApiClient cbmApiClient,
                                        CbmElectionIncidentRepository incidentRepository,
                                        CbmElectionObservationRepository observationRepository,
                                        CbmElectionResultRepository resultRepository) {
        this.repository = repository;
        this.cbmApiClient = cbmApiClient;
        this.incidentRepository = incidentRepository;
        this.observationRepository = observationRepository;
        this.resultRepository = resultRepository;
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
     * A submission (registration, incident report or observation) looked up by its reference. It is only found when it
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
        if (ref.startsWith("CBM-OBS")) {
            if (observationRepository == null) return null;
            return observationRepository.findByReferenceAndPhoneNumber(ref, phone)
                .map(e -> new CbmElectionFlow.Submission(CbmElectionFlow.KIND_OBSERVATION, e.getReference(),
                    e.getStatus(), e.getCreatedAt()))
                .orElse(null);
        }
        return null;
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
