package com.shreenidhi.microfin.reports.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Unit tests for schedule recipient trimming, deduplication, length caps, and domain allowlist (T-26 U5). */
class RecipientRulesTest {

    @Test
    void trimsLowerCasesAndDeduplicatesPreservingOrder() {
        String joined = RecipientRules.normalizeAndValidate(
            List.of(" Ops@Shreenidhi.in ", "ops@shreenidhi.in", "Audit@Partner.ORG"),
            "shreenidhi.in, partner.org");

        assertThat(joined).isEqualTo("ops@shreenidhi.in,audit@partner.org");
    }

    @Test
    void rejectsOver20AddressesOver1000CharsDisallowedDomainAndEmptySetting() {
        List<String> tooMany = new ArrayList<>();
        for (int i = 1; i <= 21; i++) {
            tooMany.add("user" + i + "@shreenidhi.in");
        }
        assertThatThrownBy(() -> RecipientRules.normalizeAndValidate(tooMany, "shreenidhi.in"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("VALIDATION_FAILED");

        String longLocal = "a".repeat(90);
        List<String> tooLong = new ArrayList<>();
        for (int i = 1; i <= 11; i++) {
            tooLong.add(longLocal + i + "@shreenidhi.in");
        }
        assertThatThrownBy(() -> RecipientRules.normalizeAndValidate(tooLong, "shreenidhi.in"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("VALIDATION_FAILED");

        assertThatThrownBy(() -> RecipientRules.normalizeAndValidate(List.of("user@gmail.com"), "shreenidhi.in"))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("RECIPIENT_DOMAIN_NOT_ALLOWED");

        assertThatThrownBy(() -> RecipientRules.normalizeAndValidate(List.of("user@shreenidhi.in"), null))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("RECIPIENT_DOMAIN_NOT_ALLOWED");
    }
}

