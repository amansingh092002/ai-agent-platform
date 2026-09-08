package com.aiagent.platform.customer360;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.appointment.Appointment;
import com.aiagent.platform.appointment.AppointmentConfig;
import com.aiagent.platform.appointment.AppointmentRepository;
import com.aiagent.platform.appointment.AppointmentService;
import com.aiagent.platform.appointment.AppointmentStatus;
import com.aiagent.platform.appointment.BookingResult;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.conversation.ConversationStatus;
import com.aiagent.platform.customer360.dto.CustomerTimelineEntry;
import com.aiagent.platform.customer360.dto.CustomerTimelineResponse;
import com.aiagent.platform.journey.CustomerJourney;
import com.aiagent.platform.journey.CustomerJourneyRepository;
import com.aiagent.platform.journey.CustomerJourneyStage;
import com.aiagent.platform.journey.JourneyExecution;
import com.aiagent.platform.journey.JourneyExecutionRepository;
import com.aiagent.platform.journey.JourneyExecutionStatus;
import com.aiagent.platform.journey.JourneyTriggerType;
import com.aiagent.platform.lead.Lead;
import com.aiagent.platform.lead.LeadRepository;
import com.aiagent.platform.lead.LeadStatus;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.MembershipStatus;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMemberRepository;
import com.aiagent.platform.organization.OrganizationNotFoundException;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import com.aiagent.platform.rbac.RoleRepository;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Section 15's unified Customer 360 timeline: merges Conversation/Lead/Appointment/
 * JourneyExecution activity for one customer, proves {@code Conversation}/{@code Appointment}
 * are correctly linked to their {@code Customer} at creation/booking time (never guessed --
 * section 13/14/48), and proves the timeline is tenant-isolated against a forged/cross-org
 * {@code customerId} (section 48's threat list).
 */
@SpringBootTest
@Transactional
class Customer360TimelineTest {

    @Autowired
    private Customer360Service customer360Service;
    @Autowired
    private CustomerRepository customerRepository;
    @Autowired
    private ConversationRepository conversationRepository;
    @Autowired
    private LeadRepository leadRepository;
    @Autowired
    private AppointmentRepository appointmentRepository;
    @Autowired
    private AppointmentService appointmentService;
    @Autowired
    private CustomerJourneyRepository journeyRepository;
    @Autowired
    private JourneyExecutionRepository executionRepository;
    @Autowired
    private OrganizationRepository organizationRepository;
    @Autowired
    private AgentRepository agentRepository;
    @Autowired
    private OrganizationMemberRepository memberRepository;
    @Autowired
    private RoleRepository roleRepository;

    private static long nextUserId = 970_000_000L;

    private UUID createOrganization() {
        Organization organization = new Organization();
        organization.setName("Customer Timeline Test Org " + UUID.randomUUID());
        organization.setSlug("customer-timeline-test-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization).getId();
    }

    private UUID createAgent(UUID organizationId) {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Customer Timeline Test Agent " + UUID.randomUUID());
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        return agentRepository.saveAndFlush(agent).getId();
    }

    private Long addOwner(UUID organizationId) {
        long userId = nextUserId++;
        OrganizationMember member = new OrganizationMember();
        member.setOrganization(organizationRepository.getReferenceById(organizationId));
        member.setUserId(userId);
        member.setRole(roleRepository.findByOrganizationIdIsNullAndName("OWNER").orElseThrow());
        member.setStatus(MembershipStatus.ACTIVE);
        memberRepository.saveAndFlush(member);
        return userId;
    }

    private UUID createCustomer(UUID organizationId) {
        Customer customer = new Customer();
        customer.setOrganizationId(organizationId);
        return customerRepository.saveAndFlush(customer).getId();
    }

    private Conversation createConversation(UUID organizationId, UUID agentId, UUID customerId) {
        Conversation conversation = new Conversation();
        conversation.setOrganizationId(organizationId);
        conversation.setAgentId(agentId);
        conversation.setVisitorId(UUID.randomUUID().toString());
        conversation.setStatus(ConversationStatus.ACTIVE);
        conversation.setChannel(ConversationChannel.WHATSAPP);
        conversation.setCustomerId(customerId);
        return conversationRepository.saveAndFlush(conversation);
    }

    private void createLead(UUID organizationId, UUID agentId, UUID conversationId, UUID customerId) {
        Lead lead = new Lead();
        lead.setOrganizationId(organizationId);
        lead.setAgentId(agentId);
        lead.setConversationId(conversationId);
        lead.setName("Timeline Test Lead");
        lead.setStatus(LeadStatus.NEW);
        lead.setCustomerId(customerId);
        leadRepository.saveAndFlush(lead);
    }

    private void createAppointment(UUID organizationId, UUID agentId, UUID conversationId, UUID customerId) {
        Appointment appointment = new Appointment();
        appointment.setOrganizationId(organizationId);
        appointment.setAgentId(agentId);
        appointment.setConversationId(conversationId);
        appointment.setCustomerId(customerId);
        appointment.setCustomerName("Timeline Test Customer");
        appointment.setStartTime(Instant.now().plusSeconds(3600));
        appointment.setEndTime(Instant.now().plusSeconds(5400));
        appointment.setTimezone("UTC");
        appointment.setStatus(AppointmentStatus.BOOKED);
        appointmentRepository.saveAndFlush(appointment);
    }

    private void createJourneyExecution(UUID organizationId, UUID agentId, UUID customerId) {
        CustomerJourney journey = new CustomerJourney();
        journey.setOrganizationId(organizationId);
        journey.setName("Timeline Test Journey " + UUID.randomUUID());
        journey.setTriggerType(JourneyTriggerType.LEAD_CREATED);
        journey.setDefaultAgentId(agentId);
        UUID journeyId = journeyRepository.saveAndFlush(journey).getId();

        JourneyExecution execution = new JourneyExecution();
        execution.setOrganizationId(organizationId);
        execution.setJourneyId(journeyId);
        execution.setJourneyVersion(0L);
        execution.setStepsSnapshot("[]");
        execution.setCustomerId(customerId);
        execution.setAgentId(agentId);
        execution.setSourceChannel(ConversationChannel.WHATSAPP);
        execution.setPrimaryChannel(ConversationChannel.WHATSAPP);
        execution.setStage(CustomerJourneyStage.NEW);
        execution.setCurrentStepOrder(0);
        execution.setStatus(JourneyExecutionStatus.COMPLETED);
        execution.setStartedAt(LocalDateTime.now());
        execution.setExpiresAt(LocalDateTime.now().plusDays(30));
        executionRepository.saveAndFlush(execution);
    }

    @Test
    void theTimelineMergesEveryActivityTypeForOneCustomer() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        Long ownerId = addOwner(orgId);
        UUID customerId = createCustomer(orgId);
        Conversation conversation = createConversation(orgId, agentId, customerId);
        createLead(orgId, agentId, conversation.getId(), customerId);
        createAppointment(orgId, agentId, conversation.getId(), customerId);
        createJourneyExecution(orgId, agentId, customerId);

        CustomerTimelineResponse timeline = customer360Service.getTimeline(orgId, ownerId, customerId, 0, 10);

        assertThat(timeline.totalElements()).isEqualTo(4);
        assertThat(timeline.entries()).extracting(CustomerTimelineEntry::type)
                .containsExactlyInAnyOrder(
                        CustomerActivityType.CONVERSATION, CustomerActivityType.LEAD, CustomerActivityType.APPOINTMENT, CustomerActivityType.JOURNEY_EXECUTION);
    }

    @Test
    void theTimelineIsPaginatedAndOrderedNewestFirst() throws InterruptedException {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        Long ownerId = addOwner(orgId);
        UUID customerId = createCustomer(orgId);
        Conversation conversation = createConversation(orgId, agentId, customerId);

        createLead(orgId, agentId, conversation.getId(), customerId);
        Thread.sleep(10);
        createAppointment(orgId, agentId, conversation.getId(), customerId);
        Thread.sleep(10);
        createJourneyExecution(orgId, agentId, customerId);

        // 4 entries total: the conversation itself + the 3 above.
        CustomerTimelineResponse firstPage = customer360Service.getTimeline(orgId, ownerId, customerId, 0, 2);
        assertThat(firstPage.entries()).hasSize(2);
        assertThat(firstPage.totalElements()).isEqualTo(4);
        assertThat(firstPage.hasMore()).isTrue();
        // Newest first: the journey execution (created last) must lead.
        assertThat(firstPage.entries().get(0).type()).isEqualTo(CustomerActivityType.JOURNEY_EXECUTION);

        CustomerTimelineResponse secondPage = customer360Service.getTimeline(orgId, ownerId, customerId, 1, 2);
        assertThat(secondPage.entries()).hasSize(2);
        assertThat(secondPage.hasMore()).isFalse();
    }

    @Test
    void aCrossTenantCustomerIdIsRejectedAsNotFoundRatherThanLeakingAnotherOrganizationsData() {
        UUID orgAId = createOrganization();
        UUID customerInOrgA = createCustomer(orgAId);

        UUID orgBId = createOrganization();
        Long orgBOwnerId = addOwner(orgBId);

        assertThatThrownBy(() -> customer360Service.getTimeline(orgBId, orgBOwnerId, customerInOrgA, 0, 10))
                .isInstanceOf(CustomerNotFoundException.class);
    }

    @Test
    void aCallerWithNoMembershipInTheOrganizationCannotViewTheTimeline() {
        UUID orgId = createOrganization();
        UUID customerId = createCustomer(orgId);
        long strangerId = nextUserId++;

        // No active membership resolves to "not found" (never confirms the org/customer exists to a non-member) --
        // matches OrganizationMembershipService#getActiveMembership's documented behavior, not OrganizationAccessDeniedException
        // (which is reserved for an active member who lacks a specific permission).
        assertThatThrownBy(() -> customer360Service.getTimeline(orgId, strangerId, customerId, 0, 10))
                .isInstanceOf(OrganizationNotFoundException.class);
    }

    @Test
    void bookingAnAppointmentOnAConversationWithAResolvedCustomerDerivesTheSameCustomerIdNeverGuessingIt() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID customerId = createCustomer(orgId);
        Conversation conversation = createConversation(orgId, agentId, customerId);
        LocalDate date = nextWorkingDay();
        AppointmentConfig config = AppointmentConfig.defaults();

        BookingResult result = appointmentService.bookAppointment(
                orgId, agentId, conversation.getId(), "Jane Doe", "jane@example.com", null, at(date, 10), "UTC", config);

        assertThat(result.success()).isTrue();
        Appointment saved = appointmentRepository.findById(result.appointmentId()).orElseThrow();
        assertThat(saved.getCustomerId()).isEqualTo(customerId);
    }

    @Test
    void bookingAnAppointmentOnAConversationWithNoResolvedCustomerLeavesCustomerIdNullRatherThanGuessing() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        // A random, never-persisted conversationId -- mirrors every pre-existing AppointmentServiceTest call.
        LocalDate date = nextWorkingDay();
        AppointmentConfig config = AppointmentConfig.defaults();

        BookingResult result = appointmentService.bookAppointment(
                orgId, agentId, UUID.randomUUID(), "Jane Doe", "jane@example.com", null, at(date, 11), "UTC", config);

        assertThat(result.success()).isTrue();
        Appointment saved = appointmentRepository.findById(result.appointmentId()).orElseThrow();
        assertThat(saved.getCustomerId()).isNull();
    }

    private LocalDate nextWorkingDay() {
        LocalDate date = ZonedDateTime.now(ZoneId.of("UTC")).toLocalDate().plusDays(1);
        while (!AppointmentConfig.defaults().workingDays().contains(date.getDayOfWeek())) {
            date = date.plusDays(1);
        }
        return date;
    }

    private Instant at(LocalDate date, int hour) {
        return ZonedDateTime.of(date, LocalTime.of(hour, 0), ZoneId.of("UTC")).toInstant();
    }
}
