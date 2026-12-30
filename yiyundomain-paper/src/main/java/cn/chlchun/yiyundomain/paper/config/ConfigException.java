/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import java.io.Serial;

/// 配置有误。消息包含文件、行号、选项和原因，直接显示给服主。
public final class ConfigException extends Exception {

    @Serial
    private static final long serialVersionUID = 1L;

    private final String file;
    private final int line;
    private final String path;
    private final String reason;

    public ConfigException(String file, String path, String reason) {
        this(file, 0, path, reason);
    }

    /// @param line 第几行，从 1 开始；不知道时为 0
    ConfigException(String file, int line, String path, String reason) {
        super(where(file, line) + (path.isEmpty() ? "" : " → " + path) + "：" + reason);
        this.file = file;
        this.line = line;
        this.path = path;
        this.reason = reason;
    }

    static String where(String file, int line) {
        return line == 0 ? file : file + " 第 " + line + " 行";
    }

    public ConfigException under(String prefix) {
        return new ConfigException(file, path.isEmpty() ? prefix : prefix + "." + path, reason);
    }

    public String file() {
        return file;
    }

    String path() {
        return path;
    }

    /// 还没有行号时补上。
    ConfigException at(ConfigText text) {
        int found = line == 0 && !path.isEmpty() ? text.line(path) : 0;
        return found == 0 ? this : new ConfigException(file, found, path, reason);
    }
}
