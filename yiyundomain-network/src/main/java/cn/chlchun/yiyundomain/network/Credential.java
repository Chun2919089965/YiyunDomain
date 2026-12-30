package cn.chlchun.yiyundomain.network;

import java.util.function.Function;

public final class Credential {
    private Credential() { }

    public static String resolve(String literal, String variable) {
        return resolve(literal, variable, System::getenv);
    }

    static String resolve(String literal, String variable, Function<String, String> environment) {
        if (variable.isEmpty()) { return literal; }
        if (!literal.isEmpty()) { throw new IllegalArgumentException("明文与环境变量不能同时填写，请清空明文字段"); }
        if (!variable.matches("[A-Za-z_][A-Za-z_0-9]{0,127}")) { throw new IllegalArgumentException("环境变量名格式不正确"); }
        String resolved = environment.apply(variable);
        if (resolved == null || resolved.isBlank()) { throw new IllegalArgumentException("环境变量不存在或为空，请检查启动进程的环境"); }
        return resolved;
    }
}
