package com.aiagent.platform.voice;

import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface VoiceUsageRecordRepository extends JpaRepository<VoiceUsageRecord, UUID> {

    /** Sums this organization's voice minutes since {@code periodStart} -- the same "current UTC calendar month" window {@code LlmUsageGuard}/Billing already use for token usage (see {@code VoicePlanUsageService}). Returns {@code null} (never a raw SQL zero-row surprise) when there are no records yet -- callers must treat that as zero. */
    @Query("select coalesce(sum(v.durationSeconds), 0) from VoiceUsageRecord v "
            + "where v.organizationId = :organizationId and v.createdAt >= :periodStart")
    long sumDurationSecondsSince(@Param("organizationId") UUID organizationId, @Param("periodStart") LocalDateTime periodStart);
}
