package com.example.tems.Tems.repository;

import com.example.tems.Tems.model.CbmElectionResultSubmission;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CbmElectionResultSubmissionRepository extends JpaRepository<CbmElectionResultSubmission, Long> {
    /** One result, only if it was sent from this phone number. */
    Optional<CbmElectionResultSubmission> findByReferenceAndPhoneNumber(String reference, String phoneNumber);

    /** The result this phone number sent for an election type (there is at most one). */
    Optional<CbmElectionResultSubmission> findFirstByPhoneNumberAndElectionTypeOrderByIdAsc(String phoneNumber,
                                                                                           String electionType);
}
