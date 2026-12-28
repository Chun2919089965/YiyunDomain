/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.nms;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/// 按服务器版本选择 NMS 实现：选"不高于当前服务器版本的最新实现"，实例化后做一次自检；
/// 自检失败时降级（依赖 NMS 的功能改用 Paper API 能做到的方式），插件其他部分照常运行。
public final class NmsSelector {

    /// 已有的版本实现。新的小版本和已有实现兼容时直接复用，不兼容才在 `yiyundomain-nms` 下新增子项目并登记在这里。
    public static final List<Candidate> IMPLEMENTATIONS = List.of(
            new Candidate("26.1", "cn.chlchun.yiyundomain.nms.v26_1.NmsAccessV26_1"));

    private NmsSelector() {
    }

    /// 一个版本实现：适用于 `minimumVersion` 及之后兼容的版本。
    public record Candidate(String minimumVersion, String className) {
        public Candidate {
            Objects.requireNonNull(minimumVersion, "minimumVersion");
            Objects.requireNonNull(className, "className");
        }
    }

    /// 选择结果。
    public sealed interface Selection {

        /// 选中并通过自检的实现。
        record Selected(NmsAccess access, Candidate candidate) implements Selection {
        }

        /// 没有可用的实现，依赖 NMS 的功能降级。`reason` 写进日志，提示服主更新插件。
        record Degraded(String reason) implements Selection {
        }
    }

    public static Selection select(String serverVersion, ClassLoader loader) {
        return select(serverVersion, loader, IMPLEMENTATIONS);
    }

    static Selection select(String serverVersion, ClassLoader loader, List<Candidate> candidates) {
        Optional<Candidate> best = candidates.stream()
                .filter(candidate -> compareVersions(candidate.minimumVersion(), serverVersion) <= 0)
                .max(Comparator.comparing(Candidate::minimumVersion, NmsSelector::compareVersions));
        if (best.isEmpty()) {
            return new Selection.Degraded("没有适用于 " + serverVersion + " 的 NMS 实现");
        }
        Candidate candidate = best.get();
        try {
            Class<?> type = Class.forName(candidate.className(), true, loader);
            NmsAccess access = (NmsAccess) type.getDeclaredConstructor().newInstance();
            access.selfTest();
            return new Selection.Selected(access, candidate);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return new Selection.Degraded("NMS 实现 " + candidate.className() + " 在 " + serverVersion
                    + " 上自检失败: " + e);
        }
    }

    /// 比较点分版本号，例如 `26.1` < `26.1.2` < `26.2`。缺少的部分视为 0，每段只取开头的数字
    /// （`26.2-pre1` 视为 `26.2`）。
    public static int compareVersions(String a, String b) {
        String[] left = a.split("\\.");
        String[] right = b.split("\\.");
        for (int i = 0; i < Math.max(left.length, right.length); i++) {
            int x = i < left.length ? leadingNumber(left[i]) : 0;
            int y = i < right.length ? leadingNumber(right[i]) : 0;
            if (x != y) {
                return Integer.compare(x, y);
            }
        }
        return 0;
    }

    private static int leadingNumber(String part) {
        int end = 0;
        while (end < part.length() && Character.isDigit(part.charAt(end))) {
            end++;
        }
        return end == 0 ? 0 : Integer.parseInt(part.substring(0, end));
    }
}
