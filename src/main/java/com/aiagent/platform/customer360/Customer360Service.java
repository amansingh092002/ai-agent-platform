package com.aiagent.platform.customer360;

import com.aiagent.platform.appointment.AppointmentRepository;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.customer360.dto.CustomerChannelIdentityResponse;
import com.aiagent.platform.customer360.dto.CustomerProfileResponse;
import com.aiagent.platform.customer360.dto.CustomerTimelineEntry;
import com.aiagent.platform.customer360.dto.CustomerTimelineResponse;
import com.aiagent.platform.customer360.dto.LeadSummaryResponse;
import com.aiagent.platform.journey.JourneyExecutionRepository;
import com.aiagent.platform.journey.dto.JourneyExecutionResponse;
import com.aiagent.platform.lead.LeadRepository;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.ArrayList;
import java.util.Comparator;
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
    private final ConversationRepository conversationRepository;
    private final AppointmentRepository appointmentRepository;
    private final OrganizationMembershipService organizationMembershipService;

    public Customer360Service(
            CustomerRepository customerRepository,
            CustomerChannelIdentityRepository identityRepository,
            LeadRepository leadRepository,
            JourneyExecutionRepository executionRepository,
            ConversationRepository conversationRepository,
            AppointmentRepository appointmentRepository,
            OrganizationMembershipService organizationMembershipService) {
        this.customerRepository = customerRepository;
        this.identityRepository = identityRepository;
        this.leadRepository = leadRepository;
        this.executionRepository = executionRepository;
        this.conversationRepository = conversationRepository;
        this.appointmentRepository = appointmentRepository;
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

    /**
     * Section 15's unified activity timeline: each source table is a single, bounded, indexed
     * query (scoped to this one customer, never unbounded) -- NOT a raw SQL {@code UNION ALL},
     * since {@code OutcomeEvent} has no direct {@code customerId} column (only a polymorphic join
     * through {@code Lead}/{@code Appointment} depending on {@code sourceType}, deferred -- see
     * {@link CustomerActivityType}'s Javadoc). Results are merged, sorted {@code occurredAt} DESC
     * (stable, since every per-source query is itself already ordered), then paginated in
     * application code.
     */
    public CustomerTimelineResponse getTimeline(UUID organizationId, Long callerId, UUID customerId, int page, int size) {
        requireView(organizationId, callerId);
        customerRepository.findByIdAndOrganizationId(customerId, organizationId).orElseThrow(CustomerNotFoundException::new);

        List<CustomerTimelineEntry> entries = new ArrayList<>();
        conversationRepository.findByOrganizationIdAndCustomerIdOrderByCreatedAtDesc(organizationId, customerId)
                .forEach(c -> entries.add(CustomerTimelineEntry.fromConversation(c)));
        leadRepository.findByOrganizationIdAndCustomerIdOrderByCreatedAtDesc(organizationId, customerId)
                .forEach(l -> entries.add(CustomerTimelineEntry.fromLead(l)));
        appointmentRepository.findByOrganizationIdAndCustomerIdOrderByCreatedAtDesc(organizationId, customerId)
                .forEach(a -> entries.add(CustomerTimelineEntry.fromAppointment(a)));
        executionRepository.findByOrganizationIdAndCustomerIdOrderByCreatedAtDesc(organizationId, customerId)
                .forEach(e -> entries.add(CustomerTimelineEntry.fromJourneyExecution(e)));

        entries.sort(Comparator.comparing(CustomerTimelineEntry::occurredAt).reversed().thenComparing(entry -> entry.id().toString()));

        int totalElements = entries.size();
        int safePage = Math.max(page, 0);
        int safeSize = Math.max(size, 1);
        int from = Math.min(safePage * safeSize, totalElements);
        int to = Math.min(from + safeSize, totalElements);
        List<CustomerTimelineEntry> pageEntries = entries.subList(from, to);
        return new CustomerTimelineResponse(pageEntries, safePage, safeSize, totalElements, to < totalElements);
    }

    private void requireView(UUID organizationId, Long callerId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, callerId);
        organizationMembershipService.requirePermission(membership, PERMISSION_JOURNEY_VIEW);
    }
}
