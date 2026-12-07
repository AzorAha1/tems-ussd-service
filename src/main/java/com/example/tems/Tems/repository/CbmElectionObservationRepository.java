package com.example.tems.Tems.repository;

import com.example.tems.Tems.model.CbmElectionObservation;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CbmElectionObservationRepository extends JpaRepository<CbmElectionObservation, Long> {
    /** One observation, only if it was sent from this phone number. */
    Optional<CbmElectionObservation> findByReferenceAndPhoneNumber(String reference, String phoneNumber);
}
