package cn.chlchun.yiyundomain.paper.placeholder;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.config.MainConfig.PlaceholderSection;
import cn.chlchun.yiyundomain.paper.config.Settings;
import cn.chlchun.yiyundomain.paper.placeholder.PlaceholderView.Position;
import cn.chlchun.yiyundomain.paper.text.Texts;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import org.jspecify.annotations.Nullable;

record DomainValues(DomainSnapshot snapshot, UUID player, Position at, PlaceholderSection format, DateTimeFormatter date,
                    Function<UUID, String> names) {
    static final Set<String> KEYS = Set.of("domain", "owner", "size", "state", "members", "role", "in_domain", "domain_name",
            "domain_or_wilderness", "domain_id", "domain_area", "domain_volume", "domain_world", "domain_mode", "domain_regions",
            "domain_created", "owner_uuid", "is_owner", "is_member", "is_subdomain", "domain_parent", "domain_root", "domain_depth",
            "domain_children", "domain_path", "role_key", "state_key", "domain_mode_key");

    Component value(String key) {
        Domain here = snapshot.at(at.world(), at.east(), at.height(), at.south());
        if (here == null) {
            return switch (key) {
                case "domain_or_wilderness" -> display(format.wilderness(), "greeting.wilderness");
                case "in_domain", "is_owner", "is_member", "is_subdomain", "for_sale", "for_rent", "is_rented", "is_tenant" -> Component.text(false);
                default -> Component.empty();
            };
        }
        var record = Objects.requireNonNull(snapshot.record(here.id()));
        if (TradeValues.KEYS.contains(key)) { return TradeValues.value(key, record, player, Instant.now(), date); }
        return switch (key) {
            case "in_domain" -> Component.text(true);
            case "domain", "domain_or_wilderness" -> Texts.domain(here);
            case "domain_name" -> Component.text(here.name());
            case "domain_id" -> Component.text(here.id().toString());
            case "owner" -> Component.text(names.apply(here.owner()));
            case "owner_uuid" -> Component.text(here.owner().toString());
            case "size" -> Texts.size(here.shape());
            case "domain_area" -> Component.text(here.shape().footprintArea());
            case "domain_volume" -> here.isFlat() ? Component.empty() : Component.text(here.shape().volume());
            case "domain_world" -> Component.text(at.name());
            case "domain_mode" -> text(here.isFlat() ? "placeholder.flat" : "placeholder.cuboid");
            case "domain_mode_key" -> Component.text(here.isFlat() ? "FLAT" : "CUBOID");
            case "domain_regions" -> Component.text(here.shape().regions().size());
            case "domain_created" -> Component.text(date.format(here.createdAt()));
            case "state" -> text("state." + here.state().name().toLowerCase(Locale.ROOT));
            case "state_key" -> Component.text(here.state().name());
            case "members" -> Component.text(record.residentCount());
            case "role" -> text("role." + Role.of(snapshot, here, player).name().toLowerCase(Locale.ROOT));
            case "role_key" -> Component.text(Role.of(snapshot, here, player).name());
            case "is_owner" -> Component.text(here.owner().equals(player));
            case "is_member" -> {
                var member = record.resident(player);
                yield Component.text(member != null && (member.expiresAt() == null || member.expiresAt().isAfter(Instant.now())));
            }
            case "is_subdomain" -> Component.text(!here.isTopLevel());
            case "domain_depth" -> Component.text(here.depth());
            case "domain_children" -> Component.text(snapshot.children(here.id()).stream().filter(child -> child.state().isInWorld()).count());
            case "domain_parent" -> here.parentId() == null ? Component.text(format.none()) : Texts.domain(snapshot, here.parentId());
            case "domain_root", "domain_path" -> hierarchy(here, key.equals("domain_path"));
            default -> throw new IllegalArgumentException(key);
        };
    }

    private Component hierarchy(Domain here, boolean path) {
        var parts = new ArrayDeque<Component>();
        Domain current = here;
        while (current.parentId() != null) {
            if (path) { parts.addFirst(Texts.domain(current)); }
            current = Objects.requireNonNull(snapshot.domain(current.parentId()));
        }
        if (!path) { return Texts.domain(current); }
        parts.addFirst(Texts.domain(current));
        return Component.join(JoinConfiguration.separator(Component.text(" / ")), parts);
    }

    @Nullable Component rule(String prefix, String parameter) {
        var flag = Settings.parseFlag(parameter);
        int index = flag == null ? -1 : snapshot.flags().id(flag);
        boolean environment = prefix.startsWith("env");
        if (index < 0 || snapshot.flags().isCategory(index)
                || snapshot.flags().kind(index) != (environment ? FlagKind.ENVIRONMENT : FlagKind.PRIVILEGE)) { return null; }
        boolean allowed = environment ? snapshot.checkEnvironment(at.world(), at.east(), at.height(), at.south(), index)
                : snapshot.checkPrivilege(at.world(), at.east(), at.height(), at.south(), player, index);
        if (prefix.endsWith("_raw")) { return Component.text(allowed); }
        return allowed ? display(format.allowed(), "value.allow") : display(format.denied(), "value.deny");
    }

    private static Component display(String configured, String fallback) {
        return configured.isEmpty() ? text(fallback) : Component.text(configured);
    }
}
