package cn.chlchun.yiyundomain.api.paper;

import cn.chlchun.yiyundomain.api.YiyunDomainApi;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import java.util.Optional;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/// Paper 与 Folia 的服务入口。只在允许读取相关实体和方块的线程上调用 Bukkit 重载；
/// 异步任务请提前提取世界和玩家 UUID、整数坐标，再使用 [YiyunDomainApi] 的查询方法。
public interface PaperApi extends YiyunDomainApi {
    @Override
    PaperFlight flight();

    /// 绑定已启用的插件。同一实例在有效期内复用上下文，插件停用后解除绑定。
    AddonContext attach(Plugin plugin);

    default Optional<DomainView> at(Location location) {
        return domains().at(location.getWorld().getUID(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    default Optional<DomainView> at(Entity entity) { return at(entity.getLocation()); }

    default Optional<DomainView> at(Block block) {
        return domains().at(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
    }

    default boolean check(Player player, Block block, FlagKey flag) {
        return permissions().check(player.getUniqueId(), block.getWorld().getUID(), block.getX(), block.getY(), block.getZ(), flag);
    }

    default boolean check(Player player, Location location, FlagKey flag) {
        return permissions().check(player.getUniqueId(), location.getWorld().getUID(), location.getBlockX(), location.getBlockY(),
                location.getBlockZ(), flag);
    }
}
