package cn.chlchun.yiyundomain.paper.protection;

final class ActionPolicy {
    enum Change { PLACE, BREAK, REPLACE, TRAMPLE, UPDATE }
    enum CopperTool { EMPTY, WAX, AXE, OTHER }
    enum CopperAction { TAKE, MAINTAIN, NONE, FALLBACK }
    enum Effect { HEAL, HARM, POISON, NEGATIVE, OTHER }

    private ActionPolicy() {}

    static CopperAction copper(CopperTool tool, boolean carrying, boolean waxed, boolean weathered) {
        return switch (tool) {
            case EMPTY -> carrying ? CopperAction.TAKE : CopperAction.NONE;
            case WAX -> waxed ? CopperAction.NONE : CopperAction.MAINTAIN;
            case AXE -> waxed || weathered ? CopperAction.MAINTAIN : CopperAction.NONE;
            case OTHER -> CopperAction.FALLBACK;
        };
    }

    static Change change(boolean fromAir, boolean toAir, boolean sameType, boolean trampled) {
        if (trampled) { return Change.TRAMPLE; }
        if (sameType) { return Change.UPDATE; }
        if (fromAir) { return Change.PLACE; }
        return toAir ? Change.BREAK : Change.REPLACE;
    }

    static boolean harmful(Effect effect, boolean inverted, boolean ignoresPoison) {
        return switch (effect) {
            case HEAL -> inverted;
            case HARM -> !inverted;
            case POISON -> !ignoresPoison;
            case NEGATIVE -> true;
            case OTHER -> false;
        };
    }
}
