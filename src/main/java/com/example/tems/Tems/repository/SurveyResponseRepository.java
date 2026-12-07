package com.example.tems.Tems.repository;

import com.example.tems.Tems.model.SurveyResponse;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface SurveyResponseRepository extends JpaRepository<SurveyResponse, Long> {
    boolean existsByFormIdAndPhoneNumber(Long formId, String phoneNumber);
}
