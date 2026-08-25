package com.aiagent.platform.crm;

/** {@code externalId} is null on failure. {@code errorMessage} is always a safe, user-facing string -- never a raw provider response. */
public record CrmSyncResult(boolean success, String externalId, String errorMessage) {

    public static CrmSyncResult success(String externalId) {
        return new CrmSyncResult(true, externalId, null);
    }

    public static CrmSyncResult failure(String errorMessage) {
        return new CrmSyncResult(false, null, errorMessage);
    }
}
