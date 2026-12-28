/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.craftengine;

import cn.chlchun.yiyundomain.paper.config.CustomItems;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import net.kyori.adventure.key.Key;
import org.jspecify.annotations.Nullable;

/// 生成好的资源包里和界面有关的内容。
///
/// @param sprites 平面图标的物品：物品模型 → 贴图
record PackIndex(Map<String, String> sprites) {

    static final PackIndex EMPTY = new PackIndex(Map.of());
    private static final int MAX_PARENTS = 8;

    PackIndex {
        sprites = Map.copyOf(sprites);
    }

    /// @param root 资源包的根目录，可以在压缩包里
    static PackIndex read(Path root) throws IOException {
        Path assets = root.resolve("assets");
        if (!Files.isDirectory(assets)) {
            return EMPTY;
        }
        Map<String, String> sprites = new HashMap<>();
        try (DirectoryStream<Path> namespaces = Files.newDirectoryStream(assets, Files::isDirectory)) {
            for (Path namespace : namespaces) {
                Path items = namespace.resolve("items");
                if (Files.isDirectory(items)) {
                    try (Stream<Path> files = Files.walk(items)) {
                        for (Path file : (Iterable<Path>) files.filter(file -> file.toString().endsWith(".json"))::iterator) {
                            String path = items.relativize(file).toString().replace('\\', '/');
                            String texture = texture(assets, model(json(file)));
                            if (texture != null) {
                                sprites.put(name(namespace) + ":" + path.substring(0, path.length() - ".json".length()), texture);
                            }
                        }
                    }
                }
            }
        }
        return new PackIndex(sprites);
    }

    private static String name(Path directory) {
        String name = directory.getFileName().toString();
        // 压缩包里的目录名带斜杠。
        return name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
    }

    private static @Nullable JsonElement json(Path file) throws IOException {
        try {
            return Files.exists(file) ? JsonParser.parseString(Files.readString(file)) : null;
        } catch (JsonParseException _) {
            // 一个写错的文件不影响其他图标。
            return null;
        }
    }

    /// 物品定义可能按条件选择模型，取第一个。
    private static @Nullable String model(@Nullable JsonElement element) {
        if (element instanceof JsonObject object) {
            if (object.get("model") instanceof JsonPrimitive model && model.isString()) {
                return model.getAsString();
            }
            for (JsonElement child : object.asMap().values()) {
                String found = model(child);
                if (found != null) {
                    return found;
                }
            }
        } else if (element instanceof JsonArray array) {
            for (JsonElement child : array) {
                String found = model(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /// 只认平面图标和六面相同的方块：立体模型的贴图是展开图，不能当图标用。
    private static @Nullable String texture(Path assets, @Nullable String model) throws IOException {
        for (int depth = 0; model != null && depth < MAX_PARENTS; depth++) {
            Key key = key(model);
            if (key == null || !(json(assets.resolve(key.namespace() + "/models/" + key.value() + ".json")) instanceof JsonObject json)) {
                return null;
            }
            if (json.get("textures") instanceof JsonObject textures) {
                for (String slot : List.of("layer0", "all")) {
                    if (textures.get(slot) instanceof JsonPrimitive texture) {
                        Key path = key(texture.getAsString());
                        return path != null && atlas(path.value()) != null ? path.asString() : null;
                    }
                }
            }
            model = json.get("parent") instanceof JsonPrimitive parent ? parent.getAsString() : null;
        }
        return null;
    }

    private static @Nullable Key key(String text) {
        return Key.parseable(text) ? Key.key(text) : null;
    }

    private static @Nullable String atlas(String texture) {
        return texture.startsWith("item/") ? "items" : texture.startsWith("block/") ? "blocks" : null;
    }

    CustomItems.@Nullable Sprite sprite(String model) {
        String texture = sprites.get(model);
        if (texture == null) {
            return null;
        }
        Key key = Key.key(texture);
        return new CustomItems.Sprite(Key.key("minecraft", Objects.requireNonNull(atlas(key.value()))), key);
    }
}
