package com.aiagent.platform.router;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.router.dto.ModelRoutingConfigResponse;
import com.aiagent.platform.router.dto.RouteExplanationRequest;
import com.aiagent.platform.router.dto.RouteExplanationResponse;
import com.aiagent.platform.router.dto.UpdateModelRoutingConfigRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Organization-scoped, authenticated, permission-protected -- same convention as every other
 * dashboard controller; {@link AgentModelRoutingService} owns every authorization/tenant-scoping
 * decision. The route-explanation endpoint never calls an LLM (see the phase's own explicit
 * requirement) -- it is pure, in-memory {@link ModelRoutingPolicy} computation.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/agents/{agentId}/model-routing")
public class ModelRoutingController {

    private final AgentModelRoutingService routingService;

    public ModelRoutingController(AgentModelRoutingService routingService) {
        this.routingService = routingService;
    }

    @GetMapping
    public ResponseEntity<ModelRoutingConfigResponse> getConfig(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID agentId) {
        Agent agent = routingService.getConfig(organizationId, agentId, principal.getNumericId());
        return ResponseEntity.ok(toResponse(agent));
    }

    @PutMapping
    public ResponseEntity<ModelRoutingConfigResponse> updateConfig(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID agentId,
            @Valid @RequestBody UpdateModelRoutingConfigRequest request) {
        Agent agent = routingService.updateConfig(
                organizationId, agentId, principal.getNumericId(), ModelRoutingMode.valueOf(request.modelRoutingMode()),
                request.preferredModelTier() == null ? null : ModelTier.valueOf(request.preferredModelTier()),
                request.maxModelTier() == null ? null : ModelTier.valueOf(request.maxModelTier()));
        return ResponseEntity.ok(toResponse(agent));
    }

    @PostMapping("/explain")
    public ResponseEntity<RouteExplanationResponse> explain(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID agentId,
            @RequestBody RouteExplanationRequest request) {
        int approxPromptTokens = request.input() == null ? 0 : request.input().length() / 4;
        ModelRouteDecision decision = routingService.explainRoute(
                organizationId, agentId, principal.getNumericId(), request.toolsOffered(), request.hasRagContext(), request.hasMemoryContext(),
                approxPromptTokens);
        List<String> fallbacks = decision.fallbackCandidates().stream()
                .map(candidate -> candidate.provider() + ":" + candidate.model())
                .toList();
        return ResponseEntity.ok(new RouteExplanationResponse(
                decision.provider().name(), decision.model(), decision.tier().name(), decision.reasonCode(), decision.estimatedCostUsd(),
                decision.costEstimated(), fallbacks));
    }

    private ModelRoutingConfigResponse toResponse(Agent agent) {
        return new ModelRoutingConfigResponse(
                agent.getModelRoutingMode().name(), agent.getPreferredModelTier() == null ? null : agent.getPreferredModelTier().name(),
                agent.getMaxModelTier() == null ? null : agent.getMaxModelTier().name());
    }
}
