package com.shreenidhi.microfin.ledger.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.notify.OutboxService;
import com.shreenidhi.microfin.core.notify.ReceiptMessageTemplate;
import com.shreenidhi.microfin.core.notify.domain.Channel;
import com.shreenidhi.microfin.core.settings.AppSettings;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.LoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort.BorrowerSummary;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/** Unit tests for {@link ReceiptMessageListener} (T-48 U5). */
class ReceiptMessageListenerTest {

    @Test
    void doesNothingWhenAutoChannelIsNone() {
        AppSettings settings = mock(AppSettings.class);
        OutboxService outbox = mock(OutboxService.class);
        when(settings.getText(ReceiptMessageListener.SETTING_AUTO_CHANNEL)).thenReturn("NONE");

        ReceiptMessageListener listener = new ReceiptMessageListener(
            settings, mock(LedgerRepositories.class), mock(BorrowerNamePort.class),
            mock(BranchReadService.class), mock(LookupService.class), outbox);

        listener.onReceiptPosted(sampleEvent());
        verify(outbox, never()).enqueue(any(), any(), any(), any());
    }

    @Test
    void enqueuesOneRowForSmsAndTwoForBoth() {
        AppSettings settings = mock(AppSettings.class);
        LedgerRepositories repos = mock(LedgerRepositories.class);
        LedgerRepositorySet repoSet = mock(LedgerRepositorySet.class);
        LoanAccountRepository accounts = mock(LoanAccountRepository.class);
        BorrowerNamePort borrowers = mock(BorrowerNamePort.class);
        BranchReadService branches = mock(BranchReadService.class);
        LookupService lookups = mock(LookupService.class);
        OutboxService outbox = mock(OutboxService.class);

        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setId(10L);
        loan.setBorrowerId(99L);
        loan.setBranchId(5L);
        loan.setLoanNumber("LN-10");

        when(repos.forType(LoanType.BUSINESS)).thenReturn(repoSet);
        when(repoSet.accounts()).thenReturn(accounts);
        when(accounts.findById(10L)).thenReturn(Optional.of(loan));
        when(borrowers.detailsOf(LoanType.BUSINESS, Set.of(99L)))
            .thenReturn(Map.of(99L, new BorrowerSummary(99L, "C-1", "Test User", "9876543210")));
        when(branches.namesOf(Set.of(5L))).thenReturn(Map.of(5L, "Main"));
        when(lookups.values("PAYMENT_MODE", false)).thenReturn(List.of());
        when(settings.getText(ReceiptMessageListener.SETTING_COMPANY_NAME)).thenReturn("Shreenidhi Finance");

        ReceiptMessageListener listener = new ReceiptMessageListener(
            settings, repos, borrowers, branches, lookups, outbox);

        when(settings.getText(ReceiptMessageListener.SETTING_AUTO_CHANNEL)).thenReturn("SMS");
        listener.onReceiptPosted(sampleEvent());
        verify(outbox, times(1)).enqueue(
            eq(Channel.SMS), eq("+919876543210"), eq(ReceiptMessageTemplate.TEMPLATE_RECEIPT_POSTED), any());

        when(settings.getText(ReceiptMessageListener.SETTING_AUTO_CHANNEL)).thenReturn("BOTH");
        listener.onReceiptPosted(sampleEvent());
        verify(outbox, times(2)).enqueue(
            eq(Channel.SMS), eq("+919876543210"), eq(ReceiptMessageTemplate.TEMPLATE_RECEIPT_POSTED), any());
        verify(outbox, times(1)).enqueue(
            eq(Channel.WHATSAPP), eq("+919876543210"), eq(ReceiptMessageTemplate.TEMPLATE_RECEIPT_POSTED), any());
    }

    @Test
    void skipsGracefullyWhenPhoneMissing() {
        AppSettings settings = mock(AppSettings.class);
        LedgerRepositories repos = mock(LedgerRepositories.class);
        LedgerRepositorySet repoSet = mock(LedgerRepositorySet.class);
        LoanAccountRepository accounts = mock(LoanAccountRepository.class);
        BorrowerNamePort borrowers = mock(BorrowerNamePort.class);
        OutboxService outbox = mock(OutboxService.class);

        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setId(10L);
        loan.setBorrowerId(99L);
        when(settings.getText(ReceiptMessageListener.SETTING_AUTO_CHANNEL)).thenReturn("SMS");
        when(repos.forType(LoanType.BUSINESS)).thenReturn(repoSet);
        when(repoSet.accounts()).thenReturn(accounts);
        when(accounts.findById(10L)).thenReturn(Optional.of(loan));
        when(borrowers.detailsOf(LoanType.BUSINESS, Set.of(99L)))
            .thenReturn(Map.of(99L, new BorrowerSummary(99L, "C-1", "Test User", null)));

        ReceiptMessageListener listener = new ReceiptMessageListener(
            settings, repos, borrowers, mock(BranchReadService.class), mock(LookupService.class), outbox);

        Logger logger = (Logger) LoggerFactory.getLogger(ReceiptMessageListener.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            listener.onReceiptPosted(sampleEvent());
            verify(outbox, never()).enqueue(any(), any(), any(), any());
            assertThat(appender.list).hasSize(1);
            ILoggingEvent event = appender.list.get(0);
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage())
                .contains("BUSINESS")
                .contains("20")
                .doesNotContain("Test User");
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    void neverThrowsWhenLookupFails() {
        AppSettings settings = mock(AppSettings.class);
        LedgerRepositories repos = mock(LedgerRepositories.class);
        LedgerRepositorySet repoSet = mock(LedgerRepositorySet.class);
        LoanAccountRepository accounts = mock(LoanAccountRepository.class);
        BorrowerNamePort borrowers = mock(BorrowerNamePort.class);
        LookupService lookups = mock(LookupService.class);
        OutboxService outbox = mock(OutboxService.class);

        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setId(10L);
        loan.setBorrowerId(99L);
        loan.setBranchId(5L);
        when(settings.getText(ReceiptMessageListener.SETTING_AUTO_CHANNEL)).thenReturn("SMS");
        when(repos.forType(LoanType.BUSINESS)).thenReturn(repoSet);
        when(repoSet.accounts()).thenReturn(accounts);
        when(accounts.findById(10L)).thenReturn(Optional.of(loan));
        when(borrowers.detailsOf(LoanType.BUSINESS, Set.of(99L)))
            .thenReturn(Map.of(99L, new BorrowerSummary(99L, "C-1", "Test User", "9876543210")));
        when(lookups.values("PAYMENT_MODE", false))
            .thenThrow(new IllegalStateException("lookup type PAYMENT_MODE missing"));

        ReceiptMessageListener listener = new ReceiptMessageListener(
            settings, repos, borrowers, mock(BranchReadService.class), lookups, outbox);

        Logger logger = (Logger) LoggerFactory.getLogger(ReceiptMessageListener.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThatCode(() -> listener.onReceiptPosted(sampleEvent())).doesNotThrowAnyException();
            verify(outbox, never()).enqueue(any(), any(), any(), any());
            assertThat(appender.list).hasSize(1);
            ILoggingEvent event = appender.list.get(0);
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage())
                .contains("IllegalStateException")
                .doesNotContain("Test User")
                .doesNotContain("9876543210");
        } finally {
            logger.detachAppender(appender);
        }
    }

    private static ReceiptPosted sampleEvent() {
        return new ReceiptPosted(
            LoanType.BUSINESS, 10L, 20L, "B001/25-26/00001", LocalDate.of(2026, 2, 20),
            new BigDecimal("500.00"), PaymentMode.CASH, BigDecimal.ZERO, BigDecimal.ZERO,
            new BigDecimal("100.00"), new BigDecimal("400.00"), new BigDecimal("1000.00"),
            1L, 1L, 0, null);
    }
}
