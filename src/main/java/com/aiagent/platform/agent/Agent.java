package com.aiagent.platform.agent;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.router.ModelRoutingMode;
import com.aiagent.platform.router.ModelTier;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * A configured AI agent belonging to exactly one organization. This phase covers
 * configuration/management only -- no LLM calls, conversations, or RAG. {@link #model} is a
 * plain free-text identifier rather than an enum: provider/model selection must stay fully
 * extensible for a later multi-provider LLM integration phase.
 *
 * <p>{@link #organizationId} is a plain scalar column (no {@code @ManyToOne}), matching
 * {@code Role.organizationId}: every agent operation already resolves the caller's
 * organization membership independently before touching an agent, so there is no need to
 * navigate from an {@code Agent} to its full {@code Organization} graph.
 */
@Entity
@Table(name = "agents")
public class Agent extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @NotBlank
    @Size(max = 150)
    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Size(max = 1000)
    @Column(name = "description", length = 1000)
    private String description;

    @NotBlank
    @Size(max = 20_000)
    @Column(name = "system_prompt", nullable = false, columnDefinition = "text")
    private String systemPrompt;

    @NotBlank
    @Size(max = 100)
    @Column(name = "model", nullable = false, length = 100)
    private String model;

    @NotNull
    @DecimalMin("0.0")
    @DecimalMax("2.0")
    @Column(name = "temperature", nullable = false)
    private Double temperature;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 30)
    private LlmProviderType provider;

    @NotNull
    @Min(1)
    @Max(100_000)
    @Column(name = "max_tokens", nullable = false)
    private Integer maxTokens;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private AgentStatus status;

    /**
     * Phase N: {@link ModelRoutingMode#FIXED} (the default -- see the V27 migration) always uses
     * {@link #provider}/{@link #model} exactly as configured above, completely unchanged from
     * every pre-Phase-N behavior; {@link ModelRoutingMode#AUTO} opts into {@code ModelRouter}'s
     * deterministic tier-based selection. See {@code ModelRoutingPolicy}'s Javadoc.
     */
    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "model_routing_mode", nullable = false, length = 20)
    private ModelRoutingMode modelRoutingMode = ModelRoutingMode.FIXED;

    /** AUTO mode only: a floor complexity signals may escalate above but never fall below. {@code null} defaults to {@code FAST}. */
    @Enumerated(EnumType.STRING)
    @Column(name = "preferred_model_tier", length = 20)
    private ModelTier preferredModelTier;

    /** AUTO mode only: a ceiling that always wins over both preference and computed complexity (further clamped by the organization's plan-allowed tiers). {@code null} means no agent-level ceiling beyond the plan's own. */
    @Enumerated(EnumType.STRING)
    @Column(name = "max_model_tier", length = 20)
    private ModelTier maxModelTier;

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public void setSystemPrompt(String systemPrompt) {
        this.systemPrompt = systemPrompt;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public Double getTemperature() {
        return temperature;
    }

    public void setTemperature(Double temperature) {
        this.temperature = temperature;
    }

    public LlmProviderType getProvider() {
        return provider;
    }

    public void setProvider(LlmProviderType provider) {
        this.provider = provider;
    }

    public Integer getMaxTokens() {
        return maxTokens;
    }

    public void setMaxTokens(Integer maxTokens) {
        this.maxTokens = maxTokens;
    }

    public AgentStatus getStatus() {
        return status;
    }

    public void setStatus(AgentStatus status) {
        this.status = status;
    }

    public ModelRoutingMode getModelRoutingMode() {
        return modelRoutingMode;
    }

    public void setModelRoutingMode(ModelRoutingMode modelRoutingMode) {
        this.modelRoutingMode = modelRoutingMode;
    }

    public ModelTier getPreferredModelTier() {
        return preferredModelTier;
    }

    public void setPreferredModelTier(ModelTier preferredModelTier) {
        this.preferredModelTier = preferredModelTier;
    }

    public ModelTier getMaxModelTier() {
        return maxModelTier;
    }

    public void setMaxModelTier(ModelTier maxModelTier) {
        this.maxModelTier = maxModelTier;
    }
}
