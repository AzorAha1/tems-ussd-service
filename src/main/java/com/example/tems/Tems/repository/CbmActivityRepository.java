package com.example.tems.Tems.repository;

import com.example.tems.Tems.model.CbmActivity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CbmActivityRepository extends JpaRepository<CbmActivity, Long> {
    /** The published items of one category (the category name is matched ignoring capital letters). */
    List<CbmActivity> findByCategoryIgnoreCaseAndPublishedTrue(String category);

    /** One item, only if it is published. */
    Optional<CbmActivity> findByIdAndPublishedTrue(Long id);
}
