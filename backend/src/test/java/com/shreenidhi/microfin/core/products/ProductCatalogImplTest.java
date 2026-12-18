package com.shreenidhi.microfin.core.products;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.core.products.domain.LoanProduct;
import com.shreenidhi.microfin.core.products.domain.LoanProductRange;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class ProductCatalogImplTest {

    @Test // U6
    void resolvesTenuresForAmountAndRejectsPaiseOrOutOfRange() {
        LoanProductRepository repo = Mockito.mock(LoanProductRepository.class);
        LoanProduct product = new LoanProduct();
        product.setId(1L);
        product.setCode("BL-STD");
        product.setRanges(List.of(
            range("1.00", "100000.00", List.of(12)),
            range("100001.00", "150000.00", List.of(12, 15)),
            range("150001.00", "300000.00", List.of(12, 15, 18, 21, 24))
        ));
        when(repo.findById(1L)).thenReturn(Optional.of(product));

        ProductCatalogImpl catalog = new ProductCatalogImpl(repo);

        assertThat(catalog.tenuresFor(1L, new BigDecimal("100000"))).containsExactly(12);
        assertThat(catalog.tenuresFor(1L, new BigDecimal("100001"))).containsExactly(12, 15);

        assertThatThrownBy(() -> catalog.tenuresFor(1L, new BigDecimal("300001")))
            .isInstanceOf(RuleViolationException.class)
            .extracting(ex -> ((RuleViolationException) ex).getCode())
            .isEqualTo("AMOUNT_OUT_OF_RANGE");

        assertThatThrownBy(() -> catalog.tenuresFor(1L, new BigDecimal("500.50")))
            .isInstanceOf(RuleViolationException.class)
            .extracting(ex -> ((RuleViolationException) ex).getCode())
            .isEqualTo("WHOLE_RUPEES");
    }

    private static LoanProductRange range(String min, String max, List<Integer> tenures) {
        LoanProductRange r = new LoanProductRange();
        r.setMinAmount(new BigDecimal(min));
        r.setMaxAmount(new BigDecimal(max));
        r.setTenuresMonths(tenures);
        return r;
    }
}
