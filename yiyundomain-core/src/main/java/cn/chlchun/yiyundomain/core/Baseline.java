package cn.chlchun.yiyundomain.core;

import cn.chlchun.yiyundomain.api.YiyunDomainApi;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public final class Baseline {
    private Baseline() { }

    public static void verify(Path directory) throws IOException {
        Files.createDirectories(directory);
        Path marker = directory.resolve("baseline.txt");
        if (Files.notExists(marker)) {
            try (var contents = Files.list(directory)) {
                if (contents.findAny().isEmpty()) {
                    Files.writeString(marker, YiyunDomainApi.BASELINE + "\n", StandardOpenOption.CREATE_NEW);
                    return;
                }
            }
        }
        if (Files.isSymbolicLink(marker) || !Files.isRegularFile(marker) || Files.size(marker) > 128
                || !Files.readString(marker).strip().equals(YiyunDomainApi.BASELINE)) {
            throw new IOException("V1 数据基线不兼容旧版或已撤回构建的目录 " + directory
                    + "，请停服备份，使用全新目录与空数据库；不要修改或补写基线标识。Incompatible installation: back up and use a fresh directory and database.");
        }
    }
}
