package com.aiagent.platform.calendar;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.calendar.dto.CalendarConnectionResponse;
import com.aiagent.platform.calendar.dto.ConnectGoogleCalendarResponse;
import com.aiagent.platform.calendar.dto.GoogleCalendarListItemResponse;
import com.aiagent.platform.calendar.dto.SelectCalendarRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Organization-scoped, authenticated Google Calendar integration management -- the OAuth
 * callback itself is a separate, public, unauthenticated endpoint (see {@code
 * GoogleOAuthCallbackController}), since Google redirects the customer's browser to it directly
 * with no JWT available.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/calendar")
public class CalendarConnectionController {

    private final CalendarConnectionService calendarConnectionService;

    public CalendarConnectionController(CalendarConnectionService calendarConnectionService) {
        this.calendarConnectionService = calendarConnectionService;
    }

    @GetMapping
    public ResponseEntity<CalendarConnectionResponse> getStatus(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(calendarConnectionService.getStatus(organizationId, principal.getNumericId()));
    }

    @GetMapping("/google/connect")
    public ResponseEntity<ConnectGoogleCalendarResponse> connect(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        String authorizationUrl = calendarConnectionService.initiateConnect(organizationId, principal.getNumericId());
        return ResponseEntity.ok(new ConnectGoogleCalendarResponse(authorizationUrl));
    }

    @GetMapping("/google/calendars")
    public ResponseEntity<List<GoogleCalendarListItemResponse>> listCalendars(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(calendarConnectionService.listCalendars(organizationId, principal.getNumericId()));
    }

    @PutMapping("/google/calendar")
    public ResponseEntity<Void> selectCalendar(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @Valid @RequestBody SelectCalendarRequest request) {
        calendarConnectionService.selectCalendar(organizationId, principal.getNumericId(), request.calendarId());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/google")
    public ResponseEntity<Void> disconnect(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        calendarConnectionService.disconnect(organizationId, principal.getNumericId());
        return ResponseEntity.noContent().build();
    }
}
