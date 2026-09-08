package com.aiagent.platform.evaluation;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.evaluation.dto.CreateEvaluationCaseRequest;
import com.aiagent.platform.evaluation.dto.CreateEvaluationDatasetRequest;
import com.aiagent.platform.evaluation.dto.EvaluationCaseResponse;
import com.aiagent.platform.evaluation.dto.EvaluationDatasetResponse;
import com.aiagent.platform.evaluation.dto.EvaluationResultResponse;
import com.aiagent.platform.evaluation.dto.EvaluationRunResponse;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Organization-scoped, authenticated, permission-protected -- same convention as every other
 * dashboard controller in this codebase; {@link EvaluationService} owns every authorization/
 * tenant-scoping decision.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/evaluations")
public class EvaluationController {

    private final EvaluationService evaluationService;

    public EvaluationController(EvaluationService evaluationService) {
        this.evaluationService = evaluationService;
    }

    @GetMapping("/datasets")
    public ResponseEntity<List<EvaluationDatasetResponse>> listDatasets(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        List<EvaluationDatasetResponse> response =
                evaluationService.listDatasets(organizationId, principal.getNumericId()).stream().map(this::toDataset).toList();
        return ResponseEntity.ok(response);
    }

    @PostMapping("/datasets")
    public ResponseEntity<EvaluationDatasetResponse> createDataset(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId,
            @Valid @RequestBody CreateEvaluationDatasetRequest request) {
        EvaluationDataset dataset = evaluationService.createDataset(
                organizationId, principal.getNumericId(), request.agentId(), request.name(), request.description());
        return ResponseEntity.ok(toDataset(dataset));
    }

    @GetMapping("/datasets/{datasetId}")
    public ResponseEntity<EvaluationDatasetResponse> getDataset(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID datasetId) {
        return ResponseEntity.ok(toDataset(evaluationService.getDataset(organizationId, datasetId, principal.getNumericId())));
    }

    @GetMapping("/datasets/{datasetId}/cases")
    public ResponseEntity<List<EvaluationCaseResponse>> listCases(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID datasetId) {
        List<EvaluationCaseResponse> response =
                evaluationService.listCases(organizationId, datasetId, principal.getNumericId()).stream().map(this::toCase).toList();
        return ResponseEntity.ok(response);
    }

    @PostMapping("/datasets/{datasetId}/cases")
    public ResponseEntity<EvaluationCaseResponse> addCase(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID datasetId,
            @Valid @RequestBody CreateEvaluationCaseRequest request) {
        EvaluationCase newCase = new EvaluationCase();
        newCase.setInput(request.input());
        newCase.setExpectedTool(request.expectedTool());
        newCase.setForbidTool(request.forbidTool());
        newCase.setExpectedAnswerHints(request.expectedAnswerHints());
        newCase.setForbiddenAnswerHints(request.forbiddenAnswerHints());
        newCase.setMaxLatencyMs(request.maxLatencyMs());
        newCase.setMaxTotalTokens(request.maxTotalTokens());
        newCase.setMaxEstimatedCostUsd(request.maxEstimatedCostUsd());
        newCase.setRequireApproval(request.requireApproval());
        newCase.setExpectedModelTier(request.expectedModelTier());
        if (request.caseType() != null) {
            newCase.setCaseType(request.caseType());
        }
        newCase.setJourneyId(request.journeyId());
        newCase.setTriggerType(request.triggerType());
        newCase.setTestCustomerId(request.testCustomerId());
        newCase.setSimulateCustomerReply(Boolean.TRUE.equals(request.simulateCustomerReply()));
        if (request.maxJourneySteps() != null) {
            newCase.setMaxJourneySteps(request.maxJourneySteps());
        }
        newCase.setExpectedJourneyStarted(request.expectedJourneyStarted());
        newCase.setExpectedJourneyStatus(request.expectedJourneyStatus());
        newCase.setExpectedStage(request.expectedStage());
        newCase.setExpectedStepOrder(request.expectedStepOrder());
        newCase.setExpectedSelectedChannel(request.expectedSelectedChannel());
        newCase.setExpectedConditionResult(request.expectedConditionResult());
        newCase.setExpectedSkippedReason(request.expectedSkippedReason());
        newCase.setExpectedNextStepOrder(request.expectedNextStepOrder());
        newCase.setExpectedJourneyOutcome(request.expectedJourneyOutcome());
        EvaluationCase saved = evaluationService.addCase(organizationId, datasetId, principal.getNumericId(), newCase);
        return ResponseEntity.ok(toCase(saved));
    }

    @PostMapping("/datasets/{datasetId}/run")
    public ResponseEntity<EvaluationRunResponse> run(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID datasetId) {
        UUID runId = evaluationService.runDataset(organizationId, datasetId, principal.getNumericId());
        return ResponseEntity.ok(toRun(evaluationService.getRun(organizationId, runId, principal.getNumericId())));
    }

    @GetMapping("/datasets/{datasetId}/runs")
    public ResponseEntity<List<EvaluationRunResponse>> listRuns(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID datasetId) {
        List<EvaluationRunResponse> response =
                evaluationService.listRuns(organizationId, datasetId, principal.getNumericId()).stream().map(this::toRun).toList();
        return ResponseEntity.ok(response);
    }

    @GetMapping("/runs/{runId}")
    public ResponseEntity<EvaluationRunResponse> getRun(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID runId) {
        return ResponseEntity.ok(toRun(evaluationService.getRun(organizationId, runId, principal.getNumericId())));
    }

    @GetMapping("/runs/{runId}/results")
    public ResponseEntity<List<EvaluationResultResponse>> getResults(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID runId) {
        List<EvaluationResultResponse> response =
                evaluationService.getResults(organizationId, runId, principal.getNumericId()).stream().map(this::toResult).toList();
        return ResponseEntity.ok(response);
    }

    @GetMapping("/runs/{runId}/results/{resultId}")
    public ResponseEntity<EvaluationResultResponse> getResult(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID runId,
            @PathVariable UUID resultId) {
        return ResponseEntity.ok(toResult(evaluationService.getResult(organizationId, runId, resultId, principal.getNumericId())));
    }

    /** Section 18: re-executes ONE case (never the whole dataset) through the exact same dry-run path, producing a brand-new, independently-scored {@link EvaluationResult} tagged to a brand-new {@link EvaluationRun} of size 1 -- the original run/result is never mutated. */
    @PostMapping("/runs/{runId}/results/{resultId}/replay")
    public ResponseEntity<EvaluationResultResponse> replay(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId, @PathVariable UUID runId,
            @PathVariable UUID resultId) {
        return ResponseEntity.ok(toResult(evaluationService.replayResult(organizationId, runId, resultId, principal.getNumericId())));
    }

    private EvaluationDatasetResponse toDataset(EvaluationDataset dataset) {
        return new EvaluationDatasetResponse(dataset.getId(), dataset.getAgentId(), dataset.getName(), dataset.getDescription(), dataset.getCreatedAt());
    }

    private EvaluationCaseResponse toCase(EvaluationCase evalCase) {
        return new EvaluationCaseResponse(
                evalCase.getId(), evalCase.getInput(), evalCase.getExpectedTool(), evalCase.getForbidTool(), evalCase.getExpectedAnswerHints(),
                evalCase.getForbiddenAnswerHints(), evalCase.getMaxLatencyMs(), evalCase.getMaxTotalTokens(), evalCase.getMaxEstimatedCostUsd(),
                evalCase.isRequireApproval(), evalCase.isEnabled(),
                evalCase.getExpectedModelTier() == null ? null : evalCase.getExpectedModelTier().name(),
                evalCase.getCaseType().name(),
                evalCase.getJourneyId(),
                evalCase.getTriggerType() == null ? null : evalCase.getTriggerType().name(),
                evalCase.getTestCustomerId(),
                evalCase.isSimulateCustomerReply(),
                evalCase.getMaxJourneySteps(),
                evalCase.getExpectedJourneyStarted(),
                evalCase.getExpectedJourneyStatus() == null ? null : evalCase.getExpectedJourneyStatus().name(),
                evalCase.getExpectedStage() == null ? null : evalCase.getExpectedStage().name(),
                evalCase.getExpectedStepOrder(),
                evalCase.getExpectedSelectedChannel() == null ? null : evalCase.getExpectedSelectedChannel().name(),
                evalCase.getExpectedConditionResult(),
                evalCase.getExpectedSkippedReason() == null ? null : evalCase.getExpectedSkippedReason().name(),
                evalCase.getExpectedNextStepOrder(),
                evalCase.getExpectedJourneyOutcome());
    }

    private EvaluationRunResponse toRun(EvaluationRun run) {
        return new EvaluationRunResponse(
                run.getId(), run.getDatasetId(), run.getAgentId(), run.getStatus().name(), run.getStartedAt(), run.getCompletedAt(),
                run.getTotalCases(), run.getPassed(), run.getFailed(), run.getErrored());
    }

    private EvaluationResultResponse toResult(EvaluationResult result) {
        return new EvaluationResultResponse(
                result.getId(), result.getRunId(), result.getCaseId(), result.getTraceId(), result.getJourneyExecutionId(), result.getStatus().name(),
                result.getScore(), result.getLatencyMs(), result.getTotalTokens(), result.getEstimatedCostUsd(), result.getFailureReason());
    }
}
