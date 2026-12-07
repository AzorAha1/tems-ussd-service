package com.example.tems.Tems.repository;

import com.example.tems.Tems.model.CbmElectionIncident;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CbmElectionIncidentRepository extends JpaRepository<CbmElectionIncident, Long> {
}
