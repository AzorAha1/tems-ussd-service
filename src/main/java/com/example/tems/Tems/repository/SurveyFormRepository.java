package com.example.tems.Tems.repository;

import com.example.tems.Tems.model.SurveyForm;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface SurveyFormRepository extends JpaRepository<SurveyForm, Long> {
    /** The forms shown on the menu, in menu order. */
    List<SurveyForm> findByActiveTrueOrderBySortOrderAscIdAsc();

    boolean existsByCode(String code);
}
