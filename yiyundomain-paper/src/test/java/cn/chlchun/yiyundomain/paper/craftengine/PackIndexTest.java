/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.craftengine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// 从生成的资源包里找出能放进文字的贴图。
class PackIndexTest {

    @TempDir
    Path root;

    private void write(String path, String text) throws IOException {
        Path file = root.resolve("assets").resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private void sample() throws IOException {
        write("default/items/topaz.json", "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"default:item/topaz\"}}");
        write("default/models/item/topaz.json", "{\"parent\":\"item/generated\",\"textures\":{\"layer0\":\"minecraft:item/custom/topaz\"}}");
        // 按条件选择模型，并且贴图写在上级模型里
        write("default/items/tools/rod.json", """
                {"model":{"type":"minecraft:condition","property":"minecraft:fishing_rod/cast",
                "on_false":{"type":"model","model":"default:item/rod"},"on_true":{"type":"model","model":"default:item/cast"}}}""");
        write("default/models/item/rod.json", "{\"parent\":\"default:item/base\"}");
        write("default/models/item/base.json", "{\"textures\":{\"layer0\":\"default:item/rod\"}}");
        write("default/items/ore.json", "{\"model\":{\"type\":\"model\",\"model\":\"default:block/ore\"}}");
        write("default/models/block/ore.json", "{\"parent\":\"block/cube_all\",\"textures\":{\"all\":\"default:block/ore\"}}");
        // 立体模型、循环引用、缺少的文件、写错的文件
        write("default/items/chair.json", "{\"model\":{\"type\":\"model\",\"model\":\"default:item/chair\"}}");
        write("default/models/item/chair.json", "{\"textures\":{\"0\":\"default:item/chair\"}}");
        write("default/items/loop.json", "{\"model\":{\"type\":\"model\",\"model\":\"default:item/loop\"}}");
        write("default/models/item/loop.json", "{\"parent\":\"default:item/loop\"}");
        write("default/items/missing.json", "{\"model\":{\"type\":\"model\",\"model\":\"default:item/none\"}}");
        write("default/items/broken.json", "{\"model\":");
    }

    private static void verify(PackIndex index) {
        assertEquals(Map.of("default:topaz", "minecraft:item/custom/topaz", "default:tools/rod", "default:item/rod",
                "default:ore", "default:block/ore"), index.sprites());
        assertEquals("minecraft:blocks", Objects.requireNonNull(index.sprite("default:ore")).atlas().asString());
        assertEquals("minecraft:items", Objects.requireNonNull(index.sprite("default:topaz")).atlas().asString());
        assertNull(index.sprite("default:chair"));
    }

    @Test
    void readsFolders() throws IOException {
        sample();
        verify(PackIndex.read(root));
    }

    @Test
    void readsZips(@TempDir Path other) throws IOException {
        sample();
        Path zip = other.resolve("pack.zip");
        try (FileSystem files = FileSystems.newFileSystem(zip, Map.of("create", "true")); Stream<Path> sources = Files.walk(root)) {
            for (Path source : (Iterable<Path>) sources::iterator) {
                Path target = files.getPath("/" + root.relativize(source));
                if (Files.isDirectory(source)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(source, target);
                }
            }
        }
        try (FileSystem files = FileSystems.newFileSystem(zip)) {
            verify(PackIndex.read(files.getPath("/")));
        }
    }

    @Test
    void emptyPack() throws IOException {
        assertEquals(PackIndex.EMPTY, PackIndex.read(root));
    }
}
