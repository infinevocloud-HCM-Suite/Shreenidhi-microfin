package com.shreenidhi.microfin.group.members;

import com.shreenidhi.microfin.core.files.FileRef;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.group.members.api.MemberSummary;
import com.shreenidhi.microfin.group.members.domain.Member;
import com.shreenidhi.microfin.group.members.domain.MemberFile;
import com.shreenidhi.microfin.group.members.domain.MemberFileAppliesTo;
import com.shreenidhi.microfin.group.members.domain.MemberFileRepository;
import com.shreenidhi.microfin.group.members.domain.MemberRepository;
import com.shreenidhi.microfin.group.members.domain.MemberStatus;
import com.shreenidhi.microfin.group.members.domain.Nominee;
import com.shreenidhi.microfin.group.members.domain.NomineeRepository;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only facade for other group-loan modules (T-42 centres, T-43 applications, T-14 migration). */
@Service
@RequiredArgsConstructor
public class MemberReadService {

    public static final Set<LoanStatus> ACTIVE_LOAN_STATUSES =
        EnumSet.of(LoanStatus.ACTIVE, LoanStatus.OVERDUE, LoanStatus.NPA);

    private final MemberRepository memberRepository;
    private final MemberFileRepository memberFileRepository;
    private final NomineeRepository nomineeRepository;
    private final GroupLoanAccountRepository loanAccountRepository;
    private final BranchReadService branchReadService;
    private final MemberMapper mapper;

    @Transactional(readOnly = true)
    public Optional<MemberSummary> find(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return memberRepository.findById(id).map(m -> {
            long activeLoans = loanAccountRepository.countByBorrowerIdAndStatusIn(id, ACTIVE_LOAN_STATUSES);
            long totalLoans = loanAccountRepository.countByBorrowerId(id);
            String branchName = branchReadService.nameOf(m.getBranchId()).orElse(null);
            return mapper.toSummary(m, branchName, activeLoans, totalLoans, mapper.canViewFullId());
        });
    }

    @Transactional(readOnly = true)
    public Map<Long, String> namesOf(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyMap();
        }
        return memberRepository.findAllByIdIn(ids).stream()
            .collect(Collectors.toMap(Member::getId, Member::displayName, (a, b) -> a));
    }

    @Transactional(readOnly = true)
    public boolean canApply(Long id) {
        if (id == null) {
            return false;
        }
        return memberRepository.findById(id)
            .map(m -> m.getStatus() == MemberStatus.ACTIVE)
            .orElse(false);
    }

    @Transactional(readOnly = true)
    public boolean hasNominee(Long memberId) {
        return memberId != null && nomineeRepository.findByMemberId(memberId).isPresent();
    }

    @Transactional(readOnly = true)
    public Optional<String> nomineeNameOf(Long memberId) {
        if (memberId == null) {
            return Optional.empty();
        }
        return nomineeRepository.findByMemberId(memberId).map(Nominee::getName);
    }

    @Transactional(readOnly = true)
    public Optional<String> phoneOf(Long memberId) {
        if (memberId == null) {
            return Optional.empty();
        }
        return memberRepository.findById(memberId).map(Member::getPhone);
    }

    @Transactional(readOnly = true)
    public List<Long> searchIds(String q) {
        if (q == null || q.isBlank()) {
            return List.of();
        }
        String needle = q.trim().toLowerCase(java.util.Locale.ROOT);
        return memberRepository.findAll().stream()
            .filter(m -> (m.getMemberNumber() != null && m.getMemberNumber().toLowerCase(java.util.Locale.ROOT).contains(needle))
                || m.displayName().toLowerCase(java.util.Locale.ROOT).contains(needle))
            .map(Member::getId)
            .toList();
    }

    @Transactional(readOnly = true)
    public Map<Long, MemberBasicInfo> summariesOf(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyMap();
        }
        return memberRepository.findAllByIdIn(ids).stream()
            .collect(Collectors.toMap(
                Member::getId,
                m -> new MemberBasicInfo(m.getId(), m.getMemberNumber(), m.displayName(), m.getPhone()),
                (a, b) -> a));
    }

    @Transactional(readOnly = true)
    public List<MemberFileSnapshot> activeFilesOf(Long memberId) {
        if (memberId == null) {
            return List.of();
        }
        return memberFileRepository.findByMemberIdAndActiveTrueOrderByUploadedAtDescIdDesc(memberId).stream()
            .map(f -> new MemberFileSnapshot(f.getId(), f.getAppliesTo(), f.getFileType(), f.getFileName(),
                f.getContentType(), f.getSizeBytes(), f.isActive(), f.getUploadedAt()))
            .toList();
    }

    @Transactional(readOnly = true)
    public Map<Long, MemberFileSnapshot> filesByIds(Collection<Long> fileIds) {
        if (fileIds == null || fileIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return memberFileRepository.findAllById(fileIds).stream()
            .collect(Collectors.toMap(
                MemberFile::getId,
                f -> new MemberFileSnapshot(f.getId(), f.getAppliesTo(), f.getFileType(), f.getFileName(),
                    f.getContentType(), f.getSizeBytes(), f.isActive(), f.getUploadedAt()),
                (a, b) -> a));
    }

    @Transactional(readOnly = true)
    public Optional<FileRef> activeFileRef(Long memberId, Long memberFileId) {
        if (memberId == null || memberFileId == null) {
            return Optional.empty();
        }
        return memberFileRepository.findByIdAndMemberId(memberFileId, memberId)
            .filter(MemberFile::isActive)
            .map(f -> new FileRef("sn_group", "member_file", f.getId(), f.getStorageKey(),
                f.getFileName(), f.getContentType()));
    }

    /** Lightweight member fields for list projections without per-row loan count queries. */
    public record MemberBasicInfo(Long id, String memberNumber, String name, String phone) {
    }

    /** Lightweight member/nominee KYC file metadata for downstream modules. */
    public record MemberFileSnapshot(
        Long id,
        MemberFileAppliesTo appliesTo,
        String fileType,
        String fileName,
        String contentType,
        Long sizeBytes,
        boolean active,
        java.time.LocalDateTime uploadedAt
    ) {
    }
}

