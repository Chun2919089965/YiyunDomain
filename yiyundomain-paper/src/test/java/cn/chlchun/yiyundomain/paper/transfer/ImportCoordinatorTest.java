package cn.chlchun.yiyundomain.paper.transfer;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.transfer.ForeignData;
import cn.chlchun.yiyundomain.core.transfer.ImportReport;
import cn.chlchun.yiyundomain.paper.transfer.ImportCoordinator.Preview;
import cn.chlchun.yiyundomain.paper.transfer.ImportCoordinator.Source;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ImportCoordinatorTest {
    @Test
    void confirmationRequiresTheOriginalSourceAndAdministratorBeforeExpiry() {
        Actor admin = Actor.player(ALICE, "Alice");
        Preview preview = new Preview(Source.RESIDENCE, admin, new ForeignData(List.of(), List.of(), List.of()),
                new ImportReport(1, 0, 1, Set.of(BOB), 0, 0, List.of()), NOW.plusSeconds(900));
        assertTrue(preview.accepts(Source.RESIDENCE, admin, NOW.plusSeconds(899)));
        assertFalse(preview.accepts(Source.RESIDENCE, admin, NOW.plusSeconds(900)));
        assertFalse(preview.accepts(Source.DOMINION, admin, NOW));
        assertFalse(preview.accepts(Source.RESIDENCE, Actor.player(BOB, "Bob"), NOW));
    }
}
