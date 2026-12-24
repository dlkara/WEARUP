package com.lec.spring.util;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Safelist;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * - 게시글 본문에서 에디터의 서식만 남기고 스크립트가 될 수 있는 태그·속성 제거
 * - 여러 번 적용해도 결과가 같음
 */
public final class HtmlSanitizer {
    private static final Safelist ALLOWED = Safelist.relaxed()
            .addTags("font", "hr", "s")
            .addAttributes("font", "color", "face", "size")
            .addAttributes("a", "target")
            .addAttributes(":all", "style")
            .addEnforcedAttribute("a", "rel", "nofollow noopener");

    // - 화면을 덮는 position 등을 막기 위해 글자 서식만 허용
    private static final Set<String> STYLES = Set.of("color", "background-color", "font-family", "font-size",
            "font-style", "font-weight", "line-height", "text-align", "text-decoration", "text-decoration-line");
    private static final String STYLE_VALUE = "[#\\w\\s.,%'\"-]+|rgba?\\([\\d\\s.,%]+\\)";

    private HtmlSanitizer() { }

    public static String clean(String html) {
        if (html == null) return null;
        Document.OutputSettings output = new Document.OutputSettings().prettyPrint(false);
        Document document = Jsoup.parseBodyFragment(Jsoup.clean(html, "", ALLOWED, output));
        document.outputSettings(output);
        for (Element element : document.select("[style]")) {
            String style = Arrays.stream(element.attr("style").split(";"))
                    .map(String::trim).filter(HtmlSanitizer::allowedStyle).collect(Collectors.joining("; "));
            if (style.isEmpty()) element.removeAttr("style");
            else element.attr("style", style);
        }
        return document.body().html();
    }

    private static boolean allowedStyle(String declaration) {
        int colon = declaration.indexOf(':');
        return colon > 0
                && STYLES.contains(declaration.substring(0, colon).trim().toLowerCase(Locale.ROOT))
                && declaration.substring(colon + 1).trim().matches(STYLE_VALUE);
    }
}
