package com.aiagent.platform.billing;

/**
 * The caller has permission to perform this action (RBAC already passed) but the organization's
 * current plan does not allow it -- plan limitation is a separate check from authorization, never
 * a substitute for it (see {@code PlanLimitService}'s Javadoc). {@link #getMessage()} is always a
 * safe, user-facing string naming which limit was hit, suitable for direct display (e.g. "Your
 * plan allows up to 1 agent. Upgrade to create another.").
 */
public class PlanLimitExceededException extends RuntimeException {

    public PlanLimitExceededException(String safeMessage) {
        super(safeMessage);
    }
}
