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
    void listReturnsEveryTemplateInADeterministicOrder() {
        assertThat(AgentTemplateCatalog.list()).extracting(AgentTemplate::key)
                .containsExactly(
                        AgentTemplateKey.GENERIC,
                        AgentTemplateKey.HEALTHCARE_RECEPTIONIST,
                        AgentTemplateKey.REAL_ESTATE_SALES,
                        AgentTemplateKey.SALES,
                        AgentTemplateKey.CUSTOMER_SUPPORT,
                        AgentTemplateKey.LEAD_QUALIFICATION,
                        AgentTemplateKey.APPOINTMENT_SETTER,
                        AgentTemplateKey.FOLLOW_UP);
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

    @Test
    void theSalesTemplateNeverInventsPricingAndOffersToBookADemo() {
        AgentTemplate sales = AgentTemplateCatalog.get(AgentTemplateKey.SALES).orElseThrow();

        assertThat(sales.suggestedSystemPrompt().toLowerCase()).contains("never invent");
        assertThat(sales.defaultToolNames()).contains("capture_lead", "check_availability", "book_appointment");
    }

    @Test
    void theCustomerSupportTemplateEscalatesRatherThanGuessingAccountDetails() {
        AgentTemplate support = AgentTemplateCatalog.get(AgentTemplateKey.CUSTOMER_SUPPORT).orElseThrow();

        assertThat(support.suggestedSystemPrompt().toLowerCase()).contains("honestly");
        assertThat(support.defaultToolNames()).contains("transfer_to_human", "add_crm_note");
        assertThat(support.defaultPolicies()).anySatisfy(policy -> assertThat(policy.toLowerCase()).contains("escalate"));
    }

    @Test
    void theLeadQualificationTemplateNeverPromisesOnTheTeamsBehalf() {
        AgentTemplate leadQualification = AgentTemplateCatalog.get(AgentTemplateKey.LEAD_QUALIFICATION).orElseThrow();

        assertThat(leadQualification.suggestedSystemPrompt().toLowerCase()).contains("budget").contains("timeline");
        assertThat(leadQualification.defaultToolNames()).contains("capture_lead");
        assertThat(leadQualification.defaultPolicies()).anySatisfy(policy -> assertThat(policy.toLowerCase()).contains("never promise"));
    }

    @Test
    void theAppointmentSetterTemplateAlwaysConfirmsBeforeBooking() {
        AgentTemplate appointmentSetter = AgentTemplateCatalog.get(AgentTemplateKey.APPOINTMENT_SETTER).orElseThrow();

        assertThat(appointmentSetter.suggestedSystemPrompt().toLowerCase()).contains("confirm");
        assertThat(appointmentSetter.defaultToolNames()).containsExactly("check_availability", "book_appointment", "capture_lead", "transfer_to_human");
    }

    @Test
    void theFollowUpTemplateStopsImmediatelyOnOptOut() {
        AgentTemplate followUp = AgentTemplateCatalog.get(AgentTemplateKey.FOLLOW_UP).orElseThrow();

        assertThat(followUp.suggestedSystemPrompt().toLowerCase()).contains("opt out");
        assertThat(followUp.defaultPolicies()).anySatisfy(policy -> assertThat(policy.toLowerCase()).contains("opts out").contains("never push again"));
    }
}
