/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.storage;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.RegionView;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.model.Appearance;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Lease;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.SaleListing;
import cn.chlchun.yiyundomain.core.service.Revision;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 历史记录的内容。
///
/// 领地先摊平成"键 → 值"，每条权限、每名成员各占一个键；一条记录只存前后不同的键。
/// 创建只有 `after`，删除只有 `before`，这两种自然是全部内容。
final class HistoryJson {

    private static final String BEFORE = "before";
    private static final String AFTER = "after";
    private static final String ENVIRONMENT = "environment.";
    private static final String GUEST = "guest.";
    private static final String MEMBER = "member.";
    private static final String ATTACHMENT = "attachment.";

    private HistoryJson() {
    }

    static Change difference(@Nullable DomainRecord before, @Nullable DomainRecord after) {
        if (before == after) {
            return new Change(null, null);
        }
        Map<String, JsonElement> old = before == null ? Map.of() : flatten(before);
        Map<String, JsonElement> current = after == null ? Map.of() : flatten(after);
        return new Change(before == null ? null : without(old, current), after == null ? null : without(current, old));
    }

    private static JsonObject without(Map<String, JsonElement> all, Map<String, JsonElement> same) {
        JsonObject json = new JsonObject();
        new TreeMap<>(all).forEach((key, value) -> {
            if (!value.equals(same.get(key))) {
                json.add(key, value);
            }
        });
        return json;
    }

    // ———————————————————————— 读取 ————————————————————————

    /// 一条记录：`null` 表示那一边没有（创建、删除，或只有收支）。
    record Change(@Nullable JsonObject before, @Nullable JsonObject after) {

        HistoryPayload encode(HistoryPayload.Encoder encoder) {
            JsonObject json = new JsonObject();
            if (before != null) {
                json.add(BEFORE, before);
            }
            if (after != null) {
                json.add(AFTER, after);
            }
            return encoder.encode(json.toString());
        }

        static Change parse(String payload) {
            JsonObject json = JsonParser.parseString(payload).getAsJsonObject();
            return new Change(json.getAsJsonObject(BEFORE), json.getAsJsonObject(AFTER));
        }

        /// 改了哪些方面。
        Set<HistoryStore.Topic> topics() {
            Set<HistoryStore.Topic> topics = EnumSet.noneOf(HistoryStore.Topic.class);
            for (JsonObject side : new JsonObject[] {before, after}) {
                if (side != null) {
                    side.keySet().forEach(key -> topics.add(topic(key)));
                }
            }
            return topics;
        }

        /// 是不是修改（不是创建、删除或单纯的收支），而且没有换主人、搬到别的世界。只有这样才能退回到它之前。
        boolean isReversible() {
            return before != null && after != null && !before.has("owner") && !before.has("world") && !before.has("server");
        }

        /// 在 `content` 上撤销这次修改。
        void undo(Map<String, JsonElement> content) {
            Objects.requireNonNull(after).keySet().forEach(content::remove);
            Objects.requireNonNull(before).entrySet().forEach(entry -> content.put(entry.getKey(), entry.getValue()));
        }
    }

    private static HistoryStore.Topic topic(String key) {
        if (key.startsWith(ENVIRONMENT)) {
            return HistoryStore.Topic.ENVIRONMENT;
        }
        if (key.startsWith(GUEST)) {
            return HistoryStore.Topic.GUEST;
        }
        if (key.startsWith(MEMBER)) {
            return HistoryStore.Topic.MEMBERS;
        }
        return switch (key) {
            case "name", "display-name", "icon", "description", "enter-message", "leave-message", "map" -> HistoryStore.Topic.LOOK;
            case "bounds" -> HistoryStore.Topic.BOUNDS;
            case "teleport" -> HistoryStore.Topic.TELEPORT;
            case "inherit-members", "inherit-rules" -> HistoryStore.Topic.INHERITANCE;
            case "owner", "server", "world" -> HistoryStore.Topic.OWNER;
            case "rental", "sale" -> HistoryStore.Topic.TRADE;
            case "arrears", "upkeep-exempt" -> HistoryStore.Topic.UPKEEP;
            default -> HistoryStore.Topic.STATE;
        };
    }

    static Map<String, JsonElement> flatten(DomainRecord record) {
        Domain d = record.domain();
        Flat flat = new Flat(new HashMap<>());
        flat.put("name", d.name());
        flat.put("display-name", d.displayName());
        flat.put("owner", d.owner());
        flat.put("server", d.server().value());
        flat.put("world", d.world());
        JsonArray bounds = new JsonArray();
        bounds.add(d.shape().nextId());
        bounds.add(d.isFlat());
        for (RegionView part : d.shape().regions()) {
            JsonArray entry = new JsonArray();
            entry.add(part.id());
            entry.add(part.name());
            Cuboid box = part.bounds();
            for (int value : new int[] {box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()}) {
                entry.add(value);
            }
            bounds.add(entry);
        }
        flat.values.put("bounds", bounds);
        flat.put("parent", d.parentId());
        flat.put("detached-from", d.detachedFrom());
        flat.put("state", d.state().name());
        flat.put("freeze-reasons", d.freezeReasons().isEmpty() ? null : String.join(",", new TreeSet<>(d.freezeReasons().stream().map(Enum::name).toList())));
        if (d.teleport() != null) {
            JsonArray teleport = new JsonArray();
            teleport.add(d.teleport().x());
            teleport.add(d.teleport().y());
            teleport.add(d.teleport().z());
            teleport.add(d.teleport().yaw());
            teleport.add(d.teleport().pitch());
            flat.values.put("teleport", teleport);
        }
        flat.put("icon", d.appearance().icon());
        flat.put("description", d.appearance().description());
        flat.put("enter-message", d.appearance().enterMessage());
        flat.put("leave-message", d.appearance().leaveMessage());
        if (!d.appearance().map().equals(Appearance.MapLook.DEFAULT)) { flat.put("map", RecordJson.map(d.appearance().map())); }
        flat.values.put("inherit-members", new JsonPrimitive(d.settings().inheritMembers()));
        flat.values.put("inherit-rules", new JsonPrimitive(d.settings().inheritRules()));
        d.envRules().values().forEach((flag, value) -> flat.put(ENVIRONMENT + flag.asString(), value.name()));
        d.guestRules().values().forEach((flag, value) -> flat.put(GUEST + flag.asString(), value.name()));
        d.attachments().data().forEach((namespace, values) -> values.forEach((key, value) ->
                flat.put(ATTACHMENT + namespace + "." + key, value)));
        record.members().forEach((player, member) -> flat.values.put(MEMBER + player, member(member)));
        flat.values.putAll(trade(record));
        return flat.values;
    }

    private static Map<String, JsonElement> trade(DomainRecord record) {
        Map<String, JsonElement> values = new HashMap<>();
        Rental rental = record.rental();
        if (rental != null) {
            JsonObject entry = new JsonObject();
            entry.addProperty("price", rental.price().amount().toPlainString());
            entry.addProperty("period-seconds", rental.period().toSeconds());
            entry.addProperty("listing", rental.listing().id().toString());
            entry.addProperty("minimum", rental.plan().minimum());
            entry.addProperty("max-periods", rental.maxPeriods());
            Lease lease = rental.lease();
            if (lease != null) {
                entry.addProperty("tenant", lease.tenant().toString());
                entry.addProperty("contract", lease.contractId().toString());
                entry.addProperty("invoice", lease.invoiceNumber());
                entry.addProperty("phase", lease.phase().name());
                entry.addProperty("auto-renew", lease.autoRenew());
                entry.addProperty("reserve", lease.limit().reserve().minorUnits());
                if (lease.limit().remaining() != null) {
                    entry.addProperty("budget", lease.limit().remaining().minorUnits());
                }
                entry.addProperty("expires-at", lease.expiresAt().toEpochMilli());
                entry.addProperty("guests", String.join(",", new TreeSet<>(lease.guests().stream().map(UUID::toString).toList())));
            }
            values.put("rental", entry);
        }
        SaleListing sale = record.sale();
        if (sale != null) {
            JsonObject entry = new JsonObject();
            entry.addProperty("price", sale.price().amount().toPlainString());
            entry.addProperty("listing", sale.listing().id().toString());
            add(entry, "buyer", sale.designatedBuyer());
            values.put("sale", entry);
        }
        if (record.upkeep() != null && record.upkeep().exempt()) {
            values.put("upkeep-exempt", new JsonPrimitive(true));
        }
        if (record.upkeep() != null && record.upkeep().inArrears()) {
            values.put("arrears", new JsonPrimitive(record.upkeep().arrears().amount().toPlainString()));
        }
        return values;
    }

    private static JsonObject member(Member member) {
        JsonObject entry = new JsonObject();
        add(entry, "role", member.role() == null ? null : member.role().value());
        entry.addProperty("manager", member.manager());
        entry.addProperty("joined-at", member.joinedAt().toEpochMilli());
        if (member.expiresAt() != null) {
            entry.addProperty("expires-at", member.expiresAt().toEpochMilli());
        }
        if (!member.overrides().isEmpty()) {
            JsonObject rules = new JsonObject();
            new TreeMap<>(member.overrides().values()).forEach((flag, value) -> rules.addProperty(flag.asString(), value.name()));
            entry.add("rules", rules);
        }
        return entry;
    }

    /// 摊平的内容还原成可以恢复的部分。
    static Revision revision(DomainRecord current, Map<String, JsonElement> content) {
        Map<UUID, Member> members = new HashMap<>();
        content.forEach((key, value) -> {
            if (key.startsWith(MEMBER)) {
                UUID player = UUID.fromString(key.substring(MEMBER.length()));
                JsonObject entry = value.getAsJsonObject();
                JsonElement expires = entry.get("expires-at");
                String role = string(entry.get("role"));
                members.put(player, new Member(current.domain().id(), player, role == null ? null : new RoleId(role),
                        entry.get("manager").getAsBoolean(), entry.has("rules") ? rules(entry.getAsJsonObject("rules").asMap(), "") : RuleSet.EMPTY,
                        Instant.ofEpochMilli(entry.get("joined-at").getAsLong()),
                        expires == null ? null : Instant.ofEpochMilli(expires.getAsLong())));
            }
        });
        JsonArray bounds = content.get("bounds").getAsJsonArray();
        var regions = new ArrayList<RegionView>();
        for (int index = 2; index < bounds.size(); index++) {
            JsonArray part = bounds.get(index).getAsJsonArray();
            regions.add(new RegionView(part.get(0).getAsInt(), part.get(1).getAsString(),
                    new Cuboid(part.get(2).getAsInt(), part.get(3).getAsInt(), part.get(4).getAsInt(),
                            part.get(5).getAsInt(), part.get(6).getAsInt(), part.get(7).getAsInt())));
        }
        JsonElement teleport = content.get("teleport");
        return new Revision(content.get("name").getAsString(), string(content.get("display-name")),
                new DomainShape(regions, Math.max(bounds.get(0).getAsInt(), current.domain().shape().nextId()), bounds.get(1).getAsBoolean()),
                new Appearance(string(content.get("icon")), string(content.get("description")),
                        string(content.get("enter-message")), string(content.get("leave-message")), RecordJson.map(string(content.get("map")))),
                teleport == null ? null : position(teleport.getAsJsonArray()),
                new DomainSettings(content.get("inherit-members").getAsBoolean(), content.get("inherit-rules").getAsBoolean()),
                rules(content, ENVIRONMENT), rules(content, GUEST), members);
    }

    private static Position position(JsonArray values) {
        return new Position(values.get(0).getAsDouble(), values.get(1).getAsDouble(), values.get(2).getAsDouble(),
                values.get(3).getAsFloat(), values.get(4).getAsFloat());
    }

    private static RuleSet rules(Map<String, JsonElement> values, String prefix) {
        RuleSet.Builder rules = RuleSet.builder();
        values.forEach((key, value) -> {
            if (key.startsWith(prefix)) {
                rules.set(FlagKey.parse(key.substring(prefix.length())), TriState.valueOf(value.getAsString()));
            }
        });
        return rules.build();
    }

    private static @Nullable String string(@Nullable JsonElement value) {
        return value == null ? null : value.getAsString();
    }

    private static void add(JsonObject json, String key, @Nullable Object value) {
        if (value != null) {
            json.addProperty(key, value.toString());
        }
    }

    /// 收集摊平后的值；空值表示没有这一项。
    private record Flat(Map<String, JsonElement> values) {

        void put(String key, @Nullable Object value) {
            if (value != null) {
                values.put(key, new JsonPrimitive(value.toString()));
            }
        }
    }
}
