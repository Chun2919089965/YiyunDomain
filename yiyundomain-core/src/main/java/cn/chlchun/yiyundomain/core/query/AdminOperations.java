/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.query;

import java.util.List;

/// `/yd admin domain <领地>` 和 `/ydnet admin <领地>` 支持的操作。
public final class AdminOperations {

    public static final List<String> NAMES = List.of("info", "members", "rules", "history", "delivery", "rewind", "rename", "transfer", "resize",
            "add", "remove", "rule", "freeze", "unfreeze", "archive", "restore", "delete", "keep-inactive", "upkeep-exempt");

    private AdminOperations() {
    }

    /// 操作后面第一个参数的候选；玩家名由调用方补全。
    public static List<String> arguments(String operation) {
        return switch (operation) {
            case "delete" -> List.of("confirm");
            case "keep-inactive", "upkeep-exempt" -> List.of("true", "false");
            case "resize" -> List.of("east", "west", "up", "down", "south", "north");
            default -> List.of();
        };
    }

    /// 第一个参数是玩家名。
    public static boolean takesPlayer(String operation) {
        return operation.equals("transfer") || operation.equals("add") || operation.equals("remove");
    }
}
