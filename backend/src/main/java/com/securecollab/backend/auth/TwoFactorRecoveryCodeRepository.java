package com.securecollab.backend.auth;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TwoFactorRecoveryCodeRepository extends JpaRepository<TwoFactorRecoveryCode, UUID> {

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		UPDATE TwoFactorRecoveryCode rc
		SET rc.usedAt = :now
		WHERE rc.user.id = :userId AND rc.codeHash = :codeHash AND rc.usedAt IS NULL
		""")
	int markUsedIfUnused(
		@Param("userId") UUID userId,
		@Param("codeHash") String codeHash,
		@Param("now") Instant now
	);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("DELETE FROM TwoFactorRecoveryCode rc WHERE rc.user.id = :userId")
	int deleteAllByUserId(@Param("userId") UUID userId);
}
