package com.shreenidhi.microfin.business.customers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.business.customers.domain.CustomerRepository;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.posting.CompositeBorrowerNamePort;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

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
}
