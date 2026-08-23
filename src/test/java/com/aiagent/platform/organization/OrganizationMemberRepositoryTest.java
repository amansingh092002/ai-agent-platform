package com.aiagent.platform.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiagent.platform.rbac.Role;
import com.aiagent.platform.rbac.RoleRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import java.util.UUID;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class OrganizationMemberRepositoryTest {

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private OrganizationMemberRepository organizationMemberRepository;

    @Autowired
    private RoleRepository roleRepository;

    @PersistenceContext
    private EntityManager entityManager;

    private Organization persistOrganization() {
        Organization organization = new Organization();
        organization.setName("Test Org");
        organization.setSlug("org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization);
    }

    private Role systemRole(String name) {
        return roleRepository.findByOrganizationIdIsNullAndName(name)
                .orElseThrow(() -> new IllegalStateException("Expected seeded system role: " + name));
    }

    private OrganizationMember newMember(Organization organization, Role role, long userId) {
        OrganizationMember member = new OrganizationMember();
        member.setOrganization(organization);
        member.setRole(role);
        member.setUserId(userId);
        member.setStatus(MembershipStatus.ACTIVE);
        return member;
    }

    @Test
    void persistsMembershipReferencingExternalAuthUserId() {
        Organization organization = persistOrganization();
        Role role = systemRole("MEMBER");

        OrganizationMember saved =
                organizationMemberRepository.saveAndFlush(newMember(organization, role, 1001L));

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getUserId()).isEqualTo(1001L);
        assertThat(saved.getCreatedAt()).isNotNull();
    }

    @Test
    void enforcesUniqueOrganizationAndUserCombination() {
        Organization organization = persistOrganization();
        Role role = systemRole("MEMBER");
        organizationMemberRepository.saveAndFlush(newMember(organization, role, 2002L));

        assertThatThrownBy(() ->
                        organizationMemberRepository.saveAndFlush(newMember(organization, role, 2002L)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void sameUserIdCanBelongToDifferentOrganizations() {
        Organization first = persistOrganization();
        Organization second = persistOrganization();
        Role role = systemRole("MEMBER");

        organizationMemberRepository.saveAndFlush(newMember(first, role, 3003L));
        OrganizationMember secondMembership =
                organizationMemberRepository.saveAndFlush(newMember(second, role, 3003L));

        assertThat(secondMembership.getId()).isNotNull();
    }

    @Test
    void findByOrganizationIdReturnsOnlyThatOrganizationsMembers() {
        Organization organizationA = persistOrganization();
        Organization organizationB = persistOrganization();
        Role role = systemRole("MEMBER");

        OrganizationMember memberInA =
                organizationMemberRepository.saveAndFlush(newMember(organizationA, role, 6001L));
        organizationMemberRepository.saveAndFlush(newMember(organizationB, role, 6002L));

        List<OrganizationMember> membersOfA = organizationMemberRepository.findByOrganizationId(organizationA.getId());

        assertThat(membersOfA)
                .extracting(OrganizationMember::getId)
                .containsExactly(memberInA.getId());
    }

    @Test
    void findByUserIdReturnsMembershipsAcrossOrganizations() {
        Organization organizationA = persistOrganization();
        Organization organizationB = persistOrganization();
        Role role = systemRole("MEMBER");
        long userId = 7001L;

        organizationMemberRepository.saveAndFlush(newMember(organizationA, role, userId));
        organizationMemberRepository.saveAndFlush(newMember(organizationB, role, userId));

        List<OrganizationMember> memberships = organizationMemberRepository.findByUserId(userId);

        assertThat(memberships)
                .hasSize(2)
                .extracting(m -> m.getOrganization().getId())
                .containsExactlyInAnyOrder(organizationA.getId(), organizationB.getId());
    }

    @Test
    void findByOrganizationIdAndUserIdReturnsExactMatchAndEmptyOtherwise() {
        Organization organization = persistOrganization();
        Role role = systemRole("MEMBER");
        OrganizationMember saved = organizationMemberRepository.saveAndFlush(newMember(organization, role, 8001L));

        assertThat(organizationMemberRepository.findByOrganizationIdAndUserId(organization.getId(), 8001L))
                .isPresent()
                .get()
                .extracting(OrganizationMember::getId)
                .isEqualTo(saved.getId());

        assertThat(organizationMemberRepository.findByOrganizationIdAndUserId(organization.getId(), 999_999L))
                .isEmpty();
    }

    @Test
    void existsByOrganizationIdAndUserIdReflectsMembership() {
        Organization organization = persistOrganization();
        Role role = systemRole("MEMBER");

        assertThat(organizationMemberRepository.existsByOrganizationIdAndUserId(organization.getId(), 9101L))
                .isFalse();

        organizationMemberRepository.saveAndFlush(newMember(organization, role, 9101L));

        assertThat(organizationMemberRepository.existsByOrganizationIdAndUserId(organization.getId(), 9101L))
                .isTrue();
    }

    @Test
    void findWithOrganizationAndRoleByIdEagerlyInitializesAssociations() {
        Organization organization = persistOrganization();
        Role role = systemRole("ADMIN");
        OrganizationMember saved = organizationMemberRepository.saveAndFlush(newMember(organization, role, 8801L));
        UUID savedId = saved.getId();
        entityManager.clear();

        OrganizationMember loaded = organizationMemberRepository.findWithOrganizationAndRoleById(savedId).orElseThrow();

        assertThat(Hibernate.isInitialized(loaded.getOrganization())).isTrue();
        assertThat(Hibernate.isInitialized(loaded.getRole())).isTrue();
        assertThat(loaded.getOrganization().getId()).isEqualTo(organization.getId());
        assertThat(loaded.getRole().getName()).isEqualTo("ADMIN");
    }

    @Test
    void findByOrganizationIdWithOrganizationAndRoleEagerlyInitializesAssociationsForEveryMember() {
        Organization organization = persistOrganization();
        Role adminRole = systemRole("ADMIN");
        Role viewerRole = systemRole("VIEWER");
        organizationMemberRepository.saveAndFlush(newMember(organization, adminRole, 8901L));
        organizationMemberRepository.saveAndFlush(newMember(organization, viewerRole, 8902L));
        entityManager.clear();

        List<OrganizationMember> members =
                organizationMemberRepository.findByOrganizationIdWithOrganizationAndRole(organization.getId());

        assertThat(members).hasSize(2);
        for (OrganizationMember member : members) {
            assertThat(Hibernate.isInitialized(member.getOrganization())).isTrue();
            assertThat(Hibernate.isInitialized(member.getRole())).isTrue();
        }
    }

    @Test
    void plainFindByIdLeavesOrganizationAndRoleLazy() {
        Organization organization = persistOrganization();
        Role role = systemRole("ADMIN");
        OrganizationMember saved = organizationMemberRepository.saveAndFlush(newMember(organization, role, 8802L));
        UUID savedId = saved.getId();
        entityManager.clear();

        OrganizationMember loaded = organizationMemberRepository.findById(savedId).orElseThrow();

        assertThat(Hibernate.isInitialized(loaded.getOrganization())).isFalse();
        assertThat(Hibernate.isInitialized(loaded.getRole())).isFalse();
    }

    @Test
    void rejectsNullOrganization() {
        Role role = systemRole("MEMBER");
        OrganizationMember member = new OrganizationMember();
        member.setRole(role);
        member.setUserId(1L);
        member.setStatus(MembershipStatus.ACTIVE);

        assertThatThrownBy(() -> organizationMemberRepository.saveAndFlush(member))
                .isInstanceOf(ConstraintViolationException.class);
    }

    @Test
    void rejectsNullRole() {
        Organization organization = persistOrganization();
        OrganizationMember member = new OrganizationMember();
        member.setOrganization(organization);
        member.setUserId(1L);
        member.setStatus(MembershipStatus.ACTIVE);

        assertThatThrownBy(() -> organizationMemberRepository.saveAndFlush(member))
                .isInstanceOf(ConstraintViolationException.class);
    }

    @Test
    void rejectsNullStatus() {
        Organization organization = persistOrganization();
        Role role = systemRole("MEMBER");
        OrganizationMember member = new OrganizationMember();
        member.setOrganization(organization);
        member.setRole(role);
        member.setUserId(1L);

        assertThatThrownBy(() -> organizationMemberRepository.saveAndFlush(member))
                .isInstanceOf(ConstraintViolationException.class);
    }
}
