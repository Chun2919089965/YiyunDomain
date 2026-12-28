/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

/// 领地上的附加数据，按命名空间隔开。
///
/// 数据跟随领地：过户时一起转移，归档时保留，恢复时一起恢复，删除时清除。
public interface DomainAttachments {

    /// 单个值的最大长度（字符）。
    int MAX_VALUE_LENGTH = 16 * 1024;

    Optional<String> get(DomainId domain, String namespace, String key);

    Map<String, String> all(DomainId domain, String namespace);

    CompletionStage<Result<DomainView, List<Failure>>> compareAndSet(DomainId domain, long expectedVersion,
            String namespace, Map<String, Optional<String>> values);

    CompletionStage<Result<DomainView, List<Failure>>> update(DomainId domain, String namespace, Map<String, Optional<String>> values);

    default <T> Optional<T> get(DomainId domain, DataKey<T> key) {
        return get(domain, key.namespace(), key.key()).map(key.decode());
    }

    default <T> CompletionStage<Result<DomainView, List<Failure>>> put(DomainId domain, DataKey<T> key, T value) {
        return put(domain, key.namespace(), key.key(), key.encode().apply(value));
    }

    default CompletionStage<Result<DomainView, List<Failure>>> remove(DomainId domain, DataKey<?> key) {
        return remove(domain, key.namespace(), key.key());
    }

    /// 写入一个值，覆盖旧值。命名空间 `yiyundomain` 由本体使用。
    CompletionStage<Result<DomainView, List<Failure>>> put(DomainId domain, String namespace, String key, String value);

    CompletionStage<Result<DomainView, List<Failure>>> remove(DomainId domain, String namespace, String key);
}
