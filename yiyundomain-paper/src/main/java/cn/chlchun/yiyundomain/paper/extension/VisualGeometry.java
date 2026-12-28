package cn.chlchun.yiyundomain.paper.extension;

import cn.chlchun.yiyundomain.api.DomainVisuals;
import cn.chlchun.yiyundomain.api.DomainVisuals.Point;
import cn.chlchun.yiyundomain.api.DomainVisuals.Shape;
import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.nms.Overlay;
import cn.chlchun.yiyundomain.paper.border.Outline;
import java.util.ArrayList;
import java.util.List;

record VisualGeometry(List<Shape> shapes, List<Overlay.Element> fixed, List<Shape> personalized) {
    static VisualGeometry compile(List<Shape> input) {
        List<Shape> shapes = List.copyOf(input);
        List<Overlay.Element> fixed = new ArrayList<>();
        List<Shape> personalized = new ArrayList<>();
        for (Shape shape : shapes) {
            switch (shape) {
                case Shape.Line line -> add(fixed, line.from(), line.to(), line.color());
                case Shape.Path path -> {
                    var points = path.points();
                    for (int index = 1; index < points.size(); index++) {
                        add(fixed, points.get(index - 1), points.get(index), path.color());
                    }
                    if (path.closed()) { add(fixed, points.getLast(), points.getFirst(), path.color()); }
                }
                case Shape.Circle circle -> ring(fixed, circle.center(), circle.normal(), circle.radius(), circle.segments(), circle.color());
                case Shape.Sphere sphere -> {
                    for (Axis normal : Axis.values()) {
                        ring(fixed, sphere.center(), normal, sphere.radius(), sphere.segments(), sphere.color());
                    }
                }
                case Shape.Wireframe frame -> Outline.box(fixed, frame.bounds(), frame.color());
                case Shape.FaceHighlight face -> Outline.sheet(fixed, face.bounds(), face.face());
                case Shape.Button button -> fixed.add(new Overlay.Target(button.x(), button.y(), button.z(), button.width(), button.height(), button.id()));
                case Shape.Label _, Shape.ItemModel _ -> personalized.add(shape);
            }
            if (fixed.size() + personalized.size() > DomainVisuals.MAX_ELEMENTS) {
                throw new IllegalArgumentException("每组图形展开后最多 " + DomainVisuals.MAX_ELEMENTS + " 个元素");
            }
        }
        return new VisualGeometry(shapes, List.copyOf(fixed), List.copyOf(personalized));
    }

    private static void add(List<Overlay.Element> out, Point from, Point to, int color) {
        double east = to.east() - from.east();
        double height = to.height() - from.height();
        double south = to.south() - from.south();
        double length = Math.sqrt(east * east + height * height + south * south);
        if (length >= 0.0001) {
            out.add(new Overlay.Segment(from.east(), from.height(), from.south(), east, height, south, length, color & 0xFFFFFF));
        }
    }

    private static void ring(List<Overlay.Element> out, Point center, Axis normal, double radius, int count, int color) {
        Point first = point(center, normal, radius, 0);
        Point previous = first;
        for (int index = 1; index <= count; index++) {
            double angle = Math.TAU * index / count;
            Point next = index == count ? first : point(center, normal, radius * Math.cos(angle), radius * Math.sin(angle));
            add(out, previous, next, color);
            previous = next;
        }
    }

    private static Point point(Point center, Axis normal, double along, double across) {
        return switch (normal) {
            case X -> new Point(center.east(), center.height() + along, center.south() + across);
            case Y -> new Point(center.east() + along, center.height(), center.south() + across);
            case Z -> new Point(center.east() + along, center.height() + across, center.south());
        };
    }
}
