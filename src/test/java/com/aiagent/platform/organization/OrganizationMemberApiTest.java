package com.aiagent.platform.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.auth.User;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationMemberResponse;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.organization.dto.UpdateMemberRoleRequest;
import com.aiagent.platform.rbac.Role;
import com.aiagent.platform.rbac.RoleRepository;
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
class OrganizationMemberApiTest {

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

    private long numericIdOf(String username) {
        User user = userRepository.findByEmail(username + "@example.com").orElseThrow();
        return user.getNumericId();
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

    private UUID systemRoleId(String name) {
        return roleRepository.findByOrganizationIdIsNullAndName(name).orElseThrow().getId();
    }

    private List<OrganizationMemberResponse> listMembers(String accessToken, UUID organizationId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/organizations/" + organizationId + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(
                result.getResponse().getContentAsString(),
                TypeFactory.createDefaultInstance().constructCollectionType(List.class, OrganizationMemberResponse.class));
    }

    @Test
    void ownerCanAddMemberWithSystemRole() throws Exception {
        String ownerToken = registerAndLogin("owner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Add Member Org");

        String bobUsername = "bob" + UUID.randomUUID();
        registerAndLogin(bobUsername, "password123");
        long bobId = numericIdOf(bobUsername);

        mockMvc.perform(post("/api/organizations/" + org.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(bobId, systemRoleId("MEMBER")))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(bobId))
                .andExpect(jsonPath("$.roleName").value("MEMBER"));
    }

    @Test
    void nonMemberCannotAddMember() throws Exception {
        String ownerToken = registerAndLogin("owner2" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Guarded Add Org");

        String strangerToken = registerAndLogin("stranger" + UUID.randomUUID(), "password123");
        String targetUsername = "target" + UUID.randomUUID();
        registerAndLogin(targetUsername, "password123");
        long targetId = numericIdOf(targetUsername);

        mockMvc.perform(post("/api/organizations/" + org.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + strangerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(targetId, systemRoleId("MEMBER")))))
                .andExpect(status().isNotFound());
    }

    @Test
    void plainMemberCannotAddAnotherMember_rbacEnforced() throws Exception {
        String ownerToken = registerAndLogin("owner3" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "RBAC Org");

        String memberUsername = "member" + UUID.randomUUID();
        String memberToken = registerAndLogin(memberUsername, "password123");
        long memberNumericId = numericIdOf(memberUsername);
        mockMvc.perform(post("/api/organizations/" + org.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new AddMemberRequest(memberNumericId, systemRoleId("MEMBER")))))
                .andExpect(status().isCreated());

        String thirdUsername = "third" + UUID.randomUUID();
        registerAndLogin(thirdUsername, "password123");
        long thirdId = numericIdOf(thirdUsername);

        // memberToken belongs to a plain MEMBER, who lacks MEMBER_MANAGE permission
        mockMvc.perform(post("/api/organizations/" + org.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(thirdId, systemRoleId("VIEWER")))))
                .andExpect(status().isForbidden());
    }

    @Test
    void memberCanAccessAllowedOrganizationData() throws Exception {
        String ownerToken = registerAndLogin("owner4" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Readable Org");

        String memberUsername = "reader" + UUID.randomUUID();
        String memberToken = registerAndLogin(memberUsername, "password123");
        long memberNumericId = numericIdOf(memberUsername);
        mockMvc.perform(post("/api/organizations/" + org.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new AddMemberRequest(memberNumericId, systemRoleId("MEMBER")))))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/organizations/" + org.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/organizations/" + org.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void aMemberAndAViewerEachSeeTheirOwnMoreLimitedPermissionSetViaSelfMembershipEndpoint() throws Exception {
        String ownerToken = registerAndLogin("permsowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Permission Matrix Org");

        String memberUsername = "permsmember" + UUID.randomUUID();
        String memberToken = registerAndLogin(memberUsername, "password123");
        long memberNumericId = numericIdOf(memberUsername);
        mockMvc.perform(post("/api/organizations/" + org.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new AddMemberRequest(memberNumericId, systemRoleId("MEMBER")))))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/organizations/" + org.id() + "/members/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roleName").value("MEMBER"))
                .andExpect(jsonPath("$.permissions", hasItem("AGENT_MANAGE")))
                .andExpect(jsonPath("$.permissions", not(hasItem("ORGANIZATION_MANAGE"))))
                .andExpect(jsonPath("$.permissions", not(hasItem("MEMBER_MANAGE"))))
                .andExpect(jsonPath("$.permissions", not(hasItem("ORGANIZATION_DELETE"))));

        String viewerUsername = "permsviewer" + UUID.randomUUID();
        String viewerToken = registerAndLogin(viewerUsername, "password123");
        long viewerNumericId = numericIdOf(viewerUsername);
        mockMvc.perform(post("/api/organizations/" + org.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new AddMemberRequest(viewerNumericId, systemRoleId("VIEWER")))))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/organizations/" + org.id() + "/members/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roleName").value("VIEWER"))
                .andExpect(jsonPath("$.permissions", hasItem("AGENT_VIEW")))
                .andExpect(jsonPath("$.permissions", not(hasItem("AGENT_MANAGE"))));
    }

    @Test
    void crossTenantMemberListAccessIsRejected() throws Exception {
        String ownerAToken = registerAndLogin("ownerA" + UUID.randomUUID(), "password123");
        OrganizationResponse orgA = createOrganization(ownerAToken, "Org A");

        String ownerBToken = registerAndLogin("ownerB" + UUID.randomUUID(), "password123");
        createOrganization(ownerBToken, "Org B");

        // owner of Org B has no membership in Org A -> must not see its member list
        mockMvc.perform(get("/api/organizations/" + orgA.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void roleFromAnotherOrganizationCannotBeAssignedWhenAddingAMember() throws Exception {
        String ownerAToken = registerAndLogin("ownerA2" + UUID.randomUUID(), "password123");
        OrganizationResponse orgA = createOrganization(ownerAToken, "Org A2");

        String ownerBToken = registerAndLogin("ownerB2" + UUID.randomUUID(), "password123");
        OrganizationResponse orgB = createOrganization(ownerBToken, "Org B2");

        // a role scoped to Org B, created directly via the repository (no role-management API exists yet)
        Role orgBRole = new Role();
        orgBRole.setOrganizationId(orgB.id());
        orgBRole.setName("ORG_B_CUSTOM_ROLE");
        orgBRole.setDescription("custom role scoped to org B");
        orgBRole = roleRepository.saveAndFlush(orgBRole);

        String targetUsername = "crossassign" + UUID.randomUUID();
        registerAndLogin(targetUsername, "password123");
        long targetId = numericIdOf(targetUsername);

        mockMvc.perform(post("/api/organizations/" + orgA.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(targetId, orgBRole.getId()))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void roleFromAnotherOrganizationCannotBeAssignedWhenUpdatingAMembersRole() throws Exception {
        String ownerAToken = registerAndLogin("ownerA3" + UUID.randomUUID(), "password123");
        OrganizationResponse orgA = createOrganization(ownerAToken, "Org A3");

        String ownerBToken = registerAndLogin("ownerB3" + UUID.randomUUID(), "password123");
        OrganizationResponse orgB = createOrganization(ownerBToken, "Org B3");

        Role orgBRole = new Role();
        orgBRole.setOrganizationId(orgB.id());
        orgBRole.setName("ORG_B_CUSTOM_ROLE_2");
        orgBRole = roleRepository.saveAndFlush(orgBRole);

        String memberUsername = "toChange" + UUID.randomUUID();
        registerAndLogin(memberUsername, "password123");
        long memberNumericId = numericIdOf(memberUsername);
        MvcResult addResult = mockMvc.perform(post("/api/organizations/" + orgA.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new AddMemberRequest(memberNumericId, systemRoleId("MEMBER")))))
                .andExpect(status().isCreated())
                .andReturn();
        OrganizationMemberResponse addedMember = objectMapper.readValue(
                addResult.getResponse().getContentAsString(), OrganizationMemberResponse.class);

        mockMvc.perform(patch("/api/organizations/" + orgA.id() + "/members/" + addedMember.id() + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateMemberRoleRequest(orgBRole.getId()))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void finalOwnerCannotBeRemoved() throws Exception {
        String ownerToken = registerAndLogin("soleowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Sole Owner Org");

        List<OrganizationMemberResponse> members = listMembers(ownerToken, org.id());
        assertThat(members).hasSize(1);
        UUID ownerMembershipId = members.get(0).id();

        mockMvc.perform(delete("/api/organizations/" + org.id() + "/members/" + ownerMembershipId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isConflict());
    }

    @Test
    void duplicateMembershipIsRejected() throws Exception {
        String ownerToken = registerAndLogin("owner5" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Dup Org");

        String memberUsername = "dupuser" + UUID.randomUUID();
        registerAndLogin(memberUsername, "password123");
        long memberNumericId = numericIdOf(memberUsername);

        mockMvc.perform(post("/api/organizations/" + org.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new AddMemberRequest(memberNumericId, systemRoleId("MEMBER")))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/organizations/" + org.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new AddMemberRequest(memberNumericId, systemRoleId("VIEWER")))))
                .andExpect(status().isConflict());
    }

    @Test
    void ownerCanRemoveAMemberWhenAnotherOwnerRemains() throws Exception {
        String ownerToken = registerAndLogin("owner6" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Removable Member Org");

        String memberUsername = "removable" + UUID.randomUUID();
        registerAndLogin(memberUsername, "password123");
        long memberNumericId = numericIdOf(memberUsername);
        MvcResult addResult = mockMvc.perform(post("/api/organizations/" + org.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new AddMemberRequest(memberNumericId, systemRoleId("MEMBER")))))
                .andExpect(status().isCreated())
                .andReturn();
        OrganizationMemberResponse addedMember = objectMapper.readValue(
                addResult.getResponse().getContentAsString(), OrganizationMemberResponse.class);

        mockMvc.perform(delete("/api/organizations/" + org.id() + "/members/" + addedMember.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isNoContent());

        assertThat(listMembers(ownerToken, org.id())).hasSize(1);
    }
}
