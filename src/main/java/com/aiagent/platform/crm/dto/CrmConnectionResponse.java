package com.aiagent.platform.crm.dto;

import com.aiagent.platform.crm.CrmConnectionStatus;
import com.aiagent.platform.crm.OrganizationCrmConnection;

/** Never carries a token of any kind -- see {@code OrganizationCrmConnection}'s Javadoc for why. {@code externalAccountId} is the connected HubSpot account's hub domain, safe to display as "Connected as ___". */
public record CrmConnectionResponse(CrmConnectionStatus status, String provider, String externalAccountId) {

    public static CrmConnectionResponse notConnected() {
        return new CrmConnectionResponse(CrmConnectionStatus.NOT_CONNECTED, null, null);
    }

    public static CrmConnectionResponse from(OrganizationCrmConnection connection) {
        return new CrmConnectionResponse(connection.getStatus(), connection.getProvider().name(), connection.getExternalAccountId());
    }
}
