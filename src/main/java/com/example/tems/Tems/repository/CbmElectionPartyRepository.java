package com.example.tems.Tems.repository;

import com.example.tems.Tems.model.CbmElectionParty;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CbmElectionPartyRepository extends JpaRepository<CbmElectionParty, Long> {
    /** The active parties of an election type, in the order they are asked. */
    List<CbmElectionParty> findByElectionTypeIgnoreCaseAndActiveTrueOrderBySortOrderAscIdAsc(String electionType);
}
