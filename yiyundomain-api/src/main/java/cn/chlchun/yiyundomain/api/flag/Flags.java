package cn.chlchun.yiyundomain.api.flag;

public final class Flags {
    public static final FlagKey BUILD = FlagKey.builtin("build");
    public static final FlagKey PLACE = FlagKey.builtin("build.place");
    public static final FlagKey BREAK = FlagKey.builtin("build.break");
    public static final FlagKey INTERACT = FlagKey.builtin("interact");
    public static final FlagKey CONTAINER = FlagKey.builtin("container");
    public static final FlagKey PVP = FlagKey.builtin("combat.pvp");
    public static final FlagKey ENTER = FlagKey.builtin("movement.enter");
    public static final FlagKey FLY = FlagKey.builtin("movement.fly");
    public static final FlagKey GRANT_FLIGHT = FlagKey.builtin("movement.grant_flight");
    public static final FlagKey TELEPORT = FlagKey.builtin("movement.teleport");
    public static final FlagKey EXPLOSION = FlagKey.builtin("explosion");
    public static final FlagKey FLOW_IN = FlagKey.builtin("fluid.flow_in");
    public static final FlagKey PISTON = FlagKey.builtin("cross.piston");

    public static final FlagKey POUR = FlagKey.builtin("build.liquid.place");
    public static final FlagKey COLLECT = FlagKey.builtin("build.liquid.collect");
    public static final FlagKey IGNITE = FlagKey.builtin("build.ignite");
    public static final FlagKey PORTAL = FlagKey.builtin("movement.portal");
    public static final FlagKey ENDER_PEARL = FlagKey.builtin("movement.ender_pearl");
    public static final FlagKey FROST_WALKER = FlagKey.builtin("movement.frost_walker");
    public static final FlagKey PROJECTILE = FlagKey.builtin("projectile");
    public static final FlagKey ARROW = FlagKey.builtin("projectile.arrow");
    public static final FlagKey TRIDENT = FlagKey.builtin("projectile.trident");
    public static final FlagKey WIND_CHARGE = FlagKey.builtin("projectile.wind_charge");
    public static final FlagKey EXPLOSION_BLOCK = FlagKey.builtin("explosion_damage.block");
    public static final FlagKey EXPLOSION_PLAYER = FlagKey.builtin("explosion_damage.player");
    public static final FlagKey WATER = FlagKey.builtin("fluid.flow.water");
    public static final FlagKey LAVA = FlagKey.builtin("fluid.flow.lava");
    public static final FlagKey WATER_IN = FlagKey.builtin("fluid.flow_in.water");
    public static final FlagKey LAVA_IN = FlagKey.builtin("fluid.flow_in.lava");
    public static final FlagKey FALLING_BLOCK = FlagKey.builtin("cross.falling_block");
    public static final FlagKey SPONGE = FlagKey.builtin("cross.sponge");
    public static final FlagKey ITEM_TRANSPORT = FlagKey.builtin("cross.item_transport");
    public static final FlagKey CROSS_PROJECTILE = FlagKey.builtin("cross.projectile");

    private Flags() {}
}
