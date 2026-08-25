package com.aiagent.platform.whatsapp;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WhatsAppInboundEventRepository extends JpaRepository<WhatsAppInboundEvent, UUID> {

    /**
     * The entire idempotency mechanism for inbound WhatsApp messages: a genuine, atomic Postgres
     * {@code INSERT ... ON CONFLICT DO NOTHING}, never a Java-level "check then insert" (which
     * would be a race under concurrent/near-simultaneous redeliveries) and never an in-memory
     * cache (see the phase's own explicit "a database unique constraint, not solely in-memory"
     * requirement). Mirrors {@code OrganizationBillingRepository#insertDefaultIfAbsent} exactly,
     * including why this must be a native statement rather than Java-level
     * catch-and-retry (see that method's Javadoc: Postgres aborts the whole transaction on any
     * failed statement, so a same-transaction retry after a caught {@code
     * DataIntegrityViolationException} cannot work here either).
     *
     * <p>Returns the number of rows actually inserted: {@code 1} means this delivery is being
     * seen for the first time and must be processed; {@code 0} means {@code providerMessageId}
     * already exists -- this is a Meta redelivery and must be safely skipped without any further
     * processing (no LLM call, no lead, no appointment, no email, no CRM write).
     */
    @Modifying
    @Query(value = "INSERT INTO whatsapp_inbound_events "
            + "(id, provider_message_id, organization_id, phone_number_id, received_at, created_at) "
            + "VALUES (gen_random_uuid(), :providerMessageId, :organizationId, :phoneNumberId, now(), now()) "
            + "ON CONFLICT (provider_message_id) DO NOTHING",
            nativeQuery = true)
    int insertIfAbsent(
            @Param("providerMessageId") String providerMessageId,
            @Param("organizationId") UUID organizationId,
            @Param("phoneNumberId") String phoneNumberId);
}
