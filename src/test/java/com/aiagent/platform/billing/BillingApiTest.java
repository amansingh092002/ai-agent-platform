package com.aiagent.platform.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.billing.stripe.StripeGateway;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Full HTTP-level coverage of the billing surface -- real Spring context, real Postgres, real
 * RBAC (via {@code OrganizationMembershipService}), {@link StripeGateway} mocked so no automated
 * test ever calls the real Stripe API. Mirrors {@code QuotaApiTest}'s established pattern.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "STRIPE_PRICE_STARTER=price_starter_test",
        "STRIPE_PRICE_PRO=price_pro_test",
        "STRIPE_PRICE_BUSINESS=price_business_test",
        "STRIPE_SUCCESS_URL=https://app.example.com/billing?checkout=success",
        "STRIPE_CANCEL_URL=https://app.example.com/billing?checkout=cancel",
})
@Transactional
class BillingApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @MockitoBean
    private StripeGateway stripeGateway;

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

    private String addMemberWithRole(String ownerToken, UUID organizationId, String username, String roleName) throws Exception {
        String memberToken = registerAndLogin(username);
        long numericId = userRepository.findByEmail(username + "@example.com").orElseThrow().getNumericId();
        UUID roleId = roleRepository.findByOrganizationIdIsNullAndName(roleName).orElseThrow().getId();
        mockMvc.perform(post("/api/organizations/" + organizationId + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(numericId, roleId))))
                .andExpect(status().isCreated());
        return memberToken;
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

    private record Fixture(String ownerToken, OrganizationResponse org) {
    }

    private Fixture setUp(String slug) throws Exception {
        String ownerToken = registerAndLogin("billingowner" + slug + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Billing Org " + slug);
        return new Fixture(ownerToken, org);
    }

    @Test
    void anyActiveMemberCanReadBillingStatusDefaultingToFree() throws Exception {
        Fixture fx = setUp("status");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "billingmember" + UUID.randomUUID(), "MEMBER");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/billing")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("FREE"))
                .andExpect(jsonPath("$.subscriptionStatus").value("NONE"))
                // Phase R1: the frontend needs these to know whether to show a channel in nav at
                // all vs. a "Not included in your plan" state -- FREE has none of them.
                .andExpect(jsonPath("$.whatsappEnabled").value(false))
                .andExpect(jsonPath("$.instagramEnabled").value(false))
                .andExpect(jsonPath("$.voiceEnabled").value(false))
                .andExpect(jsonPath("$.journeyAutomationEnabled").value(false));
    }

    @Test
    void planCatalogReturnsAllFourPlansWithBackendConfiguredLimits() throws Exception {
        Fixture fx = setUp("catalog");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/billing/plans")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].plan").value("FREE"));
    }

    @Test
    void billingUsageReflectsTheConfiguredPlanLimits() throws Exception {
        Fixture fx = setUp("usage");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/billing/usage")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usedRequests").value(0))
                .andExpect(jsonPath("$.includedRequestLimit").isNumber());
    }

    @Test
    void ownerCanStartACheckoutAndReceivesAUrlNeverAStripeSecret() throws Exception {
        Fixture fx = setUp("checkout");
        when(stripeGateway.createCustomer(anyString(), anyString())).thenReturn("cus_api_test");
        when(stripeGateway.createCheckoutSession(any(), any(), any(), any(), any()))
                .thenReturn(new StripeGateway.CheckoutSessionResult("sess_api", "https://checkout.stripe.com/api-test"));

        MvcResult result = mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/billing/checkout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plan\":\"STARTER\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checkoutUrl").value("https://checkout.stripe.com/api-test"))
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContainIgnoringCase("sk_").doesNotContainIgnoringCase("secret");
    }

    @Test
    void aMemberWithoutOrganizationManageCannotStartACheckout() throws Exception {
        Fixture fx = setUp("checkoutdenied");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "billingmemberdenied" + UUID.randomUUID(), "MEMBER");

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/billing/checkout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plan\":\"STARTER\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void aViewerCanReadBillingButCannotStartACheckoutOrCancel() throws Exception {
        Fixture fx = setUp("viewerdenied");
        String viewerToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "billingviewer" + UUID.randomUUID(), "VIEWER");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/billing")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/billing/checkout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plan\":\"STARTER\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/billing/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void portalWithoutAnyPriorCheckoutFailsSafely() throws Exception {
        Fixture fx = setUp("portalnocustomer");

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/billing/portal")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    void cancelWithoutAnyActiveSubscriptionFailsSafely() throws Exception {
        Fixture fx = setUp("cancelnosub");

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/billing/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    void crossTenantBillingAccessReturnsNotFound() throws Exception {
        Fixture ownOrg = setUp("crosstenanta");
        Fixture otherOrg = setUp("crosstenantb");

        mockMvc.perform(get("/api/organizations/" + otherOrg.org().id() + "/billing")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownOrg.ownerToken()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/organizations/" + otherOrg.org().id() + "/billing/checkout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownOrg.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plan\":\"STARTER\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        Fixture fx = setUp("unauth");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/billing")).andExpect(status().isUnauthorized());
    }
}
