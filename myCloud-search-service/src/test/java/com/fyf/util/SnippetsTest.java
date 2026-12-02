package com.fyf.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 片段生成单测：命中词包裹、HTML 转义（防 XSS）、未命中和截断。
 */
class SnippetsTest {

    @Test
    void wrapsKeywordWithEm() {
        String snippet = Snippets.of("游标分页用 (create_time, id) 做联合游标", "分页");

        assertThat(snippet).isEqualTo("游标<em>分页</em>用 (create_time, id) 做联合游标");
    }

    @Test
    void escapesHtmlSoScriptIsNotExecuted() {
        String snippet = Snippets.of("<script>alert('x')</script> 分页说明", "分页");

        assertThat(snippet).doesNotContain("<script>");
        assertThat(snippet).contains("&lt;script&gt;");
        assertThat(snippet).contains("<em>分页</em>");
    }

    @Test
    void returnsHeadWhenNoMatch() {
        String snippet = Snippets.of("完全无关的一段文字", "分页");

        assertThat(snippet).isEqualTo("完全无关的一段文字");
    }

    @Test
    void keepsFragmentAroundKeywordForLongText() {
        String text = "a".repeat(200) + "关键词" + "b".repeat(200);

        String snippet = Snippets.of(text, "关键词");

        assertThat(snippet).startsWith("…");
        assertThat(snippet).endsWith("…");
        assertThat(snippet).contains("<em>关键词</em>");
        assertThat(snippet.length()).isLessThan(text.length());
    }

    @Test
    void handlesBlankInput() {
        assertThat(Snippets.of(null, "x")).isEmpty();
        assertThat(Snippets.of("", "x")).isEmpty();
        assertThat(Snippets.of("abc", "")).isEqualTo("abc");
    }
}