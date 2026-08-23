package com.aiagent.platform.knowledge;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Write-mostly audit trail for embedding calls (see {@link KnowledgeUsageRecord}) -- no query methods beyond standard CRUD needed in this phase. */
public interface KnowledgeUsageRecordRepository extends JpaRepository<KnowledgeUsageRecord, UUID> {
}
