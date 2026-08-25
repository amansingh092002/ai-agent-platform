package com.aiagent.platform.organization;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrganizationMemberRepository extends JpaRepository<OrganizationMember, UUID> {

    List<OrganizationMember> findByOrganizationId(UUID organizationId);

    /**
     * Same eager-fetch reasoning as {@link #findWithOrganizationAndRoleById(UUID)}, scoped to
     * every member of one organization (e.g. "list members" -- Production Hardening Phase 7:
     * fixes a real N+1, since every caller of this method maps each row through a DTO that
     * reads both {@code role} and {@code organization}, both LAZY by default).
     */
    @Query("select m from OrganizationMember m join fetch m.organization join fetch m.role where m.organization.id = :organizationId")
    List<OrganizationMember> findByOrganizationIdWithOrganizationAndRole(@Param("organizationId") UUID organizationId);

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

    /** Same eager-fetch reasoning as {@link #findWithOrganizationAndRoleById(UUID)}, scoped to one user's active memberships (e.g. "list my organizations"). */
    @Query("select m from OrganizationMember m join fetch m.organization join fetch m.role "
            + "where m.userId = :userId and m.status = :status")
    List<OrganizationMember> findByUserIdAndStatusWithOrganizationAndRole(
            @Param("userId") Long userId, @Param("status") MembershipStatus status);

    long countByOrganizationIdAndRole_NameAndStatus(UUID organizationId, String roleName, MembershipStatus status);

    /** Used by {@code PlanLimitService#requireTeamMemberCreationAllowed}. */
    long countByOrganizationIdAndStatus(UUID organizationId, MembershipStatus status);

    /**
     * Row-locks every matching membership ({@code SELECT ... FOR UPDATE}) instead of just
     * counting them. Used exclusively for the "is this the organization's last active owner"
     * check before a removal or role change: without the lock, two concurrent requests (e.g.
     * removing two different owners at once) can both read the same "2 owners left" snapshot
     * and both proceed, leaving zero owners. Locking the matching rows serializes any two
     * concurrent callers checking the same organization's owner set -- the second caller blocks
     * until the first's transaction commits, then re-reads the now-current (reduced) owner set.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from OrganizationMember m where m.organization.id = :organizationId "
            + "and m.role.name = :roleName and m.status = :status")
    List<OrganizationMember> findByOrganizationIdAndRoleNameAndStatusForUpdate(
            @Param("organizationId") UUID organizationId,
            @Param("roleName") String roleName,
            @Param("status") MembershipStatus status);
}
