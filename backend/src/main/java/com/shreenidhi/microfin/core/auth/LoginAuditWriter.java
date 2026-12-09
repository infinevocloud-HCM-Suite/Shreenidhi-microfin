package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.domain.LoginAudit;
import com.shreenidhi.microfin.core.identity.domain.LoginAuditRepository;
import com.shreenidhi.microfin.core.identity.domain.LoginEvent;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Appends rows to {@code sn_core.login_audit} within the caller's transaction (T-01 rule 20). */
@Component
@RequiredArgsConstructor
public class LoginAuditWriter {

    private static final int MAX_USERNAME_LEN = 60;

    private final LoginAuditRepository loginAuditRepository;
    private final Clock clock;

    @Transactional(propagation = Propagation.MANDATORY)
    public void write(Long loginId, String usernameTried, LoginEvent event, String ip) {
        String trimmed = usernameTried == null ? "" : usernameTried.trim();
        if (trimmed.length() > MAX_USERNAME_LEN) {
            trimmed = trimmed.substring(0, MAX_USERNAME_LEN);
        }
        LoginAudit row = new LoginAudit();
        row.setLoginId(loginId);
        row.setUsernameTried(trimmed);
        row.setEvent(event);
        row.setIp(ip == null || ip.isBlank() ? null : (ip.length() > 45 ? ip.substring(0, 45) : ip));
        row.setAt(AppTime.now(clock));
        loginAuditRepository.save(row);
    }
}
