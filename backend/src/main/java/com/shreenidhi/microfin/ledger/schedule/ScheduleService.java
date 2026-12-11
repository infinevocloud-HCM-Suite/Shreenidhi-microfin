package com.shreenidhi.microfin.ledger.schedule;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.products.ProductValidator;
import com.shreenidhi.microfin.core.settings.CalendarService;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentBase;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.schedule.api.QuoteRequestDto;
import com.shreenidhi.microfin.ledger.schedule.api.QuoteResponse;
import com.shreenidhi.microfin.ledger.schedule.api.RateSource;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Previews EMI quotes and writes persistent loan repayment schedules across both loan schemas. */
@Service
@RequiredArgsConstructor
public class ScheduleService {

    private static final BigDecimal MAX_MONTHLY_RATE = new BigDecimal("10");
    private static final BigDecimal MAX_ANNUAL_RATE = new BigDecimal("120");

    private final ProductCatalog productCatalog;
    private final CalendarService calendarService;
    private final BusinessLoanInstallmentRepository businessInstallments;
    private final GroupLoanInstallmentRepository groupInstallments;
    private final Clock clock;

    /** Previews an EMI quote for a product belonging to the caller's workspace loan type. */
    @Transactional(readOnly = true)
    public QuoteResponse preview(QuoteRequestDto req, CurrentUser user) {
        Objects.requireNonNull(req, "request must not be null");
        Objects.requireNonNull(user, "user must not be null");

        ProductTerms terms = productCatalog.termsOf(req.productId());
        if (!terms.active() || terms.loanType() != user.loanType()) {
            throw new NotFoundException("Product", req.productId());
        }

        BigDecimal amount = req.amount();
        if (!ProductValidator.isWholeRupees(amount)) {
            throw new ScheduleException(
                ScheduleException.WHOLE_RUPEES,
                "amount",
                "Loan amount must be in whole rupees");
        }
        if (amount.compareTo(terms.minAmount()) < 0 || amount.compareTo(terms.maxAmount()) > 0) {
            throw new ScheduleException(
                ScheduleException.AMOUNT_OUT_OF_RANGE,
                "amount",
                "Loan amount must be between " + terms.minAmount() + " and " + terms.maxAmount());
        }

        List<Integer> allowedTenures = productCatalog.tenuresFor(req.productId(), amount);
        if (req.tenureMonths() == null || !allowedTenures.contains(req.tenureMonths())) {
            throw new ScheduleException(
                ScheduleException.TENURE_NOT_ALLOWED,
                "tenureMonths",
                "Tenure " + req.tenureMonths() + " months is not allowed for this loan amount");
        }

        RepaymentFrequency frequency = req.frequency() != null ? req.frequency() : RepaymentFrequency.DAILY;
        Set<RepaymentFrequency> allowedFrequencies = terms.allowedFrequencies().stream()
            .map(LedgerEnums::of)
            .collect(Collectors.toSet());
        if (!allowedFrequencies.contains(frequency)) {
            throw new ScheduleException(
                ScheduleException.FREQUENCY_NOT_ALLOWED,
                "frequency",
                "Frequency " + frequency + " is not allowed on product " + terms.code());
        }

        EffectiveRate effectiveRate = resolveRate(req, terms, user);

        LocalDate today = AppTime.today(clock);
        LocalDate disbursedOn = req.disbursedOn() != null ? req.disbursedOn() : today;
        if (disbursedOn.isAfter(today)) {
            throw new ScheduleException(
                ScheduleException.DATE_IN_FUTURE,
                "disbursedOn",
                "Disbursement date cannot be in the future");
        }

        CollectionCalendar calendar = new CalendarServiceCollectionCalendar(calendarService, req.stateId());
        BigDecimal principal = Money.scale(amount);
        ScheduleRequest scheduleRequest = new ScheduleRequest(
            principal,
            effectiveRate.rate(),
            effectiveRate.basis(),
            LedgerEnums.of(terms.interestMethod()),
            req.tenureMonths(),
            frequency,
            disbursedOn,
            req.firstDueDate(),
            terms.skipSundays(),
            terms.skipHolidays(),
            calendar
        );

        ScheduleResult result = ScheduleGenerator.generate(scheduleRequest);
        List<ScheduleRow> rows = Boolean.TRUE.equals(req.includeRows()) ? result.rows() : null;
        return new QuoteResponse(
            terms.productId(),
            terms.code(),
            principal,
            effectiveRate.rate(),
            effectiveRate.basis(),
            effectiveRate.source(),
            LedgerEnums.of(terms.interestMethod()),
            req.tenureMonths(),
            frequency,
            disbursedOn,
            result.startDate(),
            result.endDate(),
            result.interest().totalInterest(),
            result.interest().totalReceivable(),
            result.instalmentCount(),
            result.instalmentAmount(),
            result.lastInstalmentAmount(),
            result.rows().getFirst().dueDate(),
            result.rows().getLast().dueDate(),
            rows
        );
    }

    /** Generates and persists initial {@code PENDING} instalment rows for a loan in its schema. */
    @Transactional
    public ScheduleResult write(LoanType loanType, Long loanId, ScheduleRequest request) {
        Objects.requireNonNull(loanType, "loanType must not be null");
        Objects.requireNonNull(loanId, "loanId must not be null");
        Objects.requireNonNull(request, "request must not be null");

        return switch (loanType) {
            case BUSINESS -> writeToSchema(businessInstallments, BusinessLoanInstallment::new, loanId, request);
            case GROUP -> writeToSchema(groupInstallments, GroupLoanInstallment::new, loanId, request);
        };
    }

    private <T extends LoanInstallmentBase> ScheduleResult writeToSchema(
        LoanInstallmentRepository<T> repository,
        Supplier<T> factory,
        Long loanId,
        ScheduleRequest request
    ) {
        if (repository.existsByLoanId(loanId)) {
            throw new ConflictException("SCHEDULE_EXISTS", "Schedule already exists for loan " + loanId);
        }
        ScheduleResult result = ScheduleGenerator.generate(request);
        BigDecimal zeroPaid = Money.scale(BigDecimal.ZERO);
        List<T> entities = result.rows().stream()
            .map(row -> toInstallmentEntity(factory.get(), loanId, row, zeroPaid))
            .toList();
        repository.saveAll(entities);
        return result;
    }

    private static <T extends LoanInstallmentBase> T toInstallmentEntity(
        T entity,
        Long loanId,
        ScheduleRow row,
        BigDecimal zeroPaid
    ) {
        entity.setLoanId(loanId);
        entity.setSeqNo(row.seqNo());
        entity.setDueDate(row.dueDate());
        entity.setPrincipalDue(row.principalDue());
        entity.setInterestDue(row.interestDue());
        entity.setAmountDue(row.amountDue());
        entity.setPaidAmount(zeroPaid);
        entity.setStatus(InstallmentStatus.PENDING);
        return entity;
    }

    private static EffectiveRate resolveRate(QuoteRequestDto req, ProductTerms terms, CurrentUser user) {
        BigDecimal productRate = terms.interestRate();
        RateBasis productBasis = LedgerEnums.of(terms.rateBasis());
        boolean canOverride = terms.allowRateOverride() && user.hasAction(LoanPermissions.LOAN_RATE_OVERRIDE);
        if (!canOverride || (req.interestRate() == null && req.rateBasis() == null)) {
            return new EffectiveRate(productRate, productBasis, RateSource.PRODUCT);
        }

        if (req.interestRate() == null) {
            if (req.rateBasis() != null && req.rateBasis() != productBasis) {
                throw new ScheduleException(
                    ScheduleException.RATE_REQUIRED,
                    "interestRate",
                    "Interest rate is required when overriding rate basis");
            }
            return new EffectiveRate(productRate, productBasis, RateSource.PRODUCT);
        }

        RateBasis effectiveBasis = req.rateBasis() != null ? req.rateBasis() : productBasis;
        BigDecimal maxRate = effectiveBasis == RateBasis.MONTHLY ? MAX_MONTHLY_RATE : MAX_ANNUAL_RATE;
        BigDecimal candidateRate = req.interestRate();
        if (candidateRate.compareTo(BigDecimal.ZERO) <= 0 || candidateRate.compareTo(maxRate) > 0) {
            throw new ScheduleException(
                ScheduleException.RATE_OUT_OF_RANGE,
                "interestRate",
                "Interest rate must be > 0 and <= " + maxRate + " for " + effectiveBasis + " basis");
        }

        boolean differsFromProduct = candidateRate.compareTo(productRate) != 0 || effectiveBasis != productBasis;
        RateSource source = differsFromProduct ? RateSource.OVERRIDE : RateSource.PRODUCT;
        return new EffectiveRate(candidateRate, effectiveBasis, source);
    }

    private record EffectiveRate(BigDecimal rate, RateBasis basis, RateSource source) {
    }
}
