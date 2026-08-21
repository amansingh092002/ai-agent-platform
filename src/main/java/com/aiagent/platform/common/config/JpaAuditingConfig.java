package com.aiagent.platform.common.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/**
 * Enables {@code createdAt}/{@code updatedAt} auditing for entities extending
 * {@link com.aiagent.platform.common.persistence.BaseAuditableEntity}, or annotated
 * directly with {@code @EntityListeners(AuditingEntityListener.class)}.
 */
@Configuration
@EnableJpaAuditing
public class JpaAuditingConfig {
}
