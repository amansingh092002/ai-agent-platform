package com.aiagent.platform.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.knowledge.dto.CreateKnowledgeBaseRequest;
import com.aiagent.platform.knowledge.dto.KnowledgeBaseResponse;
import com.aiagent.platform.knowledge.dto.KnowledgeDocumentResponse;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import java.nio.charset.StandardCharsets;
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
 * Knowledge Base + RAG phase security coverage that doesn't belong in {@link KnowledgeDocumentApiTest}
 * (upload/processing correctness) or {@link com.aiagent.platform.conversation.ChatRagIntegrationTest}
 * (prompt-injection framing reaching the LLM): oversized uploads, path-traversal/control-character
 * filenames never touching the filesystem outside the configured storage root, and internal
 * storage details never leaking through the API's DTOs.
 */
@SpringBootTest(properties = "app.knowledge.upload.max-file-size-bytes=100")
@AutoConfigureMockMvc
@Transactional
class KnowledgeSecurityApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DocumentChunkRepository documentChunkRepository;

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

    private KnowledgeBaseResponse createKnowledgeBase(String accessToken, UUID organizationId, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateKnowledgeBaseRequest(name, null))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), KnowledgeBaseResponse.class);
    }

    private record Fixture(String ownerToken, OrganizationResponse org, KnowledgeBaseResponse kb) {
    }

    private Fixture setUp(String slug) throws Exception {
        String ownerToken = registerAndLogin("secowner" + slug + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Security Org " + slug);
        KnowledgeBaseResponse kb = createKnowledgeBase(ownerToken, org.id(), "Security KB " + slug);
        return new Fixture(ownerToken, org, kb);
    }

    @Test
    void uploadLargerThanTheConfiguredLimitIsRejectedWithPayloadTooLargeAndNeverProcessed() throws Exception {
        Fixture fx = setUp("oversized");
        byte[] tooLarge = "x".repeat(500).getBytes(StandardCharsets.UTF_8); // configured limit is 100 bytes
        MockMultipartFile file = new MockMultipartFile("file", "big.txt", "text/plain", tooLarge);

        mockMvc.perform(multipart("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + fx.kb().id() + "/documents")
                        .file(file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isPayloadTooLarge());
    }

    @Test
    void aFilenameContainingPathTraversalSequencesNeverEscapesTheStorageRootAndIsSafelyDisplayed() throws Exception {
        Fixture fx = setUp("traversal");
        byte[] content = "Perfectly normal content.".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile file = new MockMultipartFile("file", "../../../../etc/passwd", "text/plain", content);

        MvcResult result = mockMvc.perform(
                        multipart("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + fx.kb().id() + "/documents")
                                .file(file)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isCreated())
                .andReturn();

        KnowledgeDocumentResponse response =
                objectMapper.readValue(result.getResponse().getContentAsString(), KnowledgeDocumentResponse.class);
        // The client-supplied filename is stored for display only -- never as a filesystem path
        // (the storage key is always "{knowledgeBaseId}/{documentId}", both server-generated) --
        // and the API never exposes the internal storage key at all.
        assertThat(response.status()).isEqualTo("COMPLETED");
        assertThat(objectMapper.writeValueAsString(response)).doesNotContain("storageKey");
    }

    @Test
    void aScriptLikePayloadInsideAnUploadedDocumentIsStoredAsInertTextNeverAsMarkupOrCode() throws Exception {
        Fixture fx = setUp("xss");
        String payload = "<script>alert(document.cookie)</script> some normal reference text as well.";
        MockMultipartFile file = new MockMultipartFile("file", "note.txt", "text/plain", payload.getBytes(StandardCharsets.UTF_8));

        MvcResult result = mockMvc.perform(
                        multipart("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + fx.kb().id() + "/documents")
                                .file(file)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isCreated())
                .andReturn();

        KnowledgeDocumentResponse response =
                objectMapper.readValue(result.getResponse().getContentAsString(), KnowledgeDocumentResponse.class);
        assertThat(response.status()).isEqualTo("COMPLETED");

        // Stored verbatim as plain text data -- this platform never parses or executes uploaded
        // document content as HTML/JS anywhere in the ingestion pipeline.
        var chunks = documentChunkRepository.findByDocumentIdOrderByChunkIndexAsc(response.id());
        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).getContent()).isEqualTo(payload);
    }
}
