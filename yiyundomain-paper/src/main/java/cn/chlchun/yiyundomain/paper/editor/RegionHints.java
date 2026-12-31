package cn.chlchun.yiyundomain.paper.editor;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.RegionView;
import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.paper.border.Outline;
import cn.chlchun.yiyundomain.paper.config.BorderConfig;
import cn.chlchun.yiyundomain.paper.text.Messages;
import cn.chlchun.yiyundomain.paper.text.Texts;
import java.util.Comparator;
import java.util.Set;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Player;

final class RegionHints {
    enum Detail { FULL, NORMAL, SHORT, HIDDEN }

    private RegionHints() {}

    static Detail detail(BorderConfig.LabelDistances ranges, Preferences.Labels labels, double distance, boolean focus) {
        if (labels == Preferences.Labels.OFF || !focus && distance > ranges.maximum()) { return Detail.HIDDEN; }
        if (labels == Preferences.Labels.COMPACT) { return Detail.SHORT; }
        if (focus || distance <= ranges.detail()) { return Detail.FULL; }
        return distance <= ranges.normal() ? Detail.NORMAL : Detail.SHORT;
    }

    private static double distance(RegionView part, boolean flat, Location at) {
        return Math.sqrt(DomainShape.distanceSquared(part.bounds(), at.getX(), flat ? part.bounds().minY() : at.getY(), at.getZ()));
    }

    static void draw(Player player, Messages messages, Outline outline, BorderConfig config, Preferences.Labels labels,
                     DomainShape shape, int focus, boolean resizing, boolean locked, Set<Integer> conflicts) {
        var divider = config.regionDivider();
        int remaining = config.manual().maxNames();
        if (remaining == 0 || labels == Preferences.Labels.OFF || shape.regions().size() < 2
                || !divider.enabled() || !divider.showWhen().editing() || !divider.showRegionNames()) { return; }
        Location at = player.getLocation();
        var ordered = shape.regions().stream().sorted(Comparator.comparingDouble(part -> part.id() == focus ? -1
                : distance(part, shape.flat(), at))).toList();
        for (var part : ordered) {
            boolean active = part.id() == focus;
            Detail detail = detail(divider.labelDistances(), labels, distance(part, shape.flat(), at), active);
            if (detail == Detail.HIDDEN) { break; }
            Component label = label(part, shape.flat(), detail, active, resizing, locked, conflicts.contains(part.id()));
            if (outline.regionName(part.bounds(), shape.flat(), messages.render(player, label), active) && --remaining == 0) { break; }
        }
    }

    private static Component title(RegionView part) {
        if (part.name().isBlank()) { return text("border.region.unnamed", arg("id", part.id())); }
        String name = part.name();
        if (name.codePointCount(0, name.length()) > 18) { name = name.substring(0, name.offsetByCodePoints(0, 17)) + "…"; }
        return Component.text(name);
    }

    private static Component size(RegionView part, boolean flat) {
        return flat ? Texts.footprint(part.bounds()) : Texts.size(part.bounds());
    }

    static Component label(RegionView part, boolean flat, Detail detail, boolean active, boolean resizing, boolean locked, boolean conflict) {
        Component heading = title(part);
        if (!part.name().isBlank() && detail != Detail.SHORT) {
            heading = text("border.region.named", arg("name", heading), arg("id", part.id()));
        }
        String key = conflict ? "border.region.conflict" : !active ? "border.region.idle" : resizing ? "border.region.resizing"
                : locked ? "border.region.locked" : "border.region.focus";
        Component caption = text(key, arg("title", heading));
        return detail == Detail.FULL ? text("border.region.detail", arg("title", caption), arg("size", size(part, flat))) : caption;
    }

    static Component status(DomainShape shape, int focus, boolean locked) {
        if (focus == 0) { return text("wand.pick.aim"); }
        var part = shape.region(focus);
        Component title = part.name().isBlank() ? title(part) : text("border.region.named", arg("name", title(part)), arg("id", focus));
        return text(locked ? "wand.pick.locked" : "wand.pick.focus", arg("region", title), arg("size", size(part, shape.flat())),
                arg("area", part.bounds().area()));
    }
}
