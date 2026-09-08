package com.aiagent.platform.conversation;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.llm.LlmProviderType;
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
class ConversationAdminApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ConversationRepository conversationRepository;

    @Autowired
    private ConversationMessageRepository conversationMessageRepository;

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

    @Test
    void memberCanListAndViewConversations() throws Exception {
        String ownerToken = registerAndLogin("convowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Conversation Org");
        AgentResponse agent = createAgent(ownerToken, org.id(), "Conv Agent");

        Conversation conversation = persistConversation(org.id(), agent.id(), ConversationStatus.ACTIVE);
        persistMessage(conversation.getId(), ConversationMessageRole.USER, "Hello");
        persistMessage(conversation.getId(), ConversationMessageRole.ASSISTANT, "Hi there");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/conversations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(conversation.getId().toString()))
                // Phase R1: the client-mode conversation list needs channel + customerId to show
                // "Website visitor" / "View customer" instead of a raw id.
                .andExpect(jsonPath("$.content[0].channel").value("WEB"))
                .andExpect(jsonPath("$.content[0].customerId").value(nullValue()))
                .andExpect(jsonPath("$.totalElements").value(1));

        mockMvc.perform(get("/api/organizations/" + org.id() + "/conversations/" + conversation.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(conversation.getId().toString()))
                .andExpect(jsonPath("$.messages.length()").value(2))
                .andExpect(jsonPath("$.messages[0].content").value("Hello"))
                .andExpect(jsonPath("$.messages[0].role").value("USER"))
                .andExpect(jsonPath("$.messages[1].content").value("Hi there"))
                .andExpect(jsonPath("$.messages[1].role").value("ASSISTANT"));
    }

    @Test
    void crossTenantConversationReturnsNotFound() throws Exception {
        String ownerAToken = registerAndLogin("convownerA" + UUID.randomUUID(), "password123");
        OrganizationResponse orgA = createOrganization(ownerAToken, "Conv Org A");
        AgentResponse agentA = createAgent(ownerAToken, orgA.id(), "Agent A");
        Conversation conversationInA = persistConversation(orgA.id(), agentA.id(), ConversationStatus.ACTIVE);

        String ownerBToken = registerAndLogin("convownerB" + UUID.randomUUID(), "password123");
        OrganizationResponse orgB = createOrganization(ownerBToken, "Conv Org B");

        // ownerB is a legitimate member of orgB, but conversationInA belongs to orgA
        mockMvc.perform(get("/api/organizations/" + orgB.id() + "/conversations/" + conversationInA.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isNotFound());

        // a non-member of orgA entirely also gets 404 on the list endpoint
        mockMvc.perform(get("/api/organizations/" + orgA.id() + "/conversations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void filteringByAgentStatusAndDateRangeWorks() throws Exception {
        String ownerToken = registerAndLogin("convfilter" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Conv Filter Org");
        AgentResponse agentOne = createAgent(ownerToken, org.id(), "Filter Agent One");
        AgentResponse agentTwo = createAgent(ownerToken, org.id(), "Filter Agent Two");

        persistConversation(org.id(), agentOne.id(), ConversationStatus.ACTIVE);
        persistConversation(org.id(), agentOne.id(), ConversationStatus.CLOSED);
        persistConversation(org.id(), agentTwo.id(), ConversationStatus.ACTIVE);

        mockMvc.perform(get("/api/organizations/" + org.id() + "/conversations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .param("agentId", agentOne.id().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(get("/api/organizations/" + org.id() + "/conversations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(get("/api/organizations/" + org.id() + "/conversations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .param("agentId", agentOne.id().toString())
                        .param("status", "CLOSED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));

        LocalDateTime tomorrow = LocalDateTime.now().plusDays(1);
        mockMvc.perform(get("/api/organizations/" + org.id() + "/conversations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .param("from", tomorrow.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void paginationWorks() throws Exception {
        String ownerToken = registerAndLogin("convpage" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Conv Page Org");
        AgentResponse agent = createAgent(ownerToken, org.id(), "Page Agent");

        for (int i = 0; i < 5; i++) {
            persistConversation(org.id(), agent.id(), ConversationStatus.ACTIVE);
        }

        mockMvc.perform(get("/api/organizations/" + org.id() + "/conversations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3));
    }
}
