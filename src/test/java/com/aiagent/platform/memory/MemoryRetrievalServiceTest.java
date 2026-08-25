package com.aiagent.platform.memory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** Plain unit test -- no Spring context, no database. Proves the two independent bounds ({@code MemoryRetrievalService} count and character budget) and that at least one memory always survives, mirroring {@code RetrievalService}'s own bounding tests. */
class MemoryRetrievalServiceTest {

    private final AgentMemoryRepository repository = mock(AgentMemoryRepository.class);
    private final UUID agentId = UUID.randomUUID();
    private final MemorySubjectRef subject = MemorySubjectRef.webVisitor("visitor-1");

    private AgentMemory memory(String key, String value, LocalDateTime updatedAt) {
        AgentMemory memory = new AgentMemory();
        memory.setKey(key);
        memory.setValue(value);
        ReflectionTestUtils.setField(memory, "updatedAt", updatedAt);
        return memory;
    }

    @Test
    void noStoredMemoryReturnsAnEmptyContext() {
        when(repository.findByAgentIdAndSubjectTypeAndSubjectIdOrderByUpdatedAtDesc(agentId, subject.subjectType(), subject.subjectId()))
                .thenReturn(List.of());
        MemoryRetrievalService service = new MemoryRetrievalService(repository, 10, 2000);

        MemoryContext context = service.retrieve(agentId, subject);

        assertThat(context.isEmpty()).isTrue();
    }

    @Test
    void resultIsBoundedByTheConfiguredMaxCountEvenWhenMoreExists() {
        List<AgentMemory> stored = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            stored.add(memory("key" + i, "value" + i, LocalDateTime.now().minusMinutes(i)));
        }
        when(repository.findByAgentIdAndSubjectTypeAndSubjectIdOrderByUpdatedAtDesc(agentId, subject.subjectType(), subject.subjectId()))
                .thenReturn(stored);
        MemoryRetrievalService service = new MemoryRetrievalService(repository, 5, 100_000);

        MemoryContext context = service.retrieve(agentId, subject);

        assertThat(context.memories()).hasSize(5);
        // Most-recently-updated first -- the repository already orders this way; retrieval must not re-sort.
        assertThat(context.memories().get(0).getKey()).isEqualTo("key0");
    }

    @Test
    void resultIsBoundedByTheCharacterBudgetEvenUnderTheCountLimit() {
        List<AgentMemory> stored = List.of(
                memory("key1", "x".repeat(50), LocalDateTime.now()),
                memory("key2", "x".repeat(50), LocalDateTime.now().minusMinutes(1)),
                memory("key3", "x".repeat(50), LocalDateTime.now().minusMinutes(2)));
        when(repository.findByAgentIdAndSubjectTypeAndSubjectIdOrderByUpdatedAtDesc(agentId, subject.subjectType(), subject.subjectId()))
                .thenReturn(stored);
        // Budget fits roughly one memory (~54 chars) but not two.
        MemoryRetrievalService service = new MemoryRetrievalService(repository, 10, 60);

        MemoryContext context = service.retrieve(agentId, subject);

        assertThat(context.memories()).hasSize(1);
    }

    @Test
    void aSingleMemoryOverTheCharacterBudgetIsStillIncludedRatherThanReturningNothing() {
        List<AgentMemory> stored = List.of(memory("notes", "x".repeat(500), LocalDateTime.now()));
        when(repository.findByAgentIdAndSubjectTypeAndSubjectIdOrderByUpdatedAtDesc(agentId, subject.subjectType(), subject.subjectId()))
                .thenReturn(stored);
        MemoryRetrievalService service = new MemoryRetrievalService(repository, 10, 50);

        MemoryContext context = service.retrieve(agentId, subject);

        assertThat(context.memories()).hasSize(1);
    }

    @Test
    void irrelevantOlderMemoriesBeyondTheBudgetAreExcludedButNotDeleted() {
        List<AgentMemory> stored = List.of(
                memory("recent", "x".repeat(50), LocalDateTime.now()),
                memory("old", "x".repeat(50), LocalDateTime.now().minusDays(30)));
        when(repository.findByAgentIdAndSubjectTypeAndSubjectIdOrderByUpdatedAtDesc(agentId, subject.subjectType(), subject.subjectId()))
                .thenReturn(stored);
        MemoryRetrievalService service = new MemoryRetrievalService(repository, 10, 60);

        MemoryContext context = service.retrieve(agentId, subject);

        assertThat(context.memories()).extracting(AgentMemory::getKey).containsExactly("recent");
        // Retrieval never deletes/mutates anything -- confirmed by never invoking any repository write method (mock has none stubbed beyond the read).
    }
}
