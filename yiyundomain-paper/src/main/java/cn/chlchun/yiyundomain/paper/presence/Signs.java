/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.presence;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.model.SaleListing;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.nms.Overlay;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.session.PlayerSession;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.page.OfferPage;
import com.destroystokyo.paper.event.player.PlayerUseUnknownEntityEvent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.EquipmentSlot;

/// 出租、出售中的领地里的招牌，右键打开租用或购买页。
///
/// 招牌是发给每个玩家的虚拟实体，按玩家的语言显示，服务端没有实体，不会残留。
public final class Signs implements Listener {

    private static final int MAX_SIGNS = 8;

    private final YiyunDomainPlatform platform;

    public Signs(YiyunDomainPlatform platform) {
        this.platform = platform;
    }

    public record Frame(DomainSnapshot.Market market, UUID world, int blockX, int blockY, int blockZ,
                        int distance, Locale locale, Instant validUntil, List<Overlay.Element> elements) {
        boolean matches(DomainSnapshot.Market current, Location at, int range, Locale language) {
            return Instant.now().isBefore(validUntil) && current == market && distance == range && world.equals(at.getWorld().getUID())
                    && blockX == at.getBlockX() && blockY == at.getBlockY() && blockZ == at.getBlockZ() && locale.equals(language);
        }
    }

    /// 每秒在玩家线程上刷新一次。
    public void refresh(Player player, PlayerSession session, Location at) {
        int distance = platform.settings().borders().signDistance();
        DomainSnapshot snapshot = platform.snapshot();
        UUID world = at.getWorld().getUID();
        DomainSnapshot.Market market = snapshot.market(world);
        Frame frame = session.signFrame();
        if (distance == 0 || market.count() == 0) {
            if (frame != null) {
                session.signs().clear();
                session.signFrame(null);
            }
            return;
        }
        Locale locale = platform.messages().locale(player);
        if (frame == null || !frame.matches(market, at, distance, locale)) {
            Cuboid around = new Cuboid(at.getBlockX() - distance, at.getBlockY() - distance, at.getBlockZ() - distance,
                    at.getBlockX() + distance, at.getBlockY() + distance, at.getBlockZ() + distance);
            var now = Instant.now();
            var validUntil = Instant.MAX;
            List<DomainRecord> offers = snapshot.offers(world, around, player.getUniqueId(), MAX_SIGNS, now);
            List<Overlay.Element> elements = new ArrayList<>(offers.size() * 2);
            for (DomainRecord record : offers) {
                var deadline = record.sale() != null ? record.sale().listing().deadline() : record.rental().listing().deadline();
                if (deadline != null && deadline.isBefore(validUntil)) { validUntil = deadline; }
                add(elements, player, record, at);
            }
            frame = new Frame(market, world, at.getBlockX(), at.getBlockY(), at.getBlockZ(), distance, locale, validUntil, List.copyOf(elements));
            session.signFrame(frame);
        }
        session.signs().show(frame.elements());
    }

    private void add(List<Overlay.Element> out, Player player, DomainRecord record, Location viewer) {
        Domain domain = record.domain();
        Cuboid box = domain.shape().nearest(viewer.getX(), viewer.getY(), viewer.getZ());
        if (domain.isFlat()) { box = box.withHeight(viewer.getWorld().getMinHeight(), viewer.getWorld().getMaxHeight() - 1); }
        Position spot = domain.teleport();
        if (spot != null && !box.contains((int) Math.floor(spot.x()), (int) Math.floor(spot.y()), (int) Math.floor(spot.z()))) {
            spot = null;
        }
        double x = spot != null ? spot.x() : ((double) box.minX() + box.maxX() + 1) / 2.0;
        double z = spot != null ? spot.z() : ((double) box.minZ() + box.maxZ() + 1) / 2.0;
        // 高度没有设置时跟着玩家所在的高度走，按 8 格取整避免上下跳动。
        double y = spot != null ? spot.y() + 1.2
                : Math.clamp(Math.floor(viewer.getY() / 8) * 8 + 2, box.minY() + 0.5, Math.max(box.minY() + 0.5, box.maxY() - 1.0));
        SaleListing sale = record.sale();
        Component offer = sale != null
                ? text(sale.price().isZero() ? "sign.gift" : "sign.sale", arg("price", platform.money(sale.price())))
                : text("sign.rent", arg("price", platform.money(Objects.requireNonNull(record.rental()).price())),
                        arg("period", Texts.duration(record.rental().period())));
        Component text = text("sign.board", arg("domain", Texts.domain(domain)), arg("offer", offer),
                arg("size", Texts.size(domain.shape())));
        out.add(new Overlay.Label(x, y, z, platform.messages().render(player, text)));
        out.add(new Overlay.Target(x, y - 0.2, z, 1.6f, 1.4f, domain.id().toString()));
    }

    @EventHandler
    void onUse(PlayerUseUnknownEntityEvent event) {
        PlayerSession session = platform.sessions().find(event.getPlayer().getUniqueId());
        String tag = session == null || event.isAttack() || event.getHand() != EquipmentSlot.HAND ? null
                : session.signs().tag(event.getEntityId());
        // 一次点击会产生两个事件（对实体、对实体上的点）。
        if (tag == null || !session.tryUse("sign", 300)) {
            return;
        }
        Domain domain = platform.snapshot().domain(new DomainId(UUID.fromString(tag)));
        if (domain != null) {
            platform.ui().open(event.getPlayer(), new OfferPage(domain.id()));
        }
    }
}
