package com.shreenidhi.microfin.core.identity.domain;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link UserLogin}. */
public interface UserLoginRepository extends JpaRepository<UserLogin, Long> {

    Optional<UserLogin> findByUsername(String username);

    Optional<UserLogin> findByEmail(String email);

    boolean existsByUsername(String username);

    boolean existsByEmail(String email);

    boolean existsByEmailAndIdNot(String email, Long id);

    boolean existsByPhone(String phone);

    boolean existsByPhoneAndIdNot(String phone, Long id);

    List<UserLogin> findAllByIdIn(Collection<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT ul FROM UserLogin ul WHERE ul.username = :username")
    Optional<UserLogin> findForLoginByUsername(@Param("username") String username);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT ul FROM UserLogin ul WHERE ul.email = :email")
    Optional<UserLogin> findForLoginByEmail(@Param("email") String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT ul FROM UserLogin ul WHERE ul.id = :id")
    Optional<UserLogin> findForUpdateById(@Param("id") Long id);

    @Query("""
        SELECT ul.active AS loginActive, u.active AS userActive, ul.sessionsValidAfter AS sessionsValidAfter
          FROM User u
          JOIN UserLogin ul ON ul.id = u.loginId
         WHERE u.id = :userId
        """)
    Optional<SessionStateProjection> findSessionStateByUserId(@Param("userId") Long userId);

    /** Compact active and cut-off state read by {@code CachedSessionGuard}. */
    interface SessionStateProjection {
        boolean isLoginActive();

        boolean isUserActive();

        LocalDateTime getSessionsValidAfter();
    }
}
