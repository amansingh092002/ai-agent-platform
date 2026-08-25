package com.aiagent.platform.voice;

import jakarta.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The public, unauthenticated Twilio Voice webhook endpoints -- contains zero business logic
 * (see {@link VoiceWebhookService}'s Javadoc for the full processing pipeline), mirroring {@code
 * WhatsAppWebhookController}/{@code StripeWebhookController}'s identical "thin controller, all
 * logic in the service" convention. Unauthenticated at the application level by necessity
 * (Twilio's servers carry no JWT), but never unverified -- every endpoint here verifies the
 * {@code X-Twilio-Signature} header before trusting anything in the request.
 */
@RestController
public class VoiceWebhookController {

    private final VoiceWebhookService voiceWebhookService;

    public VoiceWebhookController(VoiceWebhookService voiceWebhookService) {
        this.voiceWebhookService = voiceWebhookService;
    }

    @PostMapping(value = "/api/public/voice/incoming", produces = MediaType.APPLICATION_XML_VALUE)
    public ResponseEntity<String> incoming(
            @RequestHeader(name = "X-Twilio-Signature", required = false) String signature, HttpServletRequest request) {
        Map<String, String> bodyParams = bodyParams(request);
        voiceWebhookService.verifySignature(request.getRequestURI(), request.getQueryString(), bodyParams, signature);
        return twiml(voiceWebhookService.handleIncomingCall(bodyParams));
    }

    @PostMapping(value = "/api/public/voice/outbound-connected", produces = MediaType.APPLICATION_XML_VALUE)
    public ResponseEntity<String> outboundConnected(
            @RequestParam UUID scheduleId,
            @RequestHeader(name = "X-Twilio-Signature", required = false) String signature,
            HttpServletRequest request) {
        Map<String, String> bodyParams = bodyParams(request);
        voiceWebhookService.verifySignature(request.getRequestURI(), request.getQueryString(), bodyParams, signature);
        return twiml(voiceWebhookService.handleOutboundConnected(scheduleId, bodyParams));
    }

    @PostMapping(value = "/api/public/voice/gather", produces = MediaType.APPLICATION_XML_VALUE)
    public ResponseEntity<String> gather(
            @RequestParam UUID sessionId,
            @RequestParam(defaultValue = "0") int silentRetryCount,
            @RequestHeader(name = "X-Twilio-Signature", required = false) String signature,
            HttpServletRequest request) {
        Map<String, String> bodyParams = bodyParams(request);
        voiceWebhookService.verifySignature(request.getRequestURI(), request.getQueryString(), bodyParams, signature);
        return twiml(voiceWebhookService.handleGather(sessionId, silentRetryCount, bodyParams));
    }

    @PostMapping(value = "/api/public/voice/approval-wait", produces = MediaType.APPLICATION_XML_VALUE)
    public ResponseEntity<String> approvalWait(
            @RequestParam UUID sessionId,
            @RequestParam UUID approvalId,
            @RequestParam(defaultValue = "0") int pollCount,
            @RequestHeader(name = "X-Twilio-Signature", required = false) String signature,
            HttpServletRequest request) {
        Map<String, String> bodyParams = bodyParams(request);
        voiceWebhookService.verifySignature(request.getRequestURI(), request.getQueryString(), bodyParams, signature);
        return twiml(voiceWebhookService.handleApprovalWait(sessionId, approvalId, pollCount));
    }

    @PostMapping("/api/public/voice/status")
    public ResponseEntity<Void> status(
            @RequestHeader(name = "X-Twilio-Signature", required = false) String signature, HttpServletRequest request) {
        Map<String, String> bodyParams = bodyParams(request);
        voiceWebhookService.verifySignature(request.getRequestURI(), request.getQueryString(), bodyParams, signature);
        voiceWebhookService.handleStatusCallback(bodyParams);
        return ResponseEntity.ok().build();
    }

    private ResponseEntity<String> twiml(String xml) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_XML).body(xml);
    }

    /**
     * Twilio's signature is computed over the full request URL (which already includes this
     * application's own query-string parameters, e.g. {@code sessionId}) followed by only the
     * POST BODY's own form parameters (CallSid, From, To, SpeechResult, CallStatus, ...) -- never
     * the query string a second time. {@code HttpServletRequest#getParameterMap()} merges both
     * indistinguishably, so this excludes every key this application's own routes ever add to a
     * query string, leaving only Twilio's genuine body parameters for the signature check.
     */
    private Map<String, String> bodyParams(HttpServletRequest request) {
        Set<String> queryParamNames = new LinkedHashSet<>();
        String queryString = request.getQueryString();
        if (queryString != null) {
            for (String pair : queryString.split("&")) {
                int eq = pair.indexOf('=');
                queryParamNames.add(eq >= 0 ? pair.substring(0, eq) : pair);
            }
        }
        Map<String, String> result = new HashMap<>();
        request.getParameterMap().forEach((key, values) -> {
            if (!queryParamNames.contains(key) && values.length > 0) {
                result.put(key, values[0]);
            }
        });
        return result;
    }
}
