package cn.chlchun.yiyundomain.api;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

public record DataKey<T>(String namespace, String key, Function<T, String> encode, Function<String, T> decode) {
    public DataKey {
        Objects.requireNonNull(encode);
        Objects.requireNonNull(decode);
        if (!namespace.matches("[a-z0-9_.-]{1,64}") || !key.matches("[a-z0-9_.-]{1,64}")) {
            throw new IllegalArgumentException("无效的数据键: " + namespace + ":" + key);
        }
    }

    public static DataKey<String> text(String namespace, String key) {
        return new DataKey<>(namespace, key, Function.identity(), Function.identity());
    }
    public static DataKey<Integer> integer(String namespace, String key) {
        return new DataKey<>(namespace, key, Object::toString, Integer::valueOf);
    }
    public static DataKey<Long> longNumber(String namespace, String key) {
        return new DataKey<>(namespace, key, Object::toString, Long::valueOf);
    }
    public static DataKey<Double> decimal(String namespace, String key) {
        return new DataKey<>(namespace, key, Object::toString, Double::valueOf);
    }
    public static DataKey<Boolean> bool(String namespace, String key) {
        return new DataKey<>(namespace, key, Object::toString, text -> switch (text) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException("不是布尔值: " + text);
        });
    }
    public static DataKey<UUID> uuid(String namespace, String key) {
        return new DataKey<>(namespace, key, UUID::toString, UUID::fromString);
    }
    public static DataKey<Instant> instant(String namespace, String key) {
        return new DataKey<>(namespace, key, Instant::toString, Instant::parse);
    }
}
