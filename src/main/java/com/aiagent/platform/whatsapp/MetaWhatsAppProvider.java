package com.aiagent.platform.whatsapp;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The only {@link WhatsAppProvider} implementation in this phase. Never throws -- see the
 * interface Javadoc -- every {@link WhatsAppApiClient} failure is caught here and turned into a
 * safe {@link WhatsAppSendResult#failure(String)}, mirroring {@code HubSpotCrmProvider}'s
 * identical "provider never throws" boundary.
 *
 * <p>Never logs the message body -- see this phase's explicit "never log full sensitive message
 * bodies" requirement -- only length and outcome.
 */
@Component
public class MetaWhatsAppProvider implements WhatsAppProvider {

    private static final Logger log = LoggerFactory.getLogger(MetaWhatsAppProvider.class);

    private final WhatsAppApiClient apiClient;
    private final WhatsAppCredentialStore credentialStore;

    public MetaWhatsAppProvider(WhatsAppApiClient apiClient, WhatsAppCredentialStore credentialStore) {
        this.apiClient = apiClient;
        this.credentialStore = credentialStore;
    }

    @Override
    public WhatsAppSendResult sendTextMessage(OrganizationWhatsAppConnection connection, String toPhone, String text) {
        try {
            String accessToken = credentialStore.decryptAccessToken(connection);
            String providerMessageId = apiClient.sendTextMessage(accessToken, connection.getPhoneNumberId(), toPhone, text);
            log.info(
                    "WhatsApp outbound message sent organizationId={} phoneNumberId={} textLength={}",
                    connection.getOrganizationId(), connection.getPhoneNumberId(), text == null ? 0 : text.length());
            return WhatsAppSendResult.success(providerMessageId);
        } catch (RuntimeException ex) {
            log.warn(
                    "WhatsApp outbound message failed organizationId={} phoneNumberId={}",
                    connection.getOrganizationId(), connection.getPhoneNumberId(), ex);
            return WhatsAppSendResult.failure("Could not deliver the WhatsApp message");
        }
    }

    @Override
    public void markMessageRead(OrganizationWhatsAppConnection connection, String providerMessageId) {
        try {
            String accessToken = credentialStore.decryptAccessToken(connection);
            apiClient.markMessageRead(accessToken, connection.getPhoneNumberId(), providerMessageId);
        } catch (RuntimeException ex) {
            log.warn(
                    "WhatsApp mark-as-read failed organizationId={} phoneNumberId={}",
                    connection.getOrganizationId(), connection.getPhoneNumberId(), ex);
        }
    }
}
