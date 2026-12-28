/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.craftengine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.paper.craftengine.ClickActions.Action;
import cn.chlchun.yiyundomain.paper.craftengine.ClickActions.Effect;
import java.lang.reflect.Constructor;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.momirealms.craftengine.core.plugin.context.Condition;
import net.momirealms.craftengine.core.plugin.context.Context;
import net.momirealms.craftengine.core.plugin.context.SimpleContext;
import net.momirealms.craftengine.core.plugin.context.condition.HasPlayerCondition;
import net.momirealms.craftengine.core.plugin.context.condition.InvertedCondition;
import net.momirealms.craftengine.core.plugin.context.condition.RandomCondition;
import net.momirealms.craftengine.core.plugin.context.function.BreakBlockFunction;
import net.momirealms.craftengine.core.plugin.context.function.CycleBlockPropertyFunction;
import net.momirealms.craftengine.core.plugin.context.function.DummyFunction;
import net.momirealms.craftengine.core.plugin.context.function.Function;
import net.momirealms.craftengine.core.plugin.context.function.IfElseFunction;
import net.momirealms.craftengine.core.plugin.context.function.PlaceBlockFunction;
import net.momirealms.craftengine.core.plugin.context.function.RemoveEntityFunction;
import net.momirealms.craftengine.core.plugin.context.function.RemoveFurnitureFunction;
import net.momirealms.craftengine.core.plugin.context.function.RotateFurnitureFunction;
import net.momirealms.craftengine.core.plugin.context.function.RunFunction;
import net.momirealms.craftengine.core.plugin.context.function.SetVariableFunction;
import net.momirealms.craftengine.core.plugin.context.function.TransformBlockFunction;
import net.momirealms.craftengine.core.plugin.context.function.WhenFunction;
import net.momirealms.craftengine.core.plugin.context.number.NumberProvider;
import net.momirealms.craftengine.core.util.Pair;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/// 用 CraftEngine 自己的动作类。它们只能从配置里读出来，而读配置要用到只在它的插件里才有的库，所以直接构造。
class ClickActionsTest {

    private static final Context CONTEXT = SimpleContext.EMPTY;

    private record Fixed(double value) implements NumberProvider {

        @Override
        public float getFloat(Context context) {
            return (float) value;
        }

        @Override
        public double getDouble(Context context) {
            return value;
        }
    }

    /// 发消息、放声音这一类。
    private static final class Harmless implements Function<Context> {

        @Override
        public void run(Context context) {
        }
    }

    /// 构造方法不公开，按参数个数找。
    @SuppressWarnings("unchecked")
    private static <T> T make(Class<?> type, @Nullable Object... arguments) {
        try {
            for (Constructor<?> constructor : type.getDeclaredConstructors()) {
                if (constructor.getParameterCount() == arguments.length) {
                    constructor.setAccessible(true);
                    return (T) constructor.newInstance(arguments);
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        throw new AssertionError("CraftEngine 的 " + type.getSimpleName() + " 变了");
    }

    private static Function<Context> place(double x, double y, double z) {
        return make(PlaceBlockFunction.class, List.of(), new Fixed(x), new Fixed(y), new Fixed(z), new Fixed(3), null);
    }

    private static final Function<Context> PLACE = place(3, 4, 5);
    private static final Function<Context> BREAK = make(BreakBlockFunction.class, List.of(), new Fixed(0), new Fixed(0), new Fixed(0));
    private static final Function<Context> HARMLESS = new Harmless();
    /// 测试里没有玩家。
    private static final Condition<Context> NEVER = make(HasPlayerCondition.class);
    private static final Condition<Context> ALWAYS = InvertedCondition.inverted(NEVER);

    private static Function<Context> cycle(String property) {
        return make(CycleBlockPropertyFunction.class, List.of(), property, null, null, new Fixed(0), new Fixed(0), new Fixed(0), new Fixed(3));
    }

    @SafeVarargs
    private static Function<Context> run(List<Condition<Context>> conditions, Function<Context>... functions) {
        return make(RunFunction.class, conditions, new Fixed(0), List.of(functions));
    }

    private static ClickActions read(List<Function<Context>> functions) {
        return ClickActions.read(functions, "lit"::equals);
    }

    private static List<Effect> effects(Function<?>... functions) {
        @SuppressWarnings("unchecked")
        List<Function<Context>> list = Arrays.stream(functions).<Function<Context>>map(function -> (Function<Context>) function).toList();
        return read(list).running(CONTEXT).stream().map(Action::effect).toList();
    }

    @Test
    void tellsChangesFromHarmlessActions() {
        assertEquals(List.of(Effect.USE), effects(HARMLESS));
        assertEquals(List.of(Effect.PLACE), effects(PLACE));
        assertEquals(List.of(Effect.BREAK), effects(BREAK));
        assertEquals(List.of(Effect.PLACE), effects(ClickActionsTest.<Function<Context>>make(TransformBlockFunction.class, List.of(), null,
                new Fixed(0), new Fixed(0), new Fixed(0), new Fixed(3), null)));
        assertEquals(List.of(Effect.FURNITURE), effects(ClickActionsTest.<Function<Context>>make(RemoveFurnitureFunction.class, List.of(), true, true)));
        assertEquals(List.of(Effect.ENTITY), effects(ClickActionsTest.<Function<Context>>make(RemoveEntityFunction.class, List.of())));
        assertEquals(List.of(), effects(ClickActionsTest.<Function<Context>>make(DummyFunction.class)));
        assertTrue(read(List.of()).isEmpty());
    }

    @Test
    void tellsASwitchFromATurn() {
        assertEquals(List.of(Effect.SWITCH), effects(cycle("lit")));
        assertEquals(List.of(Effect.TURN), effects(cycle("facing")));
        // 物品没有自己的状态，改的是点到的方块。
        assertEquals(Effect.PLACE, ClickActions.read(List.of(cycle("lit")), null).running(CONTEXT).getFirst().effect());
    }

    @Test
    void findsActionsInsideOtherActions() {
        assertEquals(List.of(Effect.USE, Effect.PLACE), effects(run(List.of(), HARMLESS, run(List.of(), PLACE))));
        Predicate<Context> whatever = _ -> false;
        assertEquals(List.of(Effect.PLACE, Effect.BREAK), effects(ClickActionsTest.<Function<Context>>make(IfElseFunction.class, List.of(),
                List.of(new Pair<>(whatever, PLACE), new Pair<>(whatever, BREAK)))));
        assertEquals(List.of(Effect.PLACE, Effect.USE), effects(ClickActionsTest.<Function<Context>>make(WhenFunction.class, List.of(), null,
                Map.of("a", PLACE), HARMLESS)));
    }

    @Test
    void findsEveryAngleOfATurn() {
        Function<Context> second = make(RotateFurnitureFunction.class, List.of(), new Fixed(180), List.of(), List.of());
        Function<Context> first = make(RotateFurnitureFunction.class, List.of(), new Fixed(90), List.of(HARMLESS), List.of(second));
        List<Action> turns = read(List.of(first)).running(CONTEXT).stream().filter(action -> action.effect() == Effect.FURNITURE).toList();
        assertEquals(List.of(new Fixed(90), new Fixed(180)), turns.stream().map(Action::turn).toList());
    }

    @Test
    void leavesOutWhatWillNotRun() {
        assertEquals(List.of(), effects(run(List.of(NEVER), PLACE)));
        assertEquals(List.of(Effect.PLACE), effects(run(List.of(ALWAYS), PLACE)));
        assertEquals(List.of(Effect.SWITCH), effects(run(List.of(ALWAYS), cycle("lit")), run(List.of(NEVER), cycle("facing"))));
    }

    @Test
    void expectsTheWorstWhenAConditionCannotBeKnown() {
        assertEquals(List.of(Effect.PLACE), effects(run(List.of(ClickActionsTest.<Condition<Context>>make(RandomCondition.class, new Fixed(0), null)), PLACE)));
        assertEquals(List.of(Effect.PLACE), effects(run(List.of(new Condition<>() {
            @Override
            public boolean test(Context context) {
                return false;
            }
        }), PLACE)));
        assertEquals(List.of(Effect.PLACE), effects(run(List.of(InvertedCondition.inverted(
                ClickActionsTest.<Condition<Context>>make(RandomCondition.class, new Fixed(1), null))), PLACE)));
        // 不认识的动作可能改变后面的条件，物品改动方块之后也一样。
        assertEquals(List.of(Effect.USE, Effect.PLACE), effects(HARMLESS, run(List.of(NEVER), PLACE)));
        assertEquals(List.of(Effect.PLACE, Effect.BREAK), ClickActions.read(List.of(cycle("lit"), run(List.of(NEVER), BREAK)), null)
                .running(CONTEXT).stream().map(Action::effect).toList());
        assertEquals(List.of(Effect.SWITCH), effects(cycle("lit"), run(List.of(NEVER), PLACE)));
        // 前面设置了变量，后面的条件可能用到它。
        Function<Context> variable = make(SetVariableFunction.class, List.of(), "a", null);
        assertEquals(List.of(Effect.USE, Effect.PLACE), effects(variable, run(List.of(NEVER), PLACE)));
    }

    @Test
    void knowsWhereBlocksArePlaced() {
        Action action = read(List.of(PLACE)).running(CONTEXT).getFirst();
        assertEquals(List.of(new Fixed(3), new Fixed(4), new Fixed(5)), Arrays.asList(action.x(), action.y(), action.z()));
    }
}
