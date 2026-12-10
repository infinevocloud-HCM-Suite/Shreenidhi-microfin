package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.UnauthenticatedException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.api.SessionInfo;
import com.shreenidhi.microfin.core.identity.domain.LoginEvent;
import com.shreenidhi.microfin.core.identity.domain.RefreshToken;
import com.shreenidhi.microfin.core.identity.domain.RefreshTokenRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Persistence operations for refresh-token session families: start, rotate, limit enforcement, live listing. */
@Component
@RequiredArgsConstructor
public class SessionStore {

    private final RefreshTokenRepository refreshTokenRepository;
    private final SessionSettings sessionSettings;
    private final LoginAuditWriter loginAuditWriter;
    private final Clock clock;

    @Transactional
    public IssuedRefresh start(
        Long loginId,
        ClientKind clientKind,
        LoanType workspace,
        String device,
        String ip
    ) {
        ClientKind kind = clientKind == null ? ClientKind.WEB : clientKind;
        LocalDateTime now = AppTime.now(clock);
        LocalDateTime expiresAt = sessionSettings.computeExpiry(now, now, kind);
        RefreshTokens.NewToken generated = RefreshTokens.generate();
        String familyId = UUID.randomUUID().toString();

        RefreshToken entity = new RefreshToken();
        entity.setLoginId(loginId);
        entity.setFamilyId(familyId);
        entity.setClientKind(kind);
        entity.setWorkspace(workspace);
        entity.setTokenHash(generated.hash());
        entity.setDevice(SessionContext.truncateDevice(device));
        entity.setSessionStartedAt(now);
        entity.setIssuedAt(now);
        entity.setExpiresAt(expiresAt);
        entity.setIp(truncateIp(ip));
        refreshTokenRepository.save(entity);

        return new IssuedRefresh(familyId, generated.value(), expiresAt.atZone(AppTime.IST).toOffsetDateTime());
    }

    @Transactional
    public IssuedRefresh rotate(RefreshToken current, LoanType workspace, String ip) {
        LocalDateTime now = AppTime.now(clock);
        LocalDateTime nextExpires = sessionSettings.computeExpiry(
            now, current.getSessionStartedAt(), current.getClientKind());
        if (!nextExpires.isAfter(now)) {
            throw new UnauthenticatedException("SESSION_EXPIRED", "Session maximum lifetime reached");
        }

        current.revoke(RevokeReason.ROTATED, now);
        refreshTokenRepository.saveAndFlush(current);

        RefreshTokens.NewToken generated = RefreshTokens.generate();
        RefreshToken next = new RefreshToken();
        next.setLoginId(current.getLoginId());
        next.setFamilyId(current.getFamilyId());
        next.setClientKind(current.getClientKind());
        next.setWorkspace(workspace);
        next.setTokenHash(generated.hash());
        next.setDevice(current.getDevice());
        next.setSessionStartedAt(current.getSessionStartedAt());
        next.setIssuedAt(now);
        next.setExpiresAt(nextExpires);
        next.setIp(truncateIp(ip));
        refreshTokenRepository.save(next);

        return new IssuedRefresh(
            next.getFamilyId(), generated.value(), nextExpires.atZone(AppTime.IST).toOffsetDateTime());
    }

    /** Caller must already hold the pessimistic lock on {@code sn_core.user_login} (T-04 rule 8). */
    @Transactional
    public void enforceLimit(Long loginId, String username, String ip) {
        LocalDateTime now = AppTime.now(clock);
        List<RefreshToken> liveRows = refreshTokenRepository.findLiveByLoginId(loginId, now);
        Map<String, RefreshToken> byFamily = new LinkedHashMap<>();
        for (RefreshToken row : liveRows) {
            byFamily.putIfAbsent(row.getFamilyId(), row);
        }
        List<RefreshToken> familiesNewestFirst = new ArrayList<>(byFamily.values());
        int maxActive = sessionSettings.maxActive();
        Long actor = CurrentUsers.find().map(CurrentUser::userId).orElse(SystemUser.ID);

        while (familiesNewestFirst.size() >= maxActive) {
            RefreshToken oldest = familiesNewestFirst.removeLast();
            refreshTokenRepository.revokeLiveByFamily(oldest.getFamilyId(), RevokeReason.SESSION_LIMIT, now, actor);
            loginAuditWriter.write(loginId, username, LoginEvent.SESSION_ENDED, ip);
        }
    }

    @Transactional(readOnly = true)
    public List<SessionInfo> live(Long loginId) {
        LocalDateTime now = AppTime.now(clock);
        List<RefreshToken> liveRows = refreshTokenRepository.findLiveByLoginId(loginId, now);
        Map<String, RefreshToken> newestPerFamily = new LinkedHashMap<>();
        for (RefreshToken row : liveRows) {
            newestPerFamily.putIfAbsent(row.getFamilyId(), row);
        }
        return newestPerFamily.values().stream()
            .map(rt -> new SessionInfo(
                rt.getFamilyId(),
                rt.getClientKind(),
                rt.getDevice(),
                rt.getIp(),
                rt.getSessionStartedAt().atZone(AppTime.IST).toOffsetDateTime(),
                rt.getIssuedAt().atZone(AppTime.IST).toOffsetDateTime(),
                rt.getExpiresAt().atZone(AppTime.IST).toOffsetDateTime(),
                rt.getWorkspace()
            ))
            .toList();
    }

    private static String truncateIp(String ip) {
        if (ip == null || ip.isBlank()) {
            return null;
        }
        String trimmed = ip.trim();
        return trimmed.length() > 45 ? trimmed.substring(0, 45) : trimmed;
    }
}
