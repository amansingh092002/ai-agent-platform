package com.aiagent.platform.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.billing.stripe.StripeGateway;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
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
 * Adversarial security coverage that doesn't fit neatly under {@code BillingApiTest} -- arbitrary
 * Stripe Price ID injection attempts, a completely non-member (not merely under-permissioned)
 * caller, and the public Stripe webhook endpoint's own signature enforcement over real HTTP (see
 * {@code StripeWebhookServiceTest} for the deeper unit-level webhook coverage this complements).
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "STRIPE_PRICE_STARTER=price_starter_test",
        "STRIPE_PRICE_PRO=price_pro_test",
        "STRIPE_PRICE_BUSINESS=price_business_test",
        "STRIPE_SUCCESS_URL=https://app.example.com/billing?checkout=success",
        "STRIPE_CANCEL_URL=https://app.example.com/billing?checkout=cancel",
        "STRIPE_WEBHOOK_SECRET=whsec_authz_test",
})
@Transactional
class BillingAuthorizationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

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
    void aCompleteNonMemberCannotStartACheckoutForSomeoneElsesOrganization() throws Exception {
        String ownerToken = registerAndLogin("authzowner" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Authz Org");
        String outsiderToken = registerAndLogin("authzoutsider" + UUID.randomUUID());

        mockMvc.perform(post("/api/organizations/" + org.id() + "/billing/checkout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plan\":\"PRO\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void sendingAnExplicitStripePriceIdInTheCheckoutRequestBodyHasNoEffectServerStillResolvesItsOwnConfiguredPrice() throws Exception {
        String ownerToken = registerAndLogin("authzpriceowner" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Authz Price Org");
        when(stripeGateway.createCustomer(anyString(), anyString())).thenReturn("cus_price_injection_test");
        when(stripeGateway.createCheckoutSession(any(), any(), any(), any(), any()))
                .thenReturn(new StripeGateway.CheckoutSessionResult("sess_injection", "https://checkout.stripe.com/injection-test"));

        // CheckoutRequest has exactly one field (plan) -- an attacker-supplied priceId/amount/
        // currency in the raw JSON body is simply not bound to anything and is silently dropped
        // by Jackson's default deserialization, never reaching BillingService.
        mockMvc.perform(post("/api/organizations/" + org.id() + "/billing/checkout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plan\":\"STARTER\",\"priceId\":\"price_attacker_supplied_evil\",\"amount\":1,\"currency\":\"usd\"}"))
                .andExpect(status().isOk());

        verify(stripeGateway).createCheckoutSession(anyString(), eq("price_starter_test"), anyString(), anyString(), anyString());
        verify(stripeGateway, never()).createCheckoutSession(anyString(), eq("price_attacker_supplied_evil"), anyString(), anyString(), anyString());
    }

    @Test
    void aMalformedPlanValueIsRejectedAsBadRequestNotSilentlyAcceptedAsFree() throws Exception {
        String ownerToken = registerAndLogin("authzmalformedplan" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Authz Malformed Plan Org");

        mockMvc.perform(post("/api/organizations/" + org.id() + "/billing/checkout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plan\":\"ENTERPRISE_ULTRA\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void requestingFreeThroughCheckoutIsRejectedRatherThanCreatingAMeaninglessStripeSession() throws Exception {
        String ownerToken = registerAndLogin("authzfreeplan" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Authz Free Plan Org");

        mockMvc.perform(post("/api/organizations/" + org.id() + "/billing/checkout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plan\":\"FREE\"}"))
                .andExpect(status().is4xxClientError());
        verify(stripeGateway, never()).createCheckoutSession(any(), any(), any(), any(), any());
    }

    @Test
    void theStripeWebhookEndpointRejectsAnUnsignedPayloadWithoutProcessingIt() throws Exception {
        when(stripeGateway.constructEvent(anyString(), anyString(), anyString()))
                .thenThrow(new InvalidStripeWebhookSignatureException());

        mockMvc.perform(post("/api/public/stripe/webhook")
                        .header("Stripe-Signature", "t=123,v1=forged")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"evt_forged\",\"type\":\"customer.subscription.updated\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theStripeWebhookEndpointRequiresNoAuthenticationButStillRequiresTheSignatureHeader() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/public/stripe/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andReturn();

        // Missing the required Stripe-Signature header is a 400 from Spring's own @RequestHeader
        // binding -- never a 401/403, confirming this endpoint really is public (no JWT needed)
        // while still rejecting a malformed request before it reaches StripeWebhookService.
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
    }
}
