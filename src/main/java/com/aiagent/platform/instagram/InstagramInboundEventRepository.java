package com.aiagent.platform.instagram;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InstagramInboundEventRepository extends JpaRepository<InstagramInboundEvent, UUID> {

    /**
     * The entire idempotency mechanism for inbound Instagram messages: a genuine, atomic Postgres
     * {@code INSERT ... ON CONFLICT DO NOTHING} -- mirrors {@code
     * WhatsAppInboundEventRepository#insertIfAbsent} exactly, including why this must be a native
     * statement rather than Java-level catch-and-retry (Postgres aborts the whole transaction on
     * any failed statement).
     *
     * <p>Returns the number of rows actually inserted: {@code 1} means this delivery is being
     * seen for the first time and must be processed; {@code 0} means {@code providerMessageId}
     * already exists -- a Meta redelivery, safely skipped without any further processing (no LLM
     * call, no lead, no appointment, no email, no CRM write, no outcome event).
     */
    @Modifying
    @Query(value = "INSERT INTO instagram_inbound_events "
            + "(id, provider_message_id, organization_id, instagram_business_account_id, received_at, created_at) "
            + "VALUES (gen_random_uuid(), :providerMessageId, :organizationId, :instagramBusinessAccountId, now(), now()) "
            + "ON CONFLICT (provider_message_id) DO NOTHING",
            nativeQuery = true)
    int insertIfAbsent(
            @Param("providerMessageId") String providerMessageId,
            @Param("organizationId") UUID organizationId,
            @Param("instagramBusinessAccountId") String instagramBusinessAccountId);
}
