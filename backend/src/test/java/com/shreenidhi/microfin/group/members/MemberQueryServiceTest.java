package com.shreenidhi.microfin.group.members;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.group.members.api.MemberLookupResponse;
import com.shreenidhi.microfin.group.members.api.MemberResponse;
import com.shreenidhi.microfin.group.members.domain.Member;
import com.shreenidhi.microfin.group.members.domain.MemberRepository;
import com.shreenidhi.microfin.group.members.domain.Nominee;
import com.shreenidhi.microfin.group.members.domain.NomineeRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

/** Unit tests U7 for {@link MemberQueryService} masking and lookup. */
class MemberQueryServiceTest {

    private MemberRepository memberRepository;
    private NomineeRepository nomineeRepository;
    private BranchReadService branchReadService;
    private MemberService memberService;
    private MemberQueryService queryService;

    @BeforeEach
    void setUp() {
        memberRepository = mock(MemberRepository.class);
        nomineeRepository = mock(NomineeRepository.class);
        branchReadService = mock(BranchReadService.class);
        memberService = mock(MemberService.class);
        Clock clock = Clock.fixed(Instant.parse("2026-12-24T06:00:00Z"), AppTime.IST);
        MemberMapper mapper = new MemberMapper(branchReadService, mock(LookupService.class));
        queryService = new MemberQueryService(
            memberRepository, nomineeRepository, mock(GroupLoanAccountRepository.class),
            branchReadService, mock(PostingService.class), memberService,
            mock(MemberFileService.class), mapper, clock
        );
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test // U7
    void masksMemberAndNomineeIdsAndReturnsOutOfScopePhoneMatchesWithoutMemberView() {
        AccessClaims lookupOnlyClaims = new AccessClaims(
            1L, LoanType.GROUP, Set.of(1L),
            Map.of(MemberPermissions.LOOKUP, DataScope.ALL)
        );
        SecurityContextHolder.getContext().setAuthentication(
            AccessAuthentications.from(lookupOnlyClaims, "staff", "Staff"));

        Member m1 = new Member();
        m1.setId(1L);
        m1.setMemberNumber("G01/26-27/00001");
        m1.setFirstName("Kavitha");
        m1.setLastName("Rao");
        m1.setBranchId(1L);
        m1.setAadhaarNumber("234567890124");
        m1.setPanNumber("ABCDE1234F");

        Member m2 = new Member();
        m2.setId(2L);
        m2.setMemberNumber("G02/26-27/00002");
        m2.setFirstName("Meena");
        m2.setBranchId(2L);

        when(memberRepository.findTop5ByPhoneOrderByNeedsReviewAscIdDesc("9876543210"))
            .thenReturn(List.of(m1, m2));
        when(branchReadService.nameOf(1L)).thenReturn(Optional.of("Branch One"));
        when(branchReadService.nameOf(2L)).thenReturn(Optional.of("Branch Two"));

        MemberLookupResponse lookup = queryService.lookup(null, "9876543210");
        assertThat(lookup.found()).isTrue();
        assertThat(lookup.matches()).hasSize(2);
        assertThat(lookup.matches()).allSatisfy(match -> {
            assertThat(match.inScope()).isFalse();
            assertThat(match.member()).isNull();
        });

        Nominee nom = new Nominee();
        nom.setId(11L);
        nom.setName("Ramesh");
        nom.setRelation("SPOUSE");
        nom.setAadhaarNumber("345678901238");
        nom.setPanNumber("FGHIJ5678K");

        when(memberService.loadInViewScope(1L)).thenReturn(m1);
        when(nomineeRepository.findByMemberId(1L)).thenReturn(Optional.of(nom));

        MemberResponse masked = queryService.get(1L);
        assertThat(masked.aadhaarNumber()).isEqualTo("•••• •••• 0124");
        assertThat(masked.panNumber()).isEqualTo("••••••234F");
        assertThat(masked.nominee().aadhaarNumber()).isEqualTo("•••• •••• 1238");
        assertThat(masked.nominee().panNumber()).isEqualTo("••••••678K");
    }
}
