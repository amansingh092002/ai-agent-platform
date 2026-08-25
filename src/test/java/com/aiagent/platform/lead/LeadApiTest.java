package com.aiagent.platform.lead;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.lead.dto.LeadResponse;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.type.TypeFactory;

/** Read-only API surface (see {@link LeadController}'s Javadoc); leads are only ever created through {@code LeadCaptureTool}, so this seeds rows directly via {@link LeadRepository}. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LeadApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private LeadRepository leadRepository;

    private String registerAndLogin(String username) throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest(username, username + "@example.com", "password123"))))
                .andExpect(status().isCreated());
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(username, "password123"))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AuthTokenResponse.class).accessToken();
    }

    private OrganizationResponse createOrganization(String token, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateOrganizationRequest(name))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), OrganizationResponse.class);
    }

    private AgentResponse createAgent(String token, UUID organizationId, String name) throws Exception {
        CreateAgentRequest request =
                new CreateAgentRequest(name, "d", "You are helpful.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 1024);
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AgentResponse.class);
    }

    private Lead seedLead(UUID organizationId, UUID agentId, String name, String email) {
        Lead lead = new Lead();
        lead.setOrganizationId(organizationId);
        lead.setAgentId(agentId);
        lead.setConversationId(UUID.randomUUID());
        lead.setName(name);
        lead.setEmail(email);
        lead.setStatus(LeadStatus.NEW);
        return leadRepository.save(lead);
    }

    private List<LeadResponse> listLeads(String token, UUID organizationId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/organizations/" + organizationId + "/leads")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(
                result.getResponse().getContentAsString(),
                TypeFactory.createDefaultInstance().constructCollectionType(List.class, LeadResponse.class));
    }

    @Test
    void anActiveMemberCanListTheirOrganizationsLeads() throws Exception {
        String token = registerAndLogin("leadapiowner" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(token, "Lead API Org");
        AgentResponse agent = createAgent(token, org.id(), "Lead API Agent");
        seedLead(org.id(), agent.id(), "Jane Doe", "jane@example.com");

        List<LeadResponse> leads = listLeads(token, org.id());

        assertThat(leads).hasSize(1);
        assertThat(leads.get(0).name()).isEqualTo("Jane Doe");
        assertThat(leads.get(0).email()).isEqualTo("jane@example.com");
    }

    @Test
    void oneOrganizationsLeadsAreNeverVisibleToAnotherOrganization() throws Exception {
        String tokenA = registerAndLogin("leadapia" + UUID.randomUUID());
        OrganizationResponse orgA = createOrganization(tokenA, "Lead Org A");
        AgentResponse agentA = createAgent(tokenA, orgA.id(), "Agent A");
        seedLead(orgA.id(), agentA.id(), "Jane Doe", "jane@example.com");

        String tokenB = registerAndLogin("leadapib" + UUID.randomUUID());
        OrganizationResponse orgB = createOrganization(tokenB, "Lead Org B");

        assertThat(listLeads(tokenB, orgB.id())).isEmpty();
    }

    @Test
    void aNonMemberCannotListAnOrganizationsLeads() throws Exception {
        String ownerToken = registerAndLogin("leadapiowner2" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Lead Org Private");
        String outsiderToken = registerAndLogin("leadapioutsider" + UUID.randomUUID());

        mockMvc.perform(get("/api/organizations/" + org.id() + "/leads")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        String token = registerAndLogin("leadapiunauth" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(token, "Lead Org Unauth");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/leads")).andExpect(status().isUnauthorized());
    }
}
