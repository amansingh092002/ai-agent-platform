package com.aiagent.platform.customer360.dto;

import com.aiagent.platform.lead.Lead;
import com.aiagent.platform.lead.LeadStatus;
import java.time.LocalDateTime;
import java.util.UUID;

public record LeadSummaryResponse(UUID id, String name, LeadStatus status, String source, LocalDateTime createdAt) {

    public static LeadSummaryResponse from(Lead lead) {
        return new LeadSummaryResponse(lead.getId(), lead.getName(), lead.getStatus(), lead.getSource(), lead.getCreatedAt());
    }
}
