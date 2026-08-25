package com.aiagent.platform.crm;

/** The outcome of the most recent synchronization attempt for one {@code LeadExternalMapping} -- a future-compatible status the phase's spec explicitly calls out, even though this V1 always resolves synchronously (see {@code CrmSyncService}, no background job ever transitions a row out of {@link #PENDING}). */
public enum CrmSyncStatus {
    /** Set only transiently while a sync attempt is in flight; never actually observed at rest given V1's synchronous strategy -- kept for a future async/retry strategy. */
    PENDING,
    SYNCED,
    FAILED
}
