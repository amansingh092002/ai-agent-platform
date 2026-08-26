package com.aiagent.platform.customer360;

import com.aiagent.platform.customer360.dto.CustomerChannelIdentityResponse;
import com.aiagent.platform.customer360.dto.CustomerProfileResponse;
import com.aiagent.platform.customer360.dto.LeadSummaryResponse;
import com.aiagent.platform.journey.JourneyExecutionRepository;
import com.aiagent.platform.journey.dto.JourneyExecutionResponse;
import com.aiagent.platform.lead.LeadRepository;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** The read-side RBAC facade for the Customer 360 page (section 47) -- reuses {@code JOURNEY_VIEW} rather than a separate {@code CUSTOMER_VIEW} permission (section 48's "reuse existing permissions" guidance). */
@Service
public class Customer360Service {

    private static final String PERMISSION_JOURNEY_VIEW = "JOURNEY_VIEW";

    private final CustomerRepository customerRepository;
    private final CustomerChannelIdentityRepository identityRepository;
    private final LeadRepository leadRepository;
    private final JourneyExecutionRepository executionRepository;
    private final OrganizationMembershipService organizationMembershipService;

    public Customer360Service(
            CustomerRepository customerRepository,
            CustomerChannelIdentityRepository identityRepository,
            LeadRepository leadRepository,
            JourneyExecutionRepository executionRepository,
            OrganizationMembershipService organizationMembershipService) {
        this.customerRepository = customerRepository;
        this.identityRepository = identityRepository;
        this.leadRepository = leadRepository;
        this.executionRepository = executionRepository;
        this.organizationMembershipService = organizationMembershipService;
    }

    public List<Customer> list(UUID organizationId, Long callerId) {
        requireView(organizationId, callerId);
        return customerRepository.findByOrganizationIdOrderByCreatedAtDesc(organizationId);
    }

    public CustomerProfileResponse getProfile(UUID organizationId, Long callerId, UUID customerId) {
        requireView(organizationId, callerId);
        Customer customer = customerRepository.findByIdAndOrganizationId(customerId, organizationId).orElseThrow(CustomerNotFoundException::new);
        List<CustomerChannelIdentityResponse> channels = identityRepository.findByOrganizationIdAndCustomerId(organizationId, customerId).stream()
                .map(CustomerChannelIdentityResponse::from).toList();
        List<LeadSummaryResponse> leads = leadRepository.findByOrganizationIdAndCustomerIdOrderByCreatedAtDesc(organizationId, customerId).stream()
                .map(LeadSummaryResponse::from).toList();
        List<JourneyExecutionResponse> executions = executionRepository.findByOrganizationIdAndCustomerIdOrderByCreatedAtDesc(organizationId, customerId).stream()
                .map(JourneyExecutionResponse::from).toList();
        return CustomerProfileResponse.of(customer, channels, leads, executions);
    }

    private void requireView(UUID organizationId, Long callerId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, callerId);
        organizationMembershipService.requirePermission(membership, PERMISSION_JOURNEY_VIEW);
    }
}
