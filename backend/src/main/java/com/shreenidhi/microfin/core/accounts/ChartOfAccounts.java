package com.shreenidhi.microfin.core.accounts;

import com.shreenidhi.microfin.core.accounts.api.AccountCode;
import com.shreenidhi.microfin.core.accounts.api.AccountView;
import com.shreenidhi.microfin.core.accounts.domain.LedgerAccount;
import com.shreenidhi.microfin.core.accounts.domain.LedgerAccountRepository;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** Cached read-only lookup for {@code sn_core.ledger_account}. */
@Service
public class ChartOfAccounts {

    private final LedgerAccountRepository ledgerAccountRepository;
    private volatile Snapshot snapshot;

    public ChartOfAccounts(LedgerAccountRepository ledgerAccountRepository) {
        this.ledgerAccountRepository = ledgerAccountRepository;
    }

    public Long idOf(AccountCode code) {
        Objects.requireNonNull(code, "code must not be null");
        AccountView view = load().byCode().get(code.code());
        if (view == null) {
            throw new IllegalStateException("Missing seeded ledger account: " + code.code());
        }
        return view.id();
    }

    public AccountCode codeOf(Long accountId) {
        Objects.requireNonNull(accountId, "accountId must not be null");
        for (AccountView view : load().ordered()) {
            if (accountId.equals(view.id())) {
                return AccountCode.fromCode(view.code());
            }
        }
        throw new IllegalStateException("Unknown ledger account id: " + accountId);
    }

    public List<AccountView> all() {
        return load().ordered();
    }

    private Snapshot load() {
        Snapshot current = snapshot;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (snapshot == null) {
                List<AccountView> views = ledgerAccountRepository.findAllByOrderByCodeAsc().stream()
                    .map(ChartOfAccounts::toView)
                    .toList();
                Map<String, AccountView> byCode = views.stream()
                    .collect(Collectors.toUnmodifiableMap(AccountView::code, Function.identity()));
                snapshot = new Snapshot(views, byCode);
            }
            return snapshot;
        }
    }

    private static AccountView toView(LedgerAccount entity) {
        return new AccountView(
            entity.getId(),
            entity.getCode(),
            entity.getName(),
            entity.getAccountType(),
            entity.isActive()
        );
    }

    private record Snapshot(List<AccountView> ordered, Map<String, AccountView> byCode) {
    }
}
