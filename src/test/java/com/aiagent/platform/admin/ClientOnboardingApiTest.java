package com.aiagent.platform.admin;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.admin.dto.AcceptInvitationRequest;
import com.aiagent.platform.admin.dto.CreateClientRequest;
import com.aiagent.platform.auth.PlatformRole;
import com.aiagent.platform.auth.User;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** End-to-end ADMIN-creates-CLIENT onboarding: create client -> invitation -> accept -> login -> Client UI routing (verified via /api/auth/me and organization membership). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ClientOnboardingApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ClientInvitationRepository clientInvitationRepository;

    @MockitoBean
    private ClientInvitationEmailSender clientInvitationEmailSender;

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

    private String registerAdminAndLogin(String username, String password) throws Exception {
        String token = registerAndLogin(username, password);
        User user = userRepository.findByEmail(username + "@example.com").orElseThrow();
        user.setPlatformRole(PlatformRole.ADMIN);
        userRepository.saveAndFlush(user);
        return token;
    }

    @Test
    void fullOnboardingFlow_createClient_acceptInvitation_login_clientUiRouting() throws Exception {
        String adminToken = registerAdminAndLogin("adminuser" + UUID.randomUUID(), "password123");
        String clientEmail = "hospital" + UUID.randomUUID() + "@example.com";

        MvcResult createResult = mockMvc.perform(post("/api/admin/clients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateClientRequest("ABC Hospital", clientEmail))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.businessName").value("ABC Hospital"))
                .andExpect(jsonPath("$.invitationStatus").value("PENDING"))
                .andReturn();
        UUID organizationId = UUID.fromString(
                objectMapper.readTree(createResult.getResponse().getContentAsString()).get("organizationId").asString());

        ArgumentCaptor<String> tokenCaptor = ArgumentCaptor.forClass(String.class);
        verify(clientInvitationEmailSender).sendClientInvitationEmail(any(ClientInvitation.class), tokenCaptor.capture());
        String rawInvitationToken = tokenCaptor.getValue();

        // accepting activates the account
        mockMvc.perform(post("/api/auth/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AcceptInvitationRequest(rawInvitationToken, "clientPassword1"))))
                .andExpect(status().isOk());

        // the client logs in through the exact same, unchanged /api/auth/login every user uses
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(clientEmail, "clientPassword1"))))
                .andExpect(status().isOk())
                .andReturn();
        AuthTokenResponse clientTokens =
                objectMapper.readValue(loginResult.getResponse().getContentAsString(), AuthTokenResponse.class);

        // Client UI routing: platformRole is CLIENT, never ADMIN
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + clientTokens.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.platformRole").value("CLIENT"))
                .andExpect(jsonPath("$.email").value(clientEmail));

        // correct organization, correct (OWNER) organization role
        mockMvc.perform(get("/api/organizations").header(HttpHeaders.AUTHORIZATION, "Bearer " + clientTokens.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(organizationId.toString()))
                .andExpect(jsonPath("$[0].name").value("ABC Hospital"));

        // two members now: the creating ADMIN (org-scoped ADMIN role, see this class's own
        // Javadoc on why -- it's what makes "Open Client" work) and the activated client (OWNER)
        MvcResult membersResult = mockMvc.perform(get("/api/organizations/" + organizationId + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + clientTokens.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andReturn();
        var members = objectMapper.readTree(membersResult.getResponse().getContentAsString());
        var roleNames = new java.util.HashSet<String>();
        for (var member : members) {
            roleNames.add(member.get("roleName").asString());
        }
        org.assertj.core.api.Assertions.assertThat(roleNames).containsExactlyInAnyOrder("ADMIN", "OWNER");

        // client cannot access admin routes
        mockMvc.perform(get("/api/admin/clients").header(HttpHeaders.AUTHORIZATION, "Bearer " + clientTokens.accessToken()))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminWhoCreatedAClientCanOpenItsOrganizationScopedRoutes_withoutBeingLoggedInAsTheClient() throws Exception {
        String adminToken = registerAdminAndLogin("openclientadmin" + UUID.randomUUID(), "password123");
        MvcResult createResult = mockMvc.perform(post("/api/admin/clients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateClientRequest("Open Client Biz", "openclientbiz" + UUID.randomUUID() + "@example.com"))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID organizationId = UUID.fromString(
                objectMapper.readTree(createResult.getResponse().getContentAsString()).get("organizationId").asString());

        // the ADMIN's own token (never a client credential) can open the real organization-scoped
        // route tree, with an organization-level ADMIN role -- section 28's "Open Client"
        mockMvc.perform(get("/api/organizations/" + organizationId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Open Client Biz"));

        mockMvc.perform(get("/api/organizations/" + organizationId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    @Test
    void adminCanListAndViewClientDetail() throws Exception {
        String adminToken = registerAdminAndLogin("listadmin" + UUID.randomUUID(), "password123");
        String clientEmail = "clinic" + UUID.randomUUID() + "@example.com";

        mockMvc.perform(post("/api/admin/clients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateClientRequest("City Clinic", clientEmail))))
                .andExpect(status().isCreated());

        MvcResult listResult = mockMvc.perform(get("/api/admin/clients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        var clients = objectMapper.readTree(listResult.getResponse().getContentAsString());
        UUID organizationId = null;
        for (var client : clients) {
            if (client.get("businessName").asString().equals("City Clinic")) {
                organizationId = UUID.fromString(client.get("organizationId").asString());
            }
        }
        org.junit.jupiter.api.Assertions.assertNotNull(organizationId, "City Clinic should appear in the admin client list");

        mockMvc.perform(get("/api/admin/clients/" + organizationId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.businessName").value("City Clinic"))
                .andExpect(jsonPath("$.plan").value("FREE"))
                .andExpect(jsonPath("$.agentCount").value(0))
                .andExpect(jsonPath("$.whatsappConnected").value(false))
                .andExpect(jsonPath("$.instagramConnected").value(false))
                .andExpect(jsonPath("$.voiceConnected").value(false));
    }

    @Test
    void creatingAClientForAnEmailThatAlreadyHasAnAccountIsRejected() throws Exception {
        String adminToken = registerAdminAndLogin("dupadmin" + UUID.randomUUID(), "password123");
        String existingUsername = "existinguser" + UUID.randomUUID();
        registerAndLogin(existingUsername, "password123");

        mockMvc.perform(post("/api/admin/clients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateClientRequest("Some Business", existingUsername + "@example.com"))))
                .andExpect(status().isConflict());
    }

    @Test
    void invalidInputIsRejected_blankBusinessNameAndMalformedEmail() throws Exception {
        String adminToken = registerAdminAndLogin("validationadmin" + UUID.randomUUID(), "password123");

        mockMvc.perform(post("/api/admin/clients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateClientRequest("", "not-an-email"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unauthenticatedAdminApiCallsAreRejected() throws Exception {
        mockMvc.perform(get("/api/admin/clients")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/admin/clients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateClientRequest("X", "x@example.com"))))
                .andExpect(status().isUnauthorized());
    }
}
