package com.aiagent.platform.crm;

import java.util.UUID;

/**
 * Provider-neutral abstraction over "where a lead is synchronized to" -- {@code CrmSyncService}
 * depends only on this interface, never on a concrete provider directly, so a future connector
 * (explicitly not Salesforce in this phase) can be added without touching {@code LeadService} or
 * any tool. Deliberately the minimum useful set the phase's spec asks for: find-or-create, update,
 * and note -- not the full capability list (assign owner, pipeline stage, etc.) a real CRM
 * platform exposes, since nothing in this product currently needs those.
 *
 * <p>Every method takes {@code organizationId} explicitly (never resolved from a field/single
 * pinned connection) so the same provider bean can safely serve every organization -- mirrors
 * {@code GoogleCalendarBookingProvider}'s per-call connection resolution exactly.
 */
public interface CrmProvider {

    CrmProviderType getProviderType();

    /**
     * Finds an existing external record by email (if one exists) and updates it, or creates a
     * new one -- never creates a duplicate for an email HubSpot already has on file. Returns the
     * external object id either way.
     */
    CrmSyncResult findOrCreateLead(UUID organizationId, CrmLeadData leadData);

    /** Updates a KNOWN external record directly by id -- used when a local {@code LeadExternalMapping} already exists, skipping the extra find call. */
    CrmSyncResult updateLead(UUID organizationId, String externalId, CrmLeadData leadData);

    CrmSyncResult addNote(UUID organizationId, String externalId, String note);
}
