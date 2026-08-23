package com.aiagent.platform.widget;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.User;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.rbac.RoleRepository;
import com.aiagent.platform.widget.dto.UpdateWidgetConfigRequest;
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
class WidgetAdminApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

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

    private String addMemberWithRole(String ownerToken, UUID organizationId, String username, String roleName)
            throws Exception {
        String memberToken = registerAndLogin(username, "password123");
        User user = userRepository.findByEmail(username + "@example.com").orElseThrow();
        UUID roleId = roleRepository.findByOrganizationIdIsNullAndName(roleName).orElseThrow().getId();

        mockMvc.perform(post("/api/organizations/" + organizationId + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(user.getNumericId(), roleId))))
                .andExpect(status().isCreated());
        return memberToken;
    }

    private AgentResponse createAgent(String accessToken, UUID organizationId, String name) throws Exception {
        CreateAgentRequest request = new CreateAgentRequest(
                name, "A helpful assistant", "You are helpful.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 1024);
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AgentResponse.class);
    }

    private UpdateWidgetConfigRequest validUpdateRequest() {
        return new UpdateWidgetConfigRequest(
                "Chat with Acme", "Hi! How can we help?", WidgetLauncherPosition.BOTTOM_RIGHT, "#FF5733",
                "Ask us anything...", null, null);
    }

    private record Fixture(String ownerToken, OrganizationResponse org, AgentResponse agent) {
    }

    private Fixture setUp(String slug) throws Exception {
        String ownerToken = registerAndLogin("widgetowner" + slug + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Widget Org " + slug);
        AgentResponse agent = createAgent(ownerToken, org.id(), "Widget Agent " + slug);
        return new Fixture(ownerToken, org, agent);
    }

    // ---- get (default / not configured) ----

    @Test
    void getWidgetBeforeAnyConfigurationReturnsUnconfiguredDefaults() throws Exception {
        Fixture fx = setUp("default");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/widget")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.agentId").value(fx.agent().id().toString()))
                .andExpect(jsonPath("$.configured").value(false))
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.publicId").doesNotExist())
                .andExpect(jsonPath("$.embedSnippet").doesNotExist())
                .andExpect(jsonPath("$.title").value("Chat with us"));
    }

    // ---- create / update (upsert) ----

    @Test
    void firstUpdateCreatesTheWidgetAndMintsAPublicId() throws Exception {
        Fixture fx = setUp("create");

        mockMvc.perform(patch("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/widget")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validUpdateRequest())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.publicId").exists())
                .andExpect(jsonPath("$.title").value("Chat with Acme"))
                .andExpect(jsonPath("$.welcomeMessage").value("Hi! How can we help?"))
                .andExpect(jsonPath("$.themeColor").value("#FF5733"))
                .andExpect(jsonPath("$.embedSnippet").value(org.hamcrest.Matchers.containsString("data-widget-id=")))
                .andExpect(jsonPath("$.enabled").value(false));
    }

    @Test
    void publicIdIsDistinctFromBothAgentIdAndOrganizationId() throws Exception {
        Fixture fx = setUp("distinct");

        MvcResult result = mockMvc.perform(
                        patch("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/widget")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(validUpdateRequest())))
                .andExpect(status().isOk())
                .andReturn();

        String publicId = objectMapper.readTree(result.getResponse().getContentAsString()).get("publicId").asText();
        assertThat(publicId).isNotEqualTo(fx.agent().id().toString());
        assertThat(publicId).isNotEqualTo(fx.org().id().toString());
    }

    @Test
    void secondUpdateModifiesTheSameWidgetRowRatherThanCreatingAnother() throws Exception {
        Fixture fx = setUp("upsert");
        String path = "/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/widget";

        MvcResult first = mockMvc.perform(patch(path)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validUpdateRequest())))
                .andExpect(status().isOk())
                .andReturn();
        String firstPublicId = objectMapper.readTree(first.getResponse().getContentAsString()).get("publicId").asText();

        UpdateWidgetConfigRequest secondUpdate = new UpdateWidgetConfigRequest(
                "Renamed Widget", "New welcome", WidgetLauncherPosition.BOTTOM_LEFT, "#00FF00", "New placeholder", null, null);
        MvcResult second = mockMvc.perform(patch(path)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(secondUpdate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Renamed Widget"))
                .andExpect(jsonPath("$.launcherPosition").value("BOTTOM_LEFT"))
                .andReturn();
        String secondPublicId = objectMapper.readTree(second.getResponse().getContentAsString()).get("publicId").asText();

        assertThat(secondPublicId).isEqualTo(firstPublicId);
    }

    @Test
    void updateRejectsAnInvalidHexThemeColor() throws Exception {
        Fixture fx = setUp("badcolor");
        UpdateWidgetConfigRequest bad = new UpdateWidgetConfigRequest(
                "Title", null, WidgetLauncherPosition.BOTTOM_RIGHT, "not-a-color", "Placeholder", null, null);

        mockMvc.perform(patch("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/widget")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(bad)))
                .andExpect(status().isBadRequest());
    }

    // ---- enable / disable ----

    @Test
    void enableTogglesEnabledTrueAndCreatesTheRowIfMissing() throws Exception {
        Fixture fx = setUp("enable");

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/widget/enable")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.publicId").exists());
    }

    @Test
    void disableTogglesEnabledFalse() throws Exception {
        Fixture fx = setUp("disable");
        String base = "/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/widget";

        mockMvc.perform(post(base + "/enable").header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));

        mockMvc.perform(post(base + "/disable").header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));
    }

    // ---- organization authorization ----

    @Test
    void memberWithAgentManagePermissionCanUpdateWidget() throws Exception {
        Fixture fx = setUp("memberwrite");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "member" + UUID.randomUUID(), "MEMBER");

        mockMvc.perform(patch("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/widget")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validUpdateRequest())))
                .andExpect(status().isOk());
    }

    @Test
    void viewerCanReadButCannotUpdateWidget() throws Exception {
        Fixture fx = setUp("viewer");
        String viewerToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "viewer" + UUID.randomUUID(), "VIEWER");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/widget")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/widget")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validUpdateRequest())))
                .andExpect(status().isForbidden());
    }

    @Test
    void viewerCannotEnableWidget() throws Exception {
        Fixture fx = setUp("viewerenable");
        String viewerToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "viewer" + UUID.randomUUID(), "VIEWER");

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/widget/enable")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void nonMemberCannotReadOrWriteWidget() throws Exception {
        Fixture fx = setUp("nonmember");
        String outsiderToken = registerAndLogin("outsider" + UUID.randomUUID(), "password123");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/widget")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(patch("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/widget")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validUpdateRequest())))
                .andExpect(status().isNotFound());
    }

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        Fixture fx = setUp("unauth");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/widget"))
                .andExpect(status().isUnauthorized());
    }

    // ---- cross-tenant ----

    @Test
    void crossTenantAgentIdIsTreatedAsNotFound() throws Exception {
        Fixture fxA = setUp("crossa");
        Fixture fxB = setUp("crossb");

        // fxA's owner tries to reach fxB's agent's widget via fxA's own organizationId in the path.
        mockMvc.perform(get("/api/organizations/" + fxA.org().id() + "/agents/" + fxB.agent().id() + "/widget")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fxA.ownerToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    void crossTenantOrganizationIdWithForeignAgentIsTreatedAsNotFound() throws Exception {
        Fixture fxA = setUp("crossorga");
        Fixture fxB = setUp("crossorgb");

        // fxB's own owner (a real member of org B) tries org A's id with agent B's id -- neither
        // agent B belongs to org A nor is fxB's owner a member of org A, so this must 404, not 403.
        mockMvc.perform(get("/api/organizations/" + fxA.org().id() + "/agents/" + fxB.agent().id() + "/widget")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fxB.ownerToken()))
                .andExpect(status().isNotFound());
    }
}
