package com.aiagent.platform.whatsapp.dto;

import com.aiagent.platform.whatsapp.OrganizationWhatsAppConnection;
import com.aiagent.platform.whatsapp.WhatsAppConnectionStatus;
import java.util.UUID;

/** Never carries an access token of any kind -- see {@code OrganizationWhatsAppConnection}'s Javadoc for why. {@code displayPhoneNumber}/{@code externalBusinessName} are safe, Meta-provided display fields. */
public record WhatsAppConnectionResponse(
        WhatsAppConnectionStatus status,
        String provider,
        String displayPhoneNumber,
        String externalBusinessName,
        UUID defaultAgentId) {

    public static WhatsAppConnectionResponse notConnected() {
        return new WhatsAppConnectionResponse(WhatsAppConnectionStatus.NOT_CONNECTED, null, null, null, null);
    }

    public static WhatsAppConnectionResponse from(OrganizationWhatsAppConnection connection) {
        return new WhatsAppConnectionResponse(
                connection.getStatus(),
                connection.getProvider().name(),
                connection.getDisplayPhoneNumber(),
                connection.getExternalBusinessName(),
                connection.getDefaultAgentId());
    }
}
