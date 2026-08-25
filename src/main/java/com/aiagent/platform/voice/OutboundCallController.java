package com.aiagent.platform.voice;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.common.web.PageResponse;
import com.aiagent.platform.voice.dto.CallNowRequest;
import com.aiagent.platform.voice.dto.OutboundCallScheduleResponse;
import com.aiagent.platform.voice.dto.ScheduleOutboundCallRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Minimal outbound-calling dashboard API -- "Call Now" and "Schedule Call" only (see the phase's
 * own explicit "do not build a campaign manager" requirement). Both routes through the exact same
 * {@code OutboundCallService} safeguard path.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/voice/outbound")
public class OutboundCallController {

    private final OutboundCallService outboundCallService;

    public OutboundCallController(OutboundCallService outboundCallService) {
        this.outboundCallService = outboundCallService;
    }

    @GetMapping
    public ResponseEntity<PageResponse<OutboundCallScheduleResponse>> list(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, Pageable pageable) {
        return ResponseEntity.ok(PageResponse.of(
                outboundCallService.listSchedules(organizationId, principal.getNumericId(), pageable), OutboundCallScheduleResponse::from));
    }

    @PostMapping("/schedule")
    public ResponseEntity<OutboundCallScheduleResponse> schedule(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @Valid @RequestBody ScheduleOutboundCallRequest request) {
        OutboundCallSchedule schedule = outboundCallService.schedule(
                organizationId, principal.getNumericId(), request.agentId(), request.phoneNumber(), request.customerIdentity(),
                request.purpose(), request.scheduledAt(), request.timezone(), request.relatedLeadId(), request.relatedAppointmentId());
        return ResponseEntity.status(201).body(OutboundCallScheduleResponse.from(schedule));
    }

    @PostMapping("/call-now")
    public ResponseEntity<OutboundCallScheduleResponse> callNow(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @Valid @RequestBody CallNowRequest request) {
        OutboundCallSchedule schedule = outboundCallService.callNow(
                organizationId, principal.getNumericId(), request.agentId(), request.phoneNumber(), request.customerIdentity(), request.purpose());
        return ResponseEntity.status(201).body(OutboundCallScheduleResponse.from(schedule));
    }

    @DeleteMapping("/{scheduleId}")
    public ResponseEntity<Void> cancel(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID scheduleId) {
        outboundCallService.cancel(organizationId, principal.getNumericId(), scheduleId);
        return ResponseEntity.noContent().build();
    }
}
