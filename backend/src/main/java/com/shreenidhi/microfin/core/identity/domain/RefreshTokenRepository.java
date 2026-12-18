package com.shreenidhi.microfin.core.identity.domain;

import com.shreenidhi.microfin.core.auth.RevokeReason;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link RefreshToken}. */
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /** Owner of a token without loading or locking the row (T-04 §8: lock user_login first, then the token). */
    @Query("SELECT rt.loginId FROM RefreshToken rt WHERE rt.tokenHash = :tokenHash")
    Optional<Long> findLoginIdByTokenHash(@Param("tokenHash") String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT rt FROM RefreshToken rt WHERE rt.tokenHash = :tokenHash")
    Optional<RefreshToken> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    @Query("""
        SELECT rt FROM RefreshToken rt
         WHERE rt.loginId = :loginId
           AND rt.revokedAt IS NULL
           AND rt.expiresAt > :now
         ORDER BY rt.issuedAt DESC, rt.id DESC
        """)
    List<RefreshToken> findLiveByLoginId(@Param("loginId") Long loginId, @Param("now") LocalDateTime now);

    @Query("""
        SELECT rt FROM RefreshToken rt
         WHERE rt.familyId = :familyId
           AND rt.revokedAt IS NULL
           AND rt.expiresAt > :now
         ORDER BY rt.id DESC
        """)
    List<RefreshToken> findLiveByFamily(@Param("familyId") String familyId, @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE RefreshToken rt
           SET rt.revokedAt = :now,
               rt.revokeReason = :reason,
               rt.updatedAt = :now,
               rt.updatedBy = :actor
         WHERE rt.loginId = :loginId
           AND rt.revokedAt IS NULL
        """)
    int revokeLiveByLoginId(
        @Param("loginId") Long loginId,
        @Param("reason") RevokeReason reason,
        @Param("now") LocalDateTime now,
        @Param("actor") Long actor
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE RefreshToken rt
           SET rt.revokedAt = :now,
               rt.revokeReason = :reason,
               rt.updatedAt = :now,
               rt.updatedBy = :actor
         WHERE rt.familyId = :familyId
           AND rt.revokedAt IS NULL
        """)
    int revokeLiveByFamily(
        @Param("familyId") String familyId,
        @Param("reason") RevokeReason reason,
        @Param("now") LocalDateTime now,
        @Param("actor") Long actor
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE RefreshToken rt
           SET rt.revokedAt = :now,
               rt.revokeReason = :reason,
               rt.updatedAt = :now,
               rt.updatedBy = :actor
         WHERE rt.loginId = :loginId
           AND rt.familyId <> :keepFamilyId
           AND rt.revokedAt IS NULL
        """)
    int revokeOtherLiveFamilies(
        @Param("loginId") Long loginId,
        @Param("keepFamilyId") String keepFamilyId,
        @Param("reason") RevokeReason reason,
        @Param("now") LocalDateTime now,
        @Param("actor") Long actor
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM RefreshToken rt WHERE rt.expiresAt < :cutoff")
    int deleteExpiredBefore(@Param("cutoff") LocalDateTime cutoff);
}
