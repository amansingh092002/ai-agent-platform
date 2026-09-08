package com.aiagent.platform.evaluation;

import com.aiagent.platform.agent.AgentNotFoundException;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Organization-scoped, permission-checked facade over the evaluation domain -- the only class an
 * {@code EvaluationController} talks to. Every dataset/case/run/result lookup here resolves
 * through an organizationId-scoped query before anything else, exactly like {@link
 * com.aiagent.platform.trace.TraceService}.
 *
 * <p>{@code EVALUATION_VIEW} covers every read; {@code EVALUATION_MANAGE} additionally covers
 * creating datasets/cases and starting a run -- a run executes real conversations through {@code
 * AgentRuntime} (dry-run, but still LLM-cost-bearing), matching {@code APPROVAL_MANAGE}'s
 * precedent of a dedicated permission for a meaningfully different authority than plain viewing.
 */
@Service
public class EvaluationService {

    private static final String PERMISSION_EVALUATION_VIEW = "EVALUATION_VIEW";
    private static final String PERMISSION_EVALUATION_MANAGE = "EVALUATION_MANAGE";

    private final EvaluationDatasetRepository datasetRepository;
    private final EvaluationCaseRepository caseRepository;
    private final EvaluationRunRepository runRepository;
    private final EvaluationResultRepository resultRepository;
    private final AgentRepository agentRepository;
    private final OrganizationMembershipService organizationMembershipService;
    private final EvaluationRunner evaluationRunner;
    private final TransactionTemplate transactionTemplate;

    public EvaluationService(
            EvaluationDatasetRepository datasetRepository,
            EvaluationCaseRepository caseRepository,
            EvaluationRunRepository runRepository,
            EvaluationResultRepository resultRepository,
            AgentRepository agentRepository,
            OrganizationMembershipService organizationMembershipService,
            EvaluationRunner evaluationRunner,
            PlatformTransactionManager transactionManager) {
        this.datasetRepository = datasetRepository;
        this.caseRepository = caseRepository;
        this.runRepository = runRepository;
        this.resultRepository = resultRepository;
        this.agentRepository = agentRepository;
        this.organizationMembershipService = organizationMembershipService;
        this.evaluationRunner = evaluationRunner;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public List<EvaluationDataset> listDatasets(UUID organizationId, Long userId) {
        requireView(organizationId, userId);
        return datasetRepository.findByOrganizationIdOrderByCreatedAtDesc(organizationId);
    }

    public EvaluationDataset createDataset(UUID organizationId, Long userId, UUID agentId, String name, String description) {
        requireManage(organizationId, userId);
        agentRepository.findByIdAndOrganizationId(agentId, organizationId).orElseThrow(AgentNotFoundException::new);
        return transactionTemplate.execute(status -> {
            EvaluationDataset dataset = new EvaluationDataset();
            dataset.setOrganizationId(organizationId);
            dataset.setAgentId(agentId);
            dataset.setName(name);
            dataset.setDescription(description);
            return datasetRepository.save(dataset);
        });
    }

    public EvaluationDataset getDataset(UUID organizationId, UUID datasetId, Long userId) {
        requireView(organizationId, userId);
        return requireDataset(organizationId, datasetId);
    }

    public List<EvaluationCase> listCases(UUID organizationId, UUID datasetId, Long userId) {
        requireView(organizationId, userId);
        EvaluationDataset dataset = requireDataset(organizationId, datasetId);
        return caseRepository.findByDatasetIdOrderByCreatedAtAsc(dataset.getId());
    }

    public EvaluationCase addCase(UUID organizationId, UUID datasetId, Long userId, EvaluationCase newCase) {
        requireManage(organizationId, userId);
        EvaluationDataset dataset = requireDataset(organizationId, datasetId);
        newCase.setDatasetId(dataset.getId());
        return transactionTemplate.execute(status -> caseRepository.save(newCase));
    }

    /** Runs synchronously -- see {@code EvaluationRunner}'s Javadoc on why this is acceptable for an operator-triggered lab tool rather than a high-QPS endpoint. */
    public UUID runDataset(UUID organizationId, UUID datasetId, Long userId) {
        requireManage(organizationId, userId);
        EvaluationDataset dataset = requireDataset(organizationId, datasetId);
        return evaluationRunner.run(dataset);
    }

    public List<EvaluationRun> listRuns(UUID organizationId, UUID datasetId, Long userId) {
        requireView(organizationId, userId);
        EvaluationDataset dataset = requireDataset(organizationId, datasetId);
        return runRepository.findByDatasetIdOrderByStartedAtDesc(dataset.getId());
    }

    public EvaluationRun getRun(UUID organizationId, UUID runId, Long userId) {
        requireView(organizationId, userId);
        return runRepository.findByIdAndOrganizationId(runId, organizationId).orElseThrow(EvaluationRunNotFoundException::new);
    }

    public List<EvaluationResult> getResults(UUID organizationId, UUID runId, Long userId) {
        EvaluationRun run = getRun(organizationId, runId, userId);
        return resultRepository.findByRunIdOrderByCreatedAtAsc(run.getId());
    }

    public EvaluationResult getResult(UUID organizationId, UUID runId, UUID resultId, Long userId) {
        EvaluationRun run = getRun(organizationId, runId, userId);
        return resultRepository.findByIdAndRunId(resultId, run.getId()).orElseThrow(EvaluationResultNotFoundException::new);
    }

    /** Section 18 -- {@code EVALUATION_MANAGE}-gated, like starting a run, since a replay is itself a real (dry-run) execution. */
    public EvaluationResult replayResult(UUID organizationId, UUID runId, UUID resultId, Long userId) {
        requireManage(organizationId, userId);
        EvaluationResult original = getResult(organizationId, runId, resultId, userId);
        EvaluationCase evalCase = caseRepository.findById(original.getCaseId()).orElseThrow(EvaluationCaseNotFoundException::new);
        EvaluationDataset dataset = requireDataset(organizationId, evalCase.getDatasetId());
        UUID newRunId = evaluationRunner.replayCase(dataset, evalCase);
        return resultRepository.findByRunIdOrderByCreatedAtAsc(newRunId).stream().findFirst().orElseThrow(EvaluationResultNotFoundException::new);
    }

    private EvaluationDataset requireDataset(UUID organizationId, UUID datasetId) {
        return datasetRepository.findByIdAndOrganizationId(datasetId, organizationId).orElseThrow(EvaluationDatasetNotFoundException::new);
    }

    private void requireView(UUID organizationId, Long userId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_EVALUATION_VIEW);
    }

    private void requireManage(UUID organizationId, Long userId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_EVALUATION_MANAGE);
    }
}
