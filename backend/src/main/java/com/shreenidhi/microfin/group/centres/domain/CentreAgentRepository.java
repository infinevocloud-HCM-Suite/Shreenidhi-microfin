package com.shreenidhi.microfin.group.centres.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link CentreAgent}. */
public interface CentreAgentRepository extends JpaRepository<CentreAgent, Long> {

    Optional<CentreAgent> findByCentreIdAndEndDateIsNull(Long centreId);

    List<CentreAgent> findByCentreIdOrderByStartDateDescIdDesc(Long centreId);

    List<CentreAgent> findByAgentUserIdAndEndDateIsNull(Long agentUserId);

    List<CentreAgent> findByCentreIdInAndEndDateIsNull(Collection<Long> centreIds);
}
