/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.border;

import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.config.BorderConfig;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Color;
import org.bukkit.Material;

/// 边界的颜色。实线和文字用中间那种，光点从近乎白色的头渐变到另一种颜色的尾巴，不掺黑色，远看也不会发暗。
public enum Paint {
    /// 正在圈的范围。
    DRAFT(Material.WHITE_CONCRETE, 0.12, 0xFFFFFF, 0xFFFFFF, 0xBFE8FF),
    /// 自己的：薄荷绿到湖蓝。
    OWN(Material.EMERALD_BLOCK, 0.08, 0xF0FFF8, 0x62F5B4, 0x2FC4E8),
    /// 加入了的：天蓝到浅紫。
    JOINED(Material.LIGHT_BLUE_CONCRETE, 0.08, 0xF2FAFF, 0x5CC4FF, 0xB08CFF),
    /// 别人的：金色到珊瑚橙。
    OTHER(Material.ORANGE_CONCRETE, 0.08, 0xFFFAEA, 0xFFC247, 0xFF7352),
    CHILD(Material.CYAN_CONCRETE, 0.07, 0xEDFFFF, 0x28D4D4, 0x119AE4),
    SALE(Material.MAGENTA_CONCRETE, 0.08, 0xFFF4FC, 0xF080D2, 0xA851DC),
    /// 冲突的部分，或者刚刚被拦下。
    BLOCKED(Material.RED_CONCRETE, 0.12, 0xFFE9E4, 0xFF4545, 0xFF4F9A),
    /// 最远能推到的位置。
    LIMIT(Material.YELLOW_CONCRETE, 0.08, 0xFFFBE0, 0xFFD030, 0xFFB020),
    FROZEN(Material.GRAY_CONCRETE, 0.08, 0xF2FAFF, 0xB7C8E0, 0x93A7D6);

    private record Style(Material material, double width, int rgb, Color[] shades) { }
    private static volatile Map<Paint, Style> palette = Map.of();
    private final Style fallback;

    Paint(Material material, double width, int head, int body, int tail) {
        fallback = style(material, width, head, body, tail);
    }

    public static void configure(BorderConfig config) {
        var next = new EnumMap<Paint, Style>(Paint.class);
        for (Paint paint : values()) {
            var source = config.styles().get(paint.name().toLowerCase(Locale.ROOT));
            if (source == null) { continue; }
            next.put(paint, style(source.material(), source.width(), Integer.decode(source.head()),
                    Integer.decode(source.color()), Integer.decode(source.tail())));
        }
        palette = Map.copyOf(next);
    }

    private static Style style(Material material, double width, int head, int body, int tail) {
        Color[] shades = new Color[Flow.COMET];
        double middle = 0.6 * (shades.length - 1);
        for (int index = 0; index < shades.length; index++) {
            shades[index] = index <= middle ? mix(Color.fromRGB(tail), Color.fromRGB(body), index / middle)
                    : mix(Color.fromRGB(body), Color.fromRGB(head), (index - middle) / (shades.length - 1 - middle));
        }
        return new Style(material, width, body, shades);
    }

    private Style style() { return palette.getOrDefault(this, fallback); }
    double width() { return style().width; }
    Material material() { return style().material; }

    private static Color mix(Color from, Color to, double share) {
        return Color.fromRGB((int) (from.getRed() + (to.getRed() - from.getRed()) * share),
                (int) (from.getGreen() + (to.getGreen() - from.getGreen()) * share),
                (int) (from.getBlue() + (to.getBlue() - from.getBlue()) * share));
    }

    /// 第几颗光点是什么颜色。两块领地紧贴的地方，两种颜色一组一组地交替。
    static Color shade(List<Paint> paints, long number) {
        Paint paint = paints.get((int) Math.floorMod(Math.floorDiv(number, (long) Flow.COMET), (long) paints.size()));
        return paint.style().shades[(int) Math.floorMod(number, (long) Flow.COMET)];
    }

    public int rgb() {
        return style().rgb;
    }

    /// 一次性效果用的颜色。
    ///
    /// @param light 0 是尾巴，1 是最亮的头
    Color shade(double light) {
        Color[] shades = style().shades;
        return shades[(int) Math.round(Math.clamp(light, 0, 1) * (shades.length - 1))];
    }

    /// 按玩家和这块领地的关系。
    public static Paint of(DomainSnapshot snapshot, Domain domain, UUID player) {
        if (domain.state() == cn.chlchun.yiyundomain.api.domain.DomainState.FROZEN) { return FROZEN; }
        Role role = Role.of(snapshot, domain, player);
        if (role.atLeast(Role.OWNER)) { return domain.isTopLevel() ? OWN : CHILD; }
        if (role.atLeast(Role.MEMBER)) { return JOINED; }
        var record = snapshot.record(domain.id());
        var sale = record == null ? null : record.sale();
        return sale != null && !sale.isDirected() && !sale.listing().expired(java.time.Instant.now()) ? SALE : OTHER;
    }
}
