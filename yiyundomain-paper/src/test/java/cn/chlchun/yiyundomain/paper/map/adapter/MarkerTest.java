package cn.chlchun.yiyundomain.paper.map.adapter;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.map.DomainMaps;
import cn.chlchun.yiyundomain.api.map.MapFeature;
import cn.chlchun.yiyundomain.core.map.ProjectedShape;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.MapConfig;
import de.bluecolored.bluemap.api.markers.ExtrudeMarker;
import de.bluecolored.bluemap.api.markers.LineMarker;
import de.bluecolored.bluemap.api.markers.ShapeMarker;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import xyz.jpenilla.squaremap.api.marker.MultiPolygon;
import xyz.jpenilla.squaremap.api.marker.Polyline;

class MarkerTest {
    @Test void dividerMarkersUseTheSharedFaceAndSkipLabels(@TempDir Path directory) throws Exception {
        var defaults = MapConfig.load(new ConfigFiles(directory, getClass().getClassLoader())).context();
        assertFalse(defaults.divider().enabled());
        var divider = new DomainMaps.Divider(true, 0xDC22FF, 3);
        var volume = new DomainMaps.Context(defaults.layers(), Map.of(), false, DomainMaps.Mode.VOLUME, 64, divider);
        var flat = new DomainMaps.Context(defaults.layers(), Map.of(), false, DomainMaps.Mode.FLAT, 64, divider);
        var layer = DomainMaps.Layer.DOMAIN;
        var style = defaults.layers().get(layer);
        var shape = DomainShape.of(box(-8, 10, 0, -1, 20, 9)).add("east", box(0, 10, 0, 7, 20, 9));
        var feature = new MapFeature(newId(), 1, new DomainMaps.World("test", WORLD), true, "home", "home", Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), 0, DomainState.ACTIVE, new ProjectedShape(shape),
                Map.of(layer, style), "home", Optional.empty(), true);
        var square = assertInstanceOf(Polyline.class, SquaremapAdapter.divider(feature, divider));
        assertEquals(1, square.points().size());
        assertEquals(2, square.points().getFirst().size());
        assertEquals(new java.awt.Color(divider.color()), square.markerOptions().strokeColor());
        assertEquals(1, BlueMapAdapter.render(feature, layer, style, defaults).size());
        var raised = BlueMapAdapter.render(feature, layer, style, volume);
        assertEquals(17, raised.size());
        assertEquals(0, assertInstanceOf(ExtrudeMarker.class, raised.getFirst()).getLineWidth());
        var seams = raised.stream().filter(LineMarker.class::isInstance).map(LineMarker.class::cast)
                .filter(marker -> marker.getLineWidth() == divider.width()).toList();
        assertEquals(4, seams.size());
        assertTrue(seams.stream().allMatch(marker -> !marker.isListed() && marker.getLineColor().getRed() == 0xDC
                && marker.getLine().getMin().getX() == 0 && marker.getLine().getMax().getX() == 0));
        var top = BlueMapAdapter.render(feature, layer, style, flat);
        assertEquals(2, top.size());
        assertEquals(64, assertInstanceOf(LineMarker.class, top.getLast()).getLine().getMin().getY());
        assertEquals(1, BlueMapAdapter.render(feature, DomainMaps.Layer.LABEL, style, volume).size());
    }

    @Test void nativeMarkersKeepHoleHeightAndEscapedPopup(@TempDir Path directory) throws Exception {
        var context = MapConfig.load(new ConfigFiles(directory, getClass().getClassLoader())).context();
        var shape = DomainShape.of(box(0, 10, 0, 9, 20, 9)).subtract(column(2, 2, 4, 4));
        var layer = DomainMaps.Layer.DOMAIN;
        var style = context.layers().get(layer);
        var feature = new MapFeature(newId(), 1, new DomainMaps.World("test", WORLD), true, "home", "<b>", Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), 0, DomainState.ACTIVE, new ProjectedShape(shape),
                Map.of(layer, style), "<test>\n&", Optional.empty(), true);
        var square = assertInstanceOf(MultiPolygon.class, SquaremapAdapter.render(feature, layer, style));
        assertEquals(1, square.subPolygons().getFirst().negativeSpace().size());
        assertEquals("&lt;test&gt;<br>&amp;", square.markerOptions().clickTooltip());
        var hybrid = new DomainMaps.Context(context.layers(), Map.of(), false, DomainMaps.Mode.HYBRID, 64);
        var flat = assertInstanceOf(ShapeMarker.class, BlueMapAdapter.render(feature, layer, style, hybrid).getFirst());
        assertEquals(1, flat.getHoles().size());
        assertEquals(0x55, flat.getFillColor().getRed());
        var volume = new DomainMaps.Context(context.layers(), Map.of(), false, DomainMaps.Mode.VOLUME, 64);
        assertInstanceOf(ExtrudeMarker.class, BlueMapAdapter.render(feature, layer, style, context).getFirst());
        var raised = assertInstanceOf(ExtrudeMarker.class, BlueMapAdapter.render(feature, layer, style, volume).getFirst());
        assertEquals(10, raised.getShapeMinY());
        assertEquals(21, raised.getShapeMaxY());
        assertEquals(1, raised.getHoles().size());
    }
}
