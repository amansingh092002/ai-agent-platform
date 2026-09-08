package com.aiagent.platform.agent.template;

import static org.assertj.core.api.Assertions.assertThat;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** Read-only, tenant-scoped access to the vertical template catalog -- see {@code AgentTemplateCatalog}'s Javadoc for why there is no write endpoint at all. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AgentTemplateApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void cleanUp() {
        TestTransaction.end();
        jdbcTemplate.update("DELETE FROM rate_limit_counters WHERE rate_limit_key LIKE 'register:%' OR rate_limit_key LIKE 'login:%'");
    }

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

    private OrganizationResponse createOrganization(String token, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateOrganizationRequest(name))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), OrganizationResponse.class);
    }

    @Test
    void anyActiveMemberCanListEveryTemplateIncludingTheR3FunctionTemplates() throws Exception {
        String token = registerAndLogin("template" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(token, "Template Org");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + org.id() + "/agent-templates")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getContentAsString())
                .contains("\"HEALTHCARE_RECEPTIONIST\"")
                .contains("\"REAL_ESTATE_SALES\"")
                .contains("\"GENERIC\"")
                .contains("\"SALES\"")
                .contains("\"CUSTOMER_SUPPORT\"")
                .contains("\"LEAD_QUALIFICATION\"")
                .contains("\"APPOINTMENT_SETTER\"")
                .contains("\"FOLLOW_UP\"");
    }

    @Test
    void aSingleTemplateCanBeFetchedByKey() throws Exception {
        String token = registerAndLogin("templatekey" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(token, "Template Key Org");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + org.id() + "/agent-templates/HEALTHCARE_RECEPTIONIST")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).contains("Healthcare Receptionist").contains("transfer_to_human");
    }

    @Test
    void aCallerNotAMemberOfTheOrganizationCannotListItsTemplates() throws Exception {
        String ownerToken = registerAndLogin("templateowner" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Template Owner Org");
        String outsiderToken = registerAndLogin("templateoutsider" + UUID.randomUUID());

        mockMvc.perform(get("/api/organizations/" + org.id() + "/agent-templates")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isNotFound());
    }
}
