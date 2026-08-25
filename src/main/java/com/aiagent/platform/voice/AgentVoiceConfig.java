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
import java.util.UUID;

/**
 * One agent's voice behavior -- at most one row per {@link
 * com.aiagent.platform.agent.Agent} (mirrors {@code WidgetConfig}'s identical "at most one row
 * per agent" precedent exactly). Purely configuration: every field here only ever parameterizes
 * {@code VoiceChatService}/the TwiML the webhook layer builds -- none of it changes {@code
 * AgentRuntime} itself, and no industry/vertical logic lives here (see {@code AgentTemplate}'s
 * Javadoc for where vertical defaults come from instead).
 */
@Entity
@Table(name = "agent_voice_configs", uniqueConstraints = @UniqueConstraint(name = "uq_agent_voice_configs_agent_id", columnNames = "agent_id"))
public class AgentVoiceConfig extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "agent_id", nullable = false)
    private UUID agentId;

    @Column(name = "voice_enabled", nullable = false)
    private boolean voiceEnabled = false;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "voice_provider", nullable = false, length = 30)
    private VoiceProviderType voiceProvider = VoiceProviderType.TWILIO;

    /** Provider-specific voice/TTS identifier (e.g. a Twilio {@code <Say>} voice name) -- opaque to this application, never hardcoded here. */
    @Column(name = "voice_id", length = 100)
    private String voiceId;

    @Column(name = "language", nullable = false, length = 20)
    private String language = "en-US";

    @Column(name = "speaking_rate", nullable = false)
    private double speakingRate = 1.0;

    @Column(name = "greeting", length = 500)
    private String greeting;

    @Column(name = "interruption_enabled", nullable = false)
    private boolean interruptionEnabled = true;

    @Column(name = "max_call_duration_seconds", nullable = false)
    private int maxCallDurationSeconds = 600;

    @Column(name = "fallback_message", length = 500)
    private String fallbackMessage;

    /** {@code HH:mm}, both nullable together meaning "no business-hours restriction -- always available." */
    @Column(name = "business_hours_start", length = 5)
    private String businessHoursStart;

    @Column(name = "business_hours_end", length = 5)
    private String businessHoursEnd;

    @Column(name = "business_hours_timezone", nullable = false, length = 50)
    private String businessHoursTimezone = "UTC";

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "after_hours_behavior", nullable = false, length = 30)
    private AfterHoursBehavior afterHoursBehavior = AfterHoursBehavior.VOICEMAIL_MESSAGE;

    /** Whether this agent's calls persist transcript content long-term -- see {@code VoiceSessionService#finalizeSession}'s retention behavior when this is {@code false}. */
    @Column(name = "transcript_storage_enabled", nullable = false)
    private boolean transcriptStorageEnabled = true;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public UUID getId() {
        return id;
    }

    public UUID getAgentId() {
        return agentId;
    }

    public void setAgentId(UUID agentId) {
        this.agentId = agentId;
    }

    public boolean isVoiceEnabled() {
        return voiceEnabled;
    }

    public void setVoiceEnabled(boolean voiceEnabled) {
        this.voiceEnabled = voiceEnabled;
    }

    public VoiceProviderType getVoiceProvider() {
        return voiceProvider;
    }

    public void setVoiceProvider(VoiceProviderType voiceProvider) {
        this.voiceProvider = voiceProvider;
    }

    public String getVoiceId() {
        return voiceId;
    }

    public void setVoiceId(String voiceId) {
        this.voiceId = voiceId;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public double getSpeakingRate() {
        return speakingRate;
    }

    public void setSpeakingRate(double speakingRate) {
        this.speakingRate = speakingRate;
    }

    public String getGreeting() {
        return greeting;
    }

    public void setGreeting(String greeting) {
        this.greeting = greeting;
    }

    public boolean isInterruptionEnabled() {
        return interruptionEnabled;
    }

    public void setInterruptionEnabled(boolean interruptionEnabled) {
        this.interruptionEnabled = interruptionEnabled;
    }

    public int getMaxCallDurationSeconds() {
        return maxCallDurationSeconds;
    }

    public void setMaxCallDurationSeconds(int maxCallDurationSeconds) {
        this.maxCallDurationSeconds = maxCallDurationSeconds;
    }

    public String getFallbackMessage() {
        return fallbackMessage;
    }

    public void setFallbackMessage(String fallbackMessage) {
        this.fallbackMessage = fallbackMessage;
    }

    public String getBusinessHoursStart() {
        return businessHoursStart;
    }

    public void setBusinessHoursStart(String businessHoursStart) {
        this.businessHoursStart = businessHoursStart;
    }

    public String getBusinessHoursEnd() {
        return businessHoursEnd;
    }

    public void setBusinessHoursEnd(String businessHoursEnd) {
        this.businessHoursEnd = businessHoursEnd;
    }

    public String getBusinessHoursTimezone() {
        return businessHoursTimezone;
    }

    public void setBusinessHoursTimezone(String businessHoursTimezone) {
        this.businessHoursTimezone = businessHoursTimezone;
    }

    public AfterHoursBehavior getAfterHoursBehavior() {
        return afterHoursBehavior;
    }

    public void setAfterHoursBehavior(AfterHoursBehavior afterHoursBehavior) {
        this.afterHoursBehavior = afterHoursBehavior;
    }

    public boolean isTranscriptStorageEnabled() {
        return transcriptStorageEnabled;
    }

    public void setTranscriptStorageEnabled(boolean transcriptStorageEnabled) {
        this.transcriptStorageEnabled = transcriptStorageEnabled;
    }

    public Long getVersion() {
        return version;
    }
}
