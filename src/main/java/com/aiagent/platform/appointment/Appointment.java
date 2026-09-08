package com.aiagent.platform.appointment;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

/**
 * An internally-booked appointment slot -- see {@code InternalBookingProvider}. {@code
 * excl_appointments_no_overlap} (a Postgres {@code EXCLUDE USING gist} constraint, see the
 * migration) is the real source of truth preventing two {@code BOOKED} appointments for the same
 * agent from overlapping; the application-level check in {@code AppointmentService} is a fast
 * path, not the sole guard, matching this codebase's established "real DB constraint backs an
 * application-level check" convention (see {@code KnowledgeDocumentService}'s checksum handling).
 *
 * <p>{@link #startTime}/{@link #endTime} are stored as UTC instants; {@link #timezone} is the
 * IANA zone the customer-facing time was originally expressed and confirmed in, kept only for
 * display/confirmation purposes.
 */
@Entity
@Table(name = "appointments")
public class Appointment extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @NotNull
    @Column(name = "agent_id", nullable = false)
    private UUID agentId;

    @NotNull
    @Column(name = "conversation_id", nullable = false)
    private UUID conversationId;

    /** Phase Q1: the Customer 360 anchor this appointment belongs to -- nullable because every appointment booked before this phase has none, and because it may fail to resolve safely (never blocks booking itself, see {@code AppointmentService#bookAppointment}). Derived from {@code Conversation#getCustomerId()}, never guessed from name/phone text. */
    @Column(name = "customer_id")
    private UUID customerId;

    @NotBlank
    @Size(max = 200)
    @Column(name = "customer_name", nullable = false, length = 200)
    private String customerName;

    @Size(max = 255)
    @Column(name = "customer_email", length = 255)
    private String customerEmail;

    @Size(max = 50)
    @Column(name = "customer_phone", length = 50)
    private String customerPhone;

    @NotNull
    @Column(name = "start_time", nullable = false)
    private Instant startTime;

    @NotNull
    @Column(name = "end_time", nullable = false)
    private Instant endTime;

    @NotBlank
    @Size(max = 60)
    @Column(name = "timezone", nullable = false, length = 60)
    private String timezone;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private AppointmentStatus status;

    /** Which {@code BookingProvider} actually fulfilled this booking -- see {@code BookingProviderType}. Never {@code null}; defaults to {@code INTERNAL} at the database level for rows booked before this column existed. */
    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 30)
    private BookingProviderType provider = BookingProviderType.INTERNAL;

    /** The external calendar system's own event id (e.g. a Google Calendar event id) -- {@code null} for an {@link BookingProviderType#INTERNAL} booking. Never an OAuth token or any other secret. */
    @Size(max = 255)
    @Column(name = "external_event_id", length = 255)
    private String externalEventId;

    /** The external calendar id the event was created on -- {@code null} for an {@link BookingProviderType#INTERNAL} booking. */
    @Size(max = 255)
    @Column(name = "external_calendar_id", length = 255)
    private String externalCalendarId;

    /** A safe, provider-normalized status string (e.g. {@code "confirmed"}) -- never the provider's raw response body. {@code null} for an {@link BookingProviderType#INTERNAL} booking. */
    @Size(max = 50)
    @Column(name = "external_booking_status", length = 50)
    private String externalBookingStatus;

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public UUID getAgentId() {
        return agentId;
    }

    public void setAgentId(UUID agentId) {
        this.agentId = agentId;
    }

    public UUID getConversationId() {
        return conversationId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public void setCustomerId(UUID customerId) {
        this.customerId = customerId;
    }

    public void setConversationId(UUID conversationId) {
        this.conversationId = conversationId;
    }

    public String getCustomerName() {
        return customerName;
    }

    public void setCustomerName(String customerName) {
        this.customerName = customerName;
    }

    public String getCustomerEmail() {
        return customerEmail;
    }

    public void setCustomerEmail(String customerEmail) {
        this.customerEmail = customerEmail;
    }

    public String getCustomerPhone() {
        return customerPhone;
    }

    public void setCustomerPhone(String customerPhone) {
        this.customerPhone = customerPhone;
    }

    public Instant getStartTime() {
        return startTime;
    }

    public void setStartTime(Instant startTime) {
        this.startTime = startTime;
    }

    public Instant getEndTime() {
        return endTime;
    }

    public void setEndTime(Instant endTime) {
        this.endTime = endTime;
    }

    public String getTimezone() {
        return timezone;
    }

    public void setTimezone(String timezone) {
        this.timezone = timezone;
    }

    public AppointmentStatus getStatus() {
        return status;
    }

    public void setStatus(AppointmentStatus status) {
        this.status = status;
    }

    public BookingProviderType getProvider() {
        return provider;
    }

    public void setProvider(BookingProviderType provider) {
        this.provider = provider;
    }

    public String getExternalEventId() {
        return externalEventId;
    }

    public void setExternalEventId(String externalEventId) {
        this.externalEventId = externalEventId;
    }

    public String getExternalCalendarId() {
        return externalCalendarId;
    }

    public void setExternalCalendarId(String externalCalendarId) {
        this.externalCalendarId = externalCalendarId;
    }

    public String getExternalBookingStatus() {
        return externalBookingStatus;
    }

    public void setExternalBookingStatus(String externalBookingStatus) {
        this.externalBookingStatus = externalBookingStatus;
    }
}
