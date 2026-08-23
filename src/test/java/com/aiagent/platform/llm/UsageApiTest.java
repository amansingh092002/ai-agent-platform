package com.aiagent.platform.llm;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import java.time.LocalDateTime;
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
class UsageApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private LlmUsageRecordRepository usageRecordRepository;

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

    private AgentResponse createAgent(String accessToken, UUID organizationId, String name, LlmProviderType provider, String model)
            throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateAgentRequest(name, "test", "You are helpful.", provider, model, 0.7, 1024))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AgentResponse.class);
    }

    private LlmUsageRecord usageRecord(
            UUID organizationId, UUID agentId, LlmProviderType provider, String model, int tokens, UsageRequestStatus status) {
        LlmUsageRecord record = new LlmUsageRecord();
        record.setOrganizationId(organizationId);
        record.setAgentId(agentId);
        record.setProvider(provider);
        record.setModel(model);
        record.setInputTokens(tokens / 2);
        record.setOutputTokens(tokens - tokens / 2);
        record.setTotalTokens(tokens);
        record.setStatus(status);
        return usageRecordRepository.saveAndFlush(record);
    }

    @Test
    void usageIsOrganizationScopedAndAggregatesCorrectly() throws Exception {
        String ownerToken = registerAndLogin("usageowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Usage Org");
        AgentResponse agentOne = createAgent(ownerToken, org.id(), "Agent One", LlmProviderType.ANTHROPIC, "claude-sonnet-5");
        AgentResponse agentTwo = createAgent(ownerToken, org.id(), "Agent Two", LlmProviderType.OPENAI, "gpt-4");

        usageRecord(org.id(), agentOne.id(), LlmProviderType.ANTHROPIC, "claude-sonnet-5", 30, UsageRequestStatus.SUCCESS);
        usageRecord(org.id(), agentOne.id(), LlmProviderType.ANTHROPIC, "claude-sonnet-5", 30, UsageRequestStatus.SUCCESS);
        usageRecord(org.id(), agentOne.id(), LlmProviderType.ANTHROPIC, "claude-sonnet-5", 30, UsageRequestStatus.SUCCESS);
        usageRecord(org.id(), agentOne.id(), LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0, UsageRequestStatus.FAILURE);
        usageRecord(org.id(), agentTwo.id(), LlmProviderType.OPENAI, "gpt-4", 60, UsageRequestStatus.SUCCESS);
        usageRecord(org.id(), agentTwo.id(), LlmProviderType.OPENAI, "gpt-4", 60, UsageRequestStatus.SUCCESS);

        mockMvc.perform(get("/api/organizations/" + org.id() + "/usage")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRequests").value(6))
                .andExpect(jsonPath("$.successfulRequests").value(5))
                .andExpect(jsonPath("$.failedRequests").value(1))
                .andExpect(jsonPath("$.totalTokens").value(210))
                .andExpect(jsonPath("$.byAgent.length()").value(2))
                .andExpect(jsonPath("$.byProviderModel.length()").value(2))
                .andExpect(jsonPath("$.records.totalElements").value(6));

        // cross-tenant access rejected
        String outsiderToken = registerAndLogin("usageoutsider" + UUID.randomUUID(), "password123");
        mockMvc.perform(get("/api/organizations/" + org.id() + "/usage")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void filtersNarrowTheResults() throws Exception {
        String ownerToken = registerAndLogin("usagefilter" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Usage Filter Org");
        AgentResponse agentOne = createAgent(ownerToken, org.id(), "Filter Agent One", LlmProviderType.ANTHROPIC, "claude-sonnet-5");
        AgentResponse agentTwo = createAgent(ownerToken, org.id(), "Filter Agent Two", LlmProviderType.OPENAI, "gpt-4");

        usageRecord(org.id(), agentOne.id(), LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, UsageRequestStatus.SUCCESS);
        usageRecord(org.id(), agentOne.id(), LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, UsageRequestStatus.SUCCESS);
        usageRecord(org.id(), agentTwo.id(), LlmProviderType.OPENAI, "gpt-4", 10, UsageRequestStatus.SUCCESS);

        mockMvc.perform(get("/api/organizations/" + org.id() + "/usage")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .param("agentId", agentOne.id().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRequests").value(2));

        mockMvc.perform(get("/api/organizations/" + org.id() + "/usage")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .param("provider", "OPENAI"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRequests").value(1));

        mockMvc.perform(get("/api/organizations/" + org.id() + "/usage")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .param("model", "gpt-4"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRequests").value(1));

        LocalDateTime tomorrow = LocalDateTime.now().plusDays(1);
        mockMvc.perform(get("/api/organizations/" + org.id() + "/usage")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .param("from", tomorrow.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRequests").value(0));

        LocalDateTime yesterday = LocalDateTime.now().minusDays(1);
        mockMvc.perform(get("/api/organizations/" + org.id() + "/usage")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .param("from", yesterday.toString())
                        .param("to", tomorrow.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRequests").value(3));
    }

    @Test
    void paginationWorksOnRawRecords() throws Exception {
        String ownerToken = registerAndLogin("usagepage" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Usage Page Org");
        AgentResponse agent = createAgent(ownerToken, org.id(), "Page Agent", LlmProviderType.ANTHROPIC, "claude-sonnet-5");

        for (int i = 0; i < 5; i++) {
            usageRecord(org.id(), agent.id(), LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, UsageRequestStatus.SUCCESS);
        }

        mockMvc.perform(get("/api/organizations/" + org.id() + "/usage")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.records.content.length()").value(2))
                .andExpect(jsonPath("$.records.totalElements").value(5))
                .andExpect(jsonPath("$.records.totalPages").value(3))
                .andExpect(jsonPath("$.records.page").value(0));
    }
}
