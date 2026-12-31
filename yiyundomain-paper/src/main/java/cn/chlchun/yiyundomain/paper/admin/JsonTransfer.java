/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.admin;

import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.transfer.RecordImport;
import cn.chlchun.yiyundomain.network.RecordCodec;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.storage.JdbcPlayerStore;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.jspecify.annotations.Nullable;

/// 与数据库无关的 JSON 导出和导入，也用于更换数据库。
public final class JsonTransfer {

    private static final String TYPE = "yiyundomain:v1/domains";
    private static final int FORMAT = 1;
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    /// 导出文件里的玩家资料。
    record PlayerEntry(String name, Instant lastSeen, String locale, Preferences preferences, @Nullable String tier) {
    }

    /// 读出的文件。
    ///
    /// @param unreadable 无法解析的领地数
    public record Loaded(List<DomainRecord> domains, List<RoleBook> roles, SideEffects mail, Map<UUID, JdbcPlayerStore.Profile> players, int unreadable) {
    }

    private final YiyunDomainPlatform platform;

    public JsonTransfer(YiyunDomainPlatform platform) {
        this.platform = platform;
    }

    public Path directory() {
        return platform.plugin().getDataPath().resolve("data/exports");
    }

    /// 导出目录里的文件名，用于补全。
    public List<String> files() {
        if (Files.isSymbolicLink(directory())) { return List.of(); }
        try (Stream<Path> files = Files.list(directory())) {
            return files.filter(file -> Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                    .map(file -> String.valueOf(file.getFileName())).filter(name -> name.endsWith(".json")).sorted().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    static JsonObject newDocument() {
        JsonObject root = new JsonObject();
        root.addProperty("type", TYPE);
        root.addProperty("format", FORMAT);
        return root;
    }

    static void validateFormat(JsonObject root) throws IOException {
        if (!(root.get("type") instanceof JsonPrimitive type) || !TYPE.equals(type.getAsString())
                || !(root.get("format") instanceof JsonPrimitive version) || !version.isNumber()
                || !Integer.toString(FORMAT).equals(version.getAsString())) {
            throw new IOException("导入文件格式不匹配，请使用同版本导出的数据");
        }
    }

    /// 写出领地。会写文件，在 IO 线程上调用。
    ///
    /// @param everything 是否包括收件箱、申请、模板、额度和玩家资料；只导出一部分领地时不包括
    public Path export(List<DomainRecord> domains, boolean everything) throws IOException {
        JsonObject root = newDocument();
        root.addProperty("exported-at", Instant.now().toString());
        root.addProperty("server", platform.settings().server().value());
        JsonObject worlds = new JsonObject();
        JsonArray records = new JsonArray();
        for (DomainRecord record : domains) {
            records.add(RecordCodec.encode(record, DomainRecord.class));
            String world = platform.network().worldName(record.domain().world());
            if (world != null) {
                worlds.addProperty(record.domain().world().toString(), world);
            }
        }
        root.add("worlds", worlds);
        root.add("domains", records);
        // 部分导出时只带上这些领地的主人的身份，否则成员的权限在别处会丢失。
        JsonArray roles = new JsonArray();
        var included = domains.stream().collect(Collectors.groupingBy(record -> record.domain().owner(),
                Collectors.mapping(record -> Authority.Plot.of(record.domain()), Collectors.toSet())));
        platform.snapshot().roleBooks().stream().filter(book -> everything || included.containsKey(book.owner()))
                .map(book -> everything ? book : book.withAuthority(book.authority().restrictedTo(included.get(book.owner()))))
                .forEach(book -> roles.add(RecordCodec.encode(book, RoleBook.class)));
        root.add("roles", roles);
        if (everything) {
            root.add("mail", RecordCodec.encode(platform.writer().mailbox().export(), SideEffects.class));
            JsonObject players = new JsonObject();
            platform.sessions().profiles().forEach((id, profile) -> players.add(id.toString(), RecordCodec.encode(new PlayerEntry(
                    profile.name(), profile.lastSeen(), profile.locale(), profile.preferences(), profile.tier()), PlayerEntry.class)));
            root.add("players", players);
        }
        Files.createDirectories(directory());
        Path file = unused(directory(), "domains-" + STAMP.format(LocalDateTime.now()), ".json");
        // 先写临时文件再改名，中途失败不会留下半个文件。
        Path partial = file.resolveSibling(file.getFileName() + ".tmp");
        try (Writer writer = Files.newBufferedWriter(partial)) {
            new Gson().toJson(root, writer);
        }
        return Files.move(partial, file, StandardCopyOption.ATOMIC_MOVE);
    }

    static Path unused(Path directory, String name, String extension) {
        Path file = directory.resolve(name + extension);
        for (int i = 2; Files.exists(file); i++) {
            file = directory.resolve(name + "-" + i + extension);
        }
        return file;
    }

    /// 读取导出目录里的一个文件。
    public Loaded load(String name) throws IOException {
        // 只接受补全里出现的文件名，不能用 ../ 读取别处。
        if (!files().contains(name)) {
            throw new NoSuchFileException(directory().resolve(name).toString());
        }
        JsonObject root;
        try (Reader reader = Files.newBufferedReader(directory().resolve(name))) {
            root = JsonParser.parseReader(reader).getAsJsonObject();
            validateFormat(root);
            Map<UUID, UUID> worlds = worlds(root.getAsJsonObject("worlds"));
            List<DomainRecord> domains = new ArrayList<>();
            int unreadable = 0;
            for (JsonElement element : root.getAsJsonArray("domains")) {
                try {
                    DomainRecord record = RecordCodec.decode(element, DomainRecord.class);
                    Domain domain = record.domain();
                    UUID world = worlds.get(domain.world());
                    domains.add(world == null ? record : record.withDomain(domain.amend(editor -> editor.place(domain.server(), world))));
                } catch (IllegalArgumentException e) {
                    unreadable++;
                    platform.plugin().getSLF4JLogger().warn("导出文件里有一块领地无法读取: {}", e.getMessage());
                }
            }
            List<RoleBook> roles = new ArrayList<>();
            root.getAsJsonArray("roles").forEach(book -> roles.add(RecordCodec.decode(book, RoleBook.class)));
            SideEffects mail = root.has("mail") ? RecordCodec.decode(root.get("mail"), SideEffects.class) : SideEffects.NONE;
            Map<UUID, JdbcPlayerStore.Profile> players = new HashMap<>();
            if (root.has("players")) {
                root.getAsJsonObject("players").entrySet().forEach(entry -> {
                    PlayerEntry player = RecordCodec.decode(entry.getValue(), PlayerEntry.class);
                    players.put(UUID.fromString(entry.getKey()), new JdbcPlayerStore.Profile(player.name(), player.lastSeen(),
                            player.locale(), player.preferences(), player.tier()));
                });
            }
            return new Loaded(domains, roles, mail, players, unreadable);
        } catch (JsonParseException | IllegalStateException | IllegalArgumentException | NullPointerException e) {
            throw new IOException("内容不正确: " + e.getMessage(), e);
        }
    }

    /// 世界的标识在重新生成或搬到另一台服务器后会变化。标识对不上、名字对得上时换成现在的世界。
    private static Map<UUID, UUID> worlds(@Nullable JsonObject saved) {
        Map<UUID, UUID> replaced = new HashMap<>();
        if (saved != null) {
            saved.entrySet().forEach(entry -> {
                UUID old = UUID.fromString(entry.getKey());
                World now = Bukkit.getWorld(entry.getValue().getAsString());
                if (Bukkit.getWorld(old) == null && now != null) {
                    replaced.put(old, now.getUID());
                }
            });
        }
        return replaced;
    }

    /// 写下跳过了哪些领地、为什么。
    public Path report(String source, RecordImport.Checked result, int unreadable) throws IOException {
        StringBuilder text = new StringBuilder("# " + source + "\n\n导入 " + result.accepted().size() + "，跳过 " + result.skipped().size()
                + "，无法读取 " + unreadable + "\n\n");
        result.skipped().forEach(skipped -> text.append("- ").append(skipped.name()).append(" (").append(skipped.domain())
                .append("): ").append(skipped.problem()).append('\n'));
        Path file = unused(directory(), "import-report-" + STAMP.format(LocalDateTime.now()), ".md");
        Files.writeString(file, text);
        return file;
    }
}
