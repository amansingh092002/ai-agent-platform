package com.aiagent.platform.llm;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.llm.dto.UpdateQuotaRequest;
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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class QuotaApiTest {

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
        long numericId = userRepository.findByEmail(username + "@example.com").orElseThrow().getNumericId();
        UUID roleId = roleRepository.findByOrganizationIdIsNullAndName(roleName).orElseThrow().getId();

        mockMvc.perform(post("/api/organizations/" + organizationId + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(numericId, roleId))))
                .andExpect(status().isCreated());
        return memberToken;
    }

    @Test
    void authorizedUserCanReadDefaultUnconfiguredQuota() throws Exception {
        String ownerToken = registerAndLogin("quotaowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Quota Org");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/quota")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizationId").value(org.id().toString()))
                .andExpect(jsonPath("$.configured").value(false))
                .andExpect(jsonPath("$.monthlyTokenLimit").doesNotExist());
    }

    @Test
    void authorizedUserCanUpdateQuota() throws Exception {
        String ownerToken = registerAndLogin("quotaowner2" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Quota Update Org");

        mockMvc.perform(patch("/api/organizations/" + org.id() + "/quota")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateQuotaRequest(true, 1_000_000L, 1000, 200))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.monthlyTokenLimit").value(1_000_000))
                .andExpect(jsonPath("$.monthlyRequestLimit").value(1000))
                .andExpect(jsonPath("$.dailyRequestLimit").value(200));

        mockMvc.perform(get("/api/organizations/" + org.id() + "/quota")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.monthlyTokenLimit").value(1_000_000));
    }

    @Test
    void viewerCanReadButCannotModifyQuota() throws Exception {
        String ownerToken = registerAndLogin("quotaowner3" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Quota Permission Org");
        String viewerToken = addMemberWithRole(ownerToken, org.id(), "quotaviewer" + UUID.randomUUID(), "VIEWER");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/quota")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/organizations/" + org.id() + "/quota")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateQuotaRequest(true, 1_000_000L, 1000, null))))
                .andExpect(status().isForbidden());
    }

    @Test
    void crossTenantQuotaAccessReturnsNotFound() throws Exception {
        String ownerToken = registerAndLogin("quotaowner4" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Quota Private Org");

        String outsiderToken = registerAndLogin("quotaoutsider" + UUID.randomUUID(), "password123");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/quota")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isNotFound());
    }
}
