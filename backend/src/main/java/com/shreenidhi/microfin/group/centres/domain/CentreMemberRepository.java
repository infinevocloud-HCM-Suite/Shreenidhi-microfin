package com.shreenidhi.microfin.group.centres.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link CentreMember}. */
public interface CentreMemberRepository extends JpaRepository<CentreMember, Long> {

    List<CentreMember> findByCentreIdAndLeftOnIsNullOrderByLeaderDescJoinedOnAscIdAsc(Long centreId);

    Optional<CentreMember> findByCentreIdAndMemberIdAndLeftOnIsNull(Long centreId, Long memberId);

    Optional<CentreMember> findByMemberIdAndLeftOnIsNull(Long memberId);

    long countByCentreIdAndLeftOnIsNull(Long centreId);

    boolean existsByCentreIdAndLeftOnIsNull(Long centreId);

    @Query("SELECT cm.centreId, COUNT(cm) FROM CentreMember cm WHERE cm.centreId IN :centreIds AND cm.leftOn IS NULL GROUP BY cm.centreId")
    List<Object[]> countActiveByCentreIdIn(@Param("centreIds") Collection<Long> centreIds);
}
