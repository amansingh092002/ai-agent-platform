package com.aiagent.platform.dashboard;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.llm.dto.UpdateQuotaRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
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

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DashboardApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String registerAndLogin(String username, String password) throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest(username, username + "@example.com", password))))
                .andExpect(status().isCreated());

        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(username, password))))
                .andExpect(status().isOk())
                .andReturn();

        AuthTokenResponse tokens =
                objectMapper.readValue(result.getResponse().getContentAsString(), AuthTokenResponse.class);
        return tokens.accessToken();
    }

    private OrganizationResponse createOrganization(String accessToken, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateOrganizationRequest(name))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), OrganizationResponse.class);
    }

    private AgentResponse createAgent(String accessToken, UUID organizationId, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateAgentRequest(
                                name, "test", "You are helpful.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 1024))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AgentResponse.class);
    }

    @Test
    void authenticatedMemberCanAccessOwnDashboard() throws Exception {
        String ownerToken = registerAndLogin("dashowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Dashboard Org");
        createAgent(ownerToken, org.id(), "Agent One");
        AgentResponse agentTwo = createAgent(ownerToken, org.id(), "Agent Two");
        mockMvc.perform(patch("/api/organizations/" + org.id() + "/agents/" + agentTwo.id() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"INACTIVE\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/dashboard/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .param("organizationId", org.id().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organization.id").value(org.id().toString()))
                .andExpect(jsonPath("$.currentUserRole").value("OWNER"))
                .andExpect(jsonPath("$.totalAgents").value(2))
                .andExpect(jsonPath("$.activeAgents").value(1))
                .andExpect(jsonPath("$.totalConversations").value(0))
                .andExpect(jsonPath("$.currentMonthTokenUsage").value(0))
                .andExpect(jsonPath("$.currentMonthRequestUsage").value(0))
                .andExpect(jsonPath("$.monthlyTokenLimit").doesNotExist())
                .andExpect(jsonPath("$.monthlyRequestLimit").doesNotExist());
    }

    @Test
    void dashboardReflectsConfiguredQuotaLimits() throws Exception {
        String ownerToken = registerAndLogin("dashquota" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Dashboard Quota Org");

        mockMvc.perform(patch("/api/organizations/" + org.id() + "/quota")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateQuotaRequest(true, 500_000L, 500, null))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/dashboard/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .param("organizationId", org.id().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.monthlyTokenLimit").value(500_000))
                .andExpect(jsonPath("$.monthlyRequestLimit").value(500));
    }

    @Test
    void nonMemberGetsNotFound() throws Exception {
        String ownerToken = registerAndLogin("dashowner2" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Private Dashboard Org");

        String outsiderToken = registerAndLogin("dashoutsider" + UUID.randomUUID(), "password123");

        mockMvc.perform(get("/api/dashboard/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken)
                        .param("organizationId", org.id().toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void unauthenticatedGetsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/dashboard/overview").param("organizationId", UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized());
    }
}
