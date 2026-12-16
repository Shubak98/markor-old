package net.gsantner.markor.ai_assistant;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DiagramSourceHelper {
    private static final Pattern SVG_BLOCK = Pattern.compile("<svg\\b[\\s\\S]*?</svg\\s*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern TIKZ_BLOCK = Pattern.compile(
            "\\\\begin\\s*\\{tikzpicture\\}[\\s\\S]*?\\\\end\\s*\\{tikzpicture\\}",
            Pattern.CASE_INSENSITIVE);

    private DiagramSourceHelper() {
    }

    public static String extractSvg(final String source) {
        final Matcher matcher = SVG_BLOCK.matcher(normalize(source));
        return matcher.find() ? normalizeSvg(matcher.group()) : null;
    }

    public static String extractTikz(final String source) {
        final Matcher matcher = TIKZ_BLOCK.matcher(normalize(source));
        return matcher.find() ? normalizeTikz(matcher.group()) : null;
    }

    public static String normalize(final String source) {
        if (source == null) {
            return "";
        }
        String value = source
                .replaceAll("(?is)<a\\b[^>]*>(.*?)</a\\s*>", "$1")
                .replaceAll("\\[([^\\]\\s]+)\\]\\((https?://[^)]+)\\)", "$2")
                .replaceAll("(?is)<br\\s*/?>", "\n");
        for (int pass = 0; pass < 2; pass++) {
            value = value.replace("&lt;", "<").replace("&gt;", ">")
                    .replace("&quot;", "\"").replace("&#39;", "'")
                    .replace("&amp;", "&").replace("&nbsp;", " ");
        }
        return value.replace('\u201c', '"').replace('\u201d', '"')
                .replace('\u2018', '\'').replace('\u2019', '\'');
    }

    public static String normalizeSvg(final String source) {
        String svg = normalize(source).replaceAll("(?is)<script\\b[^>]*>[\\s\\S]*?</script\\s*>", "")
                .replaceAll("(?i)\\s+on[a-z0-9_-]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)", "");
        final Matcher opening = Pattern.compile("<svg\\b[^>]*>", Pattern.CASE_INSENSITIVE).matcher(svg);
        if (!opening.find()) {
            return svg;
        }
        String tag = opening.group();
        if (!Pattern.compile("\\bxmlns\\s*=", Pattern.CASE_INSENSITIVE).matcher(tag).find()) {
            tag = tag.substring(0, tag.length() - 1) + " xmlns=\"http://www.w3.org/2000/svg\">";
        } else {
            tag = tag.replaceAll("(?i)(xmlns\\s*=\\s*)[\"'][^\"']*[\"']",
                    "$1\"http://www.w3.org/2000/svg\"");
        }
        if (!Pattern.compile("\\bviewBox\\s*=", Pattern.CASE_INSENSITIVE).matcher(tag).find()) {
            final Matcher width = Pattern.compile("\\bwidth\\s*=\\s*[\"']([0-9]+(?:\\.[0-9]+)?)[\"']",
                    Pattern.CASE_INSENSITIVE).matcher(tag);
            final Matcher height = Pattern.compile("\\bheight\\s*=\\s*[\"']([0-9]+(?:\\.[0-9]+)?)[\"']",
                    Pattern.CASE_INSENSITIVE).matcher(tag);
            if (width.find() && height.find()) {
                tag = tag.substring(0, tag.length() - 1) + " viewBox=\"0 0 "
                        + width.group(1) + " " + height.group(1) + "\">";
            }
        }
        return svg.substring(0, opening.start()) + tag + svg.substring(opening.end());
    }

    public static String normalizeTikz(final String source) {
        return normalize(source).replaceAll("[\u2013\u2014]>", "-->")
                .replace('\u2013', '-').replace('\u2014', '-').trim();
    }
}
