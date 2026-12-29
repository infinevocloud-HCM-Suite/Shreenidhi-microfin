package com.shreenidhi.microfin.group.members;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.files.FileCategory;
import com.shreenidhi.microfin.common.files.FileUploadService;
import com.shreenidhi.microfin.common.files.StoredFile;
import com.shreenidhi.microfin.common.files.UploadedFile;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.files.FileLinks;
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
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

/** Unit tests U8 for {@link MemberFileService}. */
class MemberFileServiceTest {

    private MemberFileRepository fileRepository;
    private NomineeRepository nomineeRepository;
    private FileUploadService fileUploadService;
    private LookupService lookupService;
    private StaffReadService staffReadService;
    private MemberFileService service;

    @BeforeEach
    void setUp() {
        fileRepository = mock(MemberFileRepository.class);
        nomineeRepository = mock(NomineeRepository.class);
        MemberService memberService = mock(MemberService.class);
        fileUploadService = mock(FileUploadService.class);
        lookupService = mock(LookupService.class);
        staffReadService = mock(StaffReadService.class);
        Clock clock = Clock.fixed(Instant.parse("2026-12-24T06:00:00Z"), AppTime.IST);
        MemberMapper mapper = new MemberMapper(null, lookupService);
        service = new MemberFileService(
            fileRepository, nomineeRepository, memberService, fileUploadService,
            mock(FileLinks.class), staffReadService, lookupService,
            mock(AuditLogService.class), mapper, clock
        );

        Member member = new Member();
        member.setId(1L);
        when(memberService.loadInViewScope(1L)).thenReturn(member);
        doNothing().when(memberService).assertActionScope(MemberPermissions.EDIT, member);
    }

    @Test // U8
    void enforcesFileTypeNomineePresenceLimitAndAppliesTo() {
        MockMultipartFile file = new MockMultipartFile("file", "photo.png", "image/png", new byte[] {1, 2, 3});

        assertThatThrownBy(() -> service.upload(1L, "SHOP_FRONT", MemberFileAppliesTo.MEMBER, file))
            .isInstanceOf(RuleViolationException.class)
            .satisfies(ex -> assertThat(((RuleViolationException) ex).getCode())
                .isEqualTo("FILE_TYPE_NOT_ALLOWED_HERE"));

        when(lookupService.exists("FILE_TYPE", "AADHAAR")).thenReturn(true);
        when(fileRepository.countByMemberIdAndActiveTrue(1L)).thenReturn(30L);
        assertThatThrownBy(() -> service.upload(1L, "AADHAAR", MemberFileAppliesTo.NOMINEE, file))
            .isInstanceOf(RuleViolationException.class)
            .satisfies(ex -> assertThat(((RuleViolationException) ex).getCode())
                .isEqualTo("MEMBER_FILE_LIMIT"));

        when(fileRepository.countByMemberIdAndActiveTrue(1L)).thenReturn(2L);
        when(nomineeRepository.findByMemberId(1L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.upload(1L, "AADHAAR", MemberFileAppliesTo.NOMINEE, file))
            .isInstanceOf(RuleViolationException.class)
            .satisfies(ex -> assertThat(((RuleViolationException) ex).getCode())
                .isEqualTo("NOMINEE_REQUIRED"));

        Nominee nominee = new Nominee();
        nominee.setId(77L);
        when(nomineeRepository.findByMemberId(1L)).thenReturn(Optional.of(nominee));
        when(fileUploadService.store(FileCategory.MEMBER_DOCUMENT, file))
            .thenReturn(new UploadedFile(
                new StoredFile("member_document/k1.png", 100L, "image/png", "abc"),
                "photo.png", "image/png", 100L, 120L, true));
        when(fileRepository.saveAndFlush(any(MemberFile.class))).thenAnswer(inv -> {
            MemberFile mf = inv.getArgument(0);
            mf.setId(5L);
            return mf;
        });
        when(staffReadService.displayNames(any())).thenReturn(Map.of(1L, "Staff"));

        MemberFileResponse res = service.upload(1L, "AADHAAR", MemberFileAppliesTo.NOMINEE, file);
        assertThat(res.appliesTo()).isEqualTo(MemberFileAppliesTo.NOMINEE);
        assertThat(res.nomineeId()).isEqualTo(77L);
    }
}
