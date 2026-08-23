package com.aiagent.platform.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiagent.platform.organization.MembershipStatus;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationMembershipService;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import com.aiagent.platform.rbac.RoleRepository;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;

/**
 * Regression test for a genuine check-then-act race in {@link KnowledgeDocumentService#uploadDocument}:
 * the upfront {@code findByKnowledgeBaseIdAndChecksum} duplicate check is only a fast path, not the
 * source of truth -- two concurrent uploads of byte-identical content to the same knowledge base
 * could previously both pass it before either committed, each independently extracting/chunking/
 * embedding the same content (real cost for content already present, exactly what checksum-based
 * duplicate detection exists to prevent). {@code uq_knowledge_documents_kb_checksum} (see V15)
 * closes this at the database level. Deliberately NOT {@code @Transactional}, matching {@code
 * LlmUsageGuardConcurrencyTest}: concurrent uploads need their own genuinely separate transactions
 * for the unique constraint to actually serialize them.
 */
@SpringBootTest
class KnowledgeDocumentConcurrencyTest {

    @Autowired
    private KnowledgeDocumentService knowledgeDocumentService;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private OrganizationMembershipService organizationMembershipService;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private KnowledgeBaseRepository knowledgeBaseRepository;

    @Autowired
    private KnowledgeDocumentRepository knowledgeDocumentRepository;

    @Autowired
    private DocumentChunkRepository documentChunkRepository;

    @Autowired
    private KnowledgeUsageRecordRepository knowledgeUsageRecordRepository;

    private UUID organizationId;

    /**
     * Deliberately not {@code @Transactional} (see the class Javadoc), so this test's writes are
     * real and must be cleaned up manually -- matching {@code LlmUsageGuardConcurrencyTest}.
     * {@code knowledge_usage_records} rows reference {@code organizationId} with {@code ON DELETE
     * SET NULL} (not CASCADE -- see V14), so they must be deleted explicitly before the
     * organization itself; everything else (knowledge base, documents, chunks) cascades from the
     * organization delete.
     */
    @AfterEach
    void tearDown() {
        if (organizationId == null) {
            return;
        }
        knowledgeUsageRecordRepository.findAll().stream()
                .filter(r -> organizationId.equals(r.getOrganizationId()))
                .forEach(knowledgeUsageRecordRepository::delete);
        organizationRepository.findById(organizationId).ifPresent(organizationRepository::delete);
    }

    @Test
    void onlyOneOfManyConcurrentUploadsOfIdenticalContentIsPersistedAndEmbedded() throws Exception {
        Organization organization = new Organization();
        organization.setName("Concurrency KB Org " + UUID.randomUUID());
        organization.setSlug("concurrency-kb-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        organization = organizationRepository.saveAndFlush(organization);
        organizationId = organization.getId();

        long userId = 9001L;
        UUID adminRoleId = roleRepository.findByOrganizationIdIsNullAndName("ADMIN").orElseThrow().getId();
        organizationMembershipService.addMember(organization.getId(), userId, adminRoleId, MembershipStatus.ACTIVE);

        KnowledgeBase knowledgeBase = new KnowledgeBase();
        knowledgeBase.setOrganizationId(organization.getId());
        knowledgeBase.setName("Concurrency KB");
        knowledgeBase = knowledgeBaseRepository.saveAndFlush(knowledgeBase);

        UUID knowledgeBaseId = knowledgeBase.getId();
        byte[] identicalContent = "Identical concurrent upload content for duplicate detection."
                .getBytes(StandardCharsets.UTF_8);

        int concurrentUploads = 8;
        ExecutorService executor = Executors.newFixedThreadPool(concurrentUploads);
        CountDownLatch startLatch = new CountDownLatch(1);

        try {
            List<Callable<Boolean>> tasks = IntStream.range(0, concurrentUploads)
                    .<Callable<Boolean>>mapToObj(i -> () -> {
                        startLatch.await();
                        MockMultipartFile file = new MockMultipartFile(
                                "file", "identical-" + i + ".txt", "text/plain", identicalContent);
                        try {
                            knowledgeDocumentService.uploadDocument(organizationId, knowledgeBaseId, userId, file);
                            return true;
                        } catch (DuplicateDocumentException ex) {
                            return false;
                        }
                    })
                    .collect(Collectors.toList());

            List<Future<Boolean>> futures = tasks.stream().map(executor::submit).collect(Collectors.toList());
            startLatch.countDown();

            long succeeded = 0;
            for (Future<Boolean> future : futures) {
                if (future.get(30, TimeUnit.SECONDS)) {
                    succeeded++;
                }
            }

            // Exactly one upload wins the race, regardless of how many raced for it -- every other
            // concurrent upload of the same content is rejected as a duplicate, not silently
            // processed a second time.
            assertThat(succeeded).isEqualTo(1);

            List<KnowledgeDocument> documents = knowledgeDocumentRepository.findByKnowledgeBaseIdOrderByCreatedAtDesc(knowledgeBaseId);
            assertThat(documents).hasSize(1);
            assertThat(documents.get(0).getStatus()).isEqualTo(KnowledgeDocumentStatus.COMPLETED);

            // Embedded exactly once -- no wasted embedding cost for the content the race almost
            // let through a second time.
            assertThat(documentChunkRepository.countByDocumentId(documents.get(0).getId())).isEqualTo(1L);
            long successfulDocumentEmbeddings = knowledgeUsageRecordRepository.findAll().stream()
                    .filter(r -> organizationId.equals(r.getOrganizationId()))
                    .filter(r -> r.getUsageType() == KnowledgeUsageType.DOCUMENT_EMBEDDING)
                    .filter(r -> r.getStatus() == com.aiagent.platform.llm.UsageRequestStatus.SUCCESS)
                    .count();
            assertThat(successfulDocumentEmbeddings).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }
}
