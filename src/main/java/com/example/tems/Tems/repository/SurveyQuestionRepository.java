package com.example.tems.Tems.repository;

import com.example.tems.Tems.model.SurveyQuestion;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface SurveyQuestionRepository extends JpaRepository<SurveyQuestion, Long> {
    List<SurveyQuestion> findByFormIdOrderByPositionAscIdAsc(Long formId);
}
