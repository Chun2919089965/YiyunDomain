package cn.chlchun.yiyundomain.paper.map;

import cn.chlchun.yiyundomain.api.Registration;
import cn.chlchun.yiyundomain.api.map.DomainMaps.Adapter;
import cn.chlchun.yiyundomain.paper.config.MapConfig;
import cn.chlchun.yiyundomain.paper.map.adapter.BlueMapAdapter;
import cn.chlchun.yiyundomain.paper.map.adapter.DynmapAdapter;
import cn.chlchun.yiyundomain.paper.map.adapter.Pl3xAdapter;
import cn.chlchun.yiyundomain.paper.map.adapter.SquaremapAdapter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.plugin.Plugin;

public final class MapPlugins implements Listener {
    private final Plugin plugin;
    private final MapService maps;
    private final Map<String, Registration> installed = new HashMap<>();
    private final Map<UUID, String> keys = new ConcurrentHashMap<>();
    private final Map<UUID, String> names = new ConcurrentHashMap<>();
    private MapConfig config;

    public MapPlugins(Plugin plugin, MapService maps) { this.plugin = plugin; this.maps = maps; }

    public List<String> installed() {
        return installed.keySet().stream().sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    public void configure(MapConfig config) {
        this.config = config;
        Bukkit.getWorlds().forEach(this::world);
        var options = config.adapters();
        bind("BlueMap", options.bluemap().enabled(), ignored -> new BlueMapAdapter());
        bind("squaremap", options.squaremap().enabled(), ignored -> new SquaremapAdapter(keys::get));
        bind("dynmap", options.dynmap().enabled(), other -> new DynmapAdapter(other, names::get));
        bind("Pl3xMap", options.pl3xmap().enabled(), ignored -> new Pl3xAdapter(names::get));
    }

    private void bind(String name, boolean enabled, Function<Plugin, Adapter> factory) {
        Plugin other = Bukkit.getPluginManager().getPlugin(name);
        if (!config.enabled() || !enabled || other == null || !other.isEnabled()) { detach(name); return; }
        if (installed.containsKey(name)) { return; }
        try {
            installed.put(name, maps.registerAdapter(factory.apply(other)));
        } catch (LinkageError | RuntimeException error) {
            plugin.getSLF4JLogger().warn("无法接入 {}，其他领地功能不受影响", name, error);
        }
    }

    private void detach(String name) {
        Registration registration = installed.remove(name);
        if (registration != null) { registration.close(); }
    }

    private void world(World world) {
        keys.put(world.getUID(), world.key().asString());
        names.put(world.getUID(), world.getName());
    }

    @EventHandler public void enabled(PluginEnableEvent event) {
        switch (event.getPlugin().getName()) {
            case "BlueMap", "squaremap", "dynmap", "Pl3xMap" -> configure(config);
        }
    }
    @EventHandler public void disabled(PluginDisableEvent event) { detach(event.getPlugin().getName()); }
    @EventHandler public void loaded(WorldLoadEvent event) { world(event.getWorld()); maps.reset(); }
    @EventHandler(ignoreCancelled = true) public void unloaded(WorldUnloadEvent event) {
        keys.remove(event.getWorld().getUID());
        names.remove(event.getWorld().getUID());
        maps.reset();
    }
}
