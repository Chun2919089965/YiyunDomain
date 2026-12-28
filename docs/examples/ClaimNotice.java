package example;

import cn.chlchun.yiyundomain.api.paper.AddonContext;
import cn.chlchun.yiyundomain.api.paper.YiyunDomain;
import org.bukkit.plugin.java.JavaPlugin;

public final class ClaimNotice extends JavaPlugin {
    private AddonContext scope;

    @Override
    public void onEnable() {
        scope = YiyunDomain.paper().attach(this);
        scope.onPersonalCreation(creation ->
                getLogger().info("玩家创建了领地：" + creation.domain().name()));
    }

    @Override
    public void onDisable() {
        if (scope != null) {
            scope.close();
        }
    }
}
