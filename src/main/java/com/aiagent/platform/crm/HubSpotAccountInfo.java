package com.aiagent.platform.crm;

/** The minimal identity of the connected HubSpot account -- only what is needed to show a safe "connected as ___" label. */
public record HubSpotAccountInfo(String hubDomain, String user) {
}
