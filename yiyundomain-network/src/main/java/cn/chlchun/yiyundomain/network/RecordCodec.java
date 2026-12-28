/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;

/// 记录类和 JSON 的无损互转，用于跨服消息和导出文件。
///
/// 只认识声明过的静态类型：记录类、枚举、密封接口、集合和几种基本值。类型名只用来在密封接口**自己的**子类型里选择，
/// 所以收到的内容不能让程序创建别的类。解码会经过记录类的构造方法，模型的不变量照常检查。
///
/// - 只有一个组成部分的记录类（例如 `DomainId`）直接写成里面的值；
/// - 密封接口的值写成对象，`@` 是子类型的名字；
/// - 空值不写。缺少的部分按空值或 0 处理，不认识的部分忽略，方便以后增加字段。
public final class RecordCodec {

    private static final String TYPE = "@";
    private static final Map<Class<?>, Shape> SHAPES = new ConcurrentHashMap<>();

    /// 一个记录类的构造方法和组成部分。
    private record Shape(Constructor<?> constructor, RecordComponent[] components) {

        boolean isWrapper() {
            return components.length == 1;
        }
    }

    private RecordCodec() {
    }

    public static JsonElement encode(Object value, Type type) {
        return write(value, type);
    }

    /// @throws IllegalArgumentException 内容不完整，或不符合模型的约束
    public static <T> T decode(JsonElement json, Class<T> type) {
        try {
            return type.cast(Objects.requireNonNull(read(json, type), "内容为空"));
        } catch (NullPointerException | IllegalStateException | ClassCastException | UnsupportedOperationException
                 | DateTimeException e) {
            throw new IllegalArgumentException("无法解析 " + type.getSimpleName() + ": " + e.getMessage(), e);
        }
    }

    // ———————————————————————— 编码 ————————————————————————

    private static JsonElement write(@Nullable Object value, Type type) {
        return switch (value) {
            case null -> JsonNull.INSTANCE;
            case String text -> new JsonPrimitive(text);
            case Boolean flag -> new JsonPrimitive(flag);
            case BigDecimal number -> new JsonPrimitive(number.toPlainString());
            case Number number -> new JsonPrimitive(number);
            case UUID uuid -> new JsonPrimitive(uuid.toString());
            case Instant at -> new JsonPrimitive(at.toString());
            case Duration duration -> new JsonPrimitive(duration.toString());
            case Enum<?> constant -> new JsonPrimitive(constant.name());
            case FlagKey key -> new JsonPrimitive(key.asString());
            case RuleSet rules -> writeMap(rules.values(), FlagKey.class, TriState.class);
            case Optional<?> optional -> {
                JsonArray array = new JsonArray();
                optional.ifPresent(content -> array.add(write(content, argument(type, 0))));
                yield array;
            }
            case Collection<?> items -> {
                JsonArray array = new JsonArray();
                items.forEach(item -> array.add(write(item, argument(type, 0))));
                yield array;
            }
            case Map<?, ?> map -> writeMap(map, argument(type, 0), argument(type, 1));
            case Record record -> writeRecord(record, raw(type));
            default -> throw new IllegalArgumentException("不支持的类型: " + value.getClass().getName());
        };
    }

    private static JsonElement writeMap(Map<?, ?> map, Type keys, Type values) {
        JsonObject json = new JsonObject();
        map.forEach((key, value) -> json.add(write(key, keys).getAsString(), write(value, values)));
        return json;
    }

    private static JsonElement writeRecord(Record record, Class<?> declared) {
        Shape shape = shape(record.getClass());
        if (!declared.isInterface() && shape.isWrapper()) {
            return write(component(record, shape.components[0]), shape.components[0].getGenericType());
        }
        JsonObject json = new JsonObject();
        if (declared.isInterface()) {
            json.addProperty(TYPE, record.getClass().getSimpleName());
        }
        for (RecordComponent component : shape.components) {
            Object value = component(record, component);
            if (value != null) {
                json.add(component.getName(), write(value, component.getGenericType()));
            }
        }
        return json;
    }

    private static @Nullable Object component(Record record, RecordComponent component) {
        try {
            return component.getAccessor().invoke(record);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("无法读取 " + component, e);
        }
    }

    // ———————————————————————— 解码 ————————————————————————

    private static @Nullable Object read(@Nullable JsonElement json, Type type) {
        Class<?> raw = raw(type);
        if (json == null || json.isJsonNull()) {
            return raw.isPrimitive() ? zero(raw) : null;
        }
        if (raw.isPrimitive()) {
            return primitive(json, raw);
        }
        if (raw.isEnum()) {
            return constant(raw, json.getAsString());
        }
        if (raw.isInterface() && raw.isSealed()) {
            return readSealed(json.getAsJsonObject(), raw);
        }
        return switch (raw.getName()) {
            case "java.lang.String" -> json.getAsString();
            case "java.lang.Long" -> json.getAsLong();
            case "java.lang.Integer" -> json.getAsInt();
            case "java.lang.Boolean" -> json.getAsBoolean();
            case "java.math.BigDecimal" -> number(json.getAsString());
            case "java.util.UUID" -> UUID.fromString(json.getAsString());
            case "java.time.Instant" -> Instant.parse(json.getAsString());
            case "java.time.Duration" -> Duration.parse(json.getAsString());
            case "java.util.Optional" -> json.getAsJsonArray().isEmpty() ? Optional.empty()
                    : Optional.of(Objects.requireNonNull(read(json.getAsJsonArray().get(0), argument(type, 0))));
            case "java.util.List" -> List.copyOf(items(json, argument(type, 0)));
            case "java.util.Set" -> Set.copyOf(items(json, argument(type, 0)));
            case "java.util.Map" -> readMap(json, argument(type, 0), argument(type, 1));
            default -> {
                if (raw == FlagKey.class) {
                    yield FlagKey.parse(json.getAsString());
                }
                if (raw == RuleSet.class) {
                    Map<FlagKey, TriState> values = new HashMap<>();
                    readMap(json, FlagKey.class, TriState.class).forEach((key, value) ->
                            values.put((FlagKey) key, (TriState) value));
                    yield RuleSet.of(values);
                }
                if (raw.isRecord()) {
                    yield readRecord(json, raw, shape(raw).isWrapper());
                }
                throw new IllegalArgumentException("不支持的类型: " + raw.getName());
            }
        };
    }

    /// 限制长度和指数：`1e999999999` 这样的数字展开后会耗尽内存。
    private static BigDecimal number(String text) {
        BigDecimal value = new BigDecimal(text.length() > 64 ? text.substring(0, 64) : text);
        if (text.length() > 64 || Math.abs((long) value.scale()) > 64) {
            throw new IllegalArgumentException("数字过大");
        }
        return value;
    }

    private static List<Object> items(JsonElement json, Type type) {
        List<Object> items = new ArrayList<>();
        for (JsonElement item : json.getAsJsonArray()) {
            items.add(Objects.requireNonNull(read(item, type)));
        }
        return items;
    }

    private static Map<Object, Object> readMap(JsonElement json, Type keys, Type values) {
        Map<Object, Object> map = new HashMap<>();
        json.getAsJsonObject().entrySet().forEach(entry -> map.put(
                Objects.requireNonNull(read(new JsonPrimitive(entry.getKey()), keys)),
                Objects.requireNonNull(read(entry.getValue(), values))));
        return Map.copyOf(map);
    }

    private static Object readSealed(JsonObject json, Class<?> type) {
        String name = json.get(TYPE).getAsString();
        for (Class<?> subtype : type.getPermittedSubclasses()) {
            if (subtype.isRecord() && subtype.getSimpleName().equals(name)) {
                return readRecord(json, subtype, false);
            }
        }
        throw new IllegalArgumentException("不认识的 " + type.getSimpleName() + ": " + name);
    }

    private static Object readRecord(JsonElement json, Class<?> type, boolean wrapper) {
        Shape shape = shape(type);
        Object[] arguments = new Object[shape.components.length];
        for (int i = 0; i < arguments.length; i++) {
            RecordComponent component = shape.components[i];
            arguments[i] = read(wrapper ? json : json.getAsJsonObject().get(component.getName()), component.getGenericType());
        }
        try {
            return shape.constructor.newInstance(arguments);
        } catch (InvocationTargetException e) {
            throw new IllegalArgumentException(type.getSimpleName() + ": " + e.getCause().getMessage(), e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("无法创建 " + type, e);
        }
    }

    private static Object primitive(JsonElement json, Class<?> type) {
        return switch (type.getName()) {
            case "boolean" -> json.getAsBoolean();
            case "int" -> json.getAsInt();
            case "long" -> json.getAsLong();
            case "float" -> json.getAsFloat();
            case "double" -> json.getAsDouble();
            default -> throw new IllegalArgumentException("不支持的类型: " + type);
        };
    }

    private static Object zero(Class<?> type) {
        return type == boolean.class ? Boolean.FALSE : primitive(new JsonPrimitive(0), type);
    }

    private static Object constant(Class<?> type, String name) {
        for (Object constant : type.getEnumConstants()) {
            if (((Enum<?>) constant).name().equals(name)) {
                return constant;
            }
        }
        throw new IllegalArgumentException("不认识的 " + type.getSimpleName() + ": " + name);
    }

    // ———————————————————————— 类型 ————————————————————————

    private static Shape shape(Class<?> type) {
        return SHAPES.computeIfAbsent(type, key -> {
            RecordComponent[] components = key.getRecordComponents();
            try {
                return new Shape(key.getDeclaredConstructor(Arrays.stream(components).map(RecordComponent::getType)
                        .toArray(Class<?>[]::new)), components);
            } catch (NoSuchMethodException e) {
                throw new IllegalStateException("记录类没有规范构造方法: " + key, e);
            }
        });
    }

    private static Class<?> raw(Type type) {
        return (Class<?>) (type instanceof ParameterizedType generic ? generic.getRawType() : type);
    }

    private static Type argument(Type type, int index) {
        return ((ParameterizedType) type).getActualTypeArguments()[index];
    }
}
