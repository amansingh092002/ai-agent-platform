package com.aiagent.platform.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.knowledge.dto.CreateKnowledgeBaseRequest;
import com.aiagent.platform.knowledge.dto.KnowledgeBaseResponse;
import com.aiagent.platform.knowledge.dto.UpdateAgentKnowledgeBasesRequest;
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

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AgentKnowledgeBaseApiTest {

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
        CreateAgentRequest request = new CreateAgentRequest(
                name, "d", "You are helpful.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 1024);
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AgentResponse.class);
    }

    private KnowledgeBaseResponse createKnowledgeBase(String accessToken, UUID organizationId, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateKnowledgeBaseRequest(name, null))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), KnowledgeBaseResponse.class);
    }

    private record Fixture(String ownerToken, OrganizationResponse org, AgentResponse agent) {
    }

    private Fixture setUp(String slug) throws Exception {
        String ownerToken = registerAndLogin("akbowner" + slug + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "AKB Org " + slug);
        AgentResponse agent = createAgent(ownerToken, org.id(), "AKB Agent " + slug);
        return new Fixture(ownerToken, org, agent);
    }

    private List<KnowledgeBaseResponse> listAgentKbs(String token, UUID orgId, UUID agentId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/organizations/" + orgId + "/agents/" + agentId + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(
                result.getResponse().getContentAsString(),
                TypeFactory.createDefaultInstance().constructCollectionType(List.class, KnowledgeBaseResponse.class));
    }

    @Test
    void newAgentHasNoKnowledgeBasesAttached() throws Exception {
        Fixture fx = setUp("empty");
        assertThat(listAgentKbs(fx.ownerToken(), fx.org().id(), fx.agent().id())).isEmpty();
    }

    @Test
    void ownerCanAttachOneKnowledgeBaseToAnAgent() throws Exception {
        Fixture fx = setUp("attach");
        KnowledgeBaseResponse kb = createKnowledgeBase(fx.ownerToken(), fx.org().id(), "KB1");

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateAgentKnowledgeBasesRequest(List.of(kb.id())))))
                .andExpect(status().isOk());

        List<KnowledgeBaseResponse> attached = listAgentKbs(fx.ownerToken(), fx.org().id(), fx.agent().id());
        assertThat(attached).extracting(KnowledgeBaseResponse::id).containsExactly(kb.id());
    }

    @Test
    void anAgentCanUseMultipleKnowledgeBasesSimultaneously() throws Exception {
        Fixture fx = setUp("multi");
        KnowledgeBaseResponse kb1 = createKnowledgeBase(fx.ownerToken(), fx.org().id(), "KB1");
        KnowledgeBaseResponse kb2 = createKnowledgeBase(fx.ownerToken(), fx.org().id(), "KB2");

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateAgentKnowledgeBasesRequest(List.of(kb1.id(), kb2.id())))))
                .andExpect(status().isOk());

        assertThat(listAgentKbs(fx.ownerToken(), fx.org().id(), fx.agent().id()))
                .extracting(KnowledgeBaseResponse::id)
                .containsExactlyInAnyOrder(kb1.id(), kb2.id());
    }

    @Test
    void oneKnowledgeBaseCanBeReusedByMultipleAgents() throws Exception {
        Fixture fx = setUp("reuse");
        AgentResponse secondAgent = createAgent(fx.ownerToken(), fx.org().id(), "Second Agent");
        KnowledgeBaseResponse kb = createKnowledgeBase(fx.ownerToken(), fx.org().id(), "Shared KB");

        for (UUID agentId : List.of(fx.agent().id(), secondAgent.id())) {
            mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/agents/" + agentId + "/knowledge-bases")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateAgentKnowledgeBasesRequest(List.of(kb.id())))))
                    .andExpect(status().isOk());
        }

        assertThat(listAgentKbs(fx.ownerToken(), fx.org().id(), fx.agent().id())).extracting(KnowledgeBaseResponse::id).containsExactly(kb.id());
        assertThat(listAgentKbs(fx.ownerToken(), fx.org().id(), secondAgent.id())).extracting(KnowledgeBaseResponse::id).containsExactly(kb.id());
    }

    @Test
    void replacingTheSetDetachesAnythingNotInTheNewList() throws Exception {
        Fixture fx = setUp("replace");
        KnowledgeBaseResponse kb1 = createKnowledgeBase(fx.ownerToken(), fx.org().id(), "KB1");
        KnowledgeBaseResponse kb2 = createKnowledgeBase(fx.ownerToken(), fx.org().id(), "KB2");

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateAgentKnowledgeBasesRequest(List.of(kb1.id(), kb2.id())))))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateAgentKnowledgeBasesRequest(List.of(kb2.id())))))
                .andExpect(status().isOk());

        assertThat(listAgentKbs(fx.ownerToken(), fx.org().id(), fx.agent().id())).extracting(KnowledgeBaseResponse::id).containsExactly(kb2.id());
    }

    @Test
    void emptyListDetachesEveryKnowledgeBase() throws Exception {
        Fixture fx = setUp("detachall");
        KnowledgeBaseResponse kb = createKnowledgeBase(fx.ownerToken(), fx.org().id(), "KB1");
        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateAgentKnowledgeBasesRequest(List.of(kb.id())))))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateAgentKnowledgeBasesRequest(List.of()))))
                .andExpect(status().isOk());

        assertThat(listAgentKbs(fx.ownerToken(), fx.org().id(), fx.agent().id())).isEmpty();
    }

    // ---- cross-tenant ----

    @Test
    void anAgentCannotBeAttachedToAnotherOrganizationsKnowledgeBase() throws Exception {
        Fixture fxA = setUp("crossa");
        Fixture fxB = setUp("crossb");
        KnowledgeBaseResponse kbB = createKnowledgeBase(fxB.ownerToken(), fxB.org().id(), "Org B KB");

        mockMvc.perform(put("/api/organizations/" + fxA.org().id() + "/agents/" + fxA.agent().id() + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fxA.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateAgentKnowledgeBasesRequest(List.of(kbB.id())))))
                .andExpect(status().isNotFound());

        // Nothing was attached as a side effect of the rejected request.
        assertThat(listAgentKbs(fxA.ownerToken(), fxA.org().id(), fxA.agent().id())).isEmpty();
    }

    @Test
    void crossTenantAgentIdIsTreatedAsNotFound() throws Exception {
        Fixture fxA = setUp("crossagenta");
        Fixture fxB = setUp("crossagentb");

        mockMvc.perform(get("/api/organizations/" + fxA.org().id() + "/agents/" + fxB.agent().id() + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fxA.ownerToken()))
                .andExpect(status().isNotFound());
    }

    // ---- organization authorization ----

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        Fixture fx = setUp("unauth");
        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/knowledge-bases"))
                .andExpect(status().isUnauthorized());
    }
}
