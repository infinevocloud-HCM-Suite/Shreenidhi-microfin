package com.shreenidhi.microfin.core.settings.domain;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link LookupValue}. */
public interface LookupValueRepository extends JpaRepository<LookupValue, Long> {

    List<LookupValue> findAllByOrderBySortOrderAscCodeAsc();

    List<LookupValue> findByLookupType_CodeOrderBySortOrderAscCodeAsc(String typeCode);

    List<LookupValue> findByLookupType_CodeAndActiveTrueOrderBySortOrderAscCodeAsc(String typeCode);

    Optional<LookupValue> findByIdAndLookupType_Code(Long id, String typeCode);

    boolean existsByLookupType_CodeAndCodeAndActiveTrue(String typeCode, String code);

    boolean existsByLookupType_CodeAndCode(String typeCode, String code);
}
