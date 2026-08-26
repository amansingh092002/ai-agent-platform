package com.aiagent.platform.customer360;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Section 5's identity-linking rule: only a verified, phone-native match (same phone on
 * {@code WHATSAPP}/{@code VOICE}) ever attaches a new identity to an existing {@link Customer} --
 * never a name/email/company/LLM-guess match, and never across Instagram/Web.
 */
@SpringBootTest
@Transactional
class CustomerIdentityServiceTest {

    @Autowired
    private CustomerIdentityService customerIdentityService;
    @Autowired
    private CustomerChannelIdentityRepository identityRepository;
    @Autowired
    private OrganizationRepository organizationRepository;

    private UUID createOrganization() {
        Organization organization = new Organization();
        organization.setName("Customer Identity Test Org " + UUID.randomUUID());
        organization.setSlug("customer-identity-test-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization).getId();
    }

    @Test
    void resolvingTheSameChannelIdentityTwiceReturnsTheSameRowAndCustomer() {
        UUID orgId = createOrganization();

        CustomerChannelIdentity first = customerIdentityService.resolveOrCreateChannelIdentity(orgId, ConversationChannel.WHATSAPP, "15551234567", true);
        CustomerChannelIdentity second = customerIdentityService.resolveOrCreateChannelIdentity(orgId, ConversationChannel.WHATSAPP, "15551234567", true);

        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(second.getCustomerId()).isEqualTo(first.getCustomerId());
    }

    @Test
    void aVoiceCallerWithTheSamePhoneAsAnExistingVerifiedWhatsAppIdentityResolvesToTheSameCustomer() {
        UUID orgId = createOrganization();
        CustomerChannelIdentity whatsapp = customerIdentityService.resolveOrCreateChannelIdentity(orgId, ConversationChannel.WHATSAPP, "15559998888", true);

        CustomerChannelIdentity voice = customerIdentityService.resolveOrCreateChannelIdentity(orgId, ConversationChannel.VOICE, "15559998888", true);

        assertThat(voice.getCustomerId()).isEqualTo(whatsapp.getCustomerId());
    }

    @Test
    void anUnverifiedInstagramIdentitySharingTheSameDigitsAsAPhoneNumberNeverAutoLinks() {
        UUID orgId = createOrganization();
        CustomerChannelIdentity whatsapp = customerIdentityService.resolveOrCreateChannelIdentity(orgId, ConversationChannel.WHATSAPP, "15557778888", true);

        // Instagram identities are never "verified" in V1 -- even if an IGSID happened to look like
        // the same digits, Instagram must never participate in the phone-based trusted match.
        CustomerChannelIdentity instagram = customerIdentityService.resolveOrCreateChannelIdentity(orgId, ConversationChannel.INSTAGRAM, "15557778888", false);

        assertThat(instagram.getCustomerId()).isNotEqualTo(whatsapp.getCustomerId());
    }

    @Test
    void twoDifferentPhoneNumbersNeverResolveToTheSameCustomer() {
        UUID orgId = createOrganization();
        CustomerChannelIdentity first = customerIdentityService.resolveOrCreateChannelIdentity(orgId, ConversationChannel.WHATSAPP, "15550001111", true);
        CustomerChannelIdentity second = customerIdentityService.resolveOrCreateChannelIdentity(orgId, ConversationChannel.WHATSAPP, "15550002222", true);

        assertThat(second.getCustomerId()).isNotEqualTo(first.getCustomerId());
    }

    @Test
    void identityLinkingIsScopedPerOrganizationNeverAcrossTenants() {
        UUID orgA = createOrganization();
        UUID orgB = createOrganization();
        CustomerChannelIdentity a = customerIdentityService.resolveOrCreateChannelIdentity(orgA, ConversationChannel.WHATSAPP, "15553334444", true);
        CustomerChannelIdentity b = customerIdentityService.resolveOrCreateChannelIdentity(orgB, ConversationChannel.WHATSAPP, "15553334444", true);

        assertThat(b.getCustomerId()).isNotEqualTo(a.getCustomerId());
        assertThat(identityRepository.findByOrganizationIdAndChannelAndExternalIdentity(orgA, ConversationChannel.WHATSAPP, "15553334444")).isPresent();
        assertThat(identityRepository.findByOrganizationIdAndChannelAndExternalIdentity(orgB, ConversationChannel.WHATSAPP, "15553334444")).isPresent();
    }

    @Test
    void attachAdditionalIdentityLinksToTheSpecifiedCustomerWithoutRunningTheAutoLinkSearch() {
        UUID orgId = createOrganization();
        CustomerChannelIdentity instagram = customerIdentityService.resolveOrCreateChannelIdentity(orgId, ConversationChannel.INSTAGRAM, "igsid-1", false);

        customerIdentityService.attachAdditionalIdentity(orgId, instagram.getCustomerId(), ConversationChannel.VOICE, "15556667777", false);

        CustomerChannelIdentity voice = customerIdentityService.findIdentity(orgId, ConversationChannel.VOICE, "15556667777").orElseThrow();
        assertThat(voice.getCustomerId()).isEqualTo(instagram.getCustomerId());
        assertThat(voice.isVerified()).isFalse();
    }

    @Test
    void recordingOptOutMarksTheIdentityAndIsOptedOutReflectsIt() {
        UUID orgId = createOrganization();
        customerIdentityService.resolveOrCreateChannelIdentity(orgId, ConversationChannel.WHATSAPP, "15558889999", true);

        assertThat(customerIdentityService.isOptedOut(orgId, ConversationChannel.WHATSAPP, "15558889999")).isFalse();
        customerIdentityService.recordOptOut(orgId, ConversationChannel.WHATSAPP, "15558889999");
        assertThat(customerIdentityService.isOptedOut(orgId, ConversationChannel.WHATSAPP, "15558889999")).isTrue();
    }
}
