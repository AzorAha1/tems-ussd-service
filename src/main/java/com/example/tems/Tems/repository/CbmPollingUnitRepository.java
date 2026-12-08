package com.example.tems.Tems.repository;

import com.example.tems.Tems.model.CbmPollingUnit;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CbmPollingUnitRepository extends JpaRepository<CbmPollingUnit, Long> {
    /** The polling unit with this code in State/LGA/Ward/Unit form, for example 24/01/01/003. */
    Optional<CbmPollingUnit> findByFullCode(String fullCode);

    /** The LGAs of a state, as rows of [lga code, lga name], in code order. */
    @Query("select distinct p.lgaCode, p.lgaName from CbmPollingUnit p where p.stateCode = :stateCode order by p.lgaCode")
    List<Object[]> findLgas(@Param("stateCode") String stateCode);

    /** The wards of an LGA, as rows of [ward code, ward name], in code order. */
    @Query("select distinct p.wardCode, p.wardName from CbmPollingUnit p "
        + "where p.stateCode = :stateCode and p.lgaCode = :lgaCode order by p.wardCode")
    List<Object[]> findWards(@Param("stateCode") String stateCode, @Param("lgaCode") String lgaCode);

    /** The polling units of a ward, in code order. */
    List<CbmPollingUnit> findByStateCodeAndLgaCodeAndWardCodeOrderByPuCode(String stateCode, String lgaCode,
                                                                           String wardCode);
}
