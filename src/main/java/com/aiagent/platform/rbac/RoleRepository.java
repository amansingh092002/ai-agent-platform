package com.aiagent.platform.rbac;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RoleRepository extends JpaRepository<Role, UUID> {

    List<Role> findByOrganizationIdIsNull();

    List<Role> findByOrganizationId(UUID organizationId);

    Optional<Role> findByOrganizationIdIsNullAndName(String name);

    Optional<Role> findByOrganizationIdAndName(UUID organizationId, String name);

    /**
     * Eagerly fetches the {@code permissions} collection in a single query. {@code left join
     * fetch} (not inner) so a role with zero permissions is still returned rather than
     * silently excluded; {@code distinct} is required because a plain join against a
     * {@code @ManyToMany} collection returns one row per permission, which would otherwise
     * break {@code Optional}/single-result semantics. Use only where a caller genuinely
     * needs a role's permissions outside of lazy on-demand access; plain {@code findById}
     * remains LAZY for every other caller.
     */
    @Query("select distinct r from Role r left join fetch r.permissions where r.id = :id")
    Optional<Role> findWithPermissionsById(@Param("id") UUID id);
}
