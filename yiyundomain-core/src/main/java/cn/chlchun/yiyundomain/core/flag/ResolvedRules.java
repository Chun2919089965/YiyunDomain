/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.flag;

/// 一个规则集按 flag 树解析后的结果：每个 flag 是允许、拒绝，还是仍为"继承"。
///
/// 解析规则：flag 本身没有设置时，沿用同一规则集里父 flag 的值。
/// 两个数组都没有置位的 flag 就是"继承"，交给下一层。
///
/// 数组由创建者独占，调用方不要修改。
public final class ResolvedRules {

    private final long[] allow;
    private final long[] deny;

    ResolvedRules(long[] allow, long[] deny) {
        this.allow = allow;
        this.deny = deny;
    }

    public long[] allow() {
        return allow;
    }

    public long[] deny() {
        return deny;
    }

    public boolean isEmpty() {
        for (int i = 0; i < allow.length; i++) {
            if ((allow[i] | deny[i]) != 0) {
                return false;
            }
        }
        return true;
    }
}
