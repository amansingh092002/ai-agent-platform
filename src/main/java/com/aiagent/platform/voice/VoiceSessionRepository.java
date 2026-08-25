package com.aiagent.platform.voice;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VoiceSessionRepository extends JpaRepository<VoiceSession, UUID> {

    Optional<VoiceSession> findByExternalCallId(String externalCallId);

    /** Real-Time Voice V2 -- see {@code RealtimeMediaStreamHandler}'s Javadoc: the WebSocket stream's own trusted identity lookup, never resolved from the call/session id alone. */
    Optional<VoiceSession> findByStreamToken(String streamToken);

    Optional<VoiceSession> findByIdAndOrganizationId(UUID id, UUID organizationId);

    Page<VoiceSession> findByOrganizationIdOrderByCreatedAtDesc(UUID organizationId, Pageable pageable);

    /** Duplicate-in-flight-call prevention -- see {@code OutboundCallService}'s explicit check before ever initiating a new outbound call to the same number. */
    List<VoiceSession> findByOrganizationIdAndPhoneNumberAndStatusIn(UUID organizationId, String phoneNumber, List<VoiceSessionStatus> statuses);

    /** Per-organization outbound rate limiting ("max calls per hour/day") -- see {@code OutboundCallPolicyService}. */
    long countByOrganizationIdAndDirectionAndCreatedAtAfter(UUID organizationId, CallDirection direction, LocalDateTime after);

    /** Concurrent-call ceiling -- see {@code OutboundCallPolicyService}. */
    long countByOrganizationIdAndDirectionAndStatusIn(UUID organizationId, CallDirection direction, List<VoiceSessionStatus> statuses);
}
