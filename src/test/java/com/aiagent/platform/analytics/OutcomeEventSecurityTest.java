package com.aiagent.platform.analytics;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.analytics.dto.UpdateOutcomeValueConfigRequest;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.rbac.RoleRepository;
import com.aiagent.platform.auth.User;
import com.aiagent.platform.auth.UserRepository;
import java.math.BigDecimal;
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
 * Security coverage of the {@code /api/organizations/{id}/analytics/**} surface: cross-tenant
 * access is indistinguishable from a nonexistent organization (404), a total outsider is
 * rejected the same way, a MEMBER can read analytics (every role has {@code ANALYTICS_VIEW}) but
 * cannot write the business-value configuration (only {@code ORGANIZATION_MANAGE} -- OWNER/ADMIN
 * -- can), an invalid {@code outcomeType} path segment is rejected, and unauthenticated requests
 * are rejected outright.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OutcomeEventSecurityTest {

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

    private long numericIdOf(String username) {
        User user = userRepository.findByEmail(username + "@example.com").orElseThrow();
        return user.getNumericId();
    }

    private UUID systemRoleId(String name) {
        return roleRepository.findByOrganizationIdIsNullAndName(name).orElseThrow().getId();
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

    private void addMember(String ownerToken, UUID organizationId, long userId, String roleName) throws Exception {
        mockMvc.perform(post("/api/organizations/" + organizationId + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(userId, systemRoleId(roleName)))))
                .andExpect(status().isCreated());
    }

    @Test
    void crossTenantOutcomesAccessReturns404() throws Exception {
        String ownerToken = registerAndLogin("secoutcomesowner" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Security Org A");
        String outsiderToken = registerAndLogin("secoutcomesoutsider" + UUID.randomUUID());

        mockMvc.perform(get("/api/organizations/" + org.id() + "/analytics/outcomes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void crossTenantValueConfigUpdateReturns404() throws Exception {
        String ownerToken = registerAndLogin("secvalueowner" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Security Org B");
        String outsiderToken = registerAndLogin("secvalueoutsider" + UUID.randomUUID());

        mockMvc.perform(put("/api/organizations/" + org.id() + "/analytics/value-config")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateOutcomeValueConfigRequest("USD", new BigDecimal("10"), null, null))))
                .andExpect(status().isNotFound());
    }

    @Test
    void aMemberCanReadAnalyticsButCannotUpdateTheValueConfig() throws Exception {
        String ownerToken = registerAndLogin("secmemberowner" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Security Org C");
        String memberUsername = "secmember" + UUID.randomUUID();
        String memberToken = registerAndLogin(memberUsername);
        addMember(ownerToken, org.id(), numericIdOf(memberUsername), "MEMBER");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/analytics/outcomes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/organizations/" + org.id() + "/analytics/value-config")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateOutcomeValueConfigRequest("USD", new BigDecimal("10"), null, null))))
                .andExpect(status().isForbidden());
    }

    @Test
    void aViewerCanReadAnalytics() throws Exception {
        String ownerToken = registerAndLogin("secviewerowner" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Security Org D");
        String viewerUsername = "secviewer" + UUID.randomUUID();
        String viewerToken = registerAndLogin(viewerUsername);
        addMember(ownerToken, org.id(), numericIdOf(viewerUsername), "VIEWER");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/analytics/funnel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken))
                .andExpect(status().isOk());
    }

    @Test
    void anInvalidOutcomeTypePathSegmentIsRejectedWith400() throws Exception {
        String ownerToken = registerAndLogin("secinvalidtype" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Security Org E");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/analytics/outcomes/NOT_A_REAL_TYPE")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unauthenticatedRequestsToAnalyticsEndpointsAreRejected() throws Exception {
        String ownerToken = registerAndLogin("secunauth" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Security Org F");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/analytics/outcomes"))
                .andExpect(status().isUnauthorized());
    }
}
