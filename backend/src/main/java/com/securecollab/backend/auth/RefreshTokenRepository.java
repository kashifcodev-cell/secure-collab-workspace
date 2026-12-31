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

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

	Optional<RefreshToken> findByTokenHash(String tokenHash);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT rt FROM RefreshToken rt JOIN FETCH rt.user WHERE rt.tokenHash = :tokenHash")
	Optional<RefreshToken> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		UPDATE RefreshToken rt
		SET rt.revokedAt = :now, rt.replacedBy = :replacedBy
		WHERE rt.id = :id AND rt.revokedAt IS NULL AND rt.replacedBy IS NULL
		""")
	int markRotatedIfActive(
		@Param("id") UUID id,
		@Param("now") Instant now,
		@Param("replacedBy") RefreshToken replacedBy
	);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		UPDATE RefreshToken rt
		SET rt.revokedAt = :now
		WHERE rt.sessionId = :sessionId AND rt.revokedAt IS NULL
		""")
	int revokeSession(@Param("sessionId") UUID sessionId, @Param("now") Instant now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		UPDATE RefreshToken rt
		SET rt.revokedAt = :now
		WHERE rt.user.id = :userId AND rt.sessionId <> :currentSessionId AND rt.revokedAt IS NULL
		""")
	int revokeAllSessionsForUserExcept(
		@Param("userId") UUID userId,
		@Param("currentSessionId") UUID currentSessionId,
		@Param("now") Instant now
	);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		UPDATE RefreshToken rt
		SET rt.revokedAt = :now
		WHERE rt.user.id = :userId AND rt.revokedAt IS NULL
		""")
	int revokeAllSessionsForUser(@Param("userId") UUID userId, @Param("now") Instant now);
}
