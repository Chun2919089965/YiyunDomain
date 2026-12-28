/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.craftengine;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.momirealms.craftengine.core.plugin.context.Condition;
import net.momirealms.craftengine.core.plugin.context.Context;
import net.momirealms.craftengine.core.plugin.context.condition.AllOfCondition;
import net.momirealms.craftengine.core.plugin.context.condition.AnyOfCondition;
import net.momirealms.craftengine.core.plugin.context.condition.InvertedCondition;
import net.momirealms.craftengine.core.plugin.context.condition.JsCondition;
import net.momirealms.craftengine.core.plugin.context.condition.RandomCondition;
import net.momirealms.craftengine.core.plugin.context.condition.TableBonusCondition;
import net.momirealms.craftengine.core.plugin.context.function.AbstractConditionalFunction;
import net.momirealms.craftengine.core.plugin.context.function.ActionBarFunction;
import net.momirealms.craftengine.core.plugin.context.function.AllOfFunction;
import net.momirealms.craftengine.core.plugin.context.function.BreakBlockFunction;
import net.momirealms.craftengine.core.plugin.context.function.CancelEventFunction;
import net.momirealms.craftengine.core.plugin.context.function.CycleBlockPropertyFunction;
import net.momirealms.craftengine.core.plugin.context.function.DropLootFunction;
import net.momirealms.craftengine.core.plugin.context.function.DummyFunction;
import net.momirealms.craftengine.core.plugin.context.function.Function;
import net.momirealms.craftengine.core.plugin.context.function.IfElseFunction;
import net.momirealms.craftengine.core.plugin.context.function.MessageFunction;
import net.momirealms.craftengine.core.plugin.context.function.ParticleFunction;
import net.momirealms.craftengine.core.plugin.context.function.PlaceBlockFunction;
import net.momirealms.craftengine.core.plugin.context.function.PlaySoundFunction;
import net.momirealms.craftengine.core.plugin.context.function.RemoveEntityFunction;
import net.momirealms.craftengine.core.plugin.context.function.RemoveFurnitureFunction;
import net.momirealms.craftengine.core.plugin.context.function.ReplaceFurnitureFunction;
import net.momirealms.craftengine.core.plugin.context.function.RotateFurnitureFunction;
import net.momirealms.craftengine.core.plugin.context.function.RunFunction;
import net.momirealms.craftengine.core.plugin.context.function.SpawnFurnitureFunction;
import net.momirealms.craftengine.core.plugin.context.function.SwingHandFunction;
import net.momirealms.craftengine.core.plugin.context.function.TitleFunction;
import net.momirealms.craftengine.core.plugin.context.function.ToastFunction;
import net.momirealms.craftengine.core.plugin.context.function.TransformBlockFunction;
import net.momirealms.craftengine.core.plugin.context.function.UpdateBlockPropertyFunction;
import net.momirealms.craftengine.core.plugin.context.function.UpdateInteractionFunction;
import net.momirealms.craftengine.core.plugin.context.function.WhenFunction;
import net.momirealms.craftengine.core.plugin.context.number.NumberProvider;
import net.momirealms.craftengine.core.util.Pair;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import org.jspecify.annotations.Nullable;

/// 一次点击会执行的动作里，哪些会改动方块、家具或生物。
///
/// CraftEngine 的动作可以一层套一层（分支、成功之后、失败之后……），也没有公开里面的内容，所以在这里读出来一次，之后重复使用。
final class ClickActions {

    static final ClickActions NOTHING = new ClickActions(List.of());

    enum Effect {
        /// 发消息、放声音、打开界面、换家具的外观、执行命令等，不改动方块。
        USE,
        /// 开关自己的一个状态，例如开灯。
        SWITCH,
        /// 改自己的其他状态，例如转动方向。
        TURN,
        BREAK,
        PLACE,
        /// 放置、替换、移除、转动家具。
        FURNITURE,
        /// 移除点到的生物。
        ENTITY
    }

    /// @param x 动作指定的位置；没有位置时为空，表示点到的地方
    /// @param turn 把家具转动多少度
    record Action(Effect effect, @Nullable NumberProvider x, @Nullable NumberProvider y, @Nullable NumberProvider z,
                  @Nullable NumberProvider turn) {
    }

    /// 配置里的一项：几个条件，全部满足才执行里面的动作。
    ///
    /// @param conditions 可以提前判断的条件。随机数和脚本每次结果不同，按满足处理
    /// @param changesConditions 执行之后，后面几项的条件可能有不同的结果，例如开始了冷却、拿走了物品
    private record Entry(List<Predicate<Context>> conditions, List<Action> actions, boolean changesConditions) {

        boolean mayRun(Context context) {
            try {
                return conditions.stream().allMatch(condition -> condition.test(context));
            } catch (RuntimeException e) {
                return true;
            }
        }
    }

    private final List<Entry> entries;

    private ClickActions(List<Entry> entries) {
        this.entries = entries;
    }

    boolean isEmpty() {
        return entries.isEmpty();
    }

    /// 这一次点击会执行的动作。
    List<Action> running(Context context) {
        List<Action> result = new ArrayList<>();
        boolean isCertain = true;
        for (Entry entry : entries) {
            if (!isCertain || entry.mayRun(context)) {
                result.addAll(entry.actions);
                isCertain &= !entry.changesConditions;
            }
        }
        return result;
    }

    // ———————————————————————— 读取 ————————————————————————

    /// @param isSwitch 方块自己的这个状态是不是只有开和关；物品和家具没有自己的状态，为空
    static ClickActions read(List<Function<Context>> functions, @Nullable Predicate<String> isSwitch) {
        return functions.isEmpty() ? NOTHING : new ClickActions(functions.stream().map(function -> entry(function, isSwitch)).toList());
    }

    private static Entry entry(Function<Context> function, @Nullable Predicate<String> isSwitch) {
        try {
            Reader reader = new Reader(isSwitch);
            reader.read(function);
            return new Entry(function instanceof AbstractConditionalFunction<?> conditional ? conditions(conditional) : List.of(),
                    List.copyOf(reader.actions), reader.changesConditions);
        } catch (ReflectiveOperationException | RuntimeException e) {
            // 读不出来时当作会放置方块，宁可多拦。
            return new Entry(List.of(), List.of(new Action(Effect.PLACE, null, null, null, null)), true);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Predicate<Context>> conditions(AbstractConditionalFunction<?> function) throws ReflectiveOperationException {
        List<Predicate<Context>> result = new ArrayList<>();
        for (Object condition : (List<?>) value(AbstractConditionalFunction.class, function, "predicates")) {
            if (isRepeatable(condition)) {
                result.add((Predicate<Context>) condition);
            }
        }
        return List.copyOf(result);
    }

    /// 先判断一次，执行时再判断一次，结果相同。组合条件里面有什么看不到，也按不相同处理。
    private static boolean isRepeatable(Object condition) throws ReflectiveOperationException {
        return switch (condition) {
            case InvertedCondition<?> inverted -> isRepeatable(value(InvertedCondition.class, inverted, "condition"));
            case RandomCondition<?> _, TableBonusCondition<?> _, JsCondition<?> _, AllOfCondition<?> _, AnyOfCondition<?> _ -> false;
            default -> condition instanceof Condition<?>
                    && condition.getClass().getPackageName().equals(RandomCondition.class.getPackageName());
        };
    }

    private static Object value(Class<?> type, Object object, String name) throws ReflectiveOperationException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    private static final class Reader {

        private final @Nullable Predicate<String> isSwitch;
        private final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        private final List<Action> actions = new ArrayList<>();
        private boolean changesConditions;

        Reader(@Nullable Predicate<String> isSwitch) {
            this.isSwitch = isSwitch;
        }

        /// 动作放在列表、数组、对应表或者成对的数据里。
        void read(@Nullable Object value) throws ReflectiveOperationException {
            switch (value) {
                case Function<?> function -> readFunction(function);
                case Collection<?> many -> {
                    for (Object one : many) {
                        read(one);
                    }
                }
                case Map<?, ?> map -> read(map.values());
                case Object[] array -> read(List.of(array));
                case Pair<?, ?> pair -> {
                    read(pair.left());
                    read(pair.right());
                }
                case null, default -> {
                }
            }
        }

        private void readFunction(Function<?> function) throws ReflectiveOperationException {
            if (!seen.add(function)) {
                return;
            }
            Effect effect = effect(function);
            changesConditions |= effect != null && !leavesConditions(function, effect);
            if (effect != null) {
                boolean isPlaced = effect != Effect.USE && effect != Effect.ENTITY;
                actions.add(new Action(effect, isPlaced ? number(function, "x") : null, isPlaced ? number(function, "y") : null,
                        isPlaced ? number(function, "z") : null,
                        function instanceof RotateFurnitureFunction<?> rotate ? rotate.degree() : null));
            }
            for (Class<?> type = function.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (!Modifier.isStatic(field.getModifiers()) && !field.getType().isPrimitive()) {
                        field.setAccessible(true);
                        read(field.get(function));
                    }
                }
            }
        }

        private @Nullable Effect effect(Function<?> function) throws ReflectiveOperationException {
            return switch (function) {
                case PlaceBlockFunction<?> _, TransformBlockFunction<?> _ -> Effect.PLACE;
                case BreakBlockFunction<?> _ -> Effect.BREAK;
                case CycleBlockPropertyFunction<?> cycle ->
                        own(List.of((String) value(CycleBlockPropertyFunction.class, cycle, "property")));
                case UpdateBlockPropertyFunction<?> update ->
                        own(((CompoundTag) value(UpdateBlockPropertyFunction.class, update, "properties")).keySet());
                case SpawnFurnitureFunction<?> _, RemoveFurnitureFunction<?> _, ReplaceFurnitureFunction<?> _,
                     RotateFurnitureFunction<?> _ -> Effect.FURNITURE;
                case RemoveEntityFunction<?> _ -> Effect.ENTITY;
                // 只是把别的动作包起来，或者只影响这次点击本身。
                case RunFunction<?> _, AllOfFunction<?> _, IfElseFunction<?> _, WhenFunction<?> _, DummyFunction<?> _,
                     CancelEventFunction<?> _, UpdateInteractionFunction<?> _, SwingHandFunction<?> _ -> null;
                default -> Effect.USE;
            };
        }

        /// 执行之后，后面的条件结果一定不变。点击方块时，条件看的是点击那一刻的方块，所以改动方块也不影响。
        private boolean leavesConditions(Function<?> function, Effect effect) {
            return switch (function) {
                case MessageFunction<?> _, ActionBarFunction<?> _, TitleFunction<?> _, ToastFunction<?> _, PlaySoundFunction<?> _,
                     ParticleFunction<?> _, DropLootFunction<?> _ -> true;
                default -> isSwitch != null && effect != Effect.USE && effect != Effect.FURNITURE && effect != Effect.ENTITY;
            };
        }

        private Effect own(Collection<String> properties) {
            return isSwitch == null ? Effect.PLACE : properties.stream().allMatch(isSwitch) ? Effect.SWITCH : Effect.TURN;
        }

        private static @Nullable NumberProvider number(Function<?> function, String name) throws ReflectiveOperationException {
            for (Field field : function.getClass().getDeclaredFields()) {
                if (field.getName().equals(name) && field.getType() == NumberProvider.class) {
                    field.setAccessible(true);
                    return (NumberProvider) field.get(function);
                }
            }
            return null;
        }
    }
}
