package com.shreenidhi.microfin.core.products;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.products.api.DocumentDto;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.OfferedProduct;
import com.shreenidhi.microfin.core.products.api.PenaltyRuleDto;
import com.shreenidhi.microfin.core.products.api.ProductRequest;
import com.shreenidhi.microfin.core.products.api.ProductResponse;
import com.shreenidhi.microfin.core.products.api.RangeDto;
import com.shreenidhi.microfin.core.products.api.ReplaceDocumentsRequest;
import com.shreenidhi.microfin.core.products.api.ReplaceRangesRequest;
import com.shreenidhi.microfin.core.products.api.SlabDto;
import com.shreenidhi.microfin.core.products.domain.LoanProduct;
import com.shreenidhi.microfin.core.products.domain.LoanProductRange;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.core.products.domain.PenaltyRule;
import com.shreenidhi.microfin.core.products.domain.PenaltySlab;
import com.shreenidhi.microfin.core.products.domain.ProductDocument;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Service managing loan products, ranges, penalty rules, and document checklists. */
@Service
public class ProductService {

    private final LoanProductRepository loanProductRepository;
    private final ProductValidator productValidator;
    private final AuditLogService auditLogService;
    private final UserRepository userRepository;
    private final Clock clock;
    private final EntityManager entityManager;

    public ProductService(
        LoanProductRepository loanProductRepository,
        ProductValidator productValidator,
        AuditLogService auditLogService,
        UserRepository userRepository,
        Clock clock,
        EntityManager entityManager
    ) {
        this.loanProductRepository = loanProductRepository;
        this.productValidator = productValidator;
        this.auditLogService = auditLogService;
        this.userRepository = userRepository;
        this.clock = clock;
        this.entityManager = entityManager;
    }

    @Transactional(readOnly = true)
    public List<ProductResponse> list(boolean includeInactive) {
        LoanType loanType = requireWorkspace();
        List<LoanProduct> products = includeInactive
            ? loanProductRepository.findByLoanTypeOrderByNameAsc(loanType)
            : loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(loanType);
        Map<Long, String> names = resolveActorNames(products);
        return products.stream().map(p -> toResponse(p, names)).toList();
    }

    @Transactional(readOnly = true)
    public ProductResponse get(Long id) {
        LoanType loanType = requireWorkspace();
        LoanProduct product = loanProductRepository.findByIdAndLoanType(id, loanType)
            .orElseThrow(() -> new NotFoundException("LoanProduct", id));
        return toResponse(product, resolveActorNames(List.of(product)));
    }

    @Transactional(readOnly = true)
    public List<OfferedProduct> listOffered() {
        LoanType loanType = requireWorkspace();
        LocalDate today = AppTime.today(clock);
        return loanProductRepository.findOffered(loanType, today).stream()
            .map(this::toOfferedProduct)
            .toList();
    }

    @Transactional
    public ProductResponse create(ProductRequest req) {
        LoanType loanType = requireWorkspace();
        List<RangeDto> ranges = req.ranges() == null ? List.of() : req.ranges();
        List<DocumentDto> documents = req.documents() == null ? List.of() : req.documents();
        productValidator.validate(loanType, req, ranges, documents);

        String code = req.code().trim();
        if (loanProductRepository.existsByCode(code)) {
            throw new ConflictException("Product code already exists: " + code);
        }

        boolean makeDefault = Boolean.TRUE.equals(req.isDefault());
        boolean makeActive = Boolean.TRUE.equals(req.active());
        if (makeDefault) {
            validateDefaultConstraints(req);
            clearExistingDefault(loanType);
        }

        LoanProduct product = new LoanProduct();
        product.setLoanType(loanType);
        applyScalarFields(product, req, code);
        product.setDefault(makeDefault);
        product.setActive(makeActive);

        attachRanges(product, ranges);
        attachPenaltyRule(product, req.penalty());
        attachDocuments(product, documents);

        LoanProduct saved = loanProductRepository.saveAndFlush(product);
        auditLogService.record(new AuditEvent(
            "sn_core", "loan_product", saved.getId(), AuditAction.SETTING, null, snapshot(saved), null));
        return toResponse(saved, resolveActorNames(List.of(saved)));
    }

    @Transactional
    public ProductResponse update(Long id, ProductRequest req) {
        LoanType loanType = requireWorkspace();
        LoanProduct product = loanProductRepository.findByIdAndLoanType(id, loanType)
            .orElseThrow(() -> new NotFoundException("LoanProduct", id));

        if (req.version() == null || !req.version().equals(product.getVersion())) {
            throw new ConflictException("Product has changed; reload and try again");
        }

        String code = req.code().trim();
        if (loanProductRepository.existsByCodeAndIdNot(code, id)) {
            throw new ConflictException("Product code already exists: " + code);
        }

        boolean makeDefault = Boolean.TRUE.equals(req.isDefault());
        boolean makeActive = Boolean.TRUE.equals(req.active());
        if (product.isDefault() && !makeActive) {
            throw new ConflictException("DEFAULT_PRODUCT", "The default product cannot be deactivated");
        }
        if (product.isDefault() && !makeDefault) {
            throw new RuleViolationException(
                "DEFAULT_REQUIRED", "Make another product the default instead of clearing the default flag");
        }
        if (makeDefault) {
            validateDefaultConstraints(req);
        }

        List<RangeDto> effectiveRanges = req.ranges() != null
            ? req.ranges()
            : product.getRanges().stream().map(ProductService::toRangeDto).toList();
        productValidator.validate(loanType, req, effectiveRanges, req.documents());

        ProductSnapshot before = snapshot(product);

        if (makeDefault && !product.isDefault()) {
            clearExistingDefault(loanType);
        }

        applyScalarFields(product, req, code);
        product.setDefault(makeDefault);
        product.setActive(makeActive);

        if (req.ranges() != null) {
            product.getRanges().clear();
            loanProductRepository.flush();
            attachRanges(product, req.ranges());
        }
        if (req.documents() != null) {
            product.getDocuments().clear();
            loanProductRepository.flush();
            attachDocuments(product, req.documents());
        }
        replacePenaltyRule(product, req.penalty());

        LoanProduct saved = loanProductRepository.saveAndFlush(product);
        auditLogService.record(new AuditEvent(
            "sn_core", "loan_product", saved.getId(), AuditAction.SETTING, before, snapshot(saved), null));
        return toResponse(saved, resolveActorNames(List.of(saved)));
    }

    @Transactional
    public ProductResponse replaceRanges(Long id, ReplaceRangesRequest req) {
        LoanType loanType = requireWorkspace();
        LoanProduct product = loanProductRepository.findByIdAndLoanType(id, loanType)
            .orElseThrow(() -> new NotFoundException("LoanProduct", id));
        if (!Objects.equals(req.version(), product.getVersion())) {
            throw new ConflictException("Product has changed; reload and try again");
        }
        productValidator.validateRangesOnly(product.getMinAmount(), product.getMaxAmount(), req.ranges());

        ProductSnapshot before = snapshot(product);
        product.getRanges().clear();
        loanProductRepository.flush();
        attachRanges(product, req.ranges());
        bumpVersion(product);

        LoanProduct saved = loanProductRepository.saveAndFlush(product);
        auditLogService.record(new AuditEvent(
            "sn_core", "loan_product", saved.getId(), AuditAction.SETTING, before, snapshot(saved), null));
        return toResponse(saved, resolveActorNames(List.of(saved)));
    }

    @Transactional
    public ProductResponse replaceDocuments(Long id, ReplaceDocumentsRequest req) {
        LoanType loanType = requireWorkspace();
        LoanProduct product = loanProductRepository.findByIdAndLoanType(id, loanType)
            .orElseThrow(() -> new NotFoundException("LoanProduct", id));
        if (!Objects.equals(req.version(), product.getVersion())) {
            throw new ConflictException("Product has changed; reload and try again");
        }
        productValidator.validateDocumentsOnly(loanType, req.documents());

        ProductSnapshot before = snapshot(product);
        product.getDocuments().clear();
        loanProductRepository.flush();
        attachDocuments(product, req.documents());
        bumpVersion(product);

        LoanProduct saved = loanProductRepository.saveAndFlush(product);
        auditLogService.record(new AuditEvent(
            "sn_core", "loan_product", saved.getId(), AuditAction.SETTING, before, snapshot(saved), null));
        return toResponse(saved, resolveActorNames(List.of(saved)));
    }

    /**
     * Ranges and documents are inverse ({@code mappedBy}) collections, so Hibernate does not increment the
     * product's {@code @Version} when only they change. Force it so a stale writer still gets 409 (rule 21).
     * PESSIMISTIC (not OPTIMISTIC) so the increment happens now, before the response is built, not at commit.
     */
    private void bumpVersion(LoanProduct product) {
        entityManager.lock(product, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
        entityManager.flush();
    }

    private LoanType requireWorkspace() {
        CurrentUser user = CurrentUsers.require();
        if (user.loanType() == null) {
            throw new ForbiddenException("Workspace loan type is required");
        }
        return user.loanType();
    }

    private void validateDefaultConstraints(ProductRequest req) {
        if (!Boolean.TRUE.equals(req.active())) {
            throw new ConflictException("DEFAULT_PRODUCT", "The default product must be active");
        }
        if (req.effectiveFrom().isAfter(AppTime.today(clock))) {
            throw new RuleViolationException(
                "DEFAULT_EFFECTIVE_FUTURE", "Default product effectiveFrom cannot be in the future");
        }
    }

    private void clearExistingDefault(LoanType loanType) {
        loanProductRepository.findDefaultForUpdate(loanType).ifPresent(existing -> {
            existing.setDefault(false);
            loanProductRepository.saveAndFlush(existing);
        });
    }

    private static void applyScalarFields(LoanProduct product, ProductRequest req, String code) {
        product.setCode(code);
        product.setName(req.name().trim());
        product.setDescription(req.description() == null || req.description().isBlank()
            ? null : req.description().trim());
        product.setInterestRate(req.interestRate());
        product.setRateBasis(req.rateBasis());
        product.setInterestMethod(req.interestMethod() == null ? InterestMethod.FLAT : req.interestMethod());
        product.setAllowedFrequencies(EnumSet.copyOf(req.allowedFrequencies()));
        product.setMinAmount(Money.scale(req.minAmount()));
        product.setMaxAmount(Money.scale(req.maxAmount()));
        product.setProcessingFeePercent(req.processingFeePercent());
        product.setFeeGstPercent(req.feeGstPercent());
        product.setGraceDays(req.graceDays());
        product.setOverdueAfterDays(req.overdueAfterDays());
        product.setNpaAfterDays(req.npaAfterDays());
        product.setBackdateLimitDays(req.backdateLimitDays());
        if (req.foreclosureRebateCapPercent() != null) {
            // Omitted on update keeps the stored cap; a new product keeps the entity default (100.00).
            product.setForeclosureRebateCapPercent(Money.scale(req.foreclosureRebateCapPercent()));
        }
        product.setMaxActiveLoansPerPerson(req.maxActiveLoansPerPerson());
        product.setSkipSundays(Boolean.TRUE.equals(req.skipSundays()));
        product.setSkipHolidays(Boolean.TRUE.equals(req.skipHolidays()));
        product.setAllowRateOverride(Boolean.TRUE.equals(req.allowRateOverride()));
        product.setEffectiveFrom(req.effectiveFrom());
    }

    private static void attachRanges(LoanProduct product, List<RangeDto> ranges) {
        List<RangeDto> sorted = ranges.stream()
            .sorted(Comparator.comparing(RangeDto::minAmount))
            .toList();
        for (int i = 0; i < sorted.size(); i++) {
            RangeDto dto = sorted.get(i);
            LoanProductRange r = new LoanProductRange();
            r.setProduct(product);
            r.setMinAmount(Money.scale(dto.minAmount()));
            r.setMaxAmount(Money.scale(dto.maxAmount()));
            r.setTenuresMonths(ProductValidator.normalizeTenures(dto.tenuresMonths()));
            r.setSortOrder(i + 1);
            product.getRanges().add(r);
        }
    }

    private static void attachPenaltyRule(LoanProduct product, PenaltyRuleDto dto) {
        PenaltyRule rule = new PenaltyRule();
        rule.setProduct(product);
        applyPenaltyFields(rule, dto);
        product.setPenaltyRule(rule);
    }

    private void replacePenaltyRule(LoanProduct product, PenaltyRuleDto dto) {
        PenaltyRule rule = product.getPenaltyRule();
        if (rule == null) {
            attachPenaltyRule(product, dto);
            return;
        }
        rule.getSlabs().clear();
        loanProductRepository.flush();
        applyPenaltyFields(rule, dto);
    }

    private static void applyPenaltyFields(PenaltyRule rule, PenaltyRuleDto dto) {
        rule.setRuleType(dto.ruleType());
        rule.setAmount(dto.amount() == null ? Money.scale(BigDecimal.ZERO) : Money.scale(dto.amount()));
        rule.setGraceDays(dto.graceDays());
        rule.setCapAmount(dto.capAmount() == null ? null : Money.scale(dto.capAmount()));
        rule.setCapPercentOfEmi(dto.capPercentOfEmi());
        rule.setStopAtEndDate(Boolean.TRUE.equals(dto.stopAtEndDate()));
        if (dto.slabs() != null) {
            List<SlabDto> sortedSlabs = dto.slabs().stream()
                .sorted(Comparator.comparingInt(SlabDto::fromDay))
                .toList();
            for (SlabDto s : sortedSlabs) {
                PenaltySlab slab = new PenaltySlab();
                slab.setPenaltyRule(rule);
                slab.setFromDay(s.fromDay());
                slab.setToDay(s.toDay());
                slab.setAmountPerDay(s.amountPerDay() == null ? null : Money.scale(s.amountPerDay()));
                slab.setFlatAmount(s.flatAmount() == null ? null : Money.scale(s.flatAmount()));
                rule.getSlabs().add(slab);
            }
        }
    }

    private static void attachDocuments(LoanProduct product, List<DocumentDto> documents) {
        for (DocumentDto dto : documents) {
            ProductDocument doc = new ProductDocument();
            doc.setProduct(product);
            doc.setStageCode(dto.stageCode());
            doc.setDocumentType(dto.documentType());
            doc.setAppliesTo(dto.appliesTo());
            doc.setMandatory(Boolean.TRUE.equals(dto.mandatory()));
            product.getDocuments().add(doc);
        }
    }

    private Map<Long, String> resolveActorNames(List<LoanProduct> products) {
        List<Long> ids = products.stream()
            .map(p -> p.getUpdatedBy() != null ? p.getUpdatedBy() : p.getCreatedBy())
            .filter(Objects::nonNull)
            .distinct()
            .toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return userRepository.findAllById(ids).stream()
            .collect(Collectors.toMap(User::getId, ProductService::formatUserName));
    }

    private static String formatUserName(User user) {
        if (user.getLastName() == null || user.getLastName().isBlank()) {
            return user.getFirstName();
        }
        return user.getFirstName() + " " + user.getLastName();
    }

    private ProductResponse toResponse(LoanProduct p, Map<Long, String> actorNames) {
        Long actorId = p.getUpdatedBy() != null ? p.getUpdatedBy() : p.getCreatedBy();
        String actorName = actorId == null ? null
            : actorNames.getOrDefault(actorId, actorId.equals(SystemUser.ID) ? "System" : "User #" + actorId);
        return new ProductResponse(
            p.getId(),
            p.getLoanType(),
            p.getCode(),
            p.getName(),
            p.getDescription(),
            p.getInterestRate(),
            p.getRateBasis(),
            p.getInterestMethod(),
            EnumSet.copyOf(p.getAllowedFrequencies()),
            p.getMinAmount(),
            p.getMaxAmount(),
            p.getProcessingFeePercent(),
            p.getFeeGstPercent(),
            p.getGraceDays(),
            p.getOverdueAfterDays(),
            p.getNpaAfterDays(),
            p.getBackdateLimitDays(),
            p.getMaxActiveLoansPerPerson(),
            p.isSkipSundays(),
            p.isSkipHolidays(),
            p.isAllowRateOverride(),
            p.getEffectiveFrom(),
            p.isDefault(),
            p.isActive(),
            p.getVersion(),
            toPenaltyDto(p.getPenaltyRule()),
            p.getRanges().stream().map(ProductService::toRangeDto).toList(),
            p.getDocuments().stream().map(ProductService::toDocumentDto).toList(),
            p.getUpdatedAt() != null ? p.getUpdatedAt() : p.getCreatedAt(),
            actorName,
            Money.scale(p.getForeclosureRebateCapPercent())
        );
    }

    private OfferedProduct toOfferedProduct(LoanProduct p) {
        return new OfferedProduct(
            p.getId(),
            p.getCode(),
            p.getName(),
            p.getInterestRate(),
            p.getRateBasis(),
            EnumSet.copyOf(p.getAllowedFrequencies()),
            p.getMinAmount(),
            p.getMaxAmount(),
            p.getProcessingFeePercent(),
            p.getFeeGstPercent(),
            p.isAllowRateOverride(),
            p.isDefault(),
            p.getRanges().stream().map(ProductService::toRangeDto).toList()
        );
    }

    private static RangeDto toRangeDto(LoanProductRange r) {
        return new RangeDto(r.getMinAmount(), r.getMaxAmount(), List.copyOf(r.getTenuresMonths()));
    }

    private static PenaltyRuleDto toPenaltyDto(PenaltyRule rule) {
        if (rule == null) {
            return null;
        }
        return new PenaltyRuleDto(
            rule.getRuleType(),
            rule.getAmount(),
            rule.getGraceDays(),
            rule.getCapAmount(),
            rule.getCapPercentOfEmi(),
            rule.isStopAtEndDate(),
            rule.getSlabs().stream()
                .map(s -> new SlabDto(s.getFromDay(), s.getToDay(), s.getAmountPerDay(), s.getFlatAmount()))
                .toList()
        );
    }

    private static DocumentDto toDocumentDto(ProductDocument doc) {
        return new DocumentDto(doc.getStageCode(), doc.getDocumentType(), doc.getAppliesTo(), doc.isMandatory());
    }

    private static ProductSnapshot snapshot(LoanProduct p) {
        return new ProductSnapshot(
            p.getId(),
            p.getLoanType().name(),
            p.getCode(),
            p.getName(),
            p.getDescription(),
            p.getInterestRate(),
            p.getRateBasis().name(),
            p.getInterestMethod().name(),
            p.getAllowedFrequencies().stream().map(Enum::name).sorted().toList(),
            p.getMinAmount(),
            p.getMaxAmount(),
            p.getProcessingFeePercent(),
            p.getFeeGstPercent(),
            p.getGraceDays(),
            p.getOverdueAfterDays(),
            p.getNpaAfterDays(),
            p.getBackdateLimitDays(),
            p.getMaxActiveLoansPerPerson(),
            p.isSkipSundays(),
            p.isSkipHolidays(),
            p.isAllowRateOverride(),
            p.getEffectiveFrom(),
            p.isDefault(),
            p.isActive(),
            p.getVersion(),
            toPenaltyDto(p.getPenaltyRule()),
            p.getRanges().stream().map(ProductService::toRangeDto).toList(),
            p.getDocuments().stream().map(ProductService::toDocumentDto).toList(),
            Money.scale(p.getForeclosureRebateCapPercent())
        );
    }

    private record ProductSnapshot(
        Long id,
        String loanType,
        String code,
        String name,
        String description,
        BigDecimal interestRate,
        String rateBasis,
        String interestMethod,
        List<String> allowedFrequencies,
        BigDecimal minAmount,
        BigDecimal maxAmount,
        BigDecimal processingFeePercent,
        BigDecimal feeGstPercent,
        int graceDays,
        int overdueAfterDays,
        int npaAfterDays,
        int backdateLimitDays,
        int maxActiveLoansPerPerson,
        boolean skipSundays,
        boolean skipHolidays,
        boolean allowRateOverride,
        LocalDate effectiveFrom,
        boolean isDefault,
        boolean active,
        Long version,
        PenaltyRuleDto penalty,
        List<RangeDto> ranges,
        List<DocumentDto> documents,
        BigDecimal foreclosureRebateCapPercent
    ) {
    }
}
