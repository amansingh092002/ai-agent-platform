package com.aiagent.platform.guardrail;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Shared test helper -- a REAL {@link GuardrailEngine} wired to empty organization/agent policy
 * repositories (so every check falls through to platform defaults, none of which restrict
 * anything unless a test explicitly configures one), rather than a bare Mockito mock. A bare
 * mock would return {@code null} from every {@code evaluate*} call unless individually stubbed,
 * which every real call site immediately dereferences (see {@code ToolCallResolver#resolve}) --
 * using the real engine with empty policy avoids needing to stub it in every unrelated test.
 */
public final class GuardrailTestSupport {

    private GuardrailTestSupport() {
    }

    public static GuardrailEngine noopEngine() {
        OrganizationGuardrailPolicyRepository orgRepo = mock(OrganizationGuardrailPolicyRepository.class);
        when(orgRepo.findByOrganizationId(any())).thenReturn(Optional.empty());
        AgentGuardrailPolicyRepository agentRepo = mock(AgentGuardrailPolicyRepository.class);
        when(agentRepo.findByAgentId(any())).thenReturn(Optional.empty());
        var objectMapper = JsonMapper.builder().build();
        GuardrailPolicyResolver resolver = new GuardrailPolicyResolver(
                orgRepo, agentRepo, objectMapper, 4000, 1, PolicyDecisionAction.REDACT, PolicyDecisionAction.ALLOW, java.util.List.of(), java.util.List.of());
        return new GuardrailEngine(resolver, new PiiRedactor(), objectMapper);
    }
}
