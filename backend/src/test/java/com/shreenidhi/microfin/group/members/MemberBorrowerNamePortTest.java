package com.shreenidhi.microfin.group.members;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.group.members.domain.Member;
import com.shreenidhi.microfin.group.members.domain.MemberRepository;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort.BorrowerSummary;
import com.shreenidhi.microfin.ledger.posting.BorrowerNameSource;
import com.shreenidhi.microfin.ledger.posting.CompositeBorrowerNamePort;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests U9 for {@link MemberBorrowerNamePort} and {@link CompositeBorrowerNamePort}. */
class MemberBorrowerNamePortTest {

    @Test // U9
    void routesGroupAndBusinessNamesThroughCompositePortWithoutCrossModuleImports() {
        MemberRepository memberRepo = mock(MemberRepository.class);
        BorrowerNameSource groupSource = new MemberBorrowerNamePort(memberRepo);
        BorrowerNameSource stubBusinessSource = new BorrowerNameSource() {
            @Override public LoanType supports() { return LoanType.BUSINESS; }
            @Override public Optional<String> nameOf(Long id) { return Optional.of("Business Borrower"); }
            @Override public Map<Long, String> namesOf(Collection<Long> ids) { return Map.of(1L, "Business Borrower"); }
            @Override public Map<Long, BorrowerSummary> detailsOf(Collection<Long> ids) { return Map.of(); }
            @Override public Set<Long> matchingIds(String q) { return Set.of(); }
        };

        CompositeBorrowerNamePort port = new CompositeBorrowerNamePort(List.of(stubBusinessSource, groupSource));

        Member m1 = new Member();
        m1.setId(10L);
        m1.setFirstName("Kavitha");
        m1.setLastName("Rao");
        Member m2 = new Member();
        m2.setId(11L);
        m2.setFirstName("Meena");
        m2.setMiddleName("K");
        m2.setLastName("Devi");

        when(memberRepo.findById(10L)).thenReturn(Optional.of(m1));
        assertThat(port.nameOf(LoanType.GROUP, 10L)).contains("Kavitha Rao");
        assertThat(port.nameOf(LoanType.BUSINESS, 1L)).contains("Business Borrower");

        when(memberRepo.findAllByIdIn(List.of(10L, 11L))).thenReturn(List.of(m1, m2));
        assertThat(port.namesOf(LoanType.GROUP, List.of(10L, 11L)))
            .containsEntry(10L, "Kavitha Rao")
            .containsEntry(11L, "Meena K Devi");
        verify(memberRepo, times(1)).findAllByIdIn(List.of(10L, 11L));
    }
}
