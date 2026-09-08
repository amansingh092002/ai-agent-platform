package com.aiagent.platform.appointment;

import com.aiagent.platform.analytics.OutcomeEventService;
import com.aiagent.platform.analytics.OutcomeSourceType;
import com.aiagent.platform.analytics.OutcomeStatus;
import com.aiagent.platform.analytics.OutcomeType;
import com.aiagent.platform.calendar.CalendarConnectionStatus;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.customer360.CustomerChannelIdentity;
import com.aiagent.platform.customer360.CustomerIdentityService;
import com.aiagent.platform.journey.JourneyTriggerService;
import com.aiagent.platform.journey.JourneyTriggerType;
import com.aiagent.platform.lead.Lead;
import com.aiagent.platform.lead.LeadRepository;
import com.aiagent.platform.memory.MemorySubjectRef;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Provider-agnostic orchestration: {@code CheckAvailabilityTool}/{@code BookAppointmentTool}
 * depend only on this class and {@link BookingProvider} (resolved per-call by {@link
 * BookingProviderResolver}), never on a concrete provider directly (see {@link BookingProvider}'s
 * Javadoc). Owns the business-rule validation that must hold true regardless of which provider
 * eventually performs the booking (past-time rejection, business-hours/working-day enforcement,
 * timezone validation) -- a future/external-calendar provider still goes through these same
 * checks before ever being asked to create an event, so the model can never bypass business hours
 * by virtue of which provider happens to be configured. Actual overlap prevention is
 * provider-specific (see {@link InternalBookingProvider}/{@code GoogleCalendarBookingProvider})
 * and is not duplicated here.
 *
 * <p>The provider is resolved fresh on every call (never cached/pinned across a request), which
 * also naturally satisfies the Human Approval flow's revalidation requirement: {@code
 * ApprovalService.reviseAndExecute} re-invokes this same code path on approval, so a calendar
 * connection that was disconnected (or an availability slot that became stale) while a request
 * sat pending is re-checked for real, not assumed still true from when the approval was created.
 */
@Service
public class AppointmentService {

    private static final Logger log = LoggerFactory.getLogger(AppointmentService.class);
    private static final String PERMISSION_AGENT_MANAGE = "AGENT_MANAGE";

    private final BookingProviderResolver bookingProviderResolver;
    private final AppointmentRepository appointmentRepository;
    private final OrganizationMembershipService organizationMembershipService;
    private final OutcomeEventService outcomeEventService;
    private final ConversationRepository conversationRepository;
    private final LeadRepository leadRepository;
    private final CustomerIdentityService customerIdentityService;
    private final JourneyTriggerService journeyTriggerService;
    private final TransactionTemplate transactionTemplate;

    public AppointmentService(
            BookingProviderResolver bookingProviderResolver,
            AppointmentRepository appointmentRepository,
            OrganizationMembershipService organizationMembershipService,
            OutcomeEventService outcomeEventService,
            ConversationRepository conversationRepository,
            LeadRepository leadRepository,
            CustomerIdentityService customerIdentityService,
            JourneyTriggerService journeyTriggerService,
            PlatformTransactionManager transactionManager) {
        this.bookingProviderResolver = bookingProviderResolver;
        this.appointmentRepository = appointmentRepository;
        this.organizationMembershipService = organizationMembershipService;
        this.outcomeEventService = outcomeEventService;
        this.conversationRepository = conversationRepository;
        this.leadRepository = leadRepository;
        this.customerIdentityService = customerIdentityService;
        this.journeyTriggerService = journeyTriggerService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** Returns an empty list (never an error) for a non-working day, a date with no remaining slots, or a degraded provider -- "no availability" is a normal, expected outcome from the caller's perspective, not a failure. */
    public List<TimeSlot> checkAvailability(UUID organizationId, UUID agentId, LocalDate date, AppointmentConfig config) {
        ZoneId zone = resolveZone(config.timezone());
        LocalDate today = ZonedDateTime.now(zone).toLocalDate();
        if (date.isBefore(today)) {
            return List.of();
        }
        BookingProviderResolution resolution = bookingProviderResolver.resolve(organizationId);
        if (resolution.status() == CalendarConnectionStatus.ERROR) {
            return List.of();
        }
        return resolution.provider().findAvailableSlots(organizationId, agentId, date, config);
    }

    public BookingResult bookAppointment(
            UUID organizationId,
            UUID agentId,
            UUID conversationId,
            String customerName,
            String customerEmail,
            String customerPhone,
            Instant startTime,
            String requestedTimezone,
            AppointmentConfig config) {
        if (customerName == null || customerName.isBlank()) {
            return BookingResult.failure("A booking requires a customer name");
        }
        if (startTime == null) {
            return BookingResult.failure("A booking requires a start time");
        }

        ZoneId zone = resolveZone(requestedTimezone != null && !requestedTimezone.isBlank() ? requestedTimezone : config.timezone());
        if (startTime.isBefore(Instant.now())) {
            return BookingResult.failure("The requested time is in the past");
        }

        ZonedDateTime requested = startTime.atZone(zone);
        if (!config.workingDays().contains(requested.getDayOfWeek())) {
            return BookingResult.failure("The requested day is outside business days");
        }

        Instant endTime = startTime.plusSeconds(config.slotDurationMinutes() * 60L);
        ZonedDateTime requestedEnd = endTime.atZone(zone);
        // Compared as full timestamps (not raw hour-of-day) so a slot crossing midnight is
        // correctly rejected rather than wrapping back into what looks like an early morning hour.
        ZonedDateTime businessStart = requested.toLocalDate().atStartOfDay(zone).plusHours(config.businessStartHour());
        ZonedDateTime businessEnd = requested.toLocalDate().atStartOfDay(zone).plusHours(config.businessEndHour());
        boolean withinHours = !requested.isBefore(businessStart) && !requestedEnd.isAfter(businessEnd);
        if (!withinHours) {
            return BookingResult.failure("The requested time is outside business hours");
        }

        BookingProviderResolution resolution = bookingProviderResolver.resolve(organizationId);
        if (resolution.status() == CalendarConnectionStatus.ERROR) {
            return BookingResult.failure(
                    "Your calendar integration needs attention. Please reconnect Google Calendar and try again.");
        }

        UUID customerId = conversationRepository.findById(conversationId).map(Conversation::getCustomerId).orElse(null);
        BookingRequest request = new BookingRequest(
                organizationId, agentId, conversationId, customerId, customerName, customerEmail, customerPhone, startTime, endTime, zone.getId());
        BookingResult result = resolution.provider().book(request, config);
        if (result.success()) {
            outcomeEventService.record(
                    organizationId, agentId, conversationId, OutcomeType.APPOINTMENT_BOOKED, OutcomeStatus.SUCCESS,
                    OutcomeSourceType.APPOINTMENT, result.appointmentId(), null);
            triggerAppointmentBookedJourneys(organizationId, agentId, conversationId);
        }
        return result;
    }

    /**
     * Phase Q: mirrors {@code LeadService}'s identical "resolve the trusted customer identity,
     * never fail the real domain write" pattern. Reuses an existing {@code Lead} already captured
     * on this conversation (and therefore its already-resolved {@code customerId}) where one
     * exists, so a lead captured earlier in the SAME conversation and this booking resolve to the
     * SAME {@code Customer} rather than two separate ones.
     */
    private void triggerAppointmentBookedJourneys(UUID organizationId, UUID agentId, UUID conversationId) {
        try {
            Conversation conversation = conversationRepository.findById(conversationId).orElse(null);
            if (conversation == null) {
                return;
            }
            ConversationChannel channel = conversation.getChannel();
            Lead existingLead = leadRepository.findTopByOrganizationIdAndConversationIdOrderByCreatedAtDesc(organizationId, conversationId).orElse(null);

            UUID customerId;
            UUID leadId;
            if (existingLead != null && existingLead.getCustomerId() != null) {
                customerId = existingLead.getCustomerId();
                leadId = existingLead.getId();
            } else {
                MemorySubjectRef subject = MemorySubjectRef.fromVisitorId(conversation.getVisitorId());
                boolean verified = channel == ConversationChannel.WHATSAPP || channel == ConversationChannel.VOICE;
                CustomerChannelIdentity identity =
                        customerIdentityService.resolveOrCreateChannelIdentity(organizationId, channel, subject.subjectId(), verified);
                customerId = identity.getCustomerId();
                leadId = existingLead != null ? existingLead.getId() : null;
            }

            journeyTriggerService.onTrustedEvent(organizationId, agentId, JourneyTriggerType.APPOINTMENT_BOOKED, customerId, leadId, channel);
        } catch (RuntimeException ex) {
            log.warn("Failed to trigger journeys for booked appointment conversationId={}", conversationId, ex);
        }
    }

    /**
     * The one place an {@link Appointment#getStatus()} can change after booking -- a staff member
     * confirming what actually happened (completed, or canceled/no-show). Reuses {@code
     * AGENT_MANAGE} rather than introducing a new permission (see {@code LeadService#updateStatus}'s
     * identical reasoning). Only {@link AppointmentStatus#COMPLETED}/{@link
     * AppointmentStatus#CANCELLED} emit an outcome -- moving back to {@code BOOKED} (correcting a
     * mistake) intentionally emits nothing, matching the "no fabricated events" rule.
     */
    public Appointment updateStatus(UUID organizationId, UUID appointmentId, Long userId, AppointmentStatus newStatus) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_AGENT_MANAGE);
        return transactionTemplate.execute(status -> {
            Appointment appointment =
                    appointmentRepository.findByIdAndOrganizationId(appointmentId, organizationId).orElseThrow(AppointmentNotFoundException::new);
            AppointmentStatus previousStatus = appointment.getStatus();
            appointment.setStatus(newStatus);
            Appointment saved = appointmentRepository.save(appointment);
            if (previousStatus != newStatus) {
                if (newStatus == AppointmentStatus.COMPLETED) {
                    outcomeEventService.record(
                            organizationId, saved.getAgentId(), saved.getConversationId(), OutcomeType.APPOINTMENT_COMPLETED, OutcomeStatus.SUCCESS,
                            OutcomeSourceType.APPOINTMENT, saved.getId(), null);
                } else if (newStatus == AppointmentStatus.CANCELLED) {
                    outcomeEventService.record(
                            organizationId, saved.getAgentId(), saved.getConversationId(), OutcomeType.APPOINTMENT_CANCELED, OutcomeStatus.CANCELED,
                            OutcomeSourceType.APPOINTMENT, saved.getId(), null);
                }
            }
            return saved;
        });
    }

    public List<Appointment> listAppointments(UUID organizationId, UUID agentId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        return agentId != null
                ? appointmentRepository.findByOrganizationIdAndAgentIdOrderByCreatedAtDesc(organizationId, agentId)
                : appointmentRepository.findByOrganizationIdOrderByCreatedAtDesc(organizationId);
    }

    private ZoneId resolveZone(String timezone) {
        try {
            return ZoneId.of(timezone);
        } catch (DateTimeException ex) {
            return ZoneId.of("UTC");
        }
    }
}
