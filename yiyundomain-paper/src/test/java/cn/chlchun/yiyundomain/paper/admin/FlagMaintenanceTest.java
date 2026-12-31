package cn.chlchun.yiyundomain.paper.admin;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagSpec;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.flag.FlagOverride;
import cn.chlchun.yiyundomain.core.flag.FlagRegistry;
import cn.chlchun.yiyundomain.core.mail.Mailbox;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.Template;
import cn.chlchun.yiyundomain.core.model.TemplateId;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.FlagCleanup;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import cn.chlchun.yiyundomain.network.RecordCodec;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FlagMaintenanceTest {
    @TempDir Path directory;
    private static final FlagKey GONE = FlagKey.of("magic", "cast.fire");
    private static final FlagKey ACTIVE = FlagKey.of("magic", "cast.water");

    @Test
    void respectsRegisteredDisabledAndBuiltinKeysAndBacksUpOnlyMatchingFiles() throws Exception {
        FlagRegistry registry = new FlagRegistry();
        BuiltinFlags.registerAll(registry);
        registry.register(FlagSpec.privilege(ACTIVE).build());
        var flags = registry.freeze(Map.of(ACTIVE, FlagOverride.disabled()));
        FlagKey other = FlagKey.of("magic_extra", "cast.fire");
        FlagKey builtin = FlagKey.builtin("obsolete");
        FlagKey configOnly = FlagKey.of("magic", "never_used");
        Path addons = Files.createDirectories(directory.resolve("rules/flags/addons/magic"));
        Path mixed = addons.resolve("privilege-spells.yml");
        String original = "flags:\n  'magic:cast.fire':\n    default: deny\n  'magic:cast.water':\n    default: allow\n";
        Files.writeString(mixed, original);
        Path extra = Files.writeString(addons.resolve("privilege-extra.yml"), "flags:\n  'magic:never_used': {default: deny}\n");
        Files.writeString(addons.resolve("notes.yml"), "keep");
        Path cache = Files.createDirectories(directory.resolve("data/cache/config/rules/flags/addons/magic")).resolve("privilege-spells.yml");
        Files.writeString(cache, "flags:\n  'magic:cast.fire': {default: deny}\n");
        var files = FlagFiles.read(directory, flags, "magic");
        assertEquals(Set.of(GONE, configOnly), files.keys());
        assertEquals(3, files.configs().size());
        RuleSet rules = RuleSet.builder().deny(GONE).allow(ACTIVE).allow(builtin).deny(other).build();
        var domain = Fixtures.top("Town", ALICE, Fixtures.column(0, 0, 5, 5)).amend(editor -> editor.guestRules(rules));
        var snapshot = DomainSnapshot.empty(flags, WorldRules.NONE).apply(ChangeSet.upsert(DomainRecord.of(domain)));
        var mailbox = new Mailbox();
        mailbox.apply(SideEffects.builder().template(new Template(TemplateId.random(), ALICE, "guest", rules)).build());
        var all = FlagCleanup.inspect(snapshot, mailbox, files.keys(), null);
        assertEquals(Set.of(GONE, other, configOnly), all.flags().keySet());
        var review = FlagCleanup.inspect(snapshot, mailbox, files.keys(), "magic");
        assertEquals(2, review.rules());
        assertEquals(Set.of(GONE, configOnly), review.flags().keySet());
        Path backup = files.backup(review);
        assertEquals(review, RecordCodec.decode(JsonParser.parseString(Files.readString(backup.resolve("rules.json"))),
                FlagCleanup.Review.class));
        assertEquals(original, Files.readString(backup.resolve(directory.relativize(mixed))));
        assertEquals(Files.readString(cache), Files.readString(backup.resolve(directory.relativize(cache))));
        Files.writeString(extra, "changed");
        assertEquals(1, files.removeUnchanged());
        assertEquals("flags:\n  'magic:cast.water':\n    default: allow\n", Files.readString(mixed));
        assertFalse(Files.exists(cache));
        assertEquals("changed", Files.readString(extra));
        assertEquals("keep", Files.readString(addons.resolve("notes.yml")));
    }

    @Test
    void previewIsScopedAndAnUnavailableBackupDoesNotTouchConfigs() throws Exception {
        Files.createDirectories(directory.resolve("rules/flags/addons/magic"));
        Path config = Files.writeString(directory.resolve("rules/flags/addons/magic/privilege-spells.yml"), "flags:\n  'magic:cast.fire': {default: allow}\n");
        var files = FlagFiles.read(directory, Fixtures.flags(), "magic");
        var review = FlagCleanup.inspect(Fixtures.empty(), new Mailbox(), files.keys(), "magic");
        Actor admin = Actor.player(ALICE, "Alice");
        var preview = new FlagMaintenance.Preview(admin, review, files, NOW.plusSeconds(600));
        assertTrue(preview.accepts(admin, "magic", NOW));
        assertFalse(preview.accepts(Actor.player(BOB, "Bob"), "magic", NOW));
        assertFalse(preview.accepts(admin, "other", NOW));
        assertFalse(preview.accepts(admin, "magic", NOW.plusSeconds(600)));
        Files.createDirectories(directory.resolve("data"));
        Files.writeString(directory.resolve("data/backups"), "blocked");
        assertThrows(IOException.class, () -> files.backup(review));
        assertEquals("flags:\n  'magic:cast.fire': {default: allow}\n", Files.readString(config));
    }
}
