package com.aiagent.platform.approval;

/** Spring Data interface projection for {@link ApprovalRequestRepository#countByStatusInRange} -- Phase O's guardrail/policy-interaction analytics (section 22), read directly from the EXISTING approval table, never a duplicated outcome-event copy of it. */
public interface ApprovalStatusCountProjection {

    ApprovalStatus getStatus();

    long getCount();
}
