package com.aiagent.platform.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationMemberResponse;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.organization.dto.UpdateMemberRoleRequest;
import com.aiagent.platform.organization.dto.UpdateOrganizationRequest;
import com.aiagent.platform.rbac.RoleRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.type.TypeFactory;

/**
 * Regression coverage for the Production Hardening Phase 1 (RBAC security) fixes:
 * ADMIN-to-OWNER self-promotion, last-owner demotion/removal protection (including the
 * concurrent race), and permission-based (not hardcoded-role-name) org update/archive checks.
 *
 * <p>{@link #concurrentLastOwnerRemovalRaceIsPrevented()} deliberately does NOT run inside a
 * single {@code @Transactional} test wrapper -- real concurrent HTTP requests need their own,
 * genuinely separate database transactions/connections for the row-locking fix to be exercised
 * at all, so it manages its own cleanup instead.
 */
@SpringBootTest
@AutoConfigureMockMvc
class OrganizationRoleSecurityApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private OrganizationMemberRepository organizationMemberRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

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

    private long numericIdOf(String username) {
        return userRepository.findByEmail(username + "@example.com").orElseThrow().getNumericId();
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

    private record AddedMember(UUID membershipId, String accessToken) {
    }

    private AddedMember addMemberWithRole(String actingToken, UUID organizationId, String username, String roleName, HttpStatus expectedStatus)
            throws Exception {
        String memberToken = registerAndLogin(username, "password123");
        long numericId = numericIdOf(username);
        UUID roleId = systemRoleId(roleName);

        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + actingToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(numericId, roleId))))
                .andExpect(status().is(expectedStatus.value()))
                .andReturn();

        UUID membershipId = null;
        if (expectedStatus == HttpStatus.CREATED) {
            OrganizationMemberResponse member =
                    objectMapper.readValue(result.getResponse().getContentAsString(), OrganizationMemberResponse.class);
            membershipId = member.id();
        }
        return new AddedMember(membershipId, memberToken);
    }

    // ---- ADMIN -> OWNER self-promotion (Phase 1, item 1) ----

    @Test
    @Transactional
    void adminCannotPromoteSelfToOwnerViaUpdateMemberRole() throws Exception {
        String ownerToken = registerAndLogin("rbacowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "RBAC Org A");
        AddedMember admin = addMemberWithRole(ownerToken, org.id(), "rbacadmin" + UUID.randomUUID(), "ADMIN", HttpStatus.CREATED);

        mockMvc.perform(patch("/api/organizations/" + org.id() + "/members/" + admin.membershipId() + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateMemberRoleRequest(systemRoleId("OWNER")))))
                .andExpect(status().isForbidden());
    }

    @Test
    @Transactional
    void adminCannotAddNewMemberDirectlyAsOwner() throws Exception {
        String ownerToken = registerAndLogin("rbacowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "RBAC Org B");
        AddedMember admin = addMemberWithRole(ownerToken, org.id(), "rbacadmin" + UUID.randomUUID(), "ADMIN", HttpStatus.CREATED);

        String victimUsername = "rbacvictim" + UUID.randomUUID();
        registerAndLogin(victimUsername, "password123");

        mockMvc.perform(post("/api/organizations/" + org.id() + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new AddMemberRequest(numericIdOf(victimUsername), systemRoleId("OWNER")))))
                .andExpect(status().isForbidden());
    }

    @Test
    @Transactional
    void ownerCanPromoteAnotherMemberToOwner() throws Exception {
        String ownerToken = registerAndLogin("rbacowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "RBAC Org C");
        AddedMember member = addMemberWithRole(ownerToken, org.id(), "rbacmember" + UUID.randomUUID(), "MEMBER", HttpStatus.CREATED);

        mockMvc.perform(patch("/api/organizations/" + org.id() + "/members/" + member.membershipId() + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateMemberRoleRequest(systemRoleId("OWNER")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roleName").value("OWNER"));
    }

    // ---- Last-owner demotion protection (Phase 1, item 2) ----

    @Test
    @Transactional
    void soleOwnerCannotDemoteThemselves() throws Exception {
        String ownerToken = registerAndLogin("rbacsoleowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "RBAC Org D");

        UUID ownerMembershipId = listMembers(ownerToken, org.id()).get(0).id();

        mockMvc.perform(patch("/api/organizations/" + org.id() + "/members/" + ownerMembershipId + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateMemberRoleRequest(systemRoleId("ADMIN")))))
                .andExpect(status().isConflict());
    }

    @Test
    @Transactional
    void ownerCanDemoteThemselvesWhenAnotherOwnerExists() throws Exception {
        String ownerToken = registerAndLogin("rbacowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "RBAC Org E");
        AddedMember member = addMemberWithRole(ownerToken, org.id(), "rbacmember" + UUID.randomUUID(), "MEMBER", HttpStatus.CREATED);

        mockMvc.perform(patch("/api/organizations/" + org.id() + "/members/" + member.membershipId() + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateMemberRoleRequest(systemRoleId("OWNER")))))
                .andExpect(status().isOk());

        UUID originalOwnerMembershipId = listMembers(ownerToken, org.id()).stream()
                .filter(m -> !m.id().equals(member.membershipId()))
                .findFirst()
                .orElseThrow()
                .id();

        mockMvc.perform(patch("/api/organizations/" + org.id() + "/members/" + originalOwnerMembershipId + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateMemberRoleRequest(systemRoleId("ADMIN")))))
                .andExpect(status().isOk());
    }

    // ---- ORGANIZATION_MANAGE / ORGANIZATION_DELETE permission-based checks (Phase 1, item 5) ----

    @Test
    @Transactional
    void adminCanUpdateOrganizationDetailsViaOrganizationManagePermission() throws Exception {
        String ownerToken = registerAndLogin("rbacowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "RBAC Org F");
        AddedMember admin = addMemberWithRole(ownerToken, org.id(), "rbacadmin" + UUID.randomUUID(), "ADMIN", HttpStatus.CREATED);

        mockMvc.perform(patch("/api/organizations/" + org.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateOrganizationRequest("Renamed By Admin"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renamed By Admin"));
    }

    @Test
    @Transactional
    void adminCannotArchiveOrganizationLackingOrganizationDeletePermission() throws Exception {
        String ownerToken = registerAndLogin("rbacowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "RBAC Org G");
        AddedMember admin = addMemberWithRole(ownerToken, org.id(), "rbacadmin" + UUID.randomUUID(), "ADMIN", HttpStatus.CREATED);

        mockMvc.perform(delete("/api/organizations/" + org.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.accessToken()))
                .andExpect(status().isForbidden());
    }

    @Test
    @Transactional
    void viewerCannotUpdateOrganizationDetails() throws Exception {
        String ownerToken = registerAndLogin("rbacowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "RBAC Org H");
        AddedMember viewer = addMemberWithRole(ownerToken, org.id(), "rbacviewer" + UUID.randomUUID(), "VIEWER", HttpStatus.CREATED);

        mockMvc.perform(patch("/api/organizations/" + org.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewer.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateOrganizationRequest("Renamed By Viewer"))))
                .andExpect(status().isForbidden());
    }

    @Test
    @Transactional
    void ownerCanArchiveOrganization() throws Exception {
        String ownerToken = registerAndLogin("rbacowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "RBAC Org I");

        mockMvc.perform(delete("/api/organizations/" + org.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isNoContent());
    }

    // ---- Concurrent last-owner-removal race (Phase 1, item 3) ----

    @Test
    void concurrentLastOwnerRemovalRaceIsPrevented() throws Exception {
        List<String> createdUsernames = new ArrayList<>();
        String ownerAUsername = "rbacraceownerA" + UUID.randomUUID();
        String ownerBUsername = "rbacraceownerB" + UUID.randomUUID();
        createdUsernames.add(ownerAUsername);
        createdUsernames.add(ownerBUsername);

        String ownerAToken = registerAndLogin(ownerAUsername, "password123");
        OrganizationResponse org = createOrganization(ownerAToken, "RBAC Race Org " + UUID.randomUUID());

        AddedMember ownerB = addMemberWithRole(ownerAToken, org.id(), ownerBUsername, "MEMBER", HttpStatus.CREATED);
        mockMvc.perform(patch("/api/organizations/" + org.id() + "/members/" + ownerB.membershipId() + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateMemberRoleRequest(systemRoleId("OWNER")))))
                .andExpect(status().isOk());

        List<OrganizationMemberResponse> members = listMembers(ownerAToken, org.id());
        assertThat(members).hasSize(2);
        UUID ownerAMembershipId = members.stream()
                .filter(m -> !m.id().equals(ownerB.membershipId()))
                .findFirst()
                .orElseThrow()
                .id();
        UUID ownerBMembershipId = ownerB.membershipId();

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch startLatch = new CountDownLatch(1);

            Future<Integer> removeA = executor.submit(() -> {
                startLatch.await();
                return mockMvc.perform(delete("/api/organizations/" + org.id() + "/members/" + ownerAMembershipId)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                        .andReturn().getResponse().getStatus();
            });
            Future<Integer> removeB = executor.submit(() -> {
                startLatch.await();
                return mockMvc.perform(delete("/api/organizations/" + org.id() + "/members/" + ownerBMembershipId)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerB.accessToken()))
                        .andReturn().getResponse().getStatus();
            });

            startLatch.countDown();
            int statusA = removeA.get(15, TimeUnit.SECONDS);
            int statusB = removeB.get(15, TimeUnit.SECONDS);

            // Exactly one of the two concurrent removals must succeed (204); the other must be
            // rejected as a conflict (409) -- never both succeeding, which would leave zero owners.
            assertThat(List.of(statusA, statusB)).containsExactlyInAnyOrder(204, 409);
            assertThat(organizationMemberRepository
                            .countByOrganizationIdAndRole_NameAndStatus(org.id(), "OWNER", MembershipStatus.ACTIVE))
                    .isEqualTo(1);
        } finally {
            executor.shutdownNow();
            organizationRepository.findById(org.id()).ifPresent(organizationRepository::delete);
            for (String username : createdUsernames) {
                userRepository.findByEmail(username + "@example.com").ifPresent(userRepository::delete);
            }
            // This test is deliberately NOT @Transactional (see the class Javadoc), so unlike
            // every other test in this class its /api/auth/register and /api/auth/login calls
            // are NOT rolled back -- they permanently increment the rate limiter's Postgres-backed
            // counters (MockMvc's default synthetic remote address is always "127.0.0.1", so
            // every non-transactional test run accumulates on the SAME two keys). Left uncleaned,
            // enough repeated runs of this one test could eventually push those counters toward
            // the configured register/login limits and cause unrelated tests to start failing
            // with spurious 429s. Deleting them here keeps this test's rate-limit footprint
            // net-neutral no matter how many times it runs.
            jdbcTemplate.update("DELETE FROM rate_limit_counters WHERE rate_limit_key IN (?, ?)", "register:127.0.0.1", "login:127.0.0.1");
        }
    }
}
