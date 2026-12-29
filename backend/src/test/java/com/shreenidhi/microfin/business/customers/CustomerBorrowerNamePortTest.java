package com.shreenidhi.microfin.business.customers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.business.customers.domain.CustomerRepository;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort.BorrowerSummary;
import com.shreenidhi.microfin.ledger.posting.CompositeBorrowerNamePort;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;

/** Unit tests for {@link CustomerBorrowerNamePort} and {@link CompositeBorrowerNamePort}. */
class CustomerBorrowerNamePortTest {

    @Test
    void resolvesBusinessNamesAndDelegatesThroughCompositePort() {
        CustomerRepository repo = mock(CustomerRepository.class);
        CustomerBorrowerNamePort source = new CustomerBorrowerNamePort(repo);
        CompositeBorrowerNamePort port = new CompositeBorrowerNamePort(List.of(source));

        Customer c1 = new Customer();
        c1.setId(1L);
        c1.setName("Suresh");
        Customer c2 = new Customer();
        c2.setId(2L);
        c2.setName("Lakshmi");

        when(repo.findById(1L)).thenReturn(Optional.of(c1));
        assertThat(port.nameOf(LoanType.BUSINESS, 1L)).contains("Suresh");
        assertThat(port.nameOf(LoanType.GROUP, 1L)).isEmpty();
        verify(repo, times(1)).findById(1L);

        when(repo.findAllByIdIn(List.of(1L, 2L))).thenReturn(List.of(c1, c2));
        assertThat(port.namesOf(LoanType.BUSINESS, List.of(1L, 2L)))
            .containsEntry(1L, "Suresh")
            .containsEntry(2L, "Lakshmi");
        verify(repo, times(1)).findAllByIdIn(List.of(1L, 2L));
        assertThat(port.namesOf(LoanType.GROUP, List.of(1L, 2L))).isEmpty();
    }

    @Test // T-33 U5 regression (kept through the T-41 composite port)
    void detailsOfMapsFourFieldsAndReturnsEmptyWithoutQueryForGroupOrEmpty() {
        CustomerRepository repo = mock(CustomerRepository.class);
        CompositeBorrowerNamePort port = new CompositeBorrowerNamePort(List.of(new CustomerBorrowerNamePort(repo)));

        Customer c = new Customer();
        c.setId(7L);
        c.setCustomerNumber("CUST-007");
        c.setName("Meera");
        c.setPhone("9876543210");
        when(repo.findAllByIdIn(List.of(7L))).thenReturn(List.of(c));

        Map<Long, BorrowerSummary> details = port.detailsOf(LoanType.BUSINESS, List.of(7L));
        assertThat(details).containsEntry(7L, new BorrowerSummary(7L, "CUST-007", "Meera", "9876543210"));
        verify(repo, times(1)).findAllByIdIn(List.of(7L));

        assertThat(port.detailsOf(LoanType.GROUP, List.of(7L))).isEmpty();
        assertThat(port.detailsOf(LoanType.BUSINESS, List.of())).isEmpty();
        verify(repo, times(1)).findAllByIdIn(List.of(7L));
    }

    @Test // T-33 U5 regression (kept through the T-41 composite port)
    void matchingIdsHandlesShortDigitsBlankGroupAndEscapesWildcards() {
        CustomerRepository repo = mock(CustomerRepository.class);
        CompositeBorrowerNamePort port = new CompositeBorrowerNamePort(List.of(new CustomerBorrowerNamePort(repo)));

        assertThat(port.matchingIds(LoanType.BUSINESS, "98")).isEmpty();
        assertThat(port.matchingIds(LoanType.BUSINESS, "   ")).isEmpty();
        assertThat(port.matchingIds(LoanType.GROUP, "Ramesh")).isEmpty();
        verifyNoInteractions(repo);

        PageRequest cap500 = PageRequest.of(0, 500);
        when(repo.findIdsByDigitsQuery("987%", cap500)).thenReturn(List.of(11L, 12L));
        assertThat(port.matchingIds(LoanType.BUSINESS, "987")).containsExactly(11L, 12L);

        when(repo.findIdsByTextQuery("%50!% off!_!!%", "50!% Off!_!!%", cap500)).thenReturn(List.of(22L));
        assertThat(port.matchingIds(LoanType.BUSINESS, "50% Off_!")).containsExactly(22L);
    }
}
