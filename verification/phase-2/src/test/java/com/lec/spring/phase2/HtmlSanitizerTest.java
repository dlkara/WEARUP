package com.lec.spring.phase2;

import com.lec.spring.util.HtmlSanitizer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class HtmlSanitizerTest {
    @ParameterizedTest @ValueSource(strings = {
            "<script>alert(1)</script>", "<img src=x onerror=alert(1)>", "<svg/onload=alert(1)>", "<iframe src='//evil'></iframe>",
            "<a href='javascript:alert(1)'>x</a>", "<a href='java\nscript:alert(1)'>x</a>", "<img src='data:text/html,x'>",
            "<div style='position:fixed;top:0;background:url(//evil)'>x</div>", "<p style='color:expression(alert(1))'>x</p>",
            "</textarea><script>alert(1)</script>", "<form action='//evil'><input name=pw></form>", "<math><mi xlink:href='javascript:1'>x</mi></math>"})
    void activeContentIsRemoved(String html) {
        assertThat(HtmlSanitizer.clean(html).toLowerCase())
                .doesNotContain("script", "onerror", "onload", "<iframe", "<svg", "<form", "<input", "position", "url(", "expression", "data:", "evil");
    }

    @Test void editorFormattingIsKeptAndResultIsStable() {
        String html = "<p style=\"text-align: center; color: rgb(255, 0, 0)\"><b>굵게</b>\n한글 &amp; 줄바꿈</p><font color=\"#ff0000\">색</font>"
                + "<a href=\"https://example.com\" target=\"_blank\">링크</a><ul><li>목록</li></ul>";
        String clean = HtmlSanitizer.clean(html);
        assertThat(clean).contains("text-align: center; color: rgb(255, 0, 0)", "<b>굵게</b>\n한글 &amp; 줄바꿈", "color=\"#ff0000\"",
                "href=\"https://example.com\"", "rel=\"nofollow noopener\"", "<li>목록</li>");
        assertThat(HtmlSanitizer.clean(clean)).isEqualTo(clean);
        assertThat(HtmlSanitizer.clean(null)).isNull();
    }
}
