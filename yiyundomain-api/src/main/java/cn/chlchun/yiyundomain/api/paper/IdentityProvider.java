package cn.chlchun.yiyundomain.api.paper;

import org.bukkit.entity.Player;

public interface IdentityProvider {
    String namespace();
    boolean includes(Player player, String subject);
}
