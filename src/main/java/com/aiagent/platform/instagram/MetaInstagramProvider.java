package com.aiagent.platform.instagram;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The only {@link InstagramProvider} implementation in this phase. Never throws -- see the
 * interface Javadoc -- every {@link InstagramApiClient} failure is caught here and turned into a
 * safe {@link InstagramSendResult#failure(String)}, mirroring {@code MetaWhatsAppProvider}'s
 * identical "provider never throws" boundary.
 *
 * <p>Never logs the message body -- only length and outcome.
 */
@Component
public class MetaInstagramProvider implements InstagramProvider {

    private static final Logger log = LoggerFactory.getLogger(MetaInstagramProvider.class);

    private final InstagramApiClient apiClient;
    private final InstagramCredentialStore credentialStore;

    public MetaInstagramProvider(InstagramApiClient apiClient, InstagramCredentialStore credentialStore) {
        this.apiClient = apiClient;
        this.credentialStore = credentialStore;
    }

    @Override
    public InstagramSendResult sendTextMessage(OrganizationInstagramConnection connection, String recipientId, String text) {
        try {
            String accessToken = credentialStore.decryptAccessToken(connection);
            String providerMessageId = apiClient.sendTextMessage(accessToken, connection.getInstagramBusinessAccountId(), recipientId, text);
            log.info(
                    "Instagram outbound message sent organizationId={} instagramBusinessAccountId={} textLength={}",
                    connection.getOrganizationId(), connection.getInstagramBusinessAccountId(), text == null ? 0 : text.length());
            return InstagramSendResult.success(providerMessageId);
        } catch (RuntimeException ex) {
            log.warn(
                    "Instagram outbound message failed organizationId={} instagramBusinessAccountId={}",
                    connection.getOrganizationId(), connection.getInstagramBusinessAccountId(), ex);
            return InstagramSendResult.failure("Could not deliver the Instagram message");
        }
    }
}
