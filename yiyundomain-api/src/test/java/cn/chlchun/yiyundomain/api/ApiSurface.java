package cn.chlchun.yiyundomain.api;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarFile;

public final class ApiSurface {
    private static final String PREFIX = "cn/chlchun/yiyundomain/api/";

    private ApiSurface() { }

    public static void main(String[] files) throws IOException {
        var previous = read(files[0]);
        var candidate = read(files[1]);
        var differences = new TreeSet<String>();
        previous.forEach((key, flags) -> {
            var next = candidate.get(key);
            if (next == null || Modifier.isPublic(flags) && !Modifier.isPublic(next)
                    || Modifier.isStatic(flags) != Modifier.isStatic(next)
                    || Modifier.isInterface(flags) != Modifier.isInterface(next)
                    || !Modifier.isAbstract(flags) && Modifier.isAbstract(next)
                    || !Modifier.isFinal(flags) && Modifier.isFinal(next)) {
                differences.add("缺少或收紧声明：" + key);
            }
        });
        candidate.forEach((key, flags) -> {
            int delimiter = key.indexOf('#');
            if (delimiter > 0 && Modifier.isAbstract(flags) && !previous.containsKey(key)
                    && previous.containsKey(key.substring(0, delimiter))) {
                differences.add("既有类型新增抽象方法：" + key);
            }
        });
        if (!differences.isEmpty()) { throw new IllegalStateException(String.join("\n", differences)); }
        System.out.println("API 声明核对通过：" + previous.size() + " → " + candidate.size());
    }

    private static Map<String, Integer> read(String file) throws IOException {
        var declarations = new TreeMap<String, Integer>();
        var parser = ClassFile.of();
        try (var archive = new JarFile(file)) {
            for (var entry : archive.stream().filter(item -> item.getName().startsWith(PREFIX)
                    && item.getName().endsWith(".class")).toList()) {
                try (var input = archive.getInputStream(entry)) {
                    var type = parser.parse(input.readAllBytes());
                    if (!Modifier.isPublic(type.flags().flagsMask())) { continue; }
                    String owner = type.thisClass().asInternalName();
                    declarations.put(owner, type.flags().flagsMask());
                    type.fields().forEach(field -> record(declarations, owner + "#" + field.fieldName().stringValue()
                            + ":" + field.fieldType().stringValue(), field.flags().flagsMask()));
                    type.methods().forEach(method -> record(declarations, owner + "#" + method.methodName().stringValue()
                            + method.methodType().stringValue(), method.flags().flagsMask()));
                }
            }
        }
        if (!declarations.containsKey(PREFIX + "YiyunDomainApi")) { throw new IOException("未找到公共 API 入口：" + file); }
        return declarations;
    }

    private static void record(Map<String, Integer> declarations, String key, int flags) {
        if (Modifier.isPublic(flags) || Modifier.isProtected(flags)) { declarations.put(key, flags); }
    }
}
