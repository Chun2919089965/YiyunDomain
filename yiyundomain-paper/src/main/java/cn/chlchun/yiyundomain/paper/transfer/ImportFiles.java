package cn.chlchun.yiyundomain.paper.transfer;

import cn.chlchun.yiyundomain.core.transfer.ForeignData.TargetWorld;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.ConfigurationNode;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;

final class ImportFiles {
    private ImportFiles() { }

    static ConfigurationNode read(Path file) throws ConfigException {
        try {
            return YamlConfigurationLoader.builder().path(file).build().load();
        } catch (ConfigurateException failure) {
            throw new ConfigException(file.toString(), "", String.valueOf(failure.getMessage()));
        }
    }

    static Map<String, TargetWorld> worlds(Map<String, TargetWorld> loaded, Path mapping, boolean residence) throws ConfigException {
        Map<String, TargetWorld> result = new HashMap<>();
        for (var entry : loaded.entrySet()) {
            String name = entry.getKey();
            TargetWorld world = entry.getValue();
            if (residence) {
                String saved = name.replace('/', '_');
                result.put(saved, result.containsKey(saved) ? null : world);
            } else {
                result.put(name, world);
                result.put(world.id().toString(), world);
            }
        }
        if (Files.exists(mapping)) {
            ConfigurationNode worlds = read(mapping).node("worlds");
            if (!worlds.isMap()) { throw new ConfigException(mapping.toString(), "worlds", "expected a mapping"); }
            for (var entry : worlds.childrenMap().entrySet()) {
                String target = entry.getValue().getString("");
                TargetWorld world = loaded.get(target);
                if (world == null) { throw new ConfigException(mapping.toString(), "worlds." + entry.getKey(), target); }
                result.put(String.valueOf(entry.getKey()), world);
            }
        }
        result.values().removeIf(java.util.Objects::isNull);
        return Map.copyOf(result);
    }
}
