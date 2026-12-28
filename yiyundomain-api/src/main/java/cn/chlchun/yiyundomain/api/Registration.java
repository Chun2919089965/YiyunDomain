/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api;

/// 一次注册。插件停用时要取消，否则重载后会留下旧的回调。
public interface Registration extends AutoCloseable {

    @Override
    void close();
}
