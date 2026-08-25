package com.aiagent.platform.agent.template;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Covers the phase's "AgentTemplate must configure the agent, never fork the runtime" requirement -- this catalog is pure data, verified structurally and for vertical-specific safety content. */
class AgentTemplateCatalogTest {

    @Test
    void everyTemplateKeyHasACatalogEntry() {
        for (AgentTemplateKey key : AgentTemplateKey.values()) {
            assertThat(AgentTemplateCatalog.get(key)).as("missing catalog entry for %s", key).isPresent();
        }
    }

    @Test
    void listReturnsAllThreeTemplatesInADeterministicOrder() {
        assertThat(AgentTemplateCatalog.list()).extracting(AgentTemplate::key)
                .containsExactly(AgentTemplateKey.GENERIC, AgentTemplateKey.HEALTHCARE_RECEPTIONIST, AgentTemplateKey.REAL_ESTATE_SALES);
    }

    @Test
    void everyTemplateHasANonBlankSystemPromptAndDisplayName() {
        for (AgentTemplate template : AgentTemplateCatalog.list()) {
            assertThat(template.suggestedSystemPrompt()).as("systemPrompt for %s", template.key()).isNotBlank();
            assertThat(template.displayName()).as("displayName for %s", template.key()).isNotBlank();
            assertThat(template.voiceDefaults()).as("voiceDefaults for %s", template.key()).isNotNull();
        }
    }

    @Test
    void theGenericTemplateHasNoForcedToolsOrPolicies() {
        AgentTemplate generic = AgentTemplateCatalog.get(AgentTemplateKey.GENERIC).orElseThrow();

        assertThat(generic.defaultToolNames()).isEmpty();
        assertThat(generic.defaultPolicies()).isEmpty();
    }

    @Test
    void theHealthcareTemplateExplicitlyForbidsDiagnosisAndRequiresEmergencyEscalation() {
        AgentTemplate healthcare = AgentTemplateCatalog.get(AgentTemplateKey.HEALTHCARE_RECEPTIONIST).orElseThrow();

        assertThat(healthcare.suggestedSystemPrompt().toLowerCase()).contains("never").contains("diagnos");
        assertThat(healthcare.suggestedSystemPrompt().toLowerCase()).contains("emergency");
        assertThat(healthcare.defaultToolNames()).contains("transfer_to_human");
        assertThat(healthcare.defaultPolicies()).anySatisfy(policy -> assertThat(policy.toLowerCase()).contains("diagnos"));
    }

    @Test
    void theRealEstateTemplateNeverCommitsToPriceOrPropertyDetailsItDoesNotKnow() {
        AgentTemplate realEstate = AgentTemplateCatalog.get(AgentTemplateKey.REAL_ESTATE_SALES).orElseThrow();

        assertThat(realEstate.suggestedSystemPrompt().toLowerCase()).contains("never invent");
        assertThat(realEstate.defaultToolNames()).contains("capture_lead", "transfer_to_human");
    }
}
