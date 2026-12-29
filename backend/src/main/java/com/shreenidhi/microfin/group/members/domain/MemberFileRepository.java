package com.shreenidhi.microfin.group.members.domain;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link MemberFile}. */
public interface MemberFileRepository extends JpaRepository<MemberFile, Long> {

    long countByMemberIdAndActiveTrue(Long memberId);

    List<MemberFile> findByMemberIdAndActiveTrueOrderByUploadedAtDescIdDesc(Long memberId);

    List<MemberFile> findByMemberIdOrderByUploadedAtDescIdDesc(Long memberId);

    Optional<MemberFile> findByIdAndMemberId(Long id, Long memberId);
}

