package com.aiagent.platform.instagram;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * Full-stack security coverage of the public Instagram webhook endpoints via real HTTP
 * (MockMvc) -- verification handshake, signature verification, duplicate-delivery idempotency
 * (DB-backed, see {@code InstagramInboundEventRepository}), and echo suppression (never
 * re-ingesting the platform's own outbound messages). {@link InstagramChatService} and {@link
 * InstagramProvider} are mocked so no real LLM/Meta call happens; this test proves the webhook
 * layer's own security/idempotency guarantees in isolation.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "META_INSTAGRAM_VERIFY_TOKEN=correct-verify-token",
        "META_INSTAGRAM_APP_SECRET=test-app-secret",
})
@Transactional
class InstagramWebhookSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private InstagramChatService instagramChatService;

    @MockitoBean
    private InstagramProvider instagramProvider;

    @Autowired
    private OrganizationInstagramConnectionRepository connectionRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private AgentRepository agentRepository;

    private UUID createOrganization() {
        Organization organization = new Organization();
        organization.setName("Instagram Webhook Test Org " + UUID.randomUUID());
        organization.setSlug("ig-webhook-test-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization).getId();
    }

    private UUID createAgent(UUID organizationId) {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Instagram Webhook Test Agent " + UUID.randomUUID());
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        return agentRepository.saveAndFlush(agent).getId();
    }

    private String sign(String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec("test-app-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return "sha256=" + hex;
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    private String messagePayload(String messageId, String senderId, String recipientId, String text) {
        return "{\"object\":\"instagram\",\"entry\":[{\"id\":\"" + recipientId + "\",\"messaging\":[{"
                + "\"sender\":{\"id\":\"" + senderId + "\"},\"recipient\":{\"id\":\"" + recipientId + "\"},"
                + "\"message\":{\"mid\":\"" + messageId + "\",\"text\":\"" + text + "\"}}]}]}";
    }

    private OrganizationInstagramConnection connectedConnection(UUID orgId, UUID agentId, String businessAccountId) {
        OrganizationInstagramConnection connection = new OrganizationInstagramConnection();
        connection.setOrganizationId(orgId);
        connection.setInstagramBusinessAccountId(businessAccountId);
        connection.setDefaultAgentId(agentId);
        connection.setStatus(InstagramConnectionStatus.CONNECTED);
        return connectionRepository.saveAndFlush(connection);
    }

    @Test
    void aValidVerificationRequestReturnsTheChallengeVerbatim() throws Exception {
        mockMvc.perform(get("/api/public/instagram/webhook")
                        .param("hub.mode", "subscribe")
                        .param("hub.verify_token", "correct-verify-token")
                        .param("hub.challenge", "challenge-xyz"))
                .andExpect(status().isOk())
                .andExpect(content().string("challenge-xyz"));
    }

    @Test
    void anIncorrectVerifyTokenIsRejectedWithForbidden() throws Exception {
        mockMvc.perform(get("/api/public/instagram/webhook")
                        .param("hub.mode", "subscribe")
                        .param("hub.verify_token", "wrong-token")
                        .param("hub.challenge", "challenge-xyz"))
                .andExpect(status().isForbidden());
    }

    @Test
    void aMissingSignatureIsRejectedAndNeverReachesTheChatService() throws Exception {
        String payload = messagePayload("mid1", "sender1", "recipient1", "hi");

        mockMvc.perform(post("/api/public/instagram/webhook").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest());

        verify(instagramChatService, never()).handleInboundMessage(any(), any(), anyString(), anyString());
    }

    @Test
    void anInvalidSignatureIsRejectedAndNeverReachesTheChatService() throws Exception {
        String payload = messagePayload("mid2", "sender1", "recipient1", "hi");

        mockMvc.perform(post("/api/public/instagram/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256", "sha256=deadbeef")
                        .content(payload))
                .andExpect(status().isBadRequest());

        verify(instagramChatService, never()).handleInboundMessage(any(), any(), anyString(), anyString());
    }

    @Test
    void aValidSignatureWithARecognizedConnectionRoutesToTheChatService() throws Exception {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        connectedConnection(orgId, agentId, "biz-account-1");
        String payload = messagePayload("mid-valid-1", "customer-1", "biz-account-1", "Hi there");

        mockMvc.perform(post("/api/public/instagram/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256", sign(payload))
                        .content(payload))
                .andExpect(status().isOk());

        verify(instagramChatService).handleInboundMessage(orgId, agentId, "customer-1", "Hi there");
    }

    @Test
    void aDuplicateDeliveryOfTheSameProviderMessageIdIsProcessedOnlyOnce() throws Exception {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        connectedConnection(orgId, agentId, "biz-account-2");
        String payload = messagePayload("mid-dup-1", "customer-2", "biz-account-2", "Hello");
        String signature = sign(payload);

        mockMvc.perform(post("/api/public/instagram/webhook").contentType(MediaType.APPLICATION_JSON).header("X-Hub-Signature-256", signature).content(payload))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/public/instagram/webhook").contentType(MediaType.APPLICATION_JSON).header("X-Hub-Signature-256", signature).content(payload))
                .andExpect(status().isOk());

        verify(instagramChatService).handleInboundMessage(orgId, agentId, "customer-2", "Hello");
    }

    @Test
    void anEchoOfThePlatformsOwnOutboundMessageIsNeverReIngested() throws Exception {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        connectedConnection(orgId, agentId, "biz-account-3");
        String payload = "{\"object\":\"instagram\",\"entry\":[{\"id\":\"biz-account-3\",\"messaging\":[{"
                + "\"sender\":{\"id\":\"biz-account-3\"},\"recipient\":{\"id\":\"customer-3\"},"
                + "\"message\":{\"mid\":\"mid-echo-1\",\"text\":\"our own reply\",\"is_echo\":true}}]}]}";

        mockMvc.perform(post("/api/public/instagram/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256", sign(payload))
                        .content(payload))
                .andExpect(status().isOk());

        verify(instagramChatService, never()).handleInboundMessage(any(), any(), anyString(), anyString());
    }

    @Test
    void anUnsupportedMessageTypeGetsASafeReplyInsteadOfReachingTheChatService() throws Exception {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        OrganizationInstagramConnection connection = connectedConnection(orgId, agentId, "biz-account-4");
        String payload = "{\"object\":\"instagram\",\"entry\":[{\"id\":\"biz-account-4\",\"messaging\":[{"
                + "\"sender\":{\"id\":\"customer-4\"},\"recipient\":{\"id\":\"biz-account-4\"},"
                + "\"message\":{\"mid\":\"mid-unsupported-1\",\"attachments\":[{\"type\":\"image\"}]}}]}]}";

        mockMvc.perform(post("/api/public/instagram/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256", sign(payload))
                        .content(payload))
                .andExpect(status().isOk());

        verify(instagramChatService, never()).handleInboundMessage(any(), any(), anyString(), anyString());
        verify(instagramProvider).sendTextMessage(any(), org.mockito.ArgumentMatchers.eq("customer-4"), anyString());
    }
}
