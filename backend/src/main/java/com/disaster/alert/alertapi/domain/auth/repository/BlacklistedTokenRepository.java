package com.disaster.alert.alertapi.domain.auth.repository;

import com.disaster.alert.alertapi.domain.auth.model.BlacklistedToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

public interface BlacklistedTokenRepository extends JpaRepository<BlacklistedToken, String> {

    // 같은 토큰을 두 번 넣어도 오류 없이 한 행으로 남게 한다(재시도·동시 요청에 안전).
    @Modifying(clearAutomatically = true)
    @Query(value = "INSERT INTO token_blacklist (token_hash, expires_at) VALUES (:tokenHash, :expiresAt) "
            + "ON CONFLICT (token_hash) DO NOTHING", nativeQuery = true)
    void insertIfAbsent(@Param("tokenHash") String tokenHash, @Param("expiresAt") LocalDateTime expiresAt);

    boolean existsByTokenHashAndExpiresAtAfter(String tokenHash, LocalDateTime now);

    @Modifying(clearAutomatically = true)
    @Query("DELETE FROM BlacklistedToken b WHERE b.expiresAt <= :now")
    int deleteExpired(@Param("now") LocalDateTime now);
}
