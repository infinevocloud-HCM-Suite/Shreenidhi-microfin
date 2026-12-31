package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.messaging.PhoneMasker;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.notify.OutboxMessagePayload;
import com.shreenidhi.microfin.core.notify.OutboxService;
import com.shreenidhi.microfin.core.notify.ReceiptMessageTemplate;
import com.shreenidhi.microfin.core.notify.domain.Channel;
import com.shreenidhi.microfin.core.settings.AppSettings;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.core.settings.api.LookupValueDto;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort.BorrowerSummary;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Enqueues SMS/WhatsApp receipt notifications inside the {@link ReceiptPosted} transaction when
 * {@code notify.receipt.auto_channel} is enabled (T-48 §8.1).
 * Never throws on missing/invalid borrower phone so money posting is never blocked.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReceiptMessageListener {

    public static final String SETTING_AUTO_CHANNEL = "notify.receipt.auto_channel";
    public static final String SETTING_COMPANY_NAME = "notify.receipt.company_name";

    private final AppSettings appSettings;
    private final LedgerRepositories ledgerRepositories;
    private final BorrowerNamePort borrowerNamePort;
    private final BranchReadService branchReadService;
    private final LookupService lookupService;
    private final OutboxService outboxService;

    @EventListener
    public void onReceiptPosted(ReceiptPosted event) {
        List<Channel> channels = resolveAutoChannels(appSettings.getText(SETTING_AUTO_CHANNEL));
        if (channels.isEmpty()) {
            return;
        }
        Optional<? extends LoanAccountBase> maybeLoan = ledgerRepositories.forType(event.loanType())
            .accounts()
            .findById(event.loanId());
        if (maybeLoan.isEmpty()) {
            log.warn("Skipping receipt message: loan missing for loanType={} receiptId={}",
                event.loanType(), event.receiptId());
            return;
        }
        LoanAccountBase loan = maybeLoan.get();
        BorrowerSummary borrower = borrowerNamePort
            .detailsOf(event.loanType(), Set.of(loan.getBorrowerId()))
            .get(loan.getBorrowerId());
        Optional<String> normalizedPhone = PhoneMasker.normalizeIndianMobile(
            borrower == null ? null : borrower.phone());
        if (normalizedPhone.isEmpty()) {
            log.warn("Skipping receipt message: invalid/missing phone for loanType={} receiptId={}",
                event.loanType(), event.receiptId());
            return;
        }

        // Rule 3: nothing below may roll back the receipt posting. Lookups, settings and template
        // rendering are guarded; only the outbox insert itself (Propagation.MANDATORY) is not.
        OutboxMessagePayload payload;
        try {
            payload = buildPayload(event, loan);
        } catch (RuntimeException ex) {
            log.warn("Skipping receipt message: could not build payload for loanType={} receiptId={} cause={}",
                event.loanType(), event.receiptId(), ex.getClass().getSimpleName());
            return;
        }

        for (Channel channel : channels) {
            outboxService.enqueue(
                channel,
                normalizedPhone.get(),
                ReceiptMessageTemplate.TEMPLATE_RECEIPT_POSTED,
                payload);
        }
    }

    private OutboxMessagePayload buildPayload(ReceiptPosted event, LoanAccountBase loan) {
        String branchName = branchReadService.namesOf(Set.of(loan.getBranchId()))
            .getOrDefault(loan.getBranchId(), "");
        String companyName = defaultCompanyName(appSettings.getText(SETTING_COMPANY_NAME));
        String modeLabel = resolveModeLabel(event.mode().name());
        String receiptDate = ReceiptMessageTemplate.formatDate(event.receiptDate());
        String amount = ReceiptMessageTemplate.formatIndianAmount(event.amount());
        String outstandingAfter = ReceiptMessageTemplate.formatIndianAmount(event.outstandingAfter());
        String language = "en";
        String body = ReceiptMessageTemplate.render(
            language,
            companyName,
            branchName,
            event.receiptNumber(),
            loan.getLoanNumber(),
            receiptDate,
            amount,
            modeLabel,
            outstandingAfter,
            event.settlement());

        return new OutboxMessagePayload(
            receiptKey(event.loanType(), event.receiptId()),
            event.loanType().name(),
            event.receiptId(),
            event.receiptNumber(),
            loan.getLoanNumber(),
            receiptDate,
            amount,
            modeLabel,
            outstandingAfter,
            branchName,
            companyName,
            language,
            event.settlement(),
            body);
    }

    static List<Channel> resolveAutoChannels(String configured) {
        if (configured == null || configured.isBlank()) {
            return List.of();
        }
        return switch (configured.trim().toUpperCase(Locale.ROOT)) {
            case "SMS" -> List.of(Channel.SMS);
            case "WHATSAPP" -> List.of(Channel.WHATSAPP);
            case "BOTH" -> List.of(Channel.SMS, Channel.WHATSAPP);
            default -> List.of();
        };
    }

    static String receiptKey(LoanType loanType, Long receiptId) {
        return loanType.name() + ":" + receiptId;
    }

    static String defaultCompanyName(String configured) {
        return (configured == null || configured.isBlank()) ? "Shreenidhi Finance" : configured.trim();
    }

    private String resolveModeLabel(String modeCode) {
        return lookupService.values("PAYMENT_MODE", false).stream()
            .filter(v -> v.code().equalsIgnoreCase(modeCode))
            .map(LookupValueDto::label)
            .findFirst()
            .orElse(modeCode);
    }
}
