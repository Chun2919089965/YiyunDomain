/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api;

import java.util.Random;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.FreezeReason;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagSpec;
import cn.chlchun.yiyundomain.api.flag.FlagVisibility;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ApiValueTypesTest {
    @Test
    void levelOneDiscoveryWorksWithoutImplementingAdditionalMethods() throws Exception {
        var api = (YiyunDomainApi) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{YiyunDomainApi.class}, (proxy, method, arguments) -> {
                    assertTrue(method.isDefault());
                    return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method);
                });
        assertEquals(1, api.apiLevel());
        assertEquals("yiyundomain-v1", api.baseline());
        assertEquals(YiyunDomainApi.API_LEVEL, api.apiLevel());
        assertTrue(api.capabilities().containsAll(List.of("protection", "presence")));
        assertTrue(YiyunDomainApi.class.getMethod("protection").isDefault());
        assertTrue(YiyunDomainApi.class.getMethod("presence").isDefault());
        assertTrue(DomainOperations.class.getMethod("onPresence", java.util.function.Consumer.class).isDefault());
        assertTrue(api.capabilities().containsAll(List.of("regions", "structure", "groups", "flight", "flags", "maps", "attachments",
                "permissions", "teams", "memberships", "market", "rentals", "upkeep", "history", "network", "storage")));
        assertThrows(UnsupportedOperationException.class, () -> api.capabilities().clear());
        for (String service : api.capabilities()) {
            assertTrue(YiyunDomainApi.class.getMethod(service).getReturnType().isInterface(), service);
        }
    }

    @Test
    void flatShapesOperateOnTheProjectionAtEveryHeight() {
        var plot = DomainShape.flat(-5, -5, 4, 4).asFlat(-64, 319);
        var floor = plot.bounded(600, 604);
        assertTrue(plot.strictlyCovers(floor));
        assertFalse(floor.covers(plot));
        assertTrue(plot.intersects(floor));
        assertTrue(floor.intersects(plot));
        assertTrue(plot.protectedVolume().isEmpty());
        assertEquals(500, floor.protectedVolume().orElseThrow());
        assertFalse(plot.strictlyCovers(plot.asFlat(0, 1)));
        assertThrows(IllegalArgumentException.class, () -> plot.split(1, Axis.Y, 1));
        assertThrows(IllegalArgumentException.class, () -> plot.add("overlap", floor.envelope()));
        var hole = new Cuboid(-1, -900, -1, 0, -899, 0);
        var courtyard = plot.subtract(hole);
        assertTrue(courtyard.flat());
        assertEquals(96, courtyard.footprintArea());
        assertTrue(courtyard.addUncovered(hole).covers(plot));
        assertTrue(plot.split(1, Axis.X, 0).optimize().flat());
        for (int height : new int[] {Integer.MIN_VALUE, -1000, 0, 320, Integer.MAX_VALUE}) {
            assertTrue(courtyard.contains(4, height, 4));
            assertTrue(courtyard.at(4, height, 4).isPresent());
            assertFalse(courtyard.contains(0, height, 0));
            assertFalse(courtyard.intersects(hole.withHeight(height, height)));
            assertFalse(floor.contains(4, height, 4));
        }
    }

    @Test
    void regionUnionSupportsHolesCrossSeamCoverageAndVerticalStacks() {
        Cuboid box = new Cuboid(-10, -5, -10, 9, 4, 9);
        var split = DomainShape.of(box).split(1, Axis.X, -1);
        assertTrue(split.connected());
        assertTrue(split.covers(box));
        assertEquals(box, split.optimize().regions().getFirst().bounds());
        assertEquals(3, split.optimize().nextId());
        assertThrows(IllegalArgumentException.class, () -> split.add("overlap", box));
        var hollow = split.subtract(new Cuboid(-2, -5, -2, 1, 4, 1));
        assertEquals(384, hollow.footprintArea());
        assertEquals(3840, hollow.volume());
        assertFalse(hollow.contains(0, 1, 0));
        assertFalse(hollow.covers(box));
        assertTrue(hollow.connected());
        assertEquals(split.volume(), hollow.addUncovered(box).volume());
        assertEquals(split, split.addUncovered(box));
        assertEquals(split.region(1), split.addUncovered(new Cuboid(-4, -5, 0, 13, 4, 4)).region(1));
        assertThrows(IllegalArgumentException.class, () -> new DomainShape(List.of(), 1));
        var floors = DomainShape.of(box).add("loft", new Cuboid(-10, 5, -10, 9, 14, 9));
        assertEquals(400, floors.footprintArea());
        assertEquals(8000, floors.volume());
        assertTrue(floors.connected());
        assertFalse(floors.add("corner", new Cuboid(10, 15, 10, 12, 16, 12)).connected());
    }

    @Test
    void subtractionsMatchVoxelOracle() {
        var random = new Random(5211);
        var original = DomainShape.of(new Cuboid(-4, -4, -4, 4, 4, 4));
        for (int trial = 0; trial < 300; trial++) {
            Cuboid cut = Cuboid.ofCorners(random.nextInt(13) - 6, random.nextInt(13) - 6, random.nextInt(13) - 6,
                    random.nextInt(13) - 6, random.nextInt(13) - 6, random.nextInt(13) - 6);
            if (cut.encloses(original.envelope())) { continue; }
            var shape = original.subtract(cut);
            int area = 0;
            int volume = 0;
            for (int east = -4; east <= 4; east++) {
                for (int south = -4; south <= 4; south++) {
                    boolean occupied = false;
                    for (int height = -4; height <= 4; height++) {
                        boolean expected = !cut.contains(east, height, south);
                        assertEquals(expected, shape.contains(east, height, south));
                        if (expected) { volume++; occupied = true; }
                    }
                    if (occupied) { area++; }
                }
            }
            assertEquals(area, shape.footprintArea());
            assertEquals(volume, shape.volume());
            var restored = shape.addUncovered(original.envelope());
            assertTrue(restored.covers(original));
            assertEquals(original.volume(), restored.volume());
        }
    }

    @Test
    void creationContextDistinguishesDelegationFromOwnership() {
        var player = UUID.randomUUID();
        var context = new DomainOperations.Context(UUID.randomUUID(), DomainActor.player(player, "Alice"), "create",
                "home", "lobby", "REMOTE", Instant.EPOCH, DomainOperations.Source.PLAYER);
        assertTrue(context.isPersonalCreation(player));
        assertFalse(context.isPersonalCreation(UUID.randomUUID()));
        var floors = new DomainOperations.Context(UUID.randomUUID(), context.actor(), "create.floors",
                "home", "home", "LOCAL", Instant.EPOCH, DomainOperations.Source.PLAYER);
        assertTrue(floors.isPersonalCreation(player));
        assertFalse(floors.isPersonalCreation(UUID.randomUUID()));
        assertTrue(context.isRemote());
    }

    @Test
    void typedKeysAndUnlimitedLimitsHandleInvalidInputsExplicitly() {
        var owner = DataKey.uuid("magic", "owner");
        var player = UUID.randomUUID();
        assertEquals(player, owner.decode().apply(owner.encode().apply(player)));
        assertThrows(IllegalArgumentException.class, () -> DataKey.bool("magic", "active").decode().apply("yes"));
        assertThrows(IllegalArgumentException.class, () -> DataKey.text("magic", "bad:key"));
        var unlimited = new DomainLimits.Limit(-1);
        assertTrue(unlimited.isUnlimited());
        assertTrue(unlimited.allows(Long.MAX_VALUE));
        assertEquals(Long.MAX_VALUE, unlimited.remaining(42));
        assertEquals(0, new DomainLimits.Limit(3).remaining(10));
        assertThrows(IllegalArgumentException.class, () -> new DomainLimits.Limit(-2));
        assertThrows(IllegalArgumentException.class, () -> new DomainEditor.Spot(Double.NaN, 65, 10, 0, 0));
    }

    @Test
    void cuboidUsesClosedBounds() {
        Cuboid c = Cuboid.ofCorners(10, 70, -5, 0, 60, 5);
        assertEquals(new Cuboid(0, 60, -5, 10, 70, 5), c);
        assertEquals(11, c.sizeX());
        assertEquals(11, c.size(Axis.Y));
        assertEquals(11L * 11 * 11, c.volume());
        assertEquals(121, c.area());
        assertTrue(c.contains(10, 70, 5));
        assertFalse(c.contains(11, 70, 5));
        assertThrows(IllegalArgumentException.class, () -> new Cuboid(1, 0, 0, 0, 0, 0));
    }

    @Test
    void cuboidSetOperations() {
        Cuboid a = new Cuboid(0, 0, 0, 9, 9, 9);
        Cuboid b = new Cuboid(9, 9, 9, 20, 20, 20);
        Cuboid far = new Cuboid(30, 0, 0, 40, 9, 9);
        assertTrue(a.intersects(b));
        assertEquals(new Cuboid(9, 9, 9, 9, 9, 9), a.intersection(b));
        assertNull(a.intersection(far));
        assertTrue(a.encloses(new Cuboid(0, 0, 0, 9, 9, 9)));
        assertFalse(a.encloses(b));
        assertEquals(20, a.horizontalGap(far), "中间隔着 10..29 共 20 格");
        assertEquals(0, a.horizontalGap(new Cuboid(10, 0, 0, 12, 9, 9)), "贴边间距为 0");
        assertEquals(new Cuboid(-2, -1, -2, 11, 10, 11), a.expand(2, 1));
    }

    @Test
    void cuboidFaces() {
        Cuboid c = new Cuboid(0, 0, 0, 9, 9, 9);
        assertEquals(9, c.coordinate(Face.EAST));
        assertEquals(new Cuboid(0, 0, 0, 14, 9, 9), c.moveFace(Face.EAST, 5));
        assertEquals(new Cuboid(-5, 0, 0, 9, 9, 9), c.moveFace(Face.WEST, 5));
        assertEquals(new Cuboid(0, 0, 3, 9, 9, 9), c.moveFace(Face.NORTH, -3));
        assertEquals(Face.DOWN, Face.UP.opposite());
        assertThrows(IllegalArgumentException.class, () -> c.moveFace(Face.UP, -20));
    }

    @Test
    void flagKeysAreValidated() {
        FlagKey key = FlagKey.parse("yiyundomain:container.chest");
        assertEquals(FlagKey.builtin("container.chest"), key);
        assertEquals("yiyundomain:container.chest", key.asString());
        assertThrows(IllegalArgumentException.class, () -> FlagKey.parse("no-colon"));
        assertThrows(IllegalArgumentException.class, () -> FlagKey.of("Upper", "x"));
        assertThrows(IllegalArgumentException.class, () -> FlagKey.of("ns", "a..b"));
        FlagSpec spec = FlagSpec.privilege(FlagKey.of("myaddon", "spell")).parent(FlagKey.builtin("interact")).build();
        assertEquals("myaddon.flag.spell", spec.translationKey());
        assertEquals(FlagVisibility.ADVANCED, spec.visibility());
        assertFalse(spec.defaultValue());
    }

    @Test
    void freezeReasonBitsRoundTrip() {
        for (int bits = 0; bits < 8; bits++) {
            assertEquals(bits, FreezeReason.toBits(FreezeReason.fromBits(bits)));
        }
        assertEquals(5, FreezeReason.toBits(EnumSet.of(FreezeReason.UPKEEP, FreezeReason.ADMIN)));
    }

    @Test
    void resultSupportsPatternMatching() {
        Result<String, Failure> ok = Result.ok("done");
        Result<String, Failure> err = Result.err(new Failure.Overlap(List.of()));
        assertEquals("DONE", ok.map(String::toUpperCase).value());
        String described = switch (err) {
            case Result.Ok<String, Failure>(var value) -> value;
            case Result.Err<String, Failure>(Failure.Overlap(var conflicts)) -> "overlap " + conflicts.size();
            case Result.Err<String, Failure> _ -> "other";
        };
        assertEquals("overlap 0", described);
        assertThrows(IllegalStateException.class, err::value);
        assertThrows(IllegalStateException.class, ok::error);
    }
}
