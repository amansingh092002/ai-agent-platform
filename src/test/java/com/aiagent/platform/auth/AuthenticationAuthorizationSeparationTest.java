package com.aiagent.platform.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.rbac.RoleRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Dual RBAC Cleanup regression coverage: proves the removed global {@code user_roles}
 * machinery is not silently required by, or coupled to, real (organization-scoped)
 * authorization. Every real permission check must keep working even though
 * {@link AuthenticatedUser#getAuthorities()} is now always empty -- and, just as important,
 * that emptiness must never be mistaken by any code path for "no restrictions apply" (a
 * fail-open bug), so both an allowed and a denied case are exercised.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AuthenticationAuthorizationSeparationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CustomUserDetailsService userDetailsService;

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

    private void addMember(String ownerToken, UUID organizationId, long memberNumericId, String roleName) throws Exception {
        UUID roleId = roleRepository.findByOrganizationIdIsNullAndName(roleName).orElseThrow().getId();
        mockMvc.perform(post("/api/organizations/" + organizationId + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(memberNumericId, roleId))))
                .andExpect(status().isCreated());
    }

    private CreateAgentRequest sampleAgentRequest() {
        return new CreateAgentRequest(
                "Test Agent", "desc", "You are helpful.", LlmProviderType.OPENAI, "gpt-4o", 0.7, 1000);
    }

    @Test
    void authenticatedUserCarriesNoGrantedAuthoritiesAfterRegistrationAndLogin() throws Exception {
        String username = "rbacsep" + UUID.randomUUID();
        registerAndLogin(username, "password123");

        UserDetails userDetails = userDetailsService.loadUserByUsername(username);

        assertThat(userDetails.getAuthorities()).isEmpty();
    }

    @Test
    void memberCanCreateAgentThroughOrganizationPermissionAloneDespiteHavingNoGrantedAuthorities() throws Exception {
        String ownerToken = registerAndLogin("rbacsepowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Auth Separation Org A");

        String memberUsername = "rbacsepmember" + UUID.randomUUID();
        String memberToken = registerAndLogin(memberUsername, "password123");
        long memberNumericId = ((AuthenticatedUser) userDetailsService.loadUserByUsername(memberUsername)).getNumericId();
        addMember(ownerToken, org.id(), memberNumericId, "MEMBER");

        assertThat(userDetailsService.loadUserByUsername(memberUsername).getAuthorities()).isEmpty();

        mockMvc.perform(post("/api/organizations/" + org.id() + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sampleAgentRequest())))
                .andExpect(status().isCreated());
    }

    @Test
    void viewerCannotCreateAgentEvenThoughGrantedAuthoritiesAreEquallyEmptyAsAnAllowedMember() throws Exception {
        String ownerToken = registerAndLogin("rbacsepowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Auth Separation Org B");

        String viewerUsername = "rbacsepviewer" + UUID.randomUUID();
        String viewerToken = registerAndLogin(viewerUsername, "password123");
        long viewerNumericId = ((AuthenticatedUser) userDetailsService.loadUserByUsername(viewerUsername)).getNumericId();
        addMember(ownerToken, org.id(), viewerNumericId, "VIEWER");

        // Same empty-authorities shape as the allowed MEMBER case above -- proves denial comes
        // from the organization-scoped permission check, not from any Spring Security authority.
        assertThat(userDetailsService.loadUserByUsername(viewerUsername).getAuthorities()).isEmpty();

        mockMvc.perform(post("/api/organizations/" + org.id() + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sampleAgentRequest())))
                .andExpect(status().isForbidden());
    }

    @Test
    void userWithNoMembershipGetsNotFoundNotForbiddenWhenListingAnotherOrganizationsAgents() throws Exception {
        String ownerToken = registerAndLogin("rbacsepowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Auth Separation Org C");

        String outsiderToken = registerAndLogin("rbacsepoutsider" + UUID.randomUUID(), "password123");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void ownerRetainsFullAgentManagementPermissionWithNoGrantedAuthorities() throws Exception {
        String ownerToken = registerAndLogin("rbacsepowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Auth Separation Org D");

        mockMvc.perform(post("/api/organizations/" + org.id() + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sampleAgentRequest())))
                .andExpect(status().isCreated());
    }
}
