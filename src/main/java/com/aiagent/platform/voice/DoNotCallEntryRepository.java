package com.aiagent.platform.voice;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DoNotCallEntryRepository extends JpaRepository<DoNotCallEntry, UUID> {

    Optional<DoNotCallEntry> findByOrganizationIdAndPhoneNumber(UUID organizationId, String phoneNumber);

    boolean existsByOrganizationIdAndPhoneNumber(UUID organizationId, String phoneNumber);

    /**
     * A genuine, atomic Postgres {@code INSERT ... ON CONFLICT DO NOTHING} -- never a Java-level
     * "check then insert" -- so recording the same opt-out twice (e.g. the customer repeats
     * "don't call me" on a later call, or a race between two near-simultaneous calls) is safely a
     * no-op rather than a constraint-violation exception. Mirrors {@code
     * WhatsAppInboundEventRepository#insertIfAbsent}'s identical reasoning and Postgres-specific
     * caution (a Java-level catch-and-retry cannot work here -- Postgres aborts the whole
     * transaction on the first failed statement).
     */
    @Modifying
    @Query(value = "INSERT INTO do_not_call_entries (id, organization_id, phone_number, reason, recorded_at, created_at, updated_at) "
            + "VALUES (gen_random_uuid(), :organizationId, :phoneNumber, :reason, now(), now(), now()) "
            + "ON CONFLICT (organization_id, phone_number) DO NOTHING",
            nativeQuery = true)
    void insertIfAbsent(@Param("organizationId") UUID organizationId, @Param("phoneNumber") String phoneNumber, @Param("reason") String reason);
}
