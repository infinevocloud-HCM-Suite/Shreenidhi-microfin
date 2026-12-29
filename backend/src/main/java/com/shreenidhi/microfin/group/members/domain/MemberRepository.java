package com.shreenidhi.microfin.group.members.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link Member}. */
public interface MemberRepository extends JpaRepository<Member, Long>, JpaSpecificationExecutor<Member> {

    Optional<Member> findByAadhaarNumber(String aadhaarNumber);

    List<Member> findTop5ByPhoneOrderByNeedsReviewAscIdDesc(String phone);

    List<Member> findAllByIdIn(Collection<Long> ids);

    @Query("SELECT m.id FROM Member m WHERE m.phone LIKE :prefix ESCAPE '!' OR m.memberNumber LIKE :prefix ESCAPE '!'")
    List<Long> findIdsByDigitsQuery(@Param("prefix") String prefix, Pageable pageable);

    @Query("SELECT m.id FROM Member m WHERE LOWER(CONCAT(m.firstName, ' ', COALESCE(m.lastName, ''))) LIKE :namePattern ESCAPE '!' "
        + "OR LOWER(m.memberNumber) LIKE :prefix ESCAPE '!'")
    List<Long> findIdsByTextQuery(
        @Param("namePattern") String namePattern,
        @Param("prefix") String prefix,
        Pageable pageable);
}
