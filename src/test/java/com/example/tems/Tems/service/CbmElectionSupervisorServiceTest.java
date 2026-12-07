package com.example.tems.Tems.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.tems.Tems.cbm.CbmElectionFlow;
import com.example.tems.Tems.cbm.CbmElectionFlow.MemberCheck;
import com.example.tems.Tems.cbm.CbmElectionFlow.Supervisor;
import com.example.tems.Tems.client.CbmApiClient;
import com.example.tems.Tems.model.CbmElectionIncident;
import com.example.tems.Tems.model.CbmElectionObservation;
import com.example.tems.Tems.model.CbmElectionResult;
import com.example.tems.Tems.model.CbmElectionSupervisor;
import com.example.tems.Tems.repository.CbmElectionIncidentRepository;
import com.example.tems.Tems.repository.CbmElectionObservationRepository;
import com.example.tems.Tems.repository.CbmElectionResultRepository;
import com.example.tems.Tems.repository.CbmElectionSupervisorRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class CbmElectionSupervisorServiceTest {
    private static final String ME = "07072603735";
    private CbmElectionSupervisorRepository repository;
    private CbmApiClient cbmApiClient;
    private CbmElectionSupervisorService service;

    @BeforeEach void setup() {
        repository = mock(CbmElectionSupervisorRepository.class);
        cbmApiClient = mock(CbmApiClient.class);
        service = new CbmElectionSupervisorService(repository, cbmApiClient);
        // The database gives a new row its id on the first save.
        when(repository.save(any(CbmElectionSupervisor.class))).thenAnswer(invocation -> {
            CbmElectionSupervisor entity = invocation.getArgument(0);
            if (entity.getId() == null) entity.setId(7L);
            return entity;
        });
    }

    private Supervisor draft(String status) {
        return new Supervisor(ME, "Aminu Bello", "CBM-12345", "CONFIRMED", "active", "Kano", "Dala", "Gwale",
            "20/05/03/004", null, status, LocalDateTime.of(2026, 11, 20, 9, 30));
    }

    @Test void incidentReferenceIsBuiltFromTheRowIdAndWrittenBackInTheSameCall() {
        CbmElectionIncidentRepository incidents = mock(CbmElectionIncidentRepository.class);
        when(incidents.save(any(CbmElectionIncident.class))).thenAnswer(invocation -> {
            CbmElectionIncident entity = invocation.getArgument(0);
            if (entity.getId() == null) entity.setId(12L);
            return entity;
        });
        CbmElectionSupervisorService withIncidents = new CbmElectionSupervisorService(repository, cbmApiClient, incidents);
        CbmElectionFlow.Incident draft = new CbmElectionFlow.Incident(ME, "CBM-SV1001", "Aminu Bello", "CONFIRMED",
            "Kano", "Dala", "Gwale", "20/05/03/004", "Vote buying", "Men sharing money",
            LocalDateTime.of(2026, 12, 7, 9, 0));

        assertEquals("CBM-INC1012", withIncidents.saveIncident(draft));

        ArgumentCaptor<CbmElectionIncident> captured = ArgumentCaptor.forClass(CbmElectionIncident.class);
        verify(incidents, times(2)).save(captured.capture());   // insert, then set the reference
        CbmElectionIncident row = captured.getAllValues().get(1);
        assertEquals("CBM-INC1012", row.getReference());
        assertEquals(ME, row.getPhoneNumber());
        assertEquals("CBM-SV1001", row.getSupervisorReference());
        assertEquals("Aminu Bello", row.getSupervisorName());
        assertEquals("CONFIRMED", row.getMemberCheck());
        assertEquals("Kano", row.getState());
        assertEquals("Dala", row.getLga());
        assertEquals("Gwale", row.getWard());
        assertEquals("20/05/03/004", row.getPuCode());
        assertEquals("Vote buying", row.getIncidentType());
        assertEquals("Men sharing money", row.getDescription());
        assertEquals(CbmElectionFlow.INCIDENT_NEW, row.getStatus());
        assertEquals(LocalDateTime.of(2026, 12, 7, 9, 0), row.getCreatedAt());
    }

    @Test void referenceIsBuiltFromTheRowIdAndWrittenBackInTheSameCall() {
        assertEquals("CBM-SV1007", service.save(draft(CbmElectionFlow.STATUS_PENDING)));
        ArgumentCaptor<CbmElectionSupervisor> captured = ArgumentCaptor.forClass(CbmElectionSupervisor.class);
        verify(repository, times(2)).save(captured.capture());   // insert, then set the reference
        CbmElectionSupervisor row = captured.getAllValues().get(1);
        assertEquals("CBM-SV1007", row.getReference());
        assertEquals(ME, row.getPhoneNumber());
        assertEquals("Aminu Bello", row.getFullName());
        assertEquals("CBM-12345", row.getMemberId());
        assertEquals("CONFIRMED", row.getMemberCheck());
        assertEquals("active", row.getMemberStatus());
        assertEquals("Kano", row.getState());
        assertEquals("Dala", row.getLga());
        assertEquals("Gwale", row.getWard());
        assertEquals("20/05/03/004", row.getPuCode());
        assertEquals("PENDING", row.getStatus());
        assertNotNull(row.getCreatedAt());
    }

    @Test void aRegistrationWithNoStatusIsSavedAsPending() {
        service.save(draft(null));
        ArgumentCaptor<CbmElectionSupervisor> captured = ArgumentCaptor.forClass(CbmElectionSupervisor.class);
        verify(repository, times(2)).save(captured.capture());
        assertEquals("PENDING", captured.getAllValues().get(1).getStatus());
    }

    @Test void aSupervisorCanBeFoundByPhoneNumber() {
        CbmElectionSupervisor row = new CbmElectionSupervisor();
        row.setPhoneNumber(ME);
        row.setReference("CBM-SV1002");
        row.setFullName("Aminu Bello");
        row.setMemberId("CBM-12345");
        row.setMemberCheck("NOT_CONFIRMED");
        row.setState("Kano");
        row.setLga("Dala");
        row.setWard("Gwale");
        row.setPuCode("20/05/03/004");
        row.setStatus("AUTHORISED");
        row.setCreatedAt(LocalDateTime.of(2026, 11, 20, 9, 30));
        when(repository.findByPhoneNumber(ME)).thenReturn(Optional.of(row));
        when(repository.findByPhoneNumber("08031112222")).thenReturn(Optional.empty());

        Supervisor found = service.findByPhone(ME);
        assertNotNull(found);
        assertEquals("CBM-SV1002", found.reference());
        assertEquals("AUTHORISED", found.status());
        assertEquals("NOT_CONFIRMED", found.memberCheck());
        assertEquals("20/05/03/004", found.puCode());
        assertNull(service.findByPhone("08031112222"));
        assertNull(service.findByPhone(null));
        verify(repository, never()).findByPhoneNumber(null);
    }

    @Test void aMemberCbmKnowsIsConfirmedWithCbmsStatus() {
        Map<String, Object> data = new HashMap<>();
        data.put("member_id", "CBM-12345");
        data.put("status", "active");
        when(cbmApiClient.verifyMemberById("CBM-12345")).thenReturn(Optional.of(data));
        MemberCheck check = service.checkMember("CBM-12345");
        assertTrue(check.confirmed());
        assertEquals("active", check.status());
    }

    @Test void aMemberWithNoStatusFromCbmIsStillConfirmed() {
        Map<String, Object> data = new HashMap<>();
        data.put("member_id", "CBM-12345");
        when(cbmApiClient.verifyMemberById("CBM-12345")).thenReturn(Optional.of(data));
        MemberCheck check = service.checkMember("CBM-12345");
        assertTrue(check.confirmed());
        assertNull(check.status());
    }

    @Test void anIdCbmDoesNotKnowIsNotConfirmed() {
        when(cbmApiClient.verifyMemberById("CBM-00000")).thenReturn(Optional.empty());
        MemberCheck check = service.checkMember("CBM-00000");
        assertFalse(check.confirmed());
        assertNull(check.status());
    }

    @Test void aCbmLookupThatThrowsIsNotConfirmedAndDoesNotEscape() {
        when(cbmApiClient.verifyMemberById("CBM-12345")).thenThrow(new IllegalStateException("cbm down"));
        MemberCheck check = service.checkMember("CBM-12345");
        assertFalse(check.confirmed());
    }

    // ---- observations ----

    private CbmElectionSupervisorService withAllRepositories(CbmElectionObservationRepository observations,
                                                             CbmElectionIncidentRepository incidents,
                                                             CbmElectionResultRepository results) {
        return new CbmElectionSupervisorService(repository, cbmApiClient, incidents, observations, results);
    }

    @Test void observationReferenceIsBuiltFromTheRowIdAndWrittenBackInTheSameCall() {
        CbmElectionObservationRepository observations = mock(CbmElectionObservationRepository.class);
        when(observations.save(any(CbmElectionObservation.class))).thenAnswer(invocation -> {
            CbmElectionObservation entity = invocation.getArgument(0);
            if (entity.getId() == null) entity.setId(21L);
            return entity;
        });
        CbmElectionSupervisorService withObservations = withAllRepositories(observations, null, null);
        CbmElectionFlow.Observation draft = new CbmElectionFlow.Observation(ME, "CBM-SV1001", "Aminu Bello",
            "CONFIRMED", "Kano", "Dala", "Gwale", "20/05/03/004", "Commencement of Voting", "08:30",
            LocalDateTime.of(2027, 2, 20, 8, 31));

        assertEquals("CBM-OBS1021", withObservations.saveObservation(draft));

        ArgumentCaptor<CbmElectionObservation> captured = ArgumentCaptor.forClass(CbmElectionObservation.class);
        verify(observations, times(2)).save(captured.capture());   // insert, then set the reference
        CbmElectionObservation row = captured.getAllValues().get(1);
        assertEquals("CBM-OBS1021", row.getReference());
        assertEquals(ME, row.getPhoneNumber());
        assertEquals("CBM-SV1001", row.getSupervisorReference());
        assertEquals("Aminu Bello", row.getSupervisorName());
        assertEquals("CONFIRMED", row.getMemberCheck());
        assertEquals("Kano", row.getState());
        assertEquals("Dala", row.getLga());
        assertEquals("Gwale", row.getWard());
        assertEquals("20/05/03/004", row.getPuCode());
        assertEquals("Commencement of Voting", row.getObservationType());
        assertEquals("08:30", row.getObservationValue());
        assertEquals(CbmElectionFlow.OBSERVATION_NEW, row.getStatus());
        assertEquals(LocalDateTime.of(2027, 2, 20, 8, 31), row.getCreatedAt());
    }

    @Test void savingAnObservationWithoutTheRepositoryFailsInsteadOfGuessing() {
        CbmElectionFlow.Observation draft = new CbmElectionFlow.Observation(ME, "CBM-SV1001", "Aminu Bello",
            "CONFIRMED", "Kano", "Dala", "Gwale", "20/05/03/004", "Close of Voting", "17:00", LocalDateTime.now());
        boolean failed = false;
        try {
            service.saveObservation(draft);
        } catch (IllegalStateException e) {
            failed = true;
        }
        assertTrue(failed);
    }

    // ---- published results ----

    private static CbmElectionResult resultRow(long id, String type, String title, String details, boolean published) {
        CbmElectionResult row = new CbmElectionResult();
        row.setId(id);
        row.setElectionType(type);
        row.setTitle(title);
        row.setDetails(details);
        row.setPublished(published);
        return row;
    }

    @Test void theNewestPublishedResultOfAnElectionTypeIsReturned() {
        CbmElectionResultRepository results = mock(CbmElectionResultRepository.class);
        when(results.findByElectionTypeIgnoreCaseAndPublishedTrue("GOVERNORSHIP")).thenReturn(Arrays.asList(
            resultRow(3, "GOVERNORSHIP", "Old result", "old", true),
            resultRow(9, "GOVERNORSHIP", "Newest result", "A won", true),
            resultRow(5, "GOVERNORSHIP", "Middle result", "mid", true)));
        CbmElectionSupervisorService s = withAllRepositories(null, null, results);

        CbmElectionFlow.PublishedResult found = s.publishedResult("governorship");   // capitals are not needed
        assertNotNull(found);
        assertEquals("Newest result", found.title());
        assertEquals("A won", found.details());
        verify(results, times(1)).findByElectionTypeIgnoreCaseAndPublishedTrue("GOVERNORSHIP");
    }

    @Test void nothingPublishedMeansNull() {
        CbmElectionResultRepository results = mock(CbmElectionResultRepository.class);
        when(results.findByElectionTypeIgnoreCaseAndPublishedTrue("SENATORIAL")).thenReturn(new ArrayList<>());
        CbmElectionSupervisorService s = withAllRepositories(null, null, results);
        assertNull(s.publishedResult("SENATORIAL"));
        assertNull(s.publishedResult("PRESIDENTIAL"));   // the stand-in for "no rows" is the default empty list
        assertNull(s.publishedResult(null));
        verify(results, never()).findByElectionTypeIgnoreCaseAndPublishedTrue(null);
    }

    @Test void aRowWithNoTitleIsSkippedAndTheNextNewestIsUsed() {
        CbmElectionResultRepository results = mock(CbmElectionResultRepository.class);
        when(results.findByElectionTypeIgnoreCaseAndPublishedTrue("OTHER")).thenReturn(Arrays.asList(
            resultRow(4, "OTHER", "A real result", "text", true),
            resultRow(8, "OTHER", "  ", "no title", true)));
        CbmElectionSupervisorService s = withAllRepositories(null, null, results);
        assertEquals("A real result", s.publishedResult("OTHER").title());
    }

    @Test void withoutTheResultRepositoryThereIsNoPublishedResult() {
        assertNull(service.publishedResult("PRESIDENTIAL"));
    }

    // ---- looking up a submission by its reference ----

    private CbmElectionSupervisor registration(String reference, String status) {
        CbmElectionSupervisor row = new CbmElectionSupervisor();
        row.setPhoneNumber(ME);
        row.setReference(reference);
        row.setStatus(status);
        row.setCreatedAt(LocalDateTime.of(2026, 11, 20, 9, 30));
        return row;
    }

    @Test void aRegistrationIsFoundOnlyByItsOwnPhoneAndReference() {
        when(repository.findByPhoneNumber(ME)).thenReturn(Optional.of(registration("CBM-SV1002", "PENDING")));
        when(repository.findByPhoneNumber("08031112222")).thenReturn(Optional.empty());

        CbmElectionFlow.Submission found = service.findSubmission(ME, "cbm-sv1002");
        assertNotNull(found);
        assertEquals(CbmElectionFlow.KIND_REGISTRATION, found.kind());
        assertEquals("CBM-SV1002", found.reference());
        assertEquals("PENDING", found.status());
        assertEquals(LocalDateTime.of(2026, 11, 20, 9, 30), found.createdAt());

        assertNull(service.findSubmission(ME, "CBM-SV1003"), "this phone's registration has another reference");
        assertNull(service.findSubmission("08031112222", "CBM-SV1002"), "another phone cannot see it");
    }

    @Test void anIncidentIsFoundOnlyForThePhoneThatSentIt() {
        CbmElectionIncidentRepository incidents = mock(CbmElectionIncidentRepository.class);
        CbmElectionIncident row = new CbmElectionIncident();
        row.setReference("CBM-INC1012");
        row.setPhoneNumber(ME);
        row.setStatus("NEW");
        row.setCreatedAt(LocalDateTime.of(2027, 2, 20, 9, 0));
        when(incidents.findByReferenceAndPhoneNumber("CBM-INC1012", ME)).thenReturn(Optional.of(row));
        when(incidents.findByReferenceAndPhoneNumber("CBM-INC1012", "08031112222")).thenReturn(Optional.empty());
        CbmElectionSupervisorService s = withAllRepositories(null, incidents, null);

        CbmElectionFlow.Submission found = s.findSubmission(ME, " cbm-inc1012 ");
        assertNotNull(found);
        assertEquals(CbmElectionFlow.KIND_INCIDENT, found.kind());
        assertEquals("CBM-INC1012", found.reference());
        assertEquals("NEW", found.status());
        assertNull(s.findSubmission("08031112222", "CBM-INC1012"));
        assertNull(s.findSubmission(ME, "CBM-INC1999"));
    }

    @Test void anObservationIsFoundOnlyForThePhoneThatSentIt() {
        CbmElectionObservationRepository observations = mock(CbmElectionObservationRepository.class);
        CbmElectionObservation row = new CbmElectionObservation();
        row.setReference("CBM-OBS1021");
        row.setPhoneNumber(ME);
        row.setStatus("REVIEWED");
        when(observations.findByReferenceAndPhoneNumber("CBM-OBS1021", ME)).thenReturn(Optional.of(row));
        CbmElectionSupervisorService s = withAllRepositories(observations, null, null);

        CbmElectionFlow.Submission found = s.findSubmission(ME, "CBM-OBS1021");
        assertNotNull(found);
        assertEquals(CbmElectionFlow.KIND_OBSERVATION, found.kind());
        assertEquals("REVIEWED", found.status());
        assertNull(found.createdAt());
        assertNull(s.findSubmission("08031112222", "CBM-OBS1021"));
    }

    @Test void unknownKindsAndMissingInputsAreNotFound() {
        assertNull(service.findSubmission(ME, "CBM-XYZ1001"));
        assertNull(service.findSubmission(ME, ""));
        assertNull(service.findSubmission(ME, null));
        assertNull(service.findSubmission(null, "CBM-SV1001"));
        assertNull(service.findSubmission(ME, "CBM-INC1001"), "no incident repository, so nothing is found");
        assertNull(service.findSubmission(ME, "CBM-OBS1001"), "no observation repository, so nothing is found");
        verify(repository, never()).findByPhoneNumber(null);
    }
}

