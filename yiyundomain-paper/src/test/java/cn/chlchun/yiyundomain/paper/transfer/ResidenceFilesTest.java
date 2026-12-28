package cn.chlchun.yiyundomain.paper.transfer;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.transfer.ForeignData.TargetWorld;
import cn.chlchun.yiyundomain.core.transfer.ImportReport.Kind;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ResidenceFilesTest {
    private static final TargetWorld TARGET = new TargetWorld(WORLD, WorldBounds.OVERWORLD);
    @TempDir Path directory;

    @Test
    void readsBothAreaFormatsRecursivelyWithoutFillingHolesOrImportingFlags() throws Exception {
        Path worlds = Files.createDirectories(directory.resolve("Save/Worlds"));
        Path file = worlds.resolve("res_old_world.yml");
        String yaml = """
                Flags: {1: {build: true}}
                Residences:
                  town:
                    UUID: 11111111-1111-1111-1111-111111111111
                    Permissions: {OwnerUUID: %s, OwnerLastKnownName: Alice, AreaFlags: 1, PlayerFlags: {Bob: 1}}
                    CreatedOn: 1700000000000
                    StoredMoney: 5
                    Areas:
                      block: '0:0:0:9:9:9'
                      wing: {X1: 14, Y1: 9, Z1: 4, X2: 5, Y2: 0, Z2: 0}
                    TPLoc: '4.5:0:4.5:20:70'
                    Subzones:
                      shop:
                        Permissions: {OwnerUUID: %s, OwnerLastKnownName: Bob}
                        Areas: {main: '10:0:0:14:2:4'}
                        TPLoc: {X: 12, Y: 0, Z: 3, Pitch: 10, Yaw: 30}
                """.formatted(ALICE, BOB);
        Files.writeString(file, yaml);
        Files.writeString(worlds.resolve("tmp_res_old_world.yml"), "invalid: [");
        Files.writeString(directory.resolve("Save/rent.yml"), "RentSystem: {Rented: {town: {Player: Bob}}}");
        var data = ResidenceFiles.read(directory, Map.of("old_world", TARGET));
        assertEquals(2, data.domains().size());
        var root = data.domains().getFirst();
        var child = data.domains().getLast();
        assertEquals(1250, root.shape().volume());
        assertFalse(root.shape().contains(14, 9, 9));
        assertTrue(root.shape().contains(14, 9, 4));
        assertEquals(2, root.shape().regions().size());
        assertEquals("wing", root.shape().regions().getLast().name());
        assertEquals(Instant.ofEpochMilli(1700000000000L), root.createdAt());
        assertEquals(new Position(4.5, 0, 4.5, 70, 20), root.teleport());
        assertEquals(new Position(12, 0, 3, 30, 10), child.teleport());
        assertEquals(root.source(), child.parent());
        assertEquals(BOB, child.owner());
        assertEquals(2, data.players().size());
        assertTrue(data.issues().stream().allMatch(issue -> issue.kind() == Kind.ECONOMY));
        assertEquals(2, data.issues().size());
        assertEquals(data, ResidenceFiles.read(directory, Map.of("old_world", TARGET)));
        assertEquals(yaml, Files.readString(file));
    }

    @Test
    void missingTemporaryOrServerOwnersAndBrokenAreasDoNotCreatePartialClaims() throws Exception {
        Path worlds = Files.createDirectories(directory.resolve("Save/Worlds"));
        Files.writeString(worlds.resolve("res_world.yml"), """
                Residences:
                  unknown:
                    Permissions: {OwnerLastKnownName: Alice}
                  temporary:
                    Permissions: {OwnerUUID: ffffffff-1234-4321-1234-123456789012}
                  server:
                    Permissions: {OwnerUUID: 00000000-0000-0000-0000-000000000000}
                  broken:
                    Permissions: {OwnerUUID: %s}
                    Areas: {main: '1:1:1:4:4:4', missing: {X1: 0}}
                  valid:
                    Permissions: {OwnerUUID: %s}
                    Areas: {main: '-1:-10:-3:1:1:4'}
                    TPLoc: invalid
                """.formatted(ALICE, BOB));
        var data = ResidenceFiles.read(directory, Map.of());
        assertEquals(1, data.domains().size());
        assertEquals("valid", data.domains().getFirst().name());
        assertNull(data.domains().getFirst().world());
        assertNull(data.domains().getFirst().teleport());
        assertEquals(5, data.issues().size());
        assertEquals(3, data.issues().stream().filter(issue -> issue.kind() == Kind.OWNER).count());
    }

    @Test
    void mapsWorldNamesOrUuidsOnlyToLoadedWorlds() throws Exception {
        Path mapping = directory.resolve("mapping.yml");
        var loaded = Map.of("new", TARGET);
        Files.writeString(mapping, "worlds: {old: new}\n");
        assertEquals(TARGET, ImportFiles.worlds(loaded, mapping, true).get("old"));
        assertEquals(TARGET, ImportFiles.worlds(loaded, mapping, false).get(WORLD.toString()));
        Files.writeString(mapping, "worlds: {old: absent}\n");
        assertThrows(ConfigException.class, () -> ImportFiles.worlds(loaded, mapping, true));
    }
}
