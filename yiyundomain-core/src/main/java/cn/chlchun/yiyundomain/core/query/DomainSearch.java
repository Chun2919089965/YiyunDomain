/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.query;

import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSummary;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/// 查找条件，例如 `server:survival owner:Alex area>10000 inactive>30 城`。各项之间是"并且"。
///
/// | 写法 | 含义 |
/// |---|---|
/// | `server:<标识>` | 归属服 |
/// | `world:<世界名>` | 所在的世界 |
/// | `owner:<玩家名>` | 主人 |
/// | `state:<active、frozen 或 archived>` | 状态 |
/// | `top:<true 或 false>` | 是否顶层领地 |
/// | `area><数字>`、`area<<数字>` | 水平面积 |
/// | `inactive><天数>` | 主人多少天没有上线 |
/// | 其他 | 名称或主人的名字包含这段文字 |
public final class DomainSearch {

    /// 全部写法的前缀，用于补全。
    public static final List<String> KEYS = List.of("server:", "world:", "owner:", "state:", "top:", "area>", "area<", "inactive>");

    /// 查找时需要的名称。
    public interface Directory {

        String name(UUID player);

        @Nullable String world(UUID world);

        /// 主人最近一次在线的时刻；不知道时为空。
        @Nullable Instant lastSeen(UUID player);
    }

    /// 一个写错的条件。
    public static final class InvalidTermException extends Exception {

        private static final long serialVersionUID = 1L;

        private final String term;

        InvalidTermException(String term) {
            super(term, null, false, false);
            this.term = term;
        }

        public String term() {
            return term;
        }
    }

    /// 结果的顺序。
    public enum Order {
        NAME,
        AREA,
        INACTIVE
    }

    private final Predicate<DomainSummary> filter;
    private final boolean empty;

    private DomainSearch(Predicate<DomainSummary> filter, boolean empty) {
        this.filter = filter;
        this.empty = empty;
    }

    public static DomainSearch parse(String text, Directory directory, Instant now) throws InvalidTermException {
        Predicate<DomainSummary> filter = _ -> true;
        String[] terms = text.isBlank() ? new String[0] : text.trim().split("\\s+");
        for (String term : terms) {
            filter = filter.and(term(term, directory, now));
        }
        return new DomainSearch(filter, terms.length == 0);
    }

    private static Predicate<DomainSummary> term(String term, Directory directory, Instant now) throws InvalidTermException {
        String lower = term.toLowerCase(Locale.ROOT);
        for (String key : KEYS) {
            if (!lower.startsWith(key)) {
                continue;
            }
            String value = term.substring(key.length());
            if (value.isEmpty()) {
                throw new InvalidTermException(term);
            }
            return switch (key) {
                case "server:" -> domain -> domain.server().value().equalsIgnoreCase(value);
                case "world:" -> domain -> value.equalsIgnoreCase(directory.world(domain.world()));
                case "owner:" -> domain -> directory.name(domain.owner()).equalsIgnoreCase(value);
                case "state:" -> {
                    DomainState state = Arrays.stream(DomainState.values()).filter(option -> option.name().equalsIgnoreCase(value))
                            .findFirst().orElseThrow(() -> new InvalidTermException(term));
                    yield domain -> domain.state() == state;
                }
                case "top:" -> {
                    if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                        throw new InvalidTermException(term);
                    }
                    boolean top = Boolean.parseBoolean(value);
                    yield domain -> domain.isTopLevel() == top;
                }
                case "area>" -> {
                    long area = number(term, value);
                    yield domain -> domain.shape().footprintArea() > area;
                }
                case "area<" -> {
                    long area = number(term, value);
                    yield domain -> domain.shape().footprintArea() < area;
                }
                default -> {
                    Instant limit = now.minus(Duration.ofDays(number(term, value)));
                    yield domain -> {
                        Instant seen = directory.lastSeen(domain.owner());
                        return seen != null && seen.isBefore(limit);
                    };
                }
            };
        }
        return domain -> domain.name().toLowerCase(Locale.ROOT).contains(lower)
                || directory.name(domain.owner()).toLowerCase(Locale.ROOT).contains(lower);
    }

    private static long number(String term, String value) throws InvalidTermException {
        try {
            long number = Long.parseLong(value);
            if (number >= 0 && number <= 1_000_000_000_000L && !(term.toLowerCase(Locale.ROOT).startsWith("inactive") && number > 100_000)) {
                return number;
            }
        } catch (NumberFormatException e) {
            // 下面统一报告。
        }
        throw new InvalidTermException(term);
    }

    /// 没有任何条件。批量操作不接受这样的查找，避免误操作全部领地。
    public boolean isEmpty() {
        return empty;
    }

    public boolean matches(DomainSummary domain) {
        return filter.test(domain);
    }

    public static Comparator<Domain> comparator(Order order, Directory directory) {
        Comparator<Domain> name = Comparator.comparing(Domain::name);
        return switch (order) {
            case NAME -> name;
            case AREA -> Comparator.comparingLong((Domain domain) -> domain.shape().footprintArea()).reversed().thenComparing(name);
            case INACTIVE -> Comparator.comparing((Domain domain) -> directory.lastSeen(domain.owner()),
                    Comparator.nullsFirst(Comparator.naturalOrder())).thenComparing(name);
        };
    }
}
