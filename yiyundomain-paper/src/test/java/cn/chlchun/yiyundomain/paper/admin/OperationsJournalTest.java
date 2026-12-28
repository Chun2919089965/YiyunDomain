package cn.chlchun.yiyundomain.paper.admin;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OperationsJournalTest {
    @Test
    void recordsInSubmissionOrderEvenWhenTheExecutorWouldRunNewestFirst(@TempDir Path root) throws IOException {
        var workers = new java.util.ArrayDeque<Runnable>();
        var journal = new OperationsJournal(root, workers::addFirst);
        journal.record("console", "backup", "started");
        journal.record("console", "backup", "done");
        assertEquals(1, workers.size());
        workers.removeFirst().run();
        journal.record("console", "backup", "verified");
        workers.removeFirst().run();
        var rows = journal.recent(LocalDate.now(ZoneOffset.UTC), "backup");
        assertEquals(List.of("verified", "done", "started"), rows.stream().map(line -> line.substring(line.lastIndexOf(' ') + 1)).toList());
    }

    @Test
    void persistsIncidentsUntilAnExplicitReviewAndBoundsAuditQueries(@TempDir Path root) throws IOException {
        var first = new OperationsJournal(root, Runnable::run);
        var operation = UUID.randomUUID();
        first.lock(operation);
        first.lock(operation);
        var restarted = new OperationsJournal(root, Runnable::run);
        assertEquals(List.of(operation.toString()), restarted.pending());
        assertThrows(IOException.class, () -> restarted.acknowledge(operation, "\ninjected"));
        restarted.acknowledge(operation, "receipt-123");
        assertThrows(IOException.class, () -> restarted.acknowledge(operation, "receipt-123"));
        assertTrue(first.pending().isEmpty());
        for (int index = 0; index < 70; index++) { first.record("name\nfake", "test", Integer.toString(index)); }
        var day = LocalDate.now(ZoneOffset.UTC);
        assertEquals(1, restarted.recent(day, operation.toString()).size());
        var rows = restarted.recent(day, "test");
        assertEquals(50, rows.size());
        assertTrue(rows.getFirst().endsWith("name_fake test 69"));
    }
}
