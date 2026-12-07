package com.example.tems.Tems.repository;

import com.example.tems.Tems.model.CbmElectionIncident;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CbmElectionIncidentRepository extends JpaRepository<CbmElectionIncident, Long> {
    /** One incident report, only if it was sent from this phone number. */
    Optional<CbmElectionIncident> findByReferenceAndPhoneNumber(String reference, String phoneNumber);
}
