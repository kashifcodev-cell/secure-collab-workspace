package com.securecollab.backend.auth;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface EmailVerificationTokenRepository extends JpaRepository<EmailVerificationToken, UUID> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT t FROM EmailVerificationToken t JOIN FETCH t.user WHERE t.tokenHash = :tokenHash")
	Optional<EmailVerificationToken> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

	Optional<EmailVerificationToken> findTopByUserIdOrderByCreatedAtDesc(UUID userId);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		UPDATE EmailVerificationToken t
		SET t.usedAt = :now
		WHERE t.id = :id AND t.usedAt IS NULL AND t.expiresAt > :now
		""")
	int markUsedIfActive(@Param("id") UUID id, @Param("now") Instant now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		UPDATE EmailVerificationToken t
		SET t.usedAt = :now
		WHERE t.user.id = :userId AND t.usedAt IS NULL
		""")
	int markAllUnusedAsUsedForUser(@Param("userId") UUID userId, @Param("now") Instant now);
}
