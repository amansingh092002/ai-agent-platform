package com.aiagent.platform.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.knowledge.dto.CreateKnowledgeBaseRequest;
import com.aiagent.platform.knowledge.dto.KnowledgeBaseResponse;
import com.aiagent.platform.knowledge.dto.KnowledgeDocumentResponse;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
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
import tools.jackson.databind.type.TypeFactory;

/**
 * Real Spring context, real Postgres+pgvector, and (since these tests run on the default "local"
 * profile) the REAL {@link com.aiagent.platform.knowledge.embedding.LocalDeterministicEmbeddingProvider}
 * -- no provider is mocked here, so this exercises the entire ingestion pipeline for real:
 * upload -> store -> extract -> chunk -> embed -> persist chunks+embeddings -> COMPLETED.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class KnowledgeDocumentApiTest {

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
        String ownerToken = registerAndLogin("docowner" + slug + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Doc Org " + slug);
        KnowledgeBaseResponse kb = createKnowledgeBase(ownerToken, org.id(), "Doc KB " + slug);
        return new Fixture(ownerToken, org, kb);
    }

    private byte[] realPdfBytes(String... paragraphs) throws Exception {
        try (PDDocument document = new PDDocument()) {
            for (String paragraph : paragraphs) {
                PDPage page = new PDPage();
                document.addPage(page);
                try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                    stream.beginText();
                    stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    stream.newLineAtOffset(50, 700);
                    stream.showText(paragraph);
                    stream.endText();
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    // ---- upload: happy paths ----

    @Test
    void uploadingATxtFileCompletesProcessingAndProducesChunks() throws Exception {
        Fixture fx = setUp("txtok");
        String content = "Our return policy allows returns within 30 days of purchase. "
                + "Refunds are issued to the original payment method within 5 business days.";
        MockMultipartFile file = new MockMultipartFile("file", "policy.txt", "text/plain", content.getBytes(StandardCharsets.UTF_8));

        MvcResult result = mockMvc.perform(multipart("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + fx.kb().id() + "/documents")
                        .file(file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.originalFilename").value("policy.txt"))
                .andExpect(jsonPath("$.chunkCount").value(org.hamcrest.Matchers.greaterThan(0)))
                .andReturn();

        KnowledgeDocumentResponse doc =
                objectMapper.readValue(result.getResponse().getContentAsString(), KnowledgeDocumentResponse.class);
        List<DocumentChunk> chunks = documentChunkRepository.findByDocumentIdOrderByChunkIndexAsc(doc.id());
        assertThat(chunks).isNotEmpty();
        assertThat(chunks.get(0).getContent()).contains("return policy");
        assertThat(chunks.get(0).getOrganizationId()).isEqualTo(fx.org().id());
        assertThat(chunks.get(0).getKnowledgeBaseId()).isEqualTo(fx.kb().id());
    }

    @Test
    void uploadingAPdfFileCompletesProcessingWithPageNumbers() throws Exception {
        Fixture fx = setUp("pdfok");
        byte[] pdfBytes = realPdfBytes("Property listing: 123 Main St, 3 bedrooms, 2 bathrooms, listed at $450,000.");
        MockMultipartFile file = new MockMultipartFile("file", "listing.pdf", "application/pdf", pdfBytes);

        MvcResult result = mockMvc.perform(multipart("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + fx.kb().id() + "/documents")
                        .file(file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andReturn();

        KnowledgeDocumentResponse doc =
                objectMapper.readValue(result.getResponse().getContentAsString(), KnowledgeDocumentResponse.class);
        List<DocumentChunk> chunks = documentChunkRepository.findByDocumentIdOrderByChunkIndexAsc(doc.id());
        assertThat(chunks).isNotEmpty();
        assertThat(chunks.get(0).getPageNumber()).isEqualTo(1);
        assertThat(chunks.get(0).getContent()).contains("123 Main St");
    }

    @Test
    void markdownIsAcceptedAndProcessed() throws Exception {
        Fixture fx = setUp("mdok");
        String content = "# FAQ\n\n## Shipping\n\nWe ship worldwide within 3-5 business days.";
        MockMultipartFile file = new MockMultipartFile("file", "faq.md", "text/markdown", content.getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + fx.kb().id() + "/documents")
                        .file(file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    // ---- validation ----

    @Test
    void unsupportedContentTypeIsRejected() throws Exception {
        Fixture fx = setUp("unsupported");
        MockMultipartFile file = new MockMultipartFile("file", "image.png", "image/png", new byte[] {1, 2, 3});

        mockMvc.perform(multipart("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + fx.kb().id() + "/documents")
                        .file(file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void emptyFileIsRejected() throws Exception {
        Fixture fx = setUp("empty");
        MockMultipartFile file = new MockMultipartFile("file", "empty.txt", "text/plain", new byte[0]);

        mockMvc.perform(multipart("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + fx.kb().id() + "/documents")
                        .file(file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isBadRequest());
    }

    // ---- duplicate detection ----

    @Test
    void uploadingIdenticalContentTwiceIsRejectedAsDuplicate() throws Exception {
        Fixture fx = setUp("dup");
        String content = "Duplicate detection content.";
        MockMultipartFile first = new MockMultipartFile("file", "doc1.txt", "text/plain", content.getBytes(StandardCharsets.UTF_8));
        MockMultipartFile second = new MockMultipartFile("file", "doc2.txt", "text/plain", content.getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + fx.kb().id() + "/documents")
                        .file(first)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isCreated());

        mockMvc.perform(multipart("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + fx.kb().id() + "/documents")
                        .file(second)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isConflict());
    }

    @Test
    void identicalContentInDifferentKnowledgeBasesIsNotRejected() throws Exception {
        Fixture fx = setUp("dupcross");
        KnowledgeBaseResponse otherKb = createKnowledgeBase(fx.ownerToken(), fx.org().id(), "Other KB");
        String content = "Shared content across two knowledge bases.";

        mockMvc.perform(multipart("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + fx.kb().id() + "/documents")
                        .file(new MockMultipartFile("file", "a.txt", "text/plain", content.getBytes(StandardCharsets.UTF_8)))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isCreated());

        mockMvc.perform(multipart("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + otherKb.id() + "/documents")
                        .file(new MockMultipartFile("file", "b.txt", "text/plain", content.getBytes(StandardCharsets.UTF_8)))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isCreated());
    }

    // ---- failure handling ----

    @Test
    void corruptedPdfEndsUpFailedWithASafeMessageAndNoChunks() throws Exception {
        Fixture fx = setUp("corrupt");
        byte[] garbage = "this is not a real pdf file at all".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile file = new MockMultipartFile("file", "broken.pdf", "application/pdf", garbage);

        MvcResult result = mockMvc.perform(multipart("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + fx.kb().id() + "/documents")
                        .file(file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.processingError").exists())
                .andReturn();

        KnowledgeDocumentResponse doc =
                objectMapper.readValue(result.getResponse().getContentAsString(), KnowledgeDocumentResponse.class);
        // Never a raw parser exception class name/stack trace -- see KnowledgeDocumentService#safeErrorMessage.
        assertThat(doc.processingError()).doesNotContain("Exception");
        assertThat(documentChunkRepository.findByDocumentIdOrderByChunkIndexAsc(doc.id())).isEmpty();
    }

    // ---- list / get / delete ----

    @Test
    void ownerCanListGetAndDeleteDocuments() throws Exception {
        Fixture fx = setUp("crud");
        MockMultipartFile file =
                new MockMultipartFile("file", "doc.txt", "text/plain", "Some content here.".getBytes(StandardCharsets.UTF_8));
        MvcResult uploadResult = mockMvc.perform(multipart("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + fx.kb().id() + "/documents")
                        .file(file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isCreated())
                .andReturn();
        KnowledgeDocumentResponse doc =
                objectMapper.readValue(uploadResult.getResponse().getContentAsString(), KnowledgeDocumentResponse.class);

        MvcResult listResult = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + fx.kb().id() + "/documents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        List<KnowledgeDocumentResponse> list = objectMapper.readValue(
                listResult.getResponse().getContentAsString(),
                TypeFactory.createDefaultInstance().constructCollectionType(List.class, KnowledgeDocumentResponse.class));
        assertThat(list).hasSize(1);

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + fx.kb().id() + "/documents/" + doc.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk());

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + fx.kb().id() + "/documents/" + doc.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/knowledge-bases/" + fx.kb().id() + "/documents/" + doc.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isNotFound());
        assertThat(documentChunkRepository.findByDocumentIdOrderByChunkIndexAsc(doc.id())).isEmpty();
    }

    // ---- cross-tenant ----

    @Test
    void crossTenantDocumentAccessIsTreatedAsNotFound() throws Exception {
        Fixture fxA = setUp("crossa");
        Fixture fxB = setUp("crossb");
        MockMultipartFile file =
                new MockMultipartFile("file", "b.txt", "text/plain", "Org B content.".getBytes(StandardCharsets.UTF_8));
        MvcResult uploadResult = mockMvc.perform(multipart("/api/organizations/" + fxB.org().id() + "/knowledge-bases/" + fxB.kb().id() + "/documents")
                        .file(file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fxB.ownerToken()))
                .andExpect(status().isCreated())
                .andReturn();
        KnowledgeDocumentResponse docB =
                objectMapper.readValue(uploadResult.getResponse().getContentAsString(), KnowledgeDocumentResponse.class);

        // fxA's owner, using fxA's own organization+KB path, but Org B's document id.
        mockMvc.perform(get("/api/organizations/" + fxA.org().id() + "/knowledge-bases/" + fxA.kb().id() + "/documents/" + docB.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fxA.ownerToken()))
                .andExpect(status().isNotFound());
    }
}
