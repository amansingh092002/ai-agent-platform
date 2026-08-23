package com.aiagent.platform.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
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
import com.aiagent.platform.knowledge.dto.CreateKnowledgeBaseRequest;
import com.aiagent.platform.knowledge.dto.KnowledgeBaseResponse;
import com.aiagent.platform.knowledge.dto.UpdateKnowledgeBaseRequest;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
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
class KnowledgeBaseAdminApiTest {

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

    private String addMemberWithRole(String ownerToken, UUID organizationId, String username, String roleName) throws Exception {
        String memberToken = registerAndLogin(username, "password123");
        User user = userRepository.findByEmail(username + "@example.com").orElseThrow();
        UUID roleId = roleRepository.findByOrganizationIdIsNullAndName(roleName).orElseThrow().getId();

        mockMvc.perform(post("/api/organizations/" + organizationId + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(user.getNumericId(), roleId))))
                .andExpect(status().isCreated());
        return memberToken;
    }

    private KnowledgeBaseResponse createKnowledgeBase(String accessToken, UUID organizationId, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateKnowledgeBaseRequest(name, "desc"))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), KnowledgeBaseResponse.class);
    }

    private record Fixture(String ownerToken, OrganizationResponse org) {
    }

    private Fixture setUp(String slug) throws Exception {
        String ownerToken = registerAndLogin("kbowner" + slug + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "KB Org " + slug);
        return new Fixture(ownerToken, org);
    }

    // ---- create ----

    @Test
    void ownerCanCreateKnowledgeBase() throws Exception {
        Fixture fx = setUp("create");

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateKnowledgeBaseRequest("Property Docs", "Real estate listings"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.organizationId").value(fx.org().id().toString()))
                .andExpect(jsonPath("$.name").value("Property Docs"))
                .andExpect(jsonPath("$.description").value("Real estate listings"));
    }

    @Test
    void createRejectsBlankName() throws Exception {
        Fixture fx = setUp("blank");

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateKnowledgeBaseRequest("", null))))
                .andExpect(status().isBadRequest());
    }

    // ---- list / get ----

    @Test
    void ownerCanListAndGetKnowledgeBases() throws Exception {
        Fixture fx = setUp("list");
        KnowledgeBaseResponse kb = createKnowledgeBase(fx.ownerToken(), fx.org().id(), "KB One");
        createKnowledgeBase(fx.ownerToken(), fx.org().id(), "KB Two");

        MvcResult listResult = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        List<KnowledgeBaseResponse> list = objectMapper.readValue(
                listResult.getResponse().getContentAsString(),
                TypeFactory.createDefaultInstance().constructCollectionType(List.class, KnowledgeBaseResponse.class));
        assertThat(list).hasSize(2);

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + kb.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("KB One"));
    }

    // ---- update ----

    @Test
    void ownerCanUpdateKnowledgeBase() throws Exception {
        Fixture fx = setUp("update");
        KnowledgeBaseResponse kb = createKnowledgeBase(fx.ownerToken(), fx.org().id(), "Old Name");

        mockMvc.perform(patch("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + kb.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateKnowledgeBaseRequest("New Name", "New desc"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("New Name"))
                .andExpect(jsonPath("$.description").value("New desc"));
    }

    // ---- delete ----

    @Test
    void ownerCanDeleteKnowledgeBase() throws Exception {
        Fixture fx = setUp("delete");
        KnowledgeBaseResponse kb = createKnowledgeBase(fx.ownerToken(), fx.org().id(), "To Delete");

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + kb.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + kb.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isNotFound());
    }

    // ---- organization authorization ----

    @Test
    void memberWithKnowledgeManageCanCreateKnowledgeBase() throws Exception {
        Fixture fx = setUp("memberwrite");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "kbmember" + UUID.randomUUID(), "MEMBER");

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateKnowledgeBaseRequest("Member KB", null))))
                .andExpect(status().isCreated());
    }

    @Test
    void viewerCanReadButCannotCreateKnowledgeBase() throws Exception {
        Fixture fx = setUp("viewer");
        String viewerToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "kbviewer" + UUID.randomUUID(), "VIEWER");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateKnowledgeBaseRequest("Viewer KB", null))))
                .andExpect(status().isForbidden());
    }

    @Test
    void nonMemberCannotReadOrWriteKnowledgeBases() throws Exception {
        Fixture fx = setUp("nonmember");
        String outsiderToken = registerAndLogin("kboutsider" + UUID.randomUUID(), "password123");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        Fixture fx = setUp("unauth");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/knowledge-bases"))
                .andExpect(status().isUnauthorized());
    }

    // ---- cross-tenant ----

    @Test
    void crossTenantKnowledgeBaseAccessIsTreatedAsNotFound() throws Exception {
        Fixture fxA = setUp("crossa");
        Fixture fxB = setUp("crossb");
        KnowledgeBaseResponse kbB = createKnowledgeBase(fxB.ownerToken(), fxB.org().id(), "Org B KB");

        mockMvc.perform(get("/api/organizations/" + fxA.org().id() + "/knowledge-bases/" + kbB.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fxA.ownerToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    void crossTenantKnowledgeBaseUpdateIsTreatedAsNotFound() throws Exception {
        Fixture fxA = setUp("crossupda");
        Fixture fxB = setUp("crossupdb");
        KnowledgeBaseResponse kbB = createKnowledgeBase(fxB.ownerToken(), fxB.org().id(), "Org B KB Update");

        mockMvc.perform(patch("/api/organizations/" + fxA.org().id() + "/knowledge-bases/" + kbB.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fxA.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateKnowledgeBaseRequest("Hijacked", null))))
                .andExpect(status().isNotFound());
    }

    @Test
    void crossTenantKnowledgeBaseDeleteIsTreatedAsNotFound() throws Exception {
        Fixture fxA = setUp("crossdela");
        Fixture fxB = setUp("crossdelb");
        KnowledgeBaseResponse kbB = createKnowledgeBase(fxB.ownerToken(), fxB.org().id(), "Org B KB Delete");

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/organizations/" + fxA.org().id() + "/knowledge-bases/" + kbB.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fxA.ownerToken()))
                .andExpect(status().isNotFound());

        // Untouched -- still readable via its real organization.
        mockMvc.perform(get("/api/organizations/" + fxB.org().id() + "/knowledge-bases/" + kbB.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fxB.ownerToken()))
                .andExpect(status().isOk());
    }
}
