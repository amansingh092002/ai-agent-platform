package com.aiagent.platform.integration;

import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface OAuthStateRepository extends JpaRepository<OAuthState, UUID> {

    /**
     * Atomically marks a state consumed only if it is still unconsumed and unexpired, in one
     * conditional {@code UPDATE} statement -- race-free without needing optimistic locking or a
     * row lock: two concurrent callback requests for the same {@code state} (a genuine replay)
     * can never both return {@code 1}. Returns the number of rows updated (0 or 1); the caller
     * treats "not found," "already consumed," and "expired" identically (see {@link
     * InvalidOAuthStateException}) since none of those distinctions are safe or useful to reveal
     * to the caller.
     *
     * <p>{@code @Transactional} here is required, not decorative: unlike {@code
     * SimpleJpaRepository}'s built-in {@code save}/{@code delete}/derived-query methods (which
     * are already transactional on the base class), a custom {@code @Modifying} JPQL query has no
     * transaction of its own and throws {@code TransactionRequiredException} without one -- and
     * since this is a repository INTERFACE method invoked only through its Spring Data proxy,
     * there is no same-class self-invocation pitfall here (unlike a {@code @Service} calling its
     * own {@code @Transactional} method), so this annotation reliably takes effect.
     */
    @Transactional
    @Modifying
    @Query("update OAuthState s set s.consumedAt = :now where s.id = :id and s.consumedAt is null and s.expiresAt > :now")
    int claim(@Param("id") UUID id, @Param("now") LocalDateTime now);
}
