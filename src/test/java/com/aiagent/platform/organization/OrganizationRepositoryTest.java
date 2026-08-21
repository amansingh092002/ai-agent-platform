package com.aiagent.platform.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.validation.ConstraintViolationException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class OrganizationRepositoryTest {

    @Autowired
    private OrganizationRepository organizationRepository;

    private Organization newOrganization(String slug) {
        Organization organization = new Organization();
        organization.setName("Acme Inc");
        organization.setSlug(slug);
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organization;
    }

    @Test
    void persistsOrganizationWithGeneratedIdAndAuditTimestamps() {
        Organization saved = organizationRepository.saveAndFlush(newOrganization("acme-" + UUID.randomUUID()));

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();
    }

    @Test
    void rejectsDuplicateSlug() {
        String slug = "dup-" + UUID.randomUUID();
        organizationRepository.saveAndFlush(newOrganization(slug));

        assertThatThrownBy(() -> organizationRepository.saveAndFlush(newOrganization(slug)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void findsOrganizationBySlug() {
        String slug = "findable-" + UUID.randomUUID();
        Organization saved = organizationRepository.saveAndFlush(newOrganization(slug));

        assertThat(organizationRepository.findBySlug(slug))
                .isPresent()
                .get()
                .extracting(Organization::getId)
                .isEqualTo(saved.getId());
    }

    @Test
    void existsBySlugReturnsTrueForExistingSlugAndFalseForUnknownSlug() {
        String slug = "exists-" + UUID.randomUUID();
        assertThat(organizationRepository.existsBySlug(slug)).isFalse();

        organizationRepository.saveAndFlush(newOrganization(slug));

        assertThat(organizationRepository.existsBySlug(slug)).isTrue();
        assertThat(organizationRepository.existsBySlug("no-such-slug-" + UUID.randomUUID())).isFalse();
    }

    @Test
    void rejectsBlankName() {
        Organization organization = newOrganization("blank-name-" + UUID.randomUUID());
        organization.setName("");

        assertThatThrownBy(() -> organizationRepository.saveAndFlush(organization))
                .isInstanceOf(ConstraintViolationException.class);
    }

    @Test
    void rejectsBlankSlug() {
        Organization organization = newOrganization("");

        assertThatThrownBy(() -> organizationRepository.saveAndFlush(organization))
                .isInstanceOf(ConstraintViolationException.class);
    }

    @Test
    void rejectsNameExceeding150Characters() {
        Organization organization = newOrganization("oversized-" + UUID.randomUUID());
        organization.setName("x".repeat(151));

        assertThatThrownBy(() -> organizationRepository.saveAndFlush(organization))
                .isInstanceOf(ConstraintViolationException.class);
    }
}
