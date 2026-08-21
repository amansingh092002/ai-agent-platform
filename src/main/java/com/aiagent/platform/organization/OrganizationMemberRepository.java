package com.aiagent.platform.organization;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrganizationMemberRepository extends JpaRepository<OrganizationMember, UUID> {

    List<OrganizationMember> findByOrganizationId(UUID organizationId);

    List<OrganizationMember> findByUserId(Long userId);

    Optional<OrganizationMember> findByOrganizationIdAndUserId(UUID organizationId, Long userId);

    boolean existsByOrganizationIdAndUserId(UUID organizationId, Long userId);

    /**
     * Eagerly fetches {@code organization} and {@code role} in a single query. Both are
     * {@code @ManyToOne(optional = false)}, so an inner join can never wrongly exclude a
     * valid row and no {@code distinct} is needed. Use only where a caller genuinely needs
     * the full membership graph outside of lazy on-demand access; plain {@code findById}
     * remains LAZY for every other caller.
     */
    @Query("select m from OrganizationMember m join fetch m.organization join fetch m.role where m.id = :id")
    Optional<OrganizationMember> findWithOrganizationAndRoleById(@Param("id") UUID id);
}
