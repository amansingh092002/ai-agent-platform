package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.rbac.RoleRepository;
import com.aiagent.platform.tool.dto.AgentToolResponse;
import com.aiagent.platform.tool.dto.AvailableToolResponse;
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

/**
 * Covers Phase D's per-agent tool enablement API: the available-tools catalog, enabling/disabling
 * via both PUT (full replace) and PATCH (single tool), unknown-tool-name rejection (a frontend
 * request naming a real tool that isn't registered must fail, never silently succeed), RBAC
 * (VIEWER can read, cannot write), cross-tenant agent scoping, and persistence across requests.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AgentToolApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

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

    private String addMemberWithRole(String ownerToken, UUID organizationId, String username, String roleName) throws Exception {
        String memberToken = registerAndLogin(username);
        long numericId = userRepository.findByEmail(username + "@example.com").orElseThrow().getNumericId();
        UUID roleId = roleRepository.findByOrganizationIdIsNullAndName(roleName).orElseThrow().getId();
        mockMvc.perform(post("/api/organizations/" + organizationId + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(numericId, roleId))))
                .andExpect(status().isCreated());
        return memberToken;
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

    private record Fixture(String ownerToken, OrganizationResponse org, AgentResponse agent) {
    }

    private Fixture setUp(String slug) throws Exception {
        String ownerToken = registerAndLogin("atowner" + slug + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Agent Tool Org " + slug);
        AgentResponse agent = createAgent(ownerToken, org.id(), "Agent Tool Agent " + slug);
        return new Fixture(ownerToken, org, agent);
    }

    private List<AvailableToolResponse> listAvailable(String token, UUID orgId, UUID agentId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/organizations/" + orgId + "/agents/" + agentId + "/available-tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(
                result.getResponse().getContentAsString(),
                TypeFactory.createDefaultInstance().constructCollectionType(List.class, AvailableToolResponse.class));
    }

    private List<AgentToolResponse> listConfigured(String token, UUID orgId, UUID agentId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/organizations/" + orgId + "/agents/" + agentId + "/tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(
                result.getResponse().getContentAsString(),
                TypeFactory.createDefaultInstance().constructCollectionType(List.class, AgentToolResponse.class));
    }

    @Test
    void aNewAgentHasEveryRegisteredToolListedAsDisabledByDefault() throws Exception {
        Fixture fx = setUp("newagent");

        List<AvailableToolResponse> available = listAvailable(fx.ownerToken(), fx.org().id(), fx.agent().id());

        assertThat(available).isNotEmpty();
        assertThat(available).allMatch(tool -> !tool.enabled());
        assertThat(available).extracting(AvailableToolResponse::toolName).contains("search_knowledge_base", "capture_lead", "check_availability", "book_appointment");
        assertThat(listConfigured(fx.ownerToken(), fx.org().id(), fx.agent().id())).isEmpty();
    }

    @Test
    void ownerCanEnableARegisteredToolViaPut() throws Exception {
        Fixture fx = setUp("enable");

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tools\":[{\"toolName\":\"search_knowledge_base\",\"enabled\":true,\"configurationJson\":null}]}"))
                .andExpect(status().isOk());

        List<AgentToolResponse> configured = listConfigured(fx.ownerToken(), fx.org().id(), fx.agent().id());
        assertThat(configured).hasSize(1);
        assertThat(configured.get(0).toolName()).isEqualTo("search_knowledge_base");
        assertThat(configured.get(0).enabled()).isTrue();

        List<AvailableToolResponse> available = listAvailable(fx.ownerToken(), fx.org().id(), fx.agent().id());
        assertThat(available).filteredOn(t -> t.toolName().equals("search_knowledge_base")).extracting(AvailableToolResponse::enabled).containsExactly(true);
    }

    @Test
    void enablingATotallyUnregisteredToolNameIsRejected() throws Exception {
        Fixture fx = setUp("unknown");

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tools\":[{\"toolName\":\"delete_database\",\"enabled\":true,\"configurationJson\":null}]}"))
                .andExpect(status().isNotFound());

        // Nothing was persisted as a side effect of the rejected request.
        assertThat(listConfigured(fx.ownerToken(), fx.org().id(), fx.agent().id())).isEmpty();
    }

    @Test
    void patchingAnUnregisteredToolNameIsRejected() throws Exception {
        Fixture fx = setUp("patchunknown");

        mockMvc.perform(patch("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/tools/delete_database")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void patchCanToggleASingleToolWithoutAffectingOthers() throws Exception {
        Fixture fx = setUp("patch");
        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tools\":[{\"toolName\":\"search_knowledge_base\",\"enabled\":true,\"configurationJson\":null},"
                                + "{\"toolName\":\"capture_lead\",\"enabled\":true,\"configurationJson\":null}]}"))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/tools/capture_lead")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk());

        List<AgentToolResponse> configured = listConfigured(fx.ownerToken(), fx.org().id(), fx.agent().id());
        assertThat(configured).filteredOn(t -> t.toolName().equals("search_knowledge_base")).extracting(AgentToolResponse::enabled).containsExactly(true);
        assertThat(configured).filteredOn(t -> t.toolName().equals("capture_lead")).extracting(AgentToolResponse::enabled).containsExactly(false);
    }

    @Test
    void rePuttingTheSameEnabledToolIsIdempotentAndDoesNotCreateADuplicateRow() throws Exception {
        Fixture fx = setUp("duplicate");
        String body = "{\"tools\":[{\"toolName\":\"search_knowledge_base\",\"enabled\":true,\"configurationJson\":null}]}";

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/tools")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isOk());
        }

        assertThat(listConfigured(fx.ownerToken(), fx.org().id(), fx.agent().id())).hasSize(1);
    }

    @Test
    void disablingAToolViaPutRemovesItFromTheConfiguredList() throws Exception {
        Fixture fx = setUp("disable");
        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tools\":[{\"toolName\":\"search_knowledge_base\",\"enabled\":true,\"configurationJson\":null}]}"))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tools\":[]}"))
                .andExpect(status().isOk());

        assertThat(listConfigured(fx.ownerToken(), fx.org().id(), fx.agent().id())).isEmpty();
        List<AvailableToolResponse> available = listAvailable(fx.ownerToken(), fx.org().id(), fx.agent().id());
        assertThat(available).allMatch(t -> !t.enabled());
    }

    @Test
    void aViewerCanReadButCannotEnableTools() throws Exception {
        Fixture fx = setUp("viewer");
        String viewerToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "atviewer" + UUID.randomUUID(), "VIEWER");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/available-tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tools\":[{\"toolName\":\"search_knowledge_base\",\"enabled\":true,\"configurationJson\":null}]}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/tools/search_knowledge_base")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void crossTenantAgentIdIsTreatedAsNotFound() throws Exception {
        Fixture fxA = setUp("crossa");
        Fixture fxB = setUp("crossb");

        mockMvc.perform(get("/api/organizations/" + fxA.org().id() + "/agents/" + fxB.agent().id() + "/tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fxA.ownerToken()))
                .andExpect(status().isNotFound());

        mockMvc.perform(put("/api/organizations/" + fxA.org().id() + "/agents/" + fxB.agent().id() + "/tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fxA.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tools\":[{\"toolName\":\"search_knowledge_base\",\"enabled\":true,\"configurationJson\":null}]}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        Fixture fx = setUp("unauth");
        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/tools"))
                .andExpect(status().isUnauthorized());
    }
}
