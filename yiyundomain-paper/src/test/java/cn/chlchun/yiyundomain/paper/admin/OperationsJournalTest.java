package cn.chlchun.yiyundomain.paper.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.paper.config.MainConfig.AuditSection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OperationsJournalTest {
    @Test void retentionAndCompressionNeverTouchIncidentEvidence(@TempDir Path root) throws Exception {
        var policy = new AtomicReference<>(new AuditSection(false, 0, false, "Asia/Shanghai"));
        var journal = new OperationsJournal(root, Runnable::run, policy::get);
        var operation = UUID.randomUUID();
        journal.lock(operation);
        journal.record("tester", "today", "ok");
        assertTrue(journal.recent(journal.today(), "today").getFirst().contains("+08:00"));
        var yesterday = journal.today().minusDays(1);
        var logs = root.resolve("data/logs");
        var previous = Files.writeString(logs.resolve("audit-" + yesterday + ".log"), "older\nignored\nnewer\n");
        var expired = Files.writeString(logs.resolve("audit-" + yesterday.minusDays(1) + ".log"), "old");
        var unrelated = Files.writeString(logs.resolve("other.log"), "keep");
        journal.maintain();
        assertTrue(Files.exists(previous));
        assertTrue(Files.exists(expired));
        policy.set(new AuditSection(false, 2, true, "Asia/Shanghai"));
        journal.maintain();
        assertFalse(Files.exists(previous));
        assertFalse(Files.exists(expired));
        assertTrue(Files.exists(unrelated));
        assertEquals(List.of("newer", "older"), journal.recent(yesterday, "er"));
        assertEquals(List.of(operation.toString()), journal.pending());
        journal.acknowledge(operation, "evidence-123");
        policy.set(new AuditSection(false, 1, true, "Asia/Shanghai"));
        journal.maintain();
        assertTrue(journal.recent(yesterday, "").isEmpty());
        assertTrue(journal.pending().isEmpty());
        assertTrue(Files.exists(root.resolve("data/recovery/reviewed/" + operation + ".reviewed")));
        assertEquals(1, journal.recent(journal.today(), "evidence-123").size());
    }
}
