package com.aiagent.platform.instagram.dto;

import com.aiagent.platform.instagram.InstagramConnectionStatus;
import com.aiagent.platform.instagram.OrganizationInstagramConnection;
import java.util.UUID;

/** Never carries an access token of any kind -- see {@code OrganizationInstagramConnection}'s Javadoc for why. {@code username}/{@code displayName} are safe, Meta-provided display fields. */
public record InstagramConnectionResponse(
        InstagramConnectionStatus status,
        String username,
        String displayName,
        UUID defaultAgentId) {

    public static InstagramConnectionResponse notConnected() {
        return new InstagramConnectionResponse(InstagramConnectionStatus.NOT_CONNECTED, null, null, null);
    }

    public static InstagramConnectionResponse from(OrganizationInstagramConnection connection) {
        return new InstagramConnectionResponse(
                connection.getStatus(), connection.getUsername(), connection.getDisplayName(), connection.getDefaultAgentId());
    }
}
