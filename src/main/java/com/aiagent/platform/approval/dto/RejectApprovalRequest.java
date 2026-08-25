package com.aiagent.platform.approval.dto;

import jakarta.validation.constraints.Size;

/** {@code reason} is optional -- stored for the organization's own audit trail, never shown to the customer/model (see {@code ApprovalService#reject}). */
public record RejectApprovalRequest(@Size(max = 1000) String reason) {
}
