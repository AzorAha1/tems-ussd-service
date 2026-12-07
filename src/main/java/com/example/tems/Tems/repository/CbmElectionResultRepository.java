package com.example.tems.Tems.repository;

import com.example.tems.Tems.model.CbmElectionResult;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CbmElectionResultRepository extends JpaRepository<CbmElectionResult, Long> {
    /** The published results of one election type (the type is matched ignoring capital letters). */
    List<CbmElectionResult> findByElectionTypeIgnoreCaseAndPublishedTrue(String electionType);
}
