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

public interface TwoFactorChallengeRepository extends JpaRepository<TwoFactorChallenge, UUID> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT c FROM TwoFactorChallenge c JOIN FETCH c.user WHERE c.tokenHash = :tokenHash")
	Optional<TwoFactorChallenge> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		UPDATE TwoFactorChallenge c
		SET c.completedAt = :now
		WHERE c.user.id = :userId AND c.completedAt IS NULL
		""")
	int markAllUnusedAsCompletedForUser(@Param("userId") UUID userId, @Param("now") Instant now);
}
