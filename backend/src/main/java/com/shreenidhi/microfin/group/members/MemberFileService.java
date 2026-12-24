package com.shreenidhi.microfin.group.members;

import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.files.FileCategory;
import com.shreenidhi.microfin.common.files.FileUploadService;
import com.shreenidhi.microfin.common.files.UploadedFile;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.files.FileLinks;
import com.shreenidhi.microfin.core.files.FileRef;
import com.shreenidhi.microfin.core.files.FileViewLink;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.group.members.api.MemberFileResponse;
import com.shreenidhi.microfin.group.members.domain.Member;
import com.shreenidhi.microfin.group.members.domain.MemberFile;
import com.shreenidhi.microfin.group.members.domain.MemberFileAppliesTo;
import com.shreenidhi.microfin.group.members.domain.MemberFileRepository;
import com.shreenidhi.microfin.group.members.domain.Nominee;
import com.shreenidhi.microfin.group.members.domain.NomineeRepository;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** Manages KYC documents for group members and nominees via T-25 {@link FileUploadService} and {@link FileLinks}. */
@Service
@RequiredArgsConstructor
public class MemberFileService {

    static final int MAX_ACTIVE_FILES = 30;
    static final Set<String> ALLOWED_FILE_TYPES = Set.of(
        "PHOTO", "AADHAAR", "PAN", "ADDRESS_PROOF", "SIGNATURE", "OTHER"
    );

    private final MemberFileRepository fileRepository;
    private final NomineeRepository nomineeRepository;
    private final MemberService memberService;
    private final FileUploadService fileUploadService;
    private final FileLinks fileLinks;
    private final StaffReadService staffReadService;
    private final LookupService lookupService;
    private final AuditLogService auditLogService;
    private final MemberMapper mapper;
    private final Clock clock;

    @Transactional
    public MemberFileResponse upload(
        Long memberId, String fileType, MemberFileAppliesTo appliesTo, MultipartFile file
    ) {
        Member member = memberService.loadInViewScope(memberId);
        memberService.assertActionScope(MemberPermissions.EDIT, member);

        String normalizedType = fileType == null ? "" : fileType.trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_FILE_TYPES.contains(normalizedType)
                || !lookupService.exists("FILE_TYPE", normalizedType)) {
            throw new RuleViolationException("FILE_TYPE_NOT_ALLOWED_HERE",
                "File type is not allowed for member KYC");
        }
        if (fileRepository.countByMemberIdAndActiveTrue(memberId) >= MAX_ACTIVE_FILES) {
            throw new RuleViolationException("MEMBER_FILE_LIMIT",
                "Member already has the maximum of " + MAX_ACTIVE_FILES + " active files");
        }

        MemberFileAppliesTo target = appliesTo == null ? MemberFileAppliesTo.MEMBER : appliesTo;
        Long nomineeId = null;
        if (target == MemberFileAppliesTo.NOMINEE) {
            nomineeId = nomineeRepository.findByMemberId(memberId)
                .map(Nominee::getId)
                .orElseThrow(() -> new RuleViolationException("NOMINEE_REQUIRED",
                    "Cannot upload a nominee document when the member has no nominee"));
        }

        UploadedFile uploaded = fileUploadService.store(FileCategory.MEMBER_DOCUMENT, file);

        MemberFile entity = new MemberFile();
        entity.setMemberId(memberId);
        entity.setNomineeId(nomineeId);
        entity.setAppliesTo(target);
        entity.setFileType(normalizedType);
        entity.setStorageKey(uploaded.stored().key());
        entity.setFileName(uploaded.fileName());
        entity.setContentType(uploaded.contentType());
        entity.setSizeBytes(uploaded.sizeBytes());
        entity.setOriginalSizeBytes(uploaded.originalSizeBytes());
        entity.setSha256(uploaded.stored().sha256());
        entity.setUploadedAt(AppTime.now(clock));
        entity.setActive(true);

        MemberFile saved = fileRepository.saveAndFlush(entity);
        Map<String, Object> auditAfter = new LinkedHashMap<>();
        auditAfter.put("memberId", memberId);
        auditAfter.put("appliesTo", target.name());
        if (nomineeId != null) {
            auditAfter.put("nomineeId", nomineeId);
        }
        auditAfter.put("fileType", normalizedType);
        auditAfter.put("fileName", saved.getFileName());
        auditAfter.put("sizeBytes", saved.getSizeBytes());

        auditLogService.record(new AuditEvent(
            "sn_group", "member_file", saved.getId(), AuditAction.INSERT, null, auditAfter, null));
        return toResponses(List.of(saved)).getFirst();
    }

    @Transactional(readOnly = true)
    public List<MemberFileResponse> list(Long memberId, boolean includeRemoved) {
        memberService.loadInViewScope(memberId);
        boolean canSeeRemoved = includeRemoved && CurrentUsers.find()
            .map(u -> u.hasAction(MemberPermissions.EDIT))
            .orElse(false);
        List<MemberFile> files = canSeeRemoved
            ? fileRepository.findByMemberIdOrderByUploadedAtDescIdDesc(memberId)
            : fileRepository.findByMemberIdAndActiveTrueOrderByUploadedAtDescIdDesc(memberId);
        return toResponses(files);
    }

    @Transactional
    public FileViewLink link(Long memberId, Long fileId) {
        memberService.loadInViewScope(memberId);
        MemberFile file = fileRepository.findByIdAndMemberId(fileId, memberId)
            .orElseThrow(() -> new NotFoundException("MemberFile", fileId));
        if (!file.isActive()) {
            boolean canViewRemoved = CurrentUsers.find()
                .map(u -> u.hasAction(MemberPermissions.EDIT))
                .orElse(false);
            if (!canViewRemoved) {
                throw new NotFoundException("MemberFile", fileId);
            }
        }
        return fileLinks.issue(new FileRef(
            "sn_group",
            "member_file",
            file.getId(),
            file.getStorageKey(),
            file.getFileName(),
            file.getContentType()
        ));
    }

    @Transactional
    public MemberFileResponse remove(Long memberId, Long fileId, String rawReason) {
        Member member = memberService.loadInViewScope(memberId);
        memberService.assertActionScope(MemberPermissions.EDIT, member);

        String reason = MemberService.requireReason(rawReason);
        MemberFile file = fileRepository.findByIdAndMemberId(fileId, memberId)
            .orElseThrow(() -> new NotFoundException("MemberFile", fileId));
        if (!file.isActive()) {
            throw new RuleViolationException("FILE_ALREADY_REMOVED", "File is already removed");
        }

        file.setActive(false);
        file.setRemovedAt(AppTime.now(clock));
        file.setRemovedBy(CurrentUsers.require().userId());
        file.setRemoveReason(reason);

        MemberFile saved = fileRepository.saveAndFlush(file);
        auditLogService.record(new AuditEvent(
            "sn_group",
            "member_file",
            saved.getId(),
            AuditAction.UPDATE,
            Map.of("active", true),
            Map.of("active", false, "removeReason", reason),
            reason
        ));
        return toResponses(List.of(saved)).getFirst();
    }

    private List<MemberFileResponse> toResponses(List<MemberFile> files) {
        if (files.isEmpty()) {
            return List.of();
        }
        Map<String, String> labels = mapper.lookupLabels("FILE_TYPE");
        Set<Long> uploaderIds = files.stream()
            .map(MemberFile::getCreatedBy)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
        Map<Long, String> staffNames = uploaderIds.isEmpty()
            ? Map.of()
            : staffReadService.displayNames(uploaderIds);

        return files.stream().map(f -> new MemberFileResponse(
            f.getId(),
            f.getAppliesTo(),
            f.getFileType(),
            labels.getOrDefault(f.getFileType(), f.getFileType()),
            f.getNomineeId(),
            f.getFileName(),
            f.getContentType(),
            f.getSizeBytes(),
            f.getUploadedAt(),
            f.getCreatedBy() == null ? null : staffNames.get(f.getCreatedBy()),
            f.isActive(),
            f.getRemovedAt(),
            f.getRemoveReason()
        )).toList();
    }
}
