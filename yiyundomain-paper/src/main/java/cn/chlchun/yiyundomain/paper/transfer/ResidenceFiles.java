package cn.chlchun.yiyundomain.paper.transfer;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.RegionView;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.transfer.ForeignData;
import cn.chlchun.yiyundomain.core.transfer.ForeignData.ForeignDomain;
import cn.chlchun.yiyundomain.core.transfer.ForeignData.ForeignPlayer;
import cn.chlchun.yiyundomain.core.transfer.ForeignData.TargetWorld;
import cn.chlchun.yiyundomain.core.transfer.ImportReport.Issue;
import cn.chlchun.yiyundomain.core.transfer.ImportReport.Kind;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

final class ResidenceFiles {
    private final List<ForeignDomain> domains = new ArrayList<>();
    private final Map<UUID, ForeignPlayer> owners = new LinkedHashMap<>();
    private final List<Issue> issues = new ArrayList<>();

    static ForeignData read(Path directory, Map<String, TargetWorld> worlds) throws IOException, ConfigException {
        ResidenceFiles reader = new ResidenceFiles();
        Path save = directory.resolve("Save");
        try (var files = Files.list(save.resolve("Worlds"))) {
            for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                String name = file.getFileName().toString();
                if (!name.startsWith("res_") || !name.endsWith(".yml") || name.length() <= 8) { continue; }
                String world = name.substring(4, name.length() - 4);
                ConfigurationNode claims = ImportFiles.read(file).node("Residences");
                if (!claims.isMap()) { throw new ConfigException(name, "Residences", "expected a mapping"); }
                reader.readClaims(claims, worlds.get(world), world, world, null);
            }
        }
        for (String name : List.of("rent.yml", "leases.yml", "forsale.yml")) {
            Path file = save.resolve(name);
            if (Files.isRegularFile(file)) {
                try {
                    ConfigurationNode root = ImportFiles.read(file);
                    boolean present = switch (name) {
                        case "rent.yml" -> !root.node("RentSystem", "Rented").empty() || !root.node("RentSystem", "Rentables").empty();
                        case "leases.yml" -> !root.node("Leases").empty();
                        default -> !root.node("Economy").empty();
                    };
                    if (present) { reader.issues.add(new Issue(Kind.ECONOMY, name, "")); }
                } catch (ConfigException failure) {
                    reader.issues.add(new Issue(Kind.ECONOMY, name, "?"));
                }
            }
        }
        return new ForeignData(reader.domains, List.copyOf(reader.owners.values()), reader.issues);
    }

    private void readClaims(ConfigurationNode claims, @Nullable TargetWorld world, String sourceWorld, String path,
                            @Nullable String parent) {
        for (var entry : claims.childrenMap().entrySet()) {
            ConfigurationNode claim = entry.getValue();
            String name = claim.node("CapitalizedName").getString(String.valueOf(entry.getKey()));
            String full = path + "/" + String.valueOf(entry.getKey()).replace("%", "%25").replace("/", "%2F");
            String key = "residence:path:" + full;
            try {
                String id = claim.node("UUID").getString("");
                if (!id.isBlank()) { key = "residence:" + uuid(id); }
                ConfigurationNode permissions = claim.node("Permissions");
                String ownerName = permissions.node("OwnerLastKnownName").getString("");
                UUID owner = owner(permissions.node("OwnerUUID").getString(""), ownerName);
                if (owner == null) {
                    issues.add(new Issue(Kind.OWNER, full, ownerName));
                } else {
                    long created = claim.node("CreatedOn").getLong(0);
                    DomainShape shape = shape(claim.node("Areas"));
                    domains.add(new ForeignDomain(key, parent, owner, name, sourceWorld, world, shape, teleport(claim.node("TPLoc"), full),
                            created > 0 ? Instant.ofEpochMilli(created) : null));
                    if (!ownerName.isBlank()) { owners.putIfAbsent(owner, new ForeignPlayer(owner, ownerName)); }
                    if (claim.node("StoredMoney").getDouble(0) != 0) { issues.add(new Issue(Kind.ECONOMY, full, "StoredMoney")); }
                }
            } catch (IllegalArgumentException | ArithmeticException failure) {
                issues.add(new Issue(Kind.BROKEN, full, String.valueOf(failure.getMessage())));
            }
            readClaims(claim.node("Subzones"), world, sourceWorld, full, key);
        }
    }

    private static UUID uuid(String text) {
        UUID parsed = UUID.fromString(text);
        if (!parsed.toString().equalsIgnoreCase(text)) { throw new IllegalArgumentException(text); }
        return parsed;
    }

    private static @Nullable UUID owner(String text, String name) {
        if (text.isBlank() || name.equalsIgnoreCase("Server land") || name.equalsIgnoreCase("Server_Land")) { return null; }
        UUID owner = uuid(text);
        return owner.equals(new UUID(0, 0)) || owner.getMostSignificantBits() >>> 32 == 0xffffffffL ? null : owner;
    }

    private static DomainShape shape(ConfigurationNode areas) {
        DomainShape shape = null;
        for (var entry : areas.childrenMap().entrySet()) {
            Cuboid area = bounds(entry.getValue());
            String label = String.valueOf(entry.getKey());
            if (label.length() > 64 || label.chars().anyMatch(Character::isISOControl)) { label = ""; }
            if (shape == null) {
                shape = new DomainShape(List.of(new RegionView(1, label, area)), 2);
            } else {
                for (Cuboid piece : shape.uncovered(area)) { shape = shape.add(label, piece); }
            }
        }
        if (shape == null) { throw new IllegalArgumentException("Areas"); }
        return shape;
    }

    private static Cuboid bounds(ConfigurationNode area) {
        String[] values = area.isMap() ? new String[] {value(area, "X1"), value(area, "Y1"), value(area, "Z1"),
                value(area, "X2"), value(area, "Y2"), value(area, "Z2")} : area.getString("").split(":", -1);
        if (values.length != 6) { throw new IllegalArgumentException("Areas"); }
        return Cuboid.ofCorners(Integer.parseInt(values[0]), Integer.parseInt(values[1]), Integer.parseInt(values[2]),
                Integer.parseInt(values[3]), Integer.parseInt(values[4]), Integer.parseInt(values[5]));
    }

    private static String value(ConfigurationNode node, String field) { return node.node(field).getString(""); }

    private @Nullable Position teleport(ConfigurationNode node, String name) {
        if (node.empty()) { return null; }
        try {
            String[] parts = node.isMap() ? new String[] {value(node, "X"), value(node, "Y"), value(node, "Z"),
                    node.node("Pitch").getString("0"), node.node("Yaw").getString("0")}
                    : node.getString("").replace(',', '.').split(":", -1);
            if (parts.length < 3 || parts.length > 5) { throw new IllegalArgumentException("TPLoc"); }
            return new Position(Double.parseDouble(parts[0]), Double.parseDouble(parts[1]), Double.parseDouble(parts[2]),
                    parts.length == 5 ? Float.parseFloat(parts[4]) : 0, parts.length >= 4 ? Float.parseFloat(parts[3]) : 0);
        } catch (IllegalArgumentException failure) {
            issues.add(new Issue(Kind.TELEPORT, name, ""));
            return null;
        }
    }
}
