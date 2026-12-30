package com.shreenidhi.microfin.core.notify;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link ReceiptMessageTemplate} (T-48 U2). */
class ReceiptMessageTemplateTest {

    @Test
    void rendersEnglishAndKannadaTemplatesWithoutSensitivePii() {
        String date = ReceiptMessageTemplate.formatDate(LocalDate.of(2026, 2, 20));
        String amount = ReceiptMessageTemplate.formatIndianAmount(new BigDecimal("125000.5"));
        String balance = ReceiptMessageTemplate.formatIndianAmount(new BigDecimal("50000"));

        assertThat(date).isEqualTo("20-02-2026");
        assertThat(amount).isEqualTo("1,25,000.50");
        assertThat(balance).isEqualTo("50,000.00");

        String en = ReceiptMessageTemplate.render(
            "en", "Shreenidhi Finance", "Main Branch", "B001/25-26/00042",
            "LN-0001", date, amount, "Cash", balance, true);
        assertThat(en)
            .contains("Shreenidhi Finance")
            .contains("B001/25-26/00042")
            .contains("₹1,25,000.50")
            .contains("Cash")
            .contains("20-02-2026")
            .contains("Balance ₹50,000.00")
            .contains("Loan settled.")
            .doesNotContainIgnoringCase("aadhaar")
            .doesNotContainIgnoringCase("pan");

        String enNonSettlement = ReceiptMessageTemplate.render(
            "en", "Shreenidhi Finance", "Main Branch", "B001/25-26/00042",
            "LN-0001", date, amount, "Cash", balance, false);
        assertThat(enNonSettlement).doesNotContain("Loan settled.");

        String kn = ReceiptMessageTemplate.render(
            "kn", "Shreenidhi Finance", "Main Branch", "B001/25-26/00042",
            "LN-0001", date, amount, "Cash", balance, true);
        assertThat(kn)
            .contains("ರಶೀದಿ B001/25-26/00042")
            .contains("₹1,25,000.50")
            .contains("20-02-2026")
            .contains("ಬಾಕಿ ₹50,000.00")
            .contains("ಸಾಲ ತೀರುವಳಿ ಪೂರ್ಣ.")
            .doesNotContainIgnoringCase("aadhaar")
            .doesNotContainIgnoringCase("pan");

        String knNonSettlement = ReceiptMessageTemplate.render(
            "kn", "Shreenidhi Finance", "Main Branch", "B001/25-26/00042",
            "LN-0001", date, amount, "Cash", balance, false);
        assertThat(knNonSettlement).doesNotContain("ಸಾಲ ತೀರುವಳಿ ಪೂರ್ಣ.");
    }
}
