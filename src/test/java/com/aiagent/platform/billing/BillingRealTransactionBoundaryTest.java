package com.aiagent.platform.billing;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

/**
 * Deliberately NOT {@code @Transactional} -- this is the one thing every other billing test
 * class in this phase cannot verify. When a test class is {@code @Transactional}, {@code
 * BillingService#getBilling}/{@code #getUsage} run INSIDE the test's own already-active,
 * non-read-only transaction (Spring AOP self-invocation means {@code getOrCreateBilling}'s write
 * joins whatever transaction is already open, rather than starting a new one) -- so even though
 * those two methods were originally (incorrectly) annotated {@code @Transactional(readOnly =
 * true)}, every {@code @Transactional} test class silently masked it. Only a call where the
 * controller method genuinely IS the outermost transaction boundary -- exactly what happens on a
 * real request, and exactly what this non-transactional test reproduces -- ever exercised the
 * bug: PostgreSQL enforces a real, connection-level read-only transaction and rejects the lazy
 * FREE-plan provisioning insert with "cannot execute INSERT in a read-only transaction". Found
 * via manual verification against a real running instance, not the original automated suite; see
 * {@code BillingService#getBilling}'s Javadoc for the fix. This test exists so the bug class
 * cannot silently return.
 */
@SpringBootTest
@AutoConfigureMockMvc
class BillingRealTransactionBoundaryTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private com.aiagent.platform.organization.OrganizationRepository organizationRepository;

    @Autowired
    private OrganizationBillingRepository billingRepository;

    @Autowired
    private com.aiagent.platform.llm.OrganizationLlmQuotaRepository quotaRepository;

    private UUID createdOrganizationId;
    private String createdUsername;

    @AfterEach
    void tearDown() {
        if (createdOrganizationId != null) {
            quotaRepository.findByOrganizationId(createdOrganizationId).ifPresent(quotaRepository::delete);
            billingRepository.findByOrganizationId(createdOrganizationId).ifPresent(billingRepository::delete);
            organizationRepository.findById(createdOrganizationId).ifPresent(organizationRepository::delete);
        }
        if (createdUsername != null) {
            userRepository.findByUsernameOrEmail(createdUsername).ifPresent(userRepository::delete);
        }
    }

    private String registerAndLogin(String username) throws Exception {
        createdUsername = username;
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

    @Test
    void firstEverGetBillingOnARealNonNestedTransactionLazilyProvisionsWithoutFailing() throws Exception {
        String ownerToken = registerAndLogin("realtxowner" + UUID.randomUUID());
        MvcResult orgResult = mockMvc.perform(post("/api/organizations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateOrganizationRequest("Real Transaction Org"))))
                .andExpect(status().isCreated())
                .andReturn();
        OrganizationResponse org = objectMapper.readValue(orgResult.getResponse().getContentAsString(), OrganizationResponse.class);
        createdOrganizationId = org.id();

        mockMvc.perform(get("/api/organizations/" + org.id() + "/billing")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/organizations/" + org.id() + "/billing/usage")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk());
    }
}
