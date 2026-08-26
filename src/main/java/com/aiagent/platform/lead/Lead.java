package com.aiagent.platform.lead;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * A sales lead captured from a conversation -- the minimum foundation for AI lead capture
 * (Phase D), not a CRM: no pipeline stages beyond {@link LeadStatus}, no assignment, no
 * activity/notes timeline. {@link #organizationId}/{@link #agentId}/{@link #conversationId} are
 * always populated from the trusted {@code ToolExecutionContext} the tool call ran under --
 * never from LLM-supplied tool arguments -- see {@code LeadCaptureTool}.
 *
 * <p>Plain scalar id columns (no {@code @ManyToOne}), matching {@code Conversation}'s own
 * {@code organizationId}/{@code agentId} columns: every caller already resolves those
 * independently, so there is no need to navigate a full entity graph from a {@code Lead}.
 */
@Entity
@Table(name = "leads")
public class Lead extends BaseAuditableEntity {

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
    @Column(name = "conversation_id", nullable = false)
    private UUID conversationId;

    @NotBlank
    @Size(max = 200)
    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Size(max = 255)
    @Column(name = "email", length = 255)
    private String email;

    @Size(max = 50)
    @Column(name = "phone", length = 50)
    private String phone;

    @Size(max = 200)
    @Column(name = "company", length = 200)
    private String company;

    @Size(max = 2000)
    @Column(name = "requirement", length = 2000)
    private String requirement;

    @Size(max = 100)
    @Column(name = "source", length = 100)
    private String source;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private LeadStatus status;

    /** Phase Q: the Customer 360 anchor this lead belongs to -- nullable because every lead captured before this phase has none, and because a customer identity may fail to resolve safely (never blocks lead capture itself, see {@code LeadService#captureLead}). */
    @Column(name = "customer_id")
    private UUID customerId;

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

    public UUID getConversationId() {
        return conversationId;
    }

    public void setConversationId(UUID conversationId) {
        this.conversationId = conversationId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getCompany() {
        return company;
    }

    public void setCompany(String company) {
        this.company = company;
    }

    public String getRequirement() {
        return requirement;
    }

    public void setRequirement(String requirement) {
        this.requirement = requirement;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public LeadStatus getStatus() {
        return status;
    }

    public void setStatus(LeadStatus status) {
        this.status = status;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public void setCustomerId(UUID customerId) {
        this.customerId = customerId;
    }
}
