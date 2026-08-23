package com.aiagent.platform.widget;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WidgetConfigRepository extends JpaRepository<WidgetConfig, UUID> {

    Optional<WidgetConfig> findByAgentId(UUID agentId);

    /** Used only by the public widget endpoints -- never join-fetches anything agent/organization-scoped. */
    Optional<WidgetConfig> findByPublicId(UUID publicId);
}
