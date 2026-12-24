package com.shreenidhi.microfin.group.members.domain;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link Nominee}. */
public interface NomineeRepository extends JpaRepository<Nominee, Long> {

    Optional<Nominee> findByMemberId(Long memberId);
}
