package com.example.tems.Tems.repository;

import com.example.tems.Tems.model.SurveyOption;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface SurveyOptionRepository extends JpaRepository<SurveyOption, Long> {
    List<SurveyOption> findByQuestionIdInOrderByPositionAscIdAsc(Collection<Long> questionIds);
}
