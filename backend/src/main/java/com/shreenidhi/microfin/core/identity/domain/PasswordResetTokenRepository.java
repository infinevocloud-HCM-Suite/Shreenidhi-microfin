package com.shreenidhi.microfin.core.identity.domain;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link PasswordResetToken}. */
public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM PasswordResetToken t WHERE t.tokenHash = :tokenHash")
    Optional<PasswordResetToken> findForUpdateByTokenHash(@Param("tokenHash") String tokenHash);

    @Query("""
        SELECT COUNT(t) > 0 FROM PasswordResetToken t
         WHERE t.loginId = :loginId
           AND t.usedAt IS NULL
           AND t.revokedAt IS NULL
           AND t.expiresAt > :now
           AND t.createdAt > :since
        """)
    boolean existsLiveCreatedAfter(
        @Param("loginId") Long loginId,
        @Param("since") LocalDateTime since,
        @Param("now") LocalDateTime now
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE PasswordResetToken t
           SET t.revokedAt = :now,
               t.updatedAt = :now,
               t.updatedBy = :actor
         WHERE t.loginId = :loginId
           AND t.usedAt IS NULL
           AND t.revokedAt IS NULL
        """)
    int revokeUnusedByLoginId(
        @Param("loginId") Long loginId,
        @Param("now") LocalDateTime now,
        @Param("actor") Long actor
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM PasswordResetToken t WHERE t.expiresAt < :cutoff")
    int deleteExpiredBefore(@Param("cutoff") LocalDateTime cutoff);
}
