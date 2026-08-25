package com.aiagent.platform.voice;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One phone call, inbound or outbound -- the voice-channel analogue of a WhatsApp {@code
 * Conversation}, except a call is itself the higher-level "session" concept (it has ringing/
 * answered/ended timestamps a chat conversation never needs), so it gets its own entity rather
 * than being folded into {@code Conversation}. The actual turn-by-turn dialogue still lives in
 * the SAME {@code Conversation}/{@code ConversationMessage} tables every other channel uses (see
 * {@link #conversationId}) -- never a second message store.
 *
 * <p>{@link #externalCallId} is the telephony provider's own call id (Twilio {@code CallSid}) --
 * unique (see the V23 migration) so a duplicate status webhook delivery can never be double-
 * processed or create a second row for the same real-world call.
 */
@Entity
@Table(name = "voice_sessions", uniqueConstraints = @UniqueConstraint(name = "uq_voice_sessions_external_call_id", columnNames = "external_call_id"))
public class VoiceSession extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @NotNull
    @Column(name = "agent_id", nullable = false)
    private UUID agentId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 30)
    private VoiceProviderType provider;

    @Column(name = "external_call_id", length = 100)
    private String externalCallId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "direction", nullable = false, length = 20)
    private CallDirection direction;

    @NotNull
    @Column(name = "phone_number", nullable = false, length = 30)
    private String phoneNumber;

    @Column(name = "customer_identity", length = 100)
    private String customerIdentity;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private VoiceSessionStatus status;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "answered_at")
    private LocalDateTime answeredAt;

    @Column(name = "ended_at")
    private LocalDateTime endedAt;

    @Column(name = "duration_seconds")
    private Integer durationSeconds;

    @Column(name = "outcome", length = 500)
    private String outcome;

    @Column(name = "conversation_id")
    private UUID conversationId;

    @Column(name = "request_id", length = 100)
    private String requestId;

    @Column(name = "transcript_stored", nullable = false)
    private boolean transcriptStored = true;

    @Column(name = "summary", columnDefinition = "text")
    private String summary;

    /** Real-Time Voice V2 only -- see {@link RealtimeMediaStreamHandler}'s Javadoc: minted when a realtime call is created, required (exact match) as the WebSocket stream's first trusted fact before anything else on that connection is believed. {@code null} for every V1 Gather/Say call. */
    @Column(name = "stream_token", length = 64)
    private String streamToken;

    /** Twilio's own {@code StreamSid} for a realtime call's Media Stream -- distinct from {@link #externalCallId} (the call itself), since one call has exactly one stream in this phase but the ids are provider-assigned independently. */
    @Column(name = "media_stream_sid", length = 100)
    private String mediaStreamSid;

    @Enumerated(EnumType.STRING)
    @Column(name = "realtime_status", length = 30)
    private RealtimeAudioState realtimeStatus;

    /** Coarse, occasionally-persisted mirror of {@code RealtimeSessionContext}'s in-memory turn counter -- see {@link RealtimeAudioState}'s Javadoc for why the authoritative value lives in memory instead. */
    @Column(name = "current_turn_version", nullable = false)
    private int currentTurnVersion;

    @Column(name = "last_activity_at")
    private LocalDateTime lastActivityAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public UUID getAgentId() {
        return agentId;
    }

    public void setAgentId(UUID agentId) {
        this.agentId = agentId;
    }

    public VoiceProviderType getProvider() {
        return provider;
    }

    public void setProvider(VoiceProviderType provider) {
        this.provider = provider;
    }

    public String getExternalCallId() {
        return externalCallId;
    }

    public void setExternalCallId(String externalCallId) {
        this.externalCallId = externalCallId;
    }

    public CallDirection getDirection() {
        return direction;
    }

    public void setDirection(CallDirection direction) {
        this.direction = direction;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public void setPhoneNumber(String phoneNumber) {
        this.phoneNumber = phoneNumber;
    }

    public String getCustomerIdentity() {
        return customerIdentity;
    }

    public void setCustomerIdentity(String customerIdentity) {
        this.customerIdentity = customerIdentity;
    }

    public VoiceSessionStatus getStatus() {
        return status;
    }

    public void setStatus(VoiceSessionStatus status) {
        this.status = status;
    }

    public LocalDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(LocalDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public LocalDateTime getAnsweredAt() {
        return answeredAt;
    }

    public void setAnsweredAt(LocalDateTime answeredAt) {
        this.answeredAt = answeredAt;
    }

    public LocalDateTime getEndedAt() {
        return endedAt;
    }

    public void setEndedAt(LocalDateTime endedAt) {
        this.endedAt = endedAt;
    }

    public Integer getDurationSeconds() {
        return durationSeconds;
    }

    public void setDurationSeconds(Integer durationSeconds) {
        this.durationSeconds = durationSeconds;
    }

    public String getOutcome() {
        return outcome;
    }

    public void setOutcome(String outcome) {
        this.outcome = outcome;
    }

    public UUID getConversationId() {
        return conversationId;
    }

    public void setConversationId(UUID conversationId) {
        this.conversationId = conversationId;
    }

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    public boolean isTranscriptStored() {
        return transcriptStored;
    }

    public void setTranscriptStored(boolean transcriptStored) {
        this.transcriptStored = transcriptStored;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public Long getVersion() {
        return version;
    }

    public String getStreamToken() {
        return streamToken;
    }

    public void setStreamToken(String streamToken) {
        this.streamToken = streamToken;
    }

    public String getMediaStreamSid() {
        return mediaStreamSid;
    }

    public void setMediaStreamSid(String mediaStreamSid) {
        this.mediaStreamSid = mediaStreamSid;
    }

    public RealtimeAudioState getRealtimeStatus() {
        return realtimeStatus;
    }

    public void setRealtimeStatus(RealtimeAudioState realtimeStatus) {
        this.realtimeStatus = realtimeStatus;
    }

    public int getCurrentTurnVersion() {
        return currentTurnVersion;
    }

    public void setCurrentTurnVersion(int currentTurnVersion) {
        this.currentTurnVersion = currentTurnVersion;
    }

    public LocalDateTime getLastActivityAt() {
        return lastActivityAt;
    }

    public void setLastActivityAt(LocalDateTime lastActivityAt) {
        this.lastActivityAt = lastActivityAt;
    }
}
