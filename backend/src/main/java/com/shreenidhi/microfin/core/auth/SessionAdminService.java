package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.identity.api.SessionInfo;
import com.shreenidhi.microfin.core.identity.domain.LoginEvent;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Administrator endpoints service for viewing and terminating user sessions (T-04 rules 13, 14). */
@Service
@RequiredArgsConstructor
public class SessionAdminService {

    private static final String AUDIT_REASON = "admin ended sessions";

    private final UserRepository userRepository;
    private final UserLoginRepository userLoginRepository;
    private final SessionStore sessionStore;
    private final SessionRevoker sessionRevoker;
    private final LoginAuditWriter loginAuditWriter;
    private final AuditLogService auditLogService;

    @Transactional(readOnly = true)
    public List<SessionInfo> list(Long targetUserId) {
        UserLogin login = loadTargetLogin(targetUserId);
        return sessionStore.live(login.getId());
    }

    @Transactional
    public void endOne(Long targetUserId, String sessionId, String ip) {
        UserLogin login = loadTargetLogin(targetUserId);
        int before = sessionStore.live(login.getId()).size();
        boolean revoked = sessionRevoker.revokeSession(login.getId(), sessionId, RevokeReason.ADMIN_ENDED);
        if (!revoked) {
            throw new NotFoundException("Session", sessionId);
        }
        int after = Math.max(0, before - 1);
        loginAuditWriter.write(login.getId(), login.getUsername(), LoginEvent.SESSION_ENDED, ip);
        auditLogService.record(new AuditEvent(
            "sn_core",
            "user_login",
            login.getId(),
            AuditAction.UPDATE,
            Map.of("liveSessions", before),
            Map.of("liveSessions", after),
            AUDIT_REASON
        ));
    }

    @Transactional
    public void endAll(Long targetUserId, String ip) {
        UserLogin login = loadTargetLogin(targetUserId);
        int before = sessionStore.live(login.getId()).size();
        sessionRevoker.revokeAll(login.getId(), RevokeReason.ADMIN_ENDED);
        loginAuditWriter.write(login.getId(), login.getUsername(), LoginEvent.SESSION_ENDED, ip);
        auditLogService.record(new AuditEvent(
            "sn_core",
            "user_login",
            login.getId(),
            AuditAction.UPDATE,
            Map.of("liveSessions", before),
            Map.of("liveSessions", 0),
            AUDIT_REASON
        ));
    }

    private UserLogin loadTargetLogin(Long targetUserId) {
        if (targetUserId == null || targetUserId.equals(SystemUser.ID)) {
            throw new NotFoundException("User", targetUserId);
        }
        User target = userRepository.findById(targetUserId)
            .orElseThrow(() -> new NotFoundException("User", targetUserId));
        return userLoginRepository.findById(target.getLoginId())
            .filter(ul -> !ul.getId().equals(SystemUser.ID))
            .orElseThrow(() -> new NotFoundException("User", targetUserId));
    }
}
