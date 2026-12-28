/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.result;

import java.util.Objects;
import java.util.function.Function;

/// 操作结果：成功时带值，失败时带明确的失败原因，不用 `null` 或异常表示业务失败。
///
/// ```java
/// switch (result) {
///     case Result.Ok<DomainView, Failure>(var domain) -> ...;
///     case Result.Err<DomainView, Failure>(var failure) -> ...;
/// }
/// ```
///
/// @param <T> 成功值的类型
/// @param <F> 失败原因的类型
public sealed interface Result<T, F> {

    static <T, F> Result<T, F> ok(T value) {
        return new Ok<>(value);
    }

    static <T, F> Result<T, F> err(F error) {
        return new Err<>(error);
    }

    default boolean isOk() {
        return this instanceof Ok;
    }

    /// 成功值；失败时抛出 [IllegalStateException]。
    default T value() {
        return switch (this) {
            case Ok<T, F>(T value) -> value;
            case Err<T, F>(F error) -> throw new IllegalStateException("结果是失败: " + error);
        };
    }

    /// 失败原因；成功时抛出 [IllegalStateException]。
    default F error() {
        return switch (this) {
            case Ok<T, F> _ -> throw new IllegalStateException("结果是成功");
            case Err<T, F>(F error) -> error;
        };
    }

    default <U> Result<U, F> map(Function<? super T, ? extends U> mapper) {
        return switch (this) {
            case Ok<T, F>(T value) -> new Ok<>(mapper.apply(value));
            case Err<T, F>(F error) -> new Err<>(error);
        };
    }

    default <U> Result<U, F> flatMap(Function<? super T, Result<U, F>> mapper) {
        return switch (this) {
            case Ok<T, F>(T value) -> mapper.apply(value);
            case Err<T, F>(F error) -> new Err<>(error);
        };
    }

    record Ok<T, F>(T value) implements Result<T, F> {
        public Ok {
            Objects.requireNonNull(value, "value");
        }
    }

    record Err<T, F>(F error) implements Result<T, F> {
        public Err {
            Objects.requireNonNull(error, "error");
        }
    }
}
