package cn.chlchun.yiyundomain.core.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class BlockYamlTest {
    @Test
    void expandsOnlyCollectionsPreservingOrderQuotesCommentsAndUnicode() {
        String original = """
                # 🎯 自定义 [说明] {原文}
                a: {b: [1, '02', false, null, {}, []], c: {d: "#fff"}}  # 选项
                list:
                  - {type: TEXT, lines: ["a, b", "<hints>", "[] {}"]}
                  - key: [{id: '🎁', extra: [one]}]
                '中文:key': [minecraft:chest, '#minecraft:logs']
                text: |
                  a: [b, c]
                  {secret}
                """;
        String expected = """
                # 🎯 自定义 [说明] {原文}
                a:  # 选项
                  b:
                    - 1
                    - '02'
                    - false
                    - null
                    - {}
                    - []
                  c:
                    d: "#fff"
                list:
                  - type: TEXT
                    lines:
                      - "a, b"
                      - "<hints>"
                      - "[] {}"
                  - key:
                      - id: '🎁'
                        extra:
                          - one
                '中文:key':
                  - minecraft:chest
                  - '#minecraft:logs'
                text: |
                  a: [b, c]
                  {secret}
                """;
        for (String ending : List.of("\n", "\r\n")) {
            String expanded = BlockYaml.expand(original.replace("\n", ending));
            assertEquals(expected.replace("\n", ending), expanded);
            assertEquals(expanded, BlockYaml.expand(expanded));
        }
    }

    @Test
    void supportsRootMapsMultilineFlowAndMissingFinalNewline() {
        assertEquals("a:\n  b: 1\nc:\n  - foo\n  - bar", BlockYaml.expand("{a: {b: 1}, c: [foo,\n  bar]}"));
        assertEquals("items:\n  - one\n  - two\n", BlockYaml.expand("items:\n  [one, two]\n"));
        assertEquals("\uFEFFa:\n  - foo", BlockYaml.expand("\uFEFFa: [foo]"));
    }

    @Test
    void skipsUnsafeOrEmptyCollectionsWithoutLosingComments() {
        for (String original : List.of("# [x]\na: []\nb: {}\nc: '[1, 2]'\n", "bad: [\n", "a: [a]\na: [b]",
                "a: [{key: 1, key: 2}]", "a: &data [foo]\nb: *data", "recursive: &loop [*loop]",
                "a: [foo, # preserve\n  bar]", "a: [one]\n---\nb: [two]", "a: !!seq [one]")) {
            assertEquals(original, BlockYaml.expand(original));
        }
    }
}
