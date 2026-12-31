package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ApiException;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.messaging.PhoneMasker;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.notify.OutboxMessagePayload;
import com.shreenidhi.microfin.core.notify.OutboxService;
import com.shreenidhi.microfin.core.notify.ReceiptMessageTemplate;
import com.shreenidhi.microfin.core.notify.domain.Channel;
import com.shreenidhi.microfin.core.notify.domain.NotificationOutbox;
import com.shreenidhi.microfin.core.notify.domain.NotificationOutboxRepository;
import com.shreenidhi.microfin.core.settings.AppSettings;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.core.settings.api.LookupValueDto;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort.BorrowerSummary;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptMessageDto;
import com.shreenidhi.microfin.ledger.posting.api.SendReceiptMessageRequest;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/** Lists and manually enqueues SMS/WhatsApp receipt notifications via the outbox (T-48 §8.2). */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReceiptMessageService {

    public static final int COOLDOWN_SECONDS = 60;

    private final LedgerRepositories ledgerRepositories;
    private final BorrowerNamePort borrowerNamePort;
    private final BranchReadService branchReadService;
    private final StaffReadService staffReadService;
    private final LookupService lookupService;
    private final LoanOwnership loanOwnership;
    private final AppSettings appSettings;
    private final NotificationOutboxRepository outboxRepository;
    private final OutboxService outboxService;
    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<ReceiptMessageDto> list(LoanType loanType, Long receiptId, CurrentUser user) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType effectiveType = requireWorkspace(loanType);
        LedgerRepositorySet repos = ledgerRepositories.forType(effectiveType);

        ScopeFilter scope = PostingSupport.resolveScope(user, CollectionPermissions.COLLECTION_VIEW);
        LoanReceiptBase receipt = repos.receipts().findById(receiptId)
            .orElseThrow(() -> new NotFoundException("Receipt", receiptId));
        LoanAccountBase loan = repos.accounts().findById(receipt.getLoanId())
            .orElseThrow(() -> new NotFoundException("Receipt", receiptId));
        PostingSupport.assertLoanInScope(
            scope, effectiveType, loan, receipt.getReceiptDate(), loanOwnership, "Receipt", receiptId);

        String key = ReceiptMessageListener.receiptKey(effectiveType, receiptId);
        return outboxRepository.findByReceiptKey(key).stream()
            .map(this::toDto)
            .toList();
    }

    @Transactional
    public ReceiptMessageDto send(
        LoanType loanType,
        Long receiptId,
        SendReceiptMessageRequest request,
        CurrentUser user
    ) {
        Objects.requireNonNull(user, "user must not be null");
        LoanType effectiveType = requireWorkspace(loanType);
        LedgerRepositorySet repos = ledgerRepositories.forType(effectiveType);

        ScopeFilter scope = PostingSupport.resolveScope(user, CollectionPermissions.COLLECTION_RECEIPT_SEND);
        LoanReceiptBase receipt = repos.receipts().findById(receiptId)
            .orElseThrow(() -> new NotFoundException("Receipt", receiptId));
        LoanAccountBase loan = repos.accounts().findById(receipt.getLoanId())
            .orElseThrow(() -> new NotFoundException("Receipt", receiptId));
        PostingSupport.assertLoanInScope(
            scope, effectiveType, loan, receipt.getReceiptDate(), loanOwnership, "Receipt", receiptId);

        Channel channel = validateChannel(request == null ? null : request.channel());
        String language = validateLanguage(request == null ? null : request.language(), user.userId());

        if (receipt.getStatus() != ReceiptStatus.POSTED) {
            throw unprocessable(
                "RECEIPT_REVERSED",
                "Only POSTED receipts can be sent by SMS or WhatsApp");
        }

        String key = ReceiptMessageListener.receiptKey(effectiveType, receiptId);
        LocalDateTime now = AppTime.now(clock);
        if (outboxRepository.countRecentByReceiptKeyAndChannel(
            key, channel.name(), now.minusSeconds(COOLDOWN_SECONDS)) > 0) {
            throw new ConflictException(
                "MESSAGE_COOLDOWN_ACTIVE",
                "A " + channel + " message for this receipt was queued recently. Please wait 60 seconds.");
        }

        BorrowerSummary borrower = borrowerNamePort
            .detailsOf(effectiveType, Set.of(loan.getBorrowerId()))
            .get(loan.getBorrowerId());
        String normalizedPhone = PhoneMasker.normalizeIndianMobile(borrower == null ? null : borrower.phone())
            .orElseThrow(() -> unprocessable(
                "BORROWER_PHONE_INVALID",
                "Borrower has no valid 10-digit Indian mobile number on file"));

        String branchName = branchReadService.namesOf(Set.of(loan.getBranchId()))
            .getOrDefault(loan.getBranchId(), "");
        String companyName = ReceiptMessageListener.defaultCompanyName(
            appSettings.getText(ReceiptMessageListener.SETTING_COMPANY_NAME));
        String modeLabel = resolveModeLabel(receipt.getMode().name());
        String receiptDate = ReceiptMessageTemplate.formatDate(receipt.getReceiptDate());
        String amount = ReceiptMessageTemplate.formatIndianAmount(receipt.getAmount());
        String outstandingAfter = ReceiptMessageTemplate.formatIndianAmount(receipt.getOutstandingAfter());
        boolean settlement = repos.foreclosures().findByReceiptId(receipt.getId()).isPresent();

        String body = ReceiptMessageTemplate.render(
            language,
            companyName,
            branchName,
            receipt.getReceiptNumber(),
            loan.getLoanNumber(),
            receiptDate,
            amount,
            modeLabel,
            outstandingAfter,
            settlement);

        OutboxMessagePayload payload = new OutboxMessagePayload(
            key,
            effectiveType.name(),
            receipt.getId(),
            receipt.getReceiptNumber(),
            loan.getLoanNumber(),
            receiptDate,
            amount,
            modeLabel,
            outstandingAfter,
            branchName,
            companyName,
            language,
            settlement,
            body);

        Long outboxId = outboxService.enqueue(
            channel,
            normalizedPhone,
            ReceiptMessageTemplate.TEMPLATE_RECEIPT_POSTED,
            payload,
            now);

        auditLogService.record(new AuditEvent(
            "sn_core",
            "notification_outbox",
            outboxId,
            AuditAction.INSERT,
            null,
            Map.of(
                "channel", channel.name(),
                "receiptKey", key,
                "receiptNumber", receipt.getReceiptNumber(),
                "language", language,
                "maskedRecipient", PhoneMasker.mask(normalizedPhone)),
            "Manual " + channel + " receipt send for " + receipt.getReceiptNumber()));

        NotificationOutbox saved = outboxRepository.findById(outboxId)
            .orElseThrow(() -> new IllegalStateException("Saved outbox row missing: " + outboxId));
        return toDto(saved);
    }

    private ReceiptMessageDto toDto(NotificationOutbox row) {
        String language = "en";
        try {
            OutboxMessagePayload payload = objectMapper.readValue(row.getPayloadJson(), OutboxMessagePayload.class);
            if (payload.language() != null && !payload.language().isBlank()) {
                language = payload.language();
            }
        } catch (JacksonException ex) {
            // Keep default language when the stored JSON is malformed; dispatch will record the failure.
            log.debug("Outbox row {} has unreadable payload_json: {}", row.getId(), ex.getClass().getSimpleName());
        }
        return new ReceiptMessageDto(
            row.getId(),
            row.getChannel(),
            PhoneMasker.mask(row.getToAddress()),
            row.getTemplateCode(),
            language,
            row.getStatus(),
            row.getAttempts(),
            row.getLastError(),
            row.getSendAfter(),
            row.getSentAt(),
            row.getCreatedAt());
    }

    private static LoanType requireWorkspace(LoanType loanType) {
        if (loanType == null) {
            throw new ForbiddenException("Active workspace is required");
        }
        return loanType;
    }

    private static Channel validateChannel(Channel channel) {
        if (channel != Channel.SMS && channel != Channel.WHATSAPP) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("channel", "INVALID", "channel must be SMS or WHATSAPP")));
        }
        return channel;
    }

    private String validateLanguage(String raw, Long userId) {
        if (raw == null || raw.isBlank()) {
            return ReceiptMessageTemplate.normalizeLanguage(staffReadService.preferredLanguageOf(userId));
        }
        String trimmed = raw.trim().toLowerCase();
        if (!"en".equals(trimmed) && !"kn".equals(trimmed)) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("language", "INVALID", "language must be en or kn")));
        }
        return trimmed;
    }

    private String resolveModeLabel(String modeCode) {
        return lookupService.values("PAYMENT_MODE", false).stream()
            .filter(v -> v.code().equalsIgnoreCase(modeCode))
            .map(LookupValueDto::label)
            .findFirst()
            .orElse(modeCode);
    }

    private static ApiException unprocessable(String code, String detail) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, detail) {
        };
    }
}
