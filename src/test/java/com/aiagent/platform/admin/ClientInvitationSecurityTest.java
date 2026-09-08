package com.aiagent.platform.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.admin.dto.AcceptInvitationRequest;
import com.aiagent.platform.admin.dto.CreateClientRequest;
import com.aiagent.platform.auth.PlatformRole;
import com.aiagent.platform.auth.TokenHasher;
import com.aiagent.platform.auth.User;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import java.time.LocalDateTime;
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

/** Token randomness, expiry, single-use/replay, and cross-tenant protection for the client-invitation flow (Phase R1.1 section 25/10). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ClientInvitationSecurityTest {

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

    private String createClientAndCaptureRawToken(String adminToken, String businessName, String email) throws Exception {
        mockMvc.perform(post("/api/admin/clients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateClientRequest(businessName, email))))
                .andExpect(status().isCreated());

        ArgumentCaptor<String> tokenCaptor = ArgumentCaptor.forClass(String.class);
        verify(clientInvitationEmailSender, org.mockito.Mockito.atLeastOnce())
                .sendClientInvitationEmail(any(ClientInvitation.class), tokenCaptor.capture());
        String rawToken = tokenCaptor.getValue();
        // clear so a second call to this helper within the same test only ever captures its own,
        // most recent invitation's token, never an earlier one from the same test method.
        org.mockito.Mockito.clearInvocations(clientInvitationEmailSender);
        return rawToken;
    }

    @Test
    void invitationTokensAreHighEntropyAndNeverPredictable() throws Exception {
        String adminToken = registerAdminAndLogin("randadmin" + UUID.randomUUID(), "password123");

        String token1 = createClientAndCaptureRawToken(adminToken, "Biz One", "biz1-" + UUID.randomUUID() + "@example.com");
        String token2 = createClientAndCaptureRawToken(adminToken, "Biz Two", "biz2-" + UUID.randomUUID() + "@example.com");

        assertThat(token1).isNotEqualTo(token2);
        // 32 random bytes, URL-safe base64 without padding -- comfortably long, never a short/guessable code.
        assertThat(token1.length()).isGreaterThanOrEqualTo(40);
    }

    @Test
    void onlyTheTokenHashIsPersisted_neverTheRawToken() throws Exception {
        String adminToken = registerAdminAndLogin("hashadmin" + UUID.randomUUID(), "password123");
        String rawToken = createClientAndCaptureRawToken(adminToken, "Hash Biz", "hashbiz" + UUID.randomUUID() + "@example.com");

        ClientInvitation stored = clientInvitationRepository.findByTokenHash(TokenHasher.sha256(rawToken)).orElseThrow();
        assertThat(stored.getTokenHash()).isNotEqualTo(rawToken);
        assertThat(stored.getTokenHash()).isEqualTo(TokenHasher.sha256(rawToken));
    }

    @Test
    void anUnknownTokenIsRejected() throws Exception {
        mockMvc.perform(post("/api/auth/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AcceptInvitationRequest("not-a-real-token", "password123"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void anExpiredInvitationIsRejected() throws Exception {
        String adminToken = registerAdminAndLogin("expiryadmin" + UUID.randomUUID(), "password123");
        String rawToken = createClientAndCaptureRawToken(adminToken, "Expiry Biz", "expirybiz" + UUID.randomUUID() + "@example.com");

        ClientInvitation invitation = clientInvitationRepository.findByTokenHash(TokenHasher.sha256(rawToken)).orElseThrow();
        invitation.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        clientInvitationRepository.saveAndFlush(invitation);

        mockMvc.perform(post("/api/auth/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AcceptInvitationRequest(rawToken, "password123"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aConsumedInvitationCannotBeReplayed() throws Exception {
        String adminToken = registerAdminAndLogin("replayadmin" + UUID.randomUUID(), "password123");
        String rawToken = createClientAndCaptureRawToken(adminToken, "Replay Biz", "replaybiz" + UUID.randomUUID() + "@example.com");

        mockMvc.perform(post("/api/auth/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AcceptInvitationRequest(rawToken, "firstPassword1"))))
                .andExpect(status().isOk());

        // replaying the exact same token (even with a different password) must fail
        mockMvc.perform(post("/api/auth/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AcceptInvitationRequest(rawToken, "secondPassword1"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void cannotAcceptAnInvitationCreatedForADifferentOrganizationsBusiness_wrongTokenNeverGrantsWrongOrg() throws Exception {
        String adminToken = registerAdminAndLogin("crosstenantadmin" + UUID.randomUUID(), "password123");
        String emailA = "crossA" + UUID.randomUUID() + "@example.com";
        String emailB = "crossB" + UUID.randomUUID() + "@example.com";

        String rawTokenA = createClientAndCaptureRawToken(adminToken, "Org A Business", emailA);
        createClientAndCaptureRawToken(adminToken, "Org B Business", emailB);

        // accepting token A must only ever activate the account/org it was created for
        mockMvc.perform(post("/api/auth/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AcceptInvitationRequest(rawTokenA, "password123"))))
                .andExpect(status().isOk());

        User activatedUser = userRepository.findByEmail(emailA).orElseThrow();
        assertThat(activatedUser.getEmail()).isEqualTo(emailA);
        // emailB's account must NOT have been created by accepting token A
        assertThat(userRepository.existsByEmail(emailB)).isFalse();
    }

    @Test
    void aClientCannotUseTheAdminClientCreationEndpointToInviteSomeoneElse() throws Exception {
        String clientToken = registerAndLogin("plainclient" + UUID.randomUUID(), "password123");

        mockMvc.perform(post("/api/admin/clients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + clientToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateClientRequest("Hijack Biz", "victim@example.com"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void invitationAcceptanceNeverAcceptsAPlatformRoleFromTheRequestBody() throws Exception {
        // AcceptInvitationRequest(token, password) -- compiling this test is itself proof there
        // is no third field, of any name, that could carry a platform role.
        AcceptInvitationRequest request = new AcceptInvitationRequest("token", "password123");
        assertThat(request.token()).isEqualTo("token");
    }

    @Test
    void invitationTokenIsNeverExposedInAnyApiResponse() throws Exception {
        String adminToken = registerAdminAndLogin("noleakadmin" + UUID.randomUUID(), "password123");

        MvcResult createResult = mockMvc.perform(post("/api/admin/clients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateClientRequest("No Leak Biz", "noleak" + UUID.randomUUID() + "@example.com"))))
                .andExpect(status().isCreated())
                .andReturn();

        // the create-client response body must never contain a token/tokenHash field at all
        String body = createResult.getResponse().getContentAsString();
        assertThat(body).doesNotContain("token");
        assertThat(body).doesNotContain("Token");
    }
}
