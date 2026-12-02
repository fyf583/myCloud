package com.fyf.util;

/**
 * 搜索结果片段生成。
 * <p>
 * 为什么不直接用 ES 的 highlight：内存实现没有 ES，两套实现若各自生成片段，
 * 前端要处理两种格式。这里统一在应用层做，ES 只负责匹配和排序。
 * <p>
 * <b>安全</b>：先对原文做 HTML 转义，再把命中词包进 {@code <em>}，
 * 因此笔记里写 {@code <script>} 也只会被当成文字显示。
 */
public final class Snippets {

    /** 命中词前后各保留的字符数 */
    private static final int RADIUS = 40;

    private Snippets() {
    }

    /**
     * 生成带 {@code <em>} 标记的片段；未命中时返回开头一段。
     */
    public static String of(String text, String keyword) {
        if (text == null || text.isBlank()) {
            return "";
        }
        if (keyword == null || keyword.isBlank()) {
            return escape(abbreviate(text, RADIUS * 2));
        }
        String lowerText = text.toLowerCase();
        String lowerKeyword = keyword.toLowerCase();
        int idx = lowerText.indexOf(lowerKeyword);
        if (idx < 0) {
            return escape(abbreviate(text, RADIUS * 2));
        }
        int start = Math.max(0, idx - RADIUS);
        int end = Math.min(text.length(), idx + keyword.length() + RADIUS);
        String fragment = text.substring(start, end);
        String html = wrapKeyword(fragment, keyword);
        return (start > 0 ? "…" : "") + html + (end < text.length() ? "…" : "");
    }

    /** 把片段里所有命中词包成 {@code <em>}，其余部分转义 */
    private static String wrapKeyword(String fragment, String keyword) {
        StringBuilder sb = new StringBuilder();
        String lowerFragment = fragment.toLowerCase();
        String lowerKeyword = keyword.toLowerCase();
        int from = 0;
        int idx;
        while ((idx = lowerFragment.indexOf(lowerKeyword, from)) >= 0) {
            sb.append(escape(fragment.substring(from, idx)));
            sb.append("<em>").append(escape(fragment.substring(idx, idx + keyword.length()))).append("</em>");
            from = idx + keyword.length();
        }
        sb.append(escape(fragment.substring(from)));
        return sb.toString();
    }

    private static String abbreviate(String text, int max) {
        if (text.length() <= max) {
            return text;
        }
        return text.substring(0, max) + "…";
    }

    private static String escape(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length() + 16);
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&#39;");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }
}