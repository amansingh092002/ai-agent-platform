package com.aiagent.platform.appointment;

import com.aiagent.platform.appointment.dto.AppointmentResponse;
import com.aiagent.platform.appointment.dto.UpdateAppointmentStatusRequest;
import com.aiagent.platform.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Dashboard-facing appointment listing + status confirmation (Phase O) -- appointments were
 * previously only ever created via {@code BookAppointmentTool}/{@code CheckAvailabilityTool}
 * with zero dashboard visibility. {@code agentId} is an optional filter, matching {@code
 * LeadController}'s identical convention. {@link #updateStatus} is the minimum write needed for
 * {@link AppointmentStatus#COMPLETED}/{@link AppointmentStatus#CANCELLED} to be reachable,
 * genuinely trusted transitions for Outcome Analytics to observe.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/appointments")
public class AppointmentController {

    private final AppointmentService appointmentService;

    public AppointmentController(AppointmentService appointmentService) {
        this.appointmentService = appointmentService;
    }

    @GetMapping
    public ResponseEntity<List<AppointmentResponse>> list(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @RequestParam(required = false) UUID agentId) {
        List<AppointmentResponse> response = appointmentService.listAppointments(organizationId, agentId, principal.getNumericId()).stream()
                .map(this::toResponse)
                .toList();
        return ResponseEntity.ok(response);
    }

    @PatchMapping("/{appointmentId}/status")
    public ResponseEntity<AppointmentResponse> updateStatus(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID appointmentId,
            @Valid @RequestBody UpdateAppointmentStatusRequest request) {
        Appointment appointment = appointmentService.updateStatus(
                organizationId, appointmentId, principal.getNumericId(), AppointmentStatus.valueOf(request.status()));
        return ResponseEntity.ok(toResponse(appointment));
    }

    private AppointmentResponse toResponse(Appointment appointment) {
        return new AppointmentResponse(
                appointment.getId(), appointment.getOrganizationId(), appointment.getAgentId(), appointment.getConversationId(),
                appointment.getCustomerName(), appointment.getCustomerEmail(), appointment.getCustomerPhone(), appointment.getStartTime(),
                appointment.getEndTime(), appointment.getTimezone(), appointment.getStatus().name(), appointment.getProvider().name(),
                appointment.getCreatedAt(), appointment.getUpdatedAt());
    }
}
