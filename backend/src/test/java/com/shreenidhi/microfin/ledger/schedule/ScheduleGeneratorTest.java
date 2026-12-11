package com.shreenidhi.microfin.ledger.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests U4–U14 for {@link ScheduleGenerator}. */
class ScheduleGeneratorTest {

    private static final CollectionCalendar NO_HOLIDAYS = d -> false;

    @Test // U4
    void windowClampsMonthEnd() {
        ScheduleResult result = ScheduleGenerator.generate(new ScheduleRequest(
            new BigDecimal("28000"),
            new BigDecimal("1.5"),
            RateBasis.MONTHLY,
            InterestMethod.FLAT,
            1,
            RepaymentFrequency.DAILY,
            LocalDate.of(2026, 1, 31),
            null,
            false,
            false,
            NO_HOLIDAYS
        ));

        assertThat(result.startDate()).isEqualTo(LocalDate.of(2026, 2, 1));
        assertThat(result.endDate()).isEqualTo(LocalDate.of(2026, 2, 28));
        assertThat(result.instalmentCount()).isEqualTo(28);
        assertThat(result.rows()).hasSize(28);
    }

    @Test // U5
    void leapYearDaily() {
        ScheduleResult result = ScheduleGenerator.generate(new ScheduleRequest(
            new BigDecimal("50000"),
            new BigDecimal("1.5"),
            RateBasis.MONTHLY,
            InterestMethod.FLAT,
            12,
            RepaymentFrequency.DAILY,
            LocalDate.of(2027, 12, 31),
            null,
            false,
            false,
            NO_HOLIDAYS
        ));

        assertThat(result.startDate()).isEqualTo(LocalDate.of(2028, 1, 1));
        assertThat(result.endDate()).isEqualTo(LocalDate.of(2028, 12, 31));
        assertThat(result.instalmentCount()).isEqualTo(366);
        assertThat(result.rows()).hasSize(366);
    }

    @Test // U6
    void dailyRoundingLastRow() {
        ScheduleResult result = ScheduleGenerator.generate(new ScheduleRequest(
            new BigDecimal("100000"),
            new BigDecimal("1.5"),
            RateBasis.MONTHLY,
            InterestMethod.FLAT,
            12,
            RepaymentFrequency.DAILY,
            LocalDate.of(2026, 1, 15),
            null,
            false,
            false,
            NO_HOLIDAYS
        ));

        assertThat(result.startDate()).isEqualTo(LocalDate.of(2026, 1, 16));
        assertThat(result.endDate()).isEqualTo(LocalDate.of(2027, 1, 15));
        assertThat(result.instalmentCount()).isEqualTo(365);
        assertThat(result.instalmentAmount()).isEqualByComparingTo("323.29");
        assertThat(result.lastInstalmentAmount()).isEqualByComparingTo("322.44");

        ScheduleRow first = result.rows().getFirst();
        assertThat(first.principalDue()).isEqualByComparingTo("273.97");
        assertThat(first.interestDue()).isEqualByComparingTo("49.32");
        assertThat(first.amountDue()).isEqualByComparingTo("323.29");

        ScheduleRow last = result.rows().getLast();
        assertThat(last.seqNo()).isEqualTo(365);
        assertThat(last.principalDue()).isEqualByComparingTo("274.92");
        assertThat(last.interestDue()).isEqualByComparingTo("47.52");
        assertThat(last.amountDue()).isEqualByComparingTo("322.44");

        assertSumsAndPerRowInvariant(result, new BigDecimal("100000.00"));
    }

    @Test // U7
    void everyRowBalances() {
        BigDecimal[] principals = {
            new BigDecimal("5000"), new BigDecimal("15000"), new BigDecimal("30000"),
            new BigDecimal("75000"), new BigDecimal("100000"), new BigDecimal("250000")
        };
        BigDecimal[] rates = {new BigDecimal("1.0"), new BigDecimal("1.5"), new BigDecimal("18.0")};
        RateBasis[] bases = {RateBasis.MONTHLY, RateBasis.ANNUAL};
        int[] tenures = {6, 12, 18};
        RepaymentFrequency[] frequencies = {
            RepaymentFrequency.DAILY, RepaymentFrequency.WEEKLY,
            RepaymentFrequency.FORTNIGHTLY, RepaymentFrequency.MONTHLY
        };
        boolean[] bools = {false, true};

        LocalDate disbursedOn = LocalDate.of(2026, 1, 15);
        LocalDate firstDue = LocalDate.of(2026, 1, 20);
        CollectionCalendar calendar = d -> d.getDayOfMonth() == 26 && d.getMonthValue() == 1;

        int combinations = 0;
        for (BigDecimal principal : principals) {
            for (BigDecimal rate : rates) {
                RateBasis basis = rate.compareTo(new BigDecimal("10")) > 0 ? RateBasis.ANNUAL : RateBasis.MONTHLY;
                for (int tenure : tenures) {
                    for (RepaymentFrequency freq : frequencies) {
                        for (boolean skipSundays : bools) {
                            ScheduleResult result = ScheduleGenerator.generate(new ScheduleRequest(
                                principal,
                                rate,
                                basis,
                                InterestMethod.FLAT,
                                tenure,
                                freq,
                                disbursedOn,
                                freq == RepaymentFrequency.DAILY ? null : firstDue,
                                skipSundays,
                                skipSundays,
                                calendar
                            ));
                            assertSumsAndPerRowInvariant(result, principal);
                            for (ScheduleRow row : result.rows()) {
                                assertThat(row.amountDue()).isPositive();
                            }
                            combinations++;
                            if (combinations >= 200) {
                                break;
                            }
                        }
                        if (combinations >= 200) {
                            break;
                        }
                    }
                    if (combinations >= 200) {
                        break;
                    }
                }
                if (combinations >= 200) {
                    break;
                }
            }
            if (combinations >= 200) {
                break;
            }
        }
        assertThat(combinations).isGreaterThanOrEqualTo(200);
    }

    @Test // U8
    void weeklyFromFirstDue() {
        ScheduleResult result = ScheduleGenerator.generate(new ScheduleRequest(
            new BigDecimal("30000"),
            new BigDecimal("2"),
            RateBasis.MONTHLY,
            InterestMethod.FLAT,
            12,
            RepaymentFrequency.WEEKLY,
            LocalDate.of(2026, 1, 12),
            LocalDate.of(2026, 1, 14),
            false,
            false,
            NO_HOLIDAYS
        ));

        assertThat(result.interest().totalInterest()).isEqualByComparingTo("7200.00");
        assertThat(result.interest().totalReceivable()).isEqualByComparingTo("37200.00");
        assertThat(result.endDate()).isEqualTo(LocalDate.of(2027, 1, 12));
        assertThat(result.instalmentCount()).isEqualTo(52);
        assertThat(result.instalmentAmount()).isEqualByComparingTo("715.38");
        assertThat(result.lastInstalmentAmount()).isEqualByComparingTo("715.62");
        assertThat(result.rows().getFirst().dueDate()).isEqualTo(LocalDate.of(2026, 1, 14));
        assertThat(result.rows().getLast().dueDate()).isEqualTo(LocalDate.of(2027, 1, 6));
        assertThat(result.rows()).allMatch(r -> r.dueDate().getDayOfWeek() == DayOfWeek.WEDNESDAY);
        assertSumsAndPerRowInvariant(result, new BigDecimal("30000.00"));
    }

    @Test // U9
    void monthlyAnchoredOnDate() {
        ScheduleResult result = ScheduleGenerator.generate(new ScheduleRequest(
            new BigDecimal("24000"),
            new BigDecimal("1.5"),
            RateBasis.MONTHLY,
            InterestMethod.FLAT,
            6,
            RepaymentFrequency.MONTHLY,
            LocalDate.of(2026, 1, 15),
            LocalDate.of(2026, 1, 31),
            false,
            false,
            NO_HOLIDAYS
        ));

        List<LocalDate> dueDates = result.rows().stream().map(ScheduleRow::dueDate).toList();
        assertThat(dueDates).containsExactly(
            LocalDate.of(2026, 1, 31),
            LocalDate.of(2026, 2, 28),
            LocalDate.of(2026, 3, 31),
            LocalDate.of(2026, 4, 30),
            LocalDate.of(2026, 5, 31),
            LocalDate.of(2026, 6, 30)
        );
    }

    @Test // U10
    void deterministic() {
        ScheduleRequest req = new ScheduleRequest(
            new BigDecimal("100000"),
            new BigDecimal("1.5"),
            RateBasis.MONTHLY,
            InterestMethod.FLAT,
            12,
            RepaymentFrequency.DAILY,
            LocalDate.of(2026, 1, 15),
            null,
            true,
            true,
            d -> d.equals(LocalDate.of(2026, 1, 26))
        );

        ScheduleResult first = ScheduleGenerator.generate(req);
        ScheduleResult second = ScheduleGenerator.generate(req);
        assertThat(first).isEqualTo(second);
    }

    @Test // U11
    void skipSundaysDaily() {
        ScheduleResult result = ScheduleGenerator.generate(new ScheduleRequest(
            new BigDecimal("100000"),
            new BigDecimal("1.5"),
            RateBasis.MONTHLY,
            InterestMethod.FLAT,
            12,
            RepaymentFrequency.DAILY,
            LocalDate.of(2026, 1, 15),
            null,
            true,
            false,
            NO_HOLIDAYS
        ));

        assertThat(result.instalmentCount()).isEqualTo(313);
        assertThat(result.rows()).noneMatch(r -> r.dueDate().getDayOfWeek() == DayOfWeek.SUNDAY);
        assertSumsAndPerRowInvariant(result, new BigDecimal("100000.00"));
    }

    @Test // U12
    void weeklyIgnoresCalendarFlags() {
        LocalDate wednesdayHoliday = LocalDate.of(2026, 1, 28);
        Set<LocalDate> holidays = Set.of(wednesdayHoliday);

        ScheduleResult withoutFlags = ScheduleGenerator.generate(new ScheduleRequest(
            new BigDecimal("30000"),
            new BigDecimal("2"),
            RateBasis.MONTHLY,
            InterestMethod.FLAT,
            12,
            RepaymentFrequency.WEEKLY,
            LocalDate.of(2026, 1, 12),
            LocalDate.of(2026, 1, 14),
            false,
            false,
            NO_HOLIDAYS
        ));
        ScheduleResult withFlags = ScheduleGenerator.generate(new ScheduleRequest(
            new BigDecimal("30000"),
            new BigDecimal("2"),
            RateBasis.MONTHLY,
            InterestMethod.FLAT,
            12,
            RepaymentFrequency.WEEKLY,
            LocalDate.of(2026, 1, 12),
            LocalDate.of(2026, 1, 14),
            true,
            true,
            holidays::contains
        ));

        assertThat(withFlags.instalmentCount()).isEqualTo(withoutFlags.instalmentCount());
        assertThat(withFlags.rows().stream().map(ScheduleRow::dueDate))
            .contains(wednesdayHoliday);
    }

    @Test // U13
    void emptyAndTooSmall() {
        assertThatThrownBy(() -> ScheduleGenerator.generate(new ScheduleRequest(
            new BigDecimal("10000"),
            new BigDecimal("1.5"),
            RateBasis.MONTHLY,
            InterestMethod.FLAT,
            1,
            RepaymentFrequency.DAILY,
            LocalDate.of(2026, 1, 15),
            null,
            true,
            true,
            d -> true
        )))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.SCHEDULE_EMPTY);

        assertThatThrownBy(() -> ScheduleGenerator.generate(new ScheduleRequest(
            new BigDecimal("1.00"),
            new BigDecimal("1.5"),
            RateBasis.MONTHLY,
            InterestMethod.FLAT,
            12,
            RepaymentFrequency.DAILY,
            LocalDate.of(2026, 1, 15),
            null,
            false,
            false,
            NO_HOLIDAYS
        )))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.SCHEDULE_TOO_SMALL);
    }

    @Test // U14
    void firstDueValidation() {
        LocalDate disbursedOn = LocalDate.of(2026, 1, 15);
        assertThatThrownBy(() -> ScheduleGenerator.generate(new ScheduleRequest(
            new BigDecimal("30000"),
            new BigDecimal("2"),
            RateBasis.MONTHLY,
            InterestMethod.FLAT,
            1,
            RepaymentFrequency.WEEKLY,
            disbursedOn,
            null,
            false,
            false,
            NO_HOLIDAYS
        )))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.FIRST_DUE_INVALID);

        assertThatThrownBy(() -> ScheduleGenerator.generate(new ScheduleRequest(
            new BigDecimal("30000"),
            new BigDecimal("2"),
            RateBasis.MONTHLY,
            InterestMethod.FLAT,
            1,
            RepaymentFrequency.WEEKLY,
            disbursedOn,
            disbursedOn,
            false,
            false,
            NO_HOLIDAYS
        )))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.FIRST_DUE_INVALID);

        assertThatThrownBy(() -> ScheduleGenerator.generate(new ScheduleRequest(
            new BigDecimal("30000"),
            new BigDecimal("2"),
            RateBasis.MONTHLY,
            InterestMethod.FLAT,
            1,
            RepaymentFrequency.WEEKLY,
            disbursedOn,
            disbursedOn.plusMonths(1).plusDays(1),
            false,
            false,
            NO_HOLIDAYS
        )))
            .isInstanceOf(ScheduleException.class)
            .extracting(ex -> ((ScheduleException) ex).getCode())
            .isEqualTo(ScheduleException.FIRST_DUE_INVALID);
    }

    private static void assertSumsAndPerRowInvariant(ScheduleResult result, BigDecimal expectedPrincipal) {
        BigDecimal sumPrincipal = BigDecimal.ZERO;
        BigDecimal sumInterest = BigDecimal.ZERO;
        BigDecimal sumAmount = BigDecimal.ZERO;
        for (int i = 0; i < result.rows().size(); i++) {
            ScheduleRow row = result.rows().get(i);
            assertThat(row.seqNo()).isEqualTo(i + 1);
            assertThat(row.principalDue().add(row.interestDue())).isEqualByComparingTo(row.amountDue());
            sumPrincipal = sumPrincipal.add(row.principalDue());
            sumInterest = sumInterest.add(row.interestDue());
            sumAmount = sumAmount.add(row.amountDue());
        }
        assertThat(sumPrincipal).isEqualByComparingTo(expectedPrincipal);
        assertThat(sumInterest).isEqualByComparingTo(result.interest().totalInterest());
        assertThat(sumAmount).isEqualByComparingTo(result.interest().totalReceivable());
    }
}

