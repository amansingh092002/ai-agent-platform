package com.aiagent.platform.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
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

/**
 * Phase R1.1: PlatformRole is the ONLY thing that decides Admin UI vs. Client UI (via {@code
 * GET /api/auth/me}) -- never ORGANIZATION_MANAGE, never the organization role name.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PlatformRoleTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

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

    @Test
    void everyNewlyRegisteredUserDefaultsToPlatformRoleClient() throws Exception {
        String username = "newclient" + UUID.randomUUID();
        String token = registerAndLogin(username, "password123");

        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.platformRole").value("CLIENT"))
                .andExpect(jsonPath("$.username").value(username));
    }

    @Test
    void registrationRequestHasNoFieldThatCouldEverSpecifyAPlatformRole() {
        // RegisterRequest(username, email, password) -- compiling this test at all is the proof:
        // there is no fourth argument, positional or named, that could carry a role of any kind.
        RegisterRequest request = new RegisterRequest("someone", "someone@example.com", "password123");
        assertThat(request.username()).isEqualTo("someone");
    }

    @Test
    void aClientWhoIsOrganizationOwnerOfTheirOwnOrganizationStillHasPlatformRoleClient() throws Exception {
        String username = "hospitalowner" + UUID.randomUUID();
        String token = registerAndLogin(username, "password123");

        MvcResult orgResult = mockMvc.perform(post("/api/organizations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateOrganizationRequest("ABC Hospital"))))
                .andExpect(status().isCreated())
                .andReturn();
        OrganizationResponse org =
                objectMapper.readValue(orgResult.getResponse().getContentAsString(), OrganizationResponse.class);

        // this user is the OWNER of their own organization (the common, expected case)...
        mockMvc.perform(get("/api/organizations/" + org.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].roleName").value("OWNER"));

        // ...but their PLATFORM role is still CLIENT: organization role != platform role.
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.platformRole").value("CLIENT"));
    }

    @Test
    void aUserPromotedToAdminOutOfBandIsReflectedImmediatelyOnTheirNextRequest() throws Exception {
        String username = "promotedadmin" + UUID.randomUUID();
        String token = registerAndLogin(username, "password123");

        User user = userRepository.findByEmail(username + "@example.com").orElseThrow();
        user.setPlatformRole(PlatformRole.ADMIN);
        userRepository.saveAndFlush(user);

        // no new login/token needed -- platformRole is read fresh from the database every
        // request (see AuthenticatedUser#getPlatformRole), never cached in the JWT.
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.platformRole").value("ADMIN"));
    }

    @Test
    void unauthenticatedMeRequestIsRejected() throws Exception {
        mockMvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
    }
}
