package com.aiagent.platform.agent;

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
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationMessage;
import com.aiagent.platform.conversation.ConversationMessageRepository;
import com.aiagent.platform.conversation.ConversationMessageRole;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.conversation.ConversationStatus;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.llm.LlmUsageRecord;
import com.aiagent.platform.llm.LlmUsageRecordRepository;
import com.aiagent.platform.llm.UsageRequestStatus;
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
class AgentStatsApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ConversationRepository conversationRepository;

    @Autowired
    private ConversationMessageRepository conversationMessageRepository;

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

    private AgentResponse createAgent(String accessToken, UUID organizationId, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateAgentRequest(
                                name, "test", "You are a secret helpful assistant.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 1024))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AgentResponse.class);
    }

    private Conversation persistConversation(UUID organizationId, UUID agentId, ConversationStatus status) {
        Conversation conversation = new Conversation();
        conversation.setOrganizationId(organizationId);
        conversation.setAgentId(agentId);
        conversation.setVisitorId(UUID.randomUUID().toString());
        conversation.setStatus(status);
        return conversationRepository.saveAndFlush(conversation);
    }

    private void persistMessage(UUID conversationId, ConversationMessageRole role, String content) {
        ConversationMessage message = new ConversationMessage();
        message.setConversationId(conversationId);
        message.setRole(role);
        message.setContent(content);
        conversationMessageRepository.saveAndFlush(message);
    }

    private void persistUsage(UUID organizationId, UUID agentId, int tokens, UsageRequestStatus status) {
        LlmUsageRecord record = new LlmUsageRecord();
        record.setOrganizationId(organizationId);
        record.setAgentId(agentId);
        record.setProvider(LlmProviderType.ANTHROPIC);
        record.setModel("claude-sonnet-5");
        record.setInputTokens(tokens / 2);
        record.setOutputTokens(tokens - tokens / 2);
        record.setTotalTokens(tokens);
        record.setStatus(status);
        usageRecordRepository.saveAndFlush(record);
    }

    @Test
    void statsReflectCorrectAggregates() throws Exception {
        String ownerToken = registerAndLogin("statsowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Stats Org");
        AgentResponse agent = createAgent(ownerToken, org.id(), "Stats Agent");

        Conversation active = persistConversation(org.id(), agent.id(), ConversationStatus.ACTIVE);
        Conversation closed = persistConversation(org.id(), agent.id(), ConversationStatus.CLOSED);
        persistMessage(active.getId(), ConversationMessageRole.USER, "hi");
        persistMessage(active.getId(), ConversationMessageRole.ASSISTANT, "hello");
        persistMessage(closed.getId(), ConversationMessageRole.USER, "bye");

        persistUsage(org.id(), agent.id(), 30, UsageRequestStatus.SUCCESS);
        persistUsage(org.id(), agent.id(), 20, UsageRequestStatus.SUCCESS);
        persistUsage(org.id(), agent.id(), 0, UsageRequestStatus.FAILURE);

        mockMvc.perform(get("/api/organizations/" + org.id() + "/agents/" + agent.id() + "/stats")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.agentId").value(agent.id().toString()))
                .andExpect(jsonPath("$.totalConversations").value(2))
                .andExpect(jsonPath("$.activeConversations").value(1))
                .andExpect(jsonPath("$.totalMessages").value(3))
                .andExpect(jsonPath("$.totalTokens").value(50))
                .andExpect(jsonPath("$.successfulRequests").value(2))
                .andExpect(jsonPath("$.failedRequests").value(1));
    }

    @Test
    void statsCrossTenantAccessRejected() throws Exception {
        String ownerAToken = registerAndLogin("statsownerA" + UUID.randomUUID(), "password123");
        OrganizationResponse orgA = createOrganization(ownerAToken, "Stats Org A");
        AgentResponse agentA = createAgent(ownerAToken, orgA.id(), "Stats Agent A");

        String ownerBToken = registerAndLogin("statsownerB" + UUID.randomUUID(), "password123");
        OrganizationResponse orgB = createOrganization(ownerBToken, "Stats Org B");

        mockMvc.perform(get("/api/organizations/" + orgB.id() + "/agents/" + agentA.id() + "/stats")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void embedConfigReturnsOnlySafeFields() throws Exception {
        String ownerToken = registerAndLogin("embedowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Embed Org");
        AgentResponse agent = createAgent(ownerToken, org.id(), "Embed Agent");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/agents/" + agent.id() + "/embed-config")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.agentId").value(agent.id().toString()))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.systemPrompt").doesNotExist())
                .andExpect(jsonPath("$.provider").doesNotExist())
                .andExpect(jsonPath("$.model").doesNotExist())
                .andExpect(jsonPath("$.temperature").doesNotExist())
                .andExpect(jsonPath("$.maxTokens").doesNotExist())
                .andExpect(jsonPath("$.organizationId").doesNotExist());
    }

    @Test
    void embedConfigEnabledReflectsAgentStatus() throws Exception {
        String ownerToken = registerAndLogin("embedowner2" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Embed Status Org");
        AgentResponse agent = createAgent(ownerToken, org.id(), "Embed Status Agent");

        mockMvc.perform(patch("/api/organizations/" + org.id() + "/agents/" + agent.id() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"INACTIVE\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/organizations/" + org.id() + "/agents/" + agent.id() + "/embed-config")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));
    }
}
