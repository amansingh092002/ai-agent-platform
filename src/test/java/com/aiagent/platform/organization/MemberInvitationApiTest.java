package com.aiagent.platform.organization;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.organization.dto.AddMemberRequest;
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
 * Covers the two new endpoints ({@code GET .../roles}, {@code GET .../members/lookup}) that back
 * the frontend's "Add Member" flow -- see {@code OrganizationService#listAssignableRoles}/{@code
 * #findMemberCandidateByEmail}'s Javadoc for why they were added (no roles-listing endpoint and no
 * email-to-user-id lookup existed anywhere in this API before).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MemberInvitationApiTest {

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

    private UUID roleIdFromCatalog(String catalogJson, String roleName) throws Exception {
        var roles = objectMapper.readTree(catalogJson);
        for (var role : roles) {
            if (role.get("name").asString().equals(roleName)) {
                return UUID.fromString(role.get("id").asString());
            }
        }
        throw new AssertionError("Role not found in catalog: " + roleName);
    }

    // ---- GET .../roles ----

    @Test
    void anyActiveMemberCanListAllFourSystemRolesIncludingMemberAndViewer() throws Exception {
        String ownerToken = registerAndLogin("rolesowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Roles Org");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/roles")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[*].name", containsInAnyOrder("OWNER", "ADMIN", "MEMBER", "VIEWER")));
    }

    @Test
    void aStrangerCannotListRolesForAnOrganizationTheyDoNotBelongTo() throws Exception {
        String ownerToken = registerAndLogin("rolesowner2" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Private Roles Org");
        String strangerToken = registerAndLogin("rolesstranger" + UUID.randomUUID(), "password123");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/roles")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + strangerToken))
                .andExpect(status().isNotFound());
    }

    // ---- GET .../members/lookup ----

    @Test
    void memberManageHolderCanLookUpAnExistingUserByEmail() throws Exception {
        String ownerToken = registerAndLogin("lookupowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Lookup Org");
        String targetUsername = "lookuptarget" + UUID.randomUUID();
        registerAndLogin(targetUsername, "password123");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/members/lookup")
                        .param("email", targetUsername + "@example.com")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(targetUsername))
                .andExpect(jsonPath("$.email").value(targetUsername + "@example.com"))
                .andExpect(jsonPath("$.userId").exists());
    }

    @Test
    void lookupOfAnUnknownEmailReturnsNotFound() throws Exception {
        String ownerToken = registerAndLogin("lookupowner2" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Lookup Org 2");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/members/lookup")
                        .param("email", "nobody-" + UUID.randomUUID() + "@example.com")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void lookupWithBlankEmailReturnsNotFoundRatherThanAnError() throws Exception {
        String ownerToken = registerAndLogin("lookupowner3" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Lookup Org 3");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/members/lookup")
                        .param("email", "")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void aPlainMemberWithoutMemberManageCannotLookUpCandidates_rbacEnforced() throws Exception {
        String ownerToken = registerAndLogin("lookupowner4" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Lookup Org 4");

        MvcResult rolesResult = mockMvc.perform(get("/api/organizations/" + org.id() + "/roles")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andReturn();
        UUID memberRoleId = roleIdFromCatalog(rolesResult.getResponse().getContentAsString(), "MEMBER");

        String plainMemberUsername = "plainmember" + UUID.randomUUID();
        String plainMemberToken = registerAndLogin(plainMemberUsername, "password123");
        MvcResult meLookup = mockMvc.perform(get("/api/organizations/" + org.id() + "/members/lookup")
                        .param("email", plainMemberUsername + "@example.com")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andReturn();
        long plainMemberNumericId = objectMapper.readTree(meLookup.getResponse().getContentAsString()).get("userId").asLong();

        mockMvc.perform(post("/api/organizations/" + org.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(plainMemberNumericId, memberRoleId))))
                .andExpect(status().isCreated());

        String anotherUsername = "anothertarget" + UUID.randomUUID();
        registerAndLogin(anotherUsername, "password123");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/members/lookup")
                        .param("email", anotherUsername + "@example.com")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + plainMemberToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void lookupIsTenantIsolated_aMemberManageHolderInOneOrgCannotUseItAgainstAnotherOrganization() throws Exception {
        String ownerAToken = registerAndLogin("tenantownerA" + UUID.randomUUID(), "password123");
        OrganizationResponse orgA = createOrganization(ownerAToken, "Tenant Org A");

        String ownerBToken = registerAndLogin("tenantownerB" + UUID.randomUUID(), "password123");
        createOrganization(ownerBToken, "Tenant Org B");

        String targetUsername = "tenanttarget" + UUID.randomUUID();
        registerAndLogin(targetUsername, "password123");

        // ownerA is not a member of orgB, so calling orgB's lookup with ownerA's token must fail
        // -- this proves the endpoint is scoped by the organizationId in the path, not global.
        mockMvc.perform(get("/api/organizations/" + orgA.id() + "/members/lookup")
                        .param("email", targetUsername + "@example.com")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isNotFound());
    }

    // ---- end-to-end: lookup then add, for both MEMBER and VIEWER ----

    @Test
    void endToEndInviteFlow_lookupThenAddAsMember() throws Exception {
        String ownerToken = registerAndLogin("e2eowner1" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "E2E Org 1");
        String targetUsername = "e2etarget1" + UUID.randomUUID();
        registerAndLogin(targetUsername, "password123");

        MvcResult rolesResult = mockMvc.perform(get("/api/organizations/" + org.id() + "/roles")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andReturn();
        UUID memberRoleId = roleIdFromCatalog(rolesResult.getResponse().getContentAsString(), "MEMBER");

        MvcResult lookupResult = mockMvc.perform(get("/api/organizations/" + org.id() + "/members/lookup")
                        .param("email", targetUsername + "@example.com")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andReturn();
        long targetUserId = objectMapper.readTree(lookupResult.getResponse().getContentAsString()).get("userId").asLong();

        mockMvc.perform(post("/api/organizations/" + org.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(targetUserId, memberRoleId))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.roleName").value("MEMBER"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void endToEndInviteFlow_lookupThenAddAsViewer() throws Exception {
        String ownerToken = registerAndLogin("e2eowner2" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "E2E Org 2");
        String targetUsername = "e2etarget2" + UUID.randomUUID();
        registerAndLogin(targetUsername, "password123");

        MvcResult rolesResult = mockMvc.perform(get("/api/organizations/" + org.id() + "/roles")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andReturn();
        UUID viewerRoleId = roleIdFromCatalog(rolesResult.getResponse().getContentAsString(), "VIEWER");

        MvcResult lookupResult = mockMvc.perform(get("/api/organizations/" + org.id() + "/members/lookup")
                        .param("email", targetUsername + "@example.com")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andReturn();
        long targetUserId = objectMapper.readTree(lookupResult.getResponse().getContentAsString()).get("userId").asLong();

        mockMvc.perform(post("/api/organizations/" + org.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(targetUserId, viewerRoleId))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.roleName").value("VIEWER"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void unauthenticatedRequestsAreRejected() throws Exception {
        String ownerToken = registerAndLogin("unauthowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Unauth Org");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/roles")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/organizations/" + org.id() + "/members/lookup").param("email", "x@example.com"))
                .andExpect(status().isUnauthorized());
    }
}
