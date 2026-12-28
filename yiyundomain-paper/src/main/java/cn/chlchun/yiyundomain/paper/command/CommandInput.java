/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.command;

import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.core.service.RuleSubject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/// 命令参数的解析，不依赖服务器。
public final class CommandInput {

    /// 一次扩缩命令中的一步：面和向外的格数。
    public record FaceStep(Face face, int outward) {
    }

    /// 还没有查到具体对象的规则目标。`type` 为空表示没有写目标。
    public record SubjectText(@Nullable String type, String name, String rest) {
    }

    private CommandInput() {
    }

    public static List<String> split(String text) {
        return text.isBlank() ? List.of() : List.of(text.trim().split("\\s+"));
    }

    public static @Nullable Face face(String text) {
        return switch (text.toLowerCase(Locale.ROOT)) {
            case "east", "e" -> Face.EAST;
            case "west", "w" -> Face.WEST;
            case "up", "u" -> Face.UP;
            case "down", "d" -> Face.DOWN;
            case "south", "s" -> Face.SOUTH;
            case "north", "n" -> Face.NORTH;
            default -> null;
        };
    }

    /// 解析 `east +5 north -3`。格式不对时返回空列表。
    public static List<FaceStep> steps(String text) {
        List<String> tokens = split(text);
        List<FaceStep> steps = new ArrayList<>();
        if (tokens.size() % 2 != 0) {
            return List.of();
        }
        for (int i = 0; i < tokens.size(); i += 2) {
            Face face = face(tokens.get(i));
            Integer amount = integer(tokens.get(i + 1));
            if (face == null || amount == null || Math.abs((long) amount) > 100_000) {
                return List.of();
            }
            steps.add(new FaceStep(face, amount));
        }
        return steps;
    }

    public static @Nullable Integer integer(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException _) {
            return null;
        }
    }

    /// 解析规则命令末尾的 `[对象] [领地]`：对象写作 `guest`、`env`、`player:<名称>`。
    public static SubjectText subject(String text) {
        List<String> tokens = split(text);
        if (tokens.isEmpty()) {
            return new SubjectText(null, "", "");
        }
        String first = tokens.getFirst();
        String rest = String.join(" ", tokens.subList(1, tokens.size()));
        if (first.equals("guest") || first.equals("env")) {
            return new SubjectText(first, "", rest);
        }
        int colon = first.indexOf(':');
        if (colon > 0 && first.startsWith("player:")) {
            return new SubjectText(first.substring(0, colon), first.substring(colon + 1), rest);
        }
        return new SubjectText(null, "", String.join(" ", tokens));
    }

    /// 没有写目标时，按 flag 的种类决定。
    public static RuleSubject defaultSubject(FlagKind kind) {
        return kind == FlagKind.ENVIRONMENT ? new RuleSubject.Environment() : new RuleSubject.Guest();
    }
}
