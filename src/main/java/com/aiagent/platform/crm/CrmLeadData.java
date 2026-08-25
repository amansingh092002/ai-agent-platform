package com.aiagent.platform.crm;

/** The provider-neutral fields {@code CrmProvider} implementations map onto their own object model -- deliberately the same small set {@code Lead} already has, so {@code CrmSyncService} never needs to know a provider's own field names. */
public record CrmLeadData(String name, String email, String phone, String company, String requirement) {
}
