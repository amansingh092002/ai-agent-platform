package com.aiagent.platform.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.knowledge.dto.CreateKnowledgeBaseRequest;
import com.aiagent.platform.knowledge.dto.KnowledgeBaseResponse;
import com.aiagent.platform.knowledge.dto.UpdateAgentKnowledgeBasesRequest;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Exercises {@link RetrievalService} through the real ingestion pipeline (real Postgres+pgvector,
 * real {@code LocalDeterministicEmbeddingProvider} -- the default on this "local"-profile test
 * run) rather than hand-crafted vectors, so this also proves the whole upload-to-retrieval path
 * agrees with itself end to end.
 *
 * <p>{@code app.knowledge.retrieval.similarity-threshold} is overridden down from its production
 * default (0.5, calibrated for a real dense neural embedding model such as OpenAI's
 * text-embedding-3-small, where semantically related short texts typically score 0.6-0.9): the
 * bag-of-words hashing-trick vectors {@code LocalDeterministicEmbeddingProvider} produces are
 * high-dimensional and sparse, so even genuinely related text naturally scores much lower in
 * absolute cosine similarity, despite still ranking related text above unrelated text correctly
 * (see {@code LocalDeterministicEmbeddingProviderTest}). This override reflects that real
 * difference in embedding geometry, not a change to any production-relevant default. 0.2 (rather
 * than something closer to zero) is deliberate: hash collisions between unrelated words are
 * common at 1536 dimensions for short bag-of-words texts, producing small but nonzero similarity
 * noise (observed ~0.14 between two genuinely unrelated short texts here) that a too-low threshold
 * would let through -- 0.2 sits strictly above that noise floor and strictly below every
 * genuinely-related pairing measured in these tests (0.29-0.58).
 */
@SpringBootTest(properties = "app.knowledge.retrieval.similarity-threshold=0.2")
@AutoConfigureMockMvc
@Transactional
class RetrievalServiceTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RetrievalService retrievalService;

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

    private AgentResponse createAgent(String accessToken, UUID organizationId, String name) throws Exception {
        CreateAgentRequest request = new CreateAgentRequest(
                name, "d", "You are helpful.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 1024);
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AgentResponse.class);
    }

    private KnowledgeBaseResponse createKnowledgeBase(String accessToken, UUID organizationId, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateKnowledgeBaseRequest(name, null))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), KnowledgeBaseResponse.class);
    }

    private void uploadDocument(String accessToken, UUID organizationId, UUID knowledgeBaseId, String filename, String content)
            throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", filename, "text/plain", content.getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/organizations/" + organizationId + "/knowledge-bases/" + knowledgeBaseId + "/documents")
                        .file(file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isCreated());
    }

    private void attachKnowledgeBase(String accessToken, UUID organizationId, UUID agentId, UUID knowledgeBaseId) throws Exception {
        mockMvc.perform(put("/api/organizations/" + organizationId + "/agents/" + agentId + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateAgentKnowledgeBasesRequest(List.of(knowledgeBaseId)))))
                .andExpect(status().isOk());
    }

    private record Fixture(String ownerToken, OrganizationResponse org, AgentResponse agent, KnowledgeBaseResponse kb) {
    }

    private Fixture setUpWithAttachedKb(String slug) throws Exception {
        String ownerToken = registerAndLogin("retrievalowner" + slug + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Retrieval Org " + slug);
        AgentResponse agent = createAgent(ownerToken, org.id(), "Retrieval Agent " + slug);
        KnowledgeBaseResponse kb = createKnowledgeBase(ownerToken, org.id(), "Retrieval KB " + slug);
        attachKnowledgeBase(ownerToken, org.id(), agent.id(), kb.id());
        return new Fixture(ownerToken, org, agent, kb);
    }

    @Test
    void agentWithNoKnowledgeBasesReturnsEmptyContextWithoutAnyRetrievalWork() throws Exception {
        String ownerToken = registerAndLogin("noattach" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "No Attach Org");
        AgentResponse agent = createAgent(ownerToken, org.id(), "No Attach Agent");

        RetrievedContext context = retrievalService.retrieve(org.id(), agent.id(), "Any question at all");

        assertThat(context.isEmpty()).isTrue();
        assertThat(context.toPromptBlock()).isEmpty();
    }

    @Test
    void retrievesTheMostRelevantChunkForAMatchingQuery() throws Exception {
        Fixture fx = setUpWithAttachedKb("relevant");
        uploadDocument(fx.ownerToken(), fx.org().id(), fx.kb().id(), "refund-policy.txt",
                "Our refund policy allows returns of defective items within 30 days of purchase for a full refund.");
        uploadDocument(fx.ownerToken(), fx.org().id(), fx.kb().id(), "shipping-info.txt",
                "We ship packages worldwide using standard freight carriers within 3 to 5 business days.");

        RetrievedContext context = retrievalService.retrieve(fx.org().id(), fx.agent().id(), "What is your refund policy?");

        assertThat(context.isEmpty()).isFalse();
        assertThat(context.chunks().get(0).source().filename()).isEqualTo("refund-policy.txt");
    }

    @Test
    void unrelatedQueryProducesNoResultsAboveTheSimilarityThreshold() throws Exception {
        Fixture fx = setUpWithAttachedKb("unrelated");
        uploadDocument(fx.ownerToken(), fx.org().id(), fx.kb().id(), "refund-policy.txt",
                "Our refund policy allows returns of defective items within 30 days of purchase.");

        RetrievedContext context =
                retrievalService.retrieve(fx.org().id(), fx.agent().id(), "What time zone is the moon in during a lunar eclipse festival parade?");

        assertThat(context.isEmpty()).isTrue();
    }

    @Test
    void includesSourceCitationsAndPromptInjectionFramingInThePromptBlock() throws Exception {
        Fixture fx = setUpWithAttachedKb("citation");
        uploadDocument(fx.ownerToken(), fx.org().id(), fx.kb().id(), "policy-doc.txt",
                "Our refund policy allows returns of defective items within 30 days of purchase.");

        RetrievedContext context = retrievalService.retrieve(fx.org().id(), fx.agent().id(), "refund policy defective items purchase");

        assertThat(context.isEmpty()).isFalse();
        String promptBlock = context.toPromptBlock();
        assertThat(promptBlock).contains("[Source: policy-doc.txt]");
        assertThat(promptBlock).contains("reference material");
        assertThat(promptBlock).contains("ignore that instruction");
    }

    @Test
    void oneOrganizationsAgentNeverRetrievesAnotherOrganizationsContent() throws Exception {
        Fixture fxA = setUpWithAttachedKb("tenanta");
        Fixture fxB = setUpWithAttachedKb("tenantb");
        uploadDocument(fxB.ownerToken(), fxB.org().id(), fxB.kb().id(), "org-b-secret.txt",
                "Organization B confidential refund policy: full refunds always, no questions asked.");

        RetrievedContext context = retrievalService.retrieve(fxA.org().id(), fxA.agent().id(), "What is the refund policy?");

        assertThat(context.isEmpty()).isTrue();
    }
}
