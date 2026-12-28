package cn.chlchun.yiyundomain.api.paper;

import cn.chlchun.yiyundomain.api.AddonPlayerData;
import cn.chlchun.yiyundomain.api.DomainDelivery;
import cn.chlchun.yiyundomain.api.DomainEditor;
import cn.chlchun.yiyundomain.api.DomainExtensions;
import cn.chlchun.yiyundomain.api.DomainNetwork;
import cn.chlchun.yiyundomain.api.DomainOperations;
import cn.chlchun.yiyundomain.api.DomainUi;
import cn.chlchun.yiyundomain.api.Registration;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/// 通过 [PaperApi#attach] 获取。上下文关闭时按逆序清理注册；直接从全局服务取得的句柄须自行关闭或交给 [#track]。
public interface AddonContext extends Registration, DomainOperations {
    enum Capability { MANAGE_DELIVERY, FREE_CREATION, IGNORE_SIZE, ADMINISTER, MODIFY_POLICIES, SHARE_DATABASE }
    record Quota(int domains, long area) {}
    record Charge(UUID player, UUID world, boolean resize, BigDecimal amount) {}

    String namespace();
    Locale locale(org.bukkit.entity.Player viewer);
    Registration translations(Map<Locale, Map<String, String>> catalogs);
    net.kyori.adventure.text.Component render(org.bukkit.entity.Player viewer, String key, Map<String, String> variables);
    boolean has(Capability capability);
    default AddonPlayerData playerData() { throw new UnsupportedOperationException(); }
    DomainEditor editor();
    DomainDelivery delivery();
    /// 将注册的生命周期绑定到当前插件，返回同一注册，调用者仍可提前关闭。
    <T extends Registration> T track(T registration);
    Registration respond(String channel, Function<DomainNetwork.Request, CompletionStage<String>> handler);
    CompletionStage<String> request(String server, String channel, int version, String payload);
    Registration constraint(DomainExtensions.Constraint constraint);
    Registration registerFlightProvider(String key, Predicate<org.bukkit.entity.Player> provider);
    Registration shapeConstraint(DomainExtensions.ShapeConstraint constraint);
    Registration command(DomainExtensions.SubCommand command);
    Registration page(String key, DomainUi.PageContent content);
    Registration button(String page, DomainUi.Button button, Predicate<DomainUi.Context> visible);
    default Registration button(String page, String id, String icon, String label, List<String> lines,
                                Predicate<DomainUi.Context> visible, Consumer<DomainUi.Context> action) {
        return button(page, new DomainUi.Button(namespace(), id, icon, label, lines, action), visible);
    }
    Registration placeholder(String key, Function<UUID, String> value);
    Registration priceModifier(Function<Charge, BigDecimal> modifier);
    Registration extraQuota(BiFunction<UUID, UUID, Quota> provider);
}
