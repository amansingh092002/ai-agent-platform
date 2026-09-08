package com.aiagent.platform.organization;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.organization.dto.UpdateOrganizationRequest;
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
class OrganizationApiTest {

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

    @Test
    void authenticatedUserCanCreateOrganization() throws Exception {
        String token = registerAndLogin("creator" + UUID.randomUUID(), "password123");

        mockMvc.perform(post("/api/organizations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateOrganizationRequest("Acme Inc"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.name").value("Acme Inc"))
                .andExpect(jsonPath("$.slug").isNotEmpty())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void creatorBecomesOwner() throws Exception {
        String token = registerAndLogin("owner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(token, "Owner Test Org");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].roleName").value("OWNER"));
    }

    @Test
    void authenticatedUserCanListOwnOrganizations() throws Exception {
        String token = registerAndLogin("lister" + UUID.randomUUID(), "password123");
        createOrganization(token, "Org One");
        createOrganization(token, "Org Two");

        mockMvc.perform(get("/api/organizations").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void userCannotAccessAnotherOrganizationsDetails() throws Exception {
        String ownerToken = registerAndLogin("orgowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Private Org");

        String strangerToken = registerAndLogin("stranger" + UUID.randomUUID(), "password123");

        mockMvc.perform(get("/api/organizations/" + org.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + strangerToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void ownerCanUpdateOrganization() throws Exception {
        String token = registerAndLogin("updater" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(token, "Old Name");

        mockMvc.perform(patch("/api/organizations/" + org.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateOrganizationRequest("New Name"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("New Name"));
    }

    @Test
    void nonMemberCannotUpdateOrganization() throws Exception {
        String ownerToken = registerAndLogin("realowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Guarded Org");

        String strangerToken = registerAndLogin("intruder" + UUID.randomUUID(), "password123");

        mockMvc.perform(patch("/api/organizations/" + org.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + strangerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateOrganizationRequest("Hijacked"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void createOrganizationRejectsBlankName() throws Exception {
        String token = registerAndLogin("validator" + UUID.randomUUID(), "password123");

        mockMvc.perform(post("/api/organizations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateOrganizationRequest(""))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deleteArchivesRatherThanHardDeletingAndBlocksFurtherModification() throws Exception {
        String token = registerAndLogin("archiver" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(token, "Soon Archived");

        mockMvc.perform(delete("/api/organizations/" + org.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNoContent());

        // still readable (soft-archived, not hard-deleted) and shows ARCHIVED status
        mockMvc.perform(get("/api/organizations/" + org.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));

        // further modification is blocked
        mockMvc.perform(patch("/api/organizations/" + org.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateOrganizationRequest("Nope"))))
                .andExpect(status().isConflict());
    }

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        mockMvc.perform(get("/api/organizations")).andExpect(status().isUnauthorized());
    }

    @Test
    void ownerSeesOwnRoleAndFullPermissionSetViaSelfMembershipEndpoint() throws Exception {
        String token = registerAndLogin("selfowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(token, "Self Membership Org");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/members/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizationId").value(org.id().toString()))
                .andExpect(jsonPath("$.userId").exists())
                .andExpect(jsonPath("$.roleName").value("OWNER"))
                .andExpect(jsonPath("$.permissions", hasItem("ORGANIZATION_DELETE")))
                .andExpect(jsonPath("$.permissions", hasItem("MEMBER_MANAGE")))
                .andExpect(jsonPath("$.permissions", hasItem("AGENT_MANAGE")));
    }

    @Test
    void aStrangerCannotReadSelfMembershipForAnOrganizationTheyDoNotBelongTo() throws Exception {
        String ownerToken = registerAndLogin("privateowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Private Membership Org");

        String strangerToken = registerAndLogin("outsider" + UUID.randomUUID(), "password123");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/members/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + strangerToken))
                .andExpect(status().isNotFound());
    }
}
