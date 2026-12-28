package example;

import cn.chlchun.yiyundomain.api.DataKey;
import cn.chlchun.yiyundomain.api.DomainActor;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.flag.Flags;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.paper.AddonContext;
import cn.chlchun.yiyundomain.api.paper.PaperApi;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import java.util.List;
import java.util.concurrent.CompletionStage;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

public record ClaimTools(PaperApi api, AddonContext scope) {
    public boolean mayBreak(Player player, Block block) {
        return api.check(player, block, Flags.BREAK);
    }

    public int levelAt(Block block) {
        var level = DataKey.integer(scope.namespace(), "level");
        return api.at(block).flatMap(domain -> api.attachments().get(domain.id(), level)).orElse(0);
    }

    public CompletionStage<Result<DomainView, List<Failure>>> denyGuestBreak(Player player, DomainView confirmed) {
        var actor = DomainActor.player(player.getUniqueId(), player.getName());
        return scope.editor().edit(actor, confirmed.id())
                .expectedVersion(confirmed.version())
                .setGuestRule(Flags.BREAK, TriState.DENY)
                .commit();
    }
}
