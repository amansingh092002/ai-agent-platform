package com.aiagent.platform.llm;

import com.aiagent.platform.llm.dto.QuotaResponse;
import com.aiagent.platform.llm.dto.UpdateQuotaRequest;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Quota is plain configuration in this phase -- no billing/subscription semantics. Reads are
 * available to any active member (same convention as {@code AgentService#listAgents}/{@code
 * OrganizationService#getOrganization}); writes require the existing {@code ORGANIZATION_MANAGE}
 * permission, exactly like {@code OrganizationService#updateOrganization} -- no new permission
 * code or authorization mechanism is introduced. All tenant resolution and permission checks are
 * delegated to {@link OrganizationMembershipService}; this class never touches {@code
 * LlmUsageGuard}'s own quota-check logic (which reads the same {@link OrganizationLlmQuota} row
 * but is not called from here).
 */
@Service
public class QuotaService {

    private static final String PERMISSION_ORGANIZATION_MANAGE = "ORGANIZATION_MANAGE";

    private final OrganizationMembershipService organizationMembershipService;
    private final OrganizationLlmQuotaRepository quotaRepository;

    public QuotaService(
            OrganizationMembershipService organizationMembershipService, OrganizationLlmQuotaRepository quotaRepository) {
        this.organizationMembershipService = organizationMembershipService;
        this.quotaRepository = quotaRepository;
    }

    @Transactional(readOnly = true)
    public QuotaResponse getQuota(UUID organizationId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        return quotaRepository.findByOrganizationId(organizationId)
                .map(this::toResponse)
                .orElseGet(() -> new QuotaResponse(organizationId, false, false, null, null, null));
    }

    /** Upsert semantics: the first PATCH for an organization creates its quota row; later calls replace it in full. */
    @Transactional
    public QuotaResponse updateQuota(UUID organizationId, Long userId, UpdateQuotaRequest request) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_ORGANIZATION_MANAGE);
        organizationMembershipService.requireActiveOrganization(membership.getOrganization());

        OrganizationLlmQuota quota = quotaRepository.findByOrganizationId(organizationId).orElseGet(() -> {
            OrganizationLlmQuota created = new OrganizationLlmQuota();
            created.setOrganizationId(organizationId);
            return created;
        });
        quota.setEnabled(request.enabled());
        quota.setMonthlyTokenLimit(request.monthlyTokenLimit());
        quota.setMonthlyRequestLimit(request.monthlyRequestLimit());
        quota.setDailyRequestLimit(request.dailyRequestLimit());

        return toResponse(quotaRepository.save(quota));
    }

    private QuotaResponse toResponse(OrganizationLlmQuota quota) {
        return new QuotaResponse(
                quota.getOrganizationId(),
                true,
                quota.isEnabled(),
                quota.getMonthlyTokenLimit(),
                quota.getMonthlyRequestLimit(),
                quota.getDailyRequestLimit());
    }
}
