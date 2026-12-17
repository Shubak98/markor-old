package net.gsantner.markor.ai_assistant;

import java.util.Locale;

public final class HtmlStateScriptInjector {
    private HtmlStateScriptInjector() {
    }

    static String injectAtHeadStart(final String html, final String scriptElement) {
        final String source = html == null ? "" : html;
        if (scriptElement == null || scriptElement.isEmpty()) {
            return source;
        }
        final int headStart = findOpeningTag(source, "head");
        if (headStart >= 0) {
            final int headEnd = source.indexOf('>', headStart);
            return source.substring(0, headEnd + 1) + scriptElement
                    + source.substring(headEnd + 1);
        }
        final int htmlStart = findOpeningTag(source, "html");
        if (htmlStart >= 0) {
            final int htmlEnd = source.indexOf('>', htmlStart);
            return source.substring(0, htmlEnd + 1) + "<head>" + scriptElement + "</head>"
                    + source.substring(htmlEnd + 1);
        }
        final int doctypeEnd = findDoctypeEnd(source);
        if (doctypeEnd >= 0) {
            return source.substring(0, doctypeEnd + 1) + "<head>" + scriptElement + "</head>"
                    + source.substring(doctypeEnd + 1);
        }
        return "<head>" + scriptElement + "</head>" + source;
    }

    private static int findDoctypeEnd(final String html) {
        final String lowerHtml = html.toLowerCase(Locale.ROOT);
        final int doctypeStart = lowerHtml.indexOf("<!doctype");
        return doctypeStart < 0 ? -1 : html.indexOf('>', doctypeStart);
    }

    private static int findOpeningTag(final String html, final String tagName) {
        final String lowerHtml = html.toLowerCase(Locale.ROOT);
        int searchFrom = 0;
        while (searchFrom < lowerHtml.length()) {
            final int tagStart = lowerHtml.indexOf('<', searchFrom);
            if (tagStart < 0) {
                return -1;
            }
            if (lowerHtml.startsWith("<!--", tagStart)) {
                final int commentEnd = lowerHtml.indexOf("-->", tagStart + 4);
                if (commentEnd < 0) {
                    return -1;
                }
                searchFrom = commentEnd + 3;
                continue;
            }
            final int nameStart = tagStart + 1;
            final int afterName = nameStart + tagName.length();
            if (!lowerHtml.regionMatches(nameStart, tagName, 0, tagName.length())) {
                searchFrom = nameStart;
                continue;
            }
            if (afterName < lowerHtml.length()) {
                final char next = lowerHtml.charAt(afterName);
                if (next == '>' || Character.isWhitespace(next)) {
                    return tagStart;
                }
            }
            searchFrom = nameStart;
        }
        return -1;
    }
}
