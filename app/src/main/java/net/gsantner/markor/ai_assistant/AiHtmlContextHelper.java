package net.gsantner.markor.ai_assistant;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.WebView;

import org.json.JSONTokener;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AiHtmlContextHelper {
    private static final int LIVE_DOM_TIMEOUT_MS = 500;
    private static final Pattern SCRIPT = Pattern.compile(
            "(?is)<script\\b[^>]*>(.*?)</script\\s*>");
    private static final Pattern STYLE = Pattern.compile(
            "(?is)<style\\b[^>]*>.*?</style\\s*>");
    private static final Pattern SVG = Pattern.compile(
            "(?is)<svg\\b[^>]*>.*?</svg\\s*>");
    private static final Pattern COMMENT = Pattern.compile("(?s)<!--.*?-->");
    private static final Pattern HTML_HEADING = Pattern.compile(
            "(?is)<h([1-4])\\b[^>]*>(.*?)</h\\1\\s*>");
    private static final Pattern FALLBACK_SECTION = Pattern.compile(
            "(?is)<(section\\b[^>]*|div\\b(?=[^>]*\\bdata-section\\b)[^>]*)>");
    private static final Pattern HTML_TAG = Pattern.compile("(?is)<[^>]+>");
    private static final Pattern NUMERIC_ENTITY = Pattern.compile(
            "&#(x[0-9a-f]+|[0-9]+);", Pattern.CASE_INSENSITIVE);
    private static final Pattern JS_STRING = Pattern.compile(
            "\"((?:\\\\.|[^\"\\\\]){3,})\"|'((?:\\\\.|[^'\\\\]){3,})'|"
                    + "`((?:\\\\.|[^`\\\\]){3,})`", Pattern.DOTALL);
    private static final Pattern SCRIPT_BLOCK = Pattern.compile(
            "(?is)<script\\b[^>]*>.*?</script\\s*>");
    private static final Pattern HEAD_BLOCK = Pattern.compile(
            "(?is)<head\\b[^>]*>.*?</head\\s*>");
    private static final Pattern BODY_BLOCK = Pattern.compile(
            "(?is)<body\\b[^>]*>.*?</body\\s*>");
    private static final Pattern STYLE_BLOCK = Pattern.compile(
            "(?is)<style\\b[^>]*>.*?</style\\s*>");
    private static final Pattern LINK_STYLESHEET = Pattern.compile(
            "(?is)<link\\b(?=[^>]*\\brel\\s*=\\s*(['\"]?)stylesheet\\1)[^>]*>");
    private static final Pattern MARKDOWN_HEADING = Pattern.compile("^(#{1,6})\\s+(.+)$");
    private static final Pattern MARKDOWN_BULLET = Pattern.compile("^[-*+]\\s+(.+)$");

    private AiHtmlContextHelper() {
    }

    public interface Callback<T> {
        void onResult(T result);
    }

    public static boolean isHtmlFile(final File file) {
        if (file == null) {
            return false;
        }
        final String name = file.getName().toLowerCase(Locale.ROOT);
        return name.endsWith(".html") || name.endsWith(".htm");
    }

    public static boolean isHtmlCreationRequest(final String instruction) {
        return instruction != null && instruction.toLowerCase(Locale.ROOT).matches(
                "(?s).*(\\b(create|build|generate|write)\\b.{0,60}"
                        + "(\\bhtml\\b|\\bweb\\s*page\\b|\\bweb\\s*app\\b)"
                        + "|\\b(create|build|generate|write)\\b.{0,40}"
                        + "\\binteractive\\s+(page|app|drill|quiz)\\b).*");
    }

    public static boolean isHtmlEditRequest(final String instruction) {
        return instruction != null && instruction.toLowerCase(Locale.ROOT).matches(
                "(?s).*(\\b(edit|fix|debug|change|update|add|remove|delete|create|replace|modify|enhance|improve|polish|redesign|restyle|implement|make)\\b"
                        + "|\\b(css|javascript|\\bjs\\b|background|button|layout|style|bug|console)\\b).*");
    }

    public static void validateHtmlPatch(final String originalHtml, final String updatedHtml)
            throws java.io.IOException {
        if (updatedHtml == null || updatedHtml.trim().isEmpty()) {
            throw new java.io.IOException("The proposed HTML is empty; no changes were applied.");
        }
        final String original = originalHtml == null ? "" : originalHtml.toLowerCase(Locale.ROOT);
        final String updated = updatedHtml.toLowerCase(Locale.ROOT);
        for (String tag : new String[]{"html", "body", "head"}) {
            if (hasClosingTag(original, tag) && !hasClosingTag(updated, tag)) {
                throw new java.io.IOException("The proposed HTML is missing </" + tag
                        + ">; no changes were applied.");
            }
        }
    }

    public static String extractReadableStudyText(final String rawHtml) {
        if (rawHtml == null || rawHtml.isEmpty()) {
            return "";
        }
        String visible = COMMENT.matcher(rawHtml).replaceAll(" ");
        visible = STYLE.matcher(visible).replaceAll(" ");
        visible = SCRIPT.matcher(visible).replaceAll(" ");
        visible = SVG.matcher(visible).replaceAll(" ");
        final String readable = normalizeReadableText(toStructuredText(visible));
        if (readable.length() >= 300) {
            return readable;
        }
        final String rescued = extractScriptStrings(rawHtml);
        return rescued.isEmpty() ? readable
                : normalizeReadableText(readable + "\n\nInteractive app data:\n" + rescued);
    }

    public static void extractLiveDomText(final WebView webView, final String rawHtml,
            final Callback<String> callback) {
        if (callback == null) {
            return;
        }
        final String fallback = extractReadableStudyText(rawHtml);
        if (webView == null || !webView.isShown() || webView.getVisibility() != View.VISIBLE
                || webView.getWindowVisibility() != View.VISIBLE) {
            callback.onResult(fallback);
            return;
        }

        final Handler handler = new Handler(Looper.getMainLooper());
        final boolean[] completed = {false};
        final Runnable timeout = () -> {
            if (!completed[0]) {
                completed[0] = true;
                callback.onResult(fallback);
            }
        };
        handler.postDelayed(timeout, LIVE_DOM_TIMEOUT_MS);
        final String script = "(function(){"
                + "var body=document.body;if(!body)return '';"
                + "var root=body.cloneNode(true);"
                + "var originals=Array.prototype.slice.call(body.querySelectorAll('*'));"
                + "var clones=Array.prototype.slice.call(root.querySelectorAll('*'));"
                + "for(var h=0;h<originals.length;h++){var s=window.getComputedStyle(originals[h]);"
                + "if(s&&(s.display==='none'||s.visibility==='hidden'))clones[h].remove();}"
                + "root.querySelectorAll('style,script,noscript,svg,[hidden],[aria-hidden=\"true\"]')"
                + ".forEach(function(e){e.remove();});"
                + "var out=[];function text(e){return (e.innerText||e.textContent||'').trim();}"
                + "function walk(n){if(n.nodeType===3){var t=n.nodeValue.trim();if(t)out.push(t);return;}"
                + "if(n.nodeType!==1)return;var t=n.tagName.toLowerCase(),v=text(n);"
                + "if(/^h[1-4]$/.test(t)){out.push('\\n'+Array(parseInt(t.charAt(1))+1).join('#')+' '+v);return;}"
                + "if(t==='p'){if(v)out.push('\\n'+v+'\\n');return;}"
                + "if(t==='li'){if(v)out.push('\\n- '+v);return;}"
                + "if(t==='tr'){var c=Array.prototype.map.call(n.querySelectorAll('th,td'),text);"
                + "if(c.length)out.push('\\n| '+c.join(' | ')+' |');return;}"
                + "for(var i=0;i<n.childNodes.length;i++)walk(n.childNodes[i]);}"
                + "walk(root);return out.join('\\n');})()";
        try {
            webView.evaluateJavascript(script, value -> {
                if (completed[0]) {
                    return;
                }
                String text = "";
                try {
                    final Object decoded = new JSONTokener(value == null ? "null" : value).nextValue();
                    if (decoded instanceof String) {
                        text = (String) decoded;
                    }
                } catch (org.json.JSONException ignored) {
                    text = "";
                }
                text = normalizeReadableText(text);
                completed[0] = true;
                handler.removeCallbacks(timeout);
                callback.onResult(text.isEmpty() ? fallback : text);
            });
        } catch (RuntimeException exception) {
            if (!completed[0]) {
                completed[0] = true;
                handler.removeCallbacks(timeout);
                callback.onResult(fallback);
            }
        }
    }

    public static List<MarkdownSectionParser.Section> parseHtmlSections(final String rawHtml) {
        if (rawHtml == null || rawHtml.isEmpty()) {
            return Collections.emptyList();
        }
        final List<SectionCandidate> candidates = new ArrayList<>();
        final Matcher headings = HTML_HEADING.matcher(rawHtml);
        while (headings.find()) {
            final int level = Integer.parseInt(headings.group(1));
            final String title = normalizeReadableText(extractReadableStudyText(headings.group(2)));
            if (!title.isEmpty()) {
                candidates.add(new SectionCandidate(headings.start(), headings.end(),
                        level, title, rawHtml.substring(headings.start(), headings.end()), true));
            }
        }
        if (candidates.isEmpty()) {
            final Matcher sections = FALLBACK_SECTION.matcher(rawHtml);
            while (sections.find()) {
                final String openingTag = sections.group(1);
                final String tagName = openingTag.toLowerCase(Locale.ROOT).startsWith("section")
                        ? "section" : "div";
                final int end = matchingElementEnd(rawHtml, tagName, sections.end());
                if (end < 0) {
                    continue;
                }
                String title = firstAttribute(openingTag, "data-section");
                if (title.isEmpty()) {
                    title = firstAttribute(openingTag, "aria-label");
                }
                if (title.isEmpty()) {
                    title = firstAttribute(openingTag, "title");
                }
                final String sectionHtml = rawHtml.substring(sections.start(), end);
                if (title.isEmpty()) {
                    final Matcher firstHeading = HTML_HEADING.matcher(sectionHtml);
                    if (firstHeading.find()) {
                        title = extractReadableStudyText(firstHeading.group(2));
                    }
                }
                if (title.isEmpty()) {
                    title = firstTextLine(extractReadableStudyText(sectionHtml));
                }
                title = shortenTitle(title);
                if (!title.isEmpty()) {
                    candidates.add(new SectionCandidate(sections.start(), end,
                            1, title, openingTag, false));
                }
            }
        }
        if (candidates.isEmpty()) {
            return Collections.emptyList();
        }

        final int count = candidates.size();
        final int[] parents = new int[count];
        final boolean[] hasChildren = new boolean[count];
        final int[] stack = {-1, -1, -1, -1};
        for (int index = 0; index < count; index++) {
            final SectionCandidate candidate = candidates.get(index);
            int parent = -1;
            if (candidate.isHeading) {
                for (int level = candidate.level - 1; level > 0; level--) {
                    if (stack[level - 1] >= 0) {
                        parent = stack[level - 1];
                        break;
                    }
                }
                stack[candidate.level - 1] = index;
                for (int level = candidate.level; level < stack.length; level++) {
                    stack[level] = -1;
                }
            } else {
                for (int level = index - 1; level >= 0; level--) {
                    final SectionCandidate possibleParent = candidates.get(level);
                    if (possibleParent.start < candidate.start && possibleParent.end >= candidate.end) {
                        parent = level;
                        break;
                    }
                }
                candidate.level = parent < 0 ? 1
                        : Math.min(4, candidates.get(parent).level + 1);
            }
            parents[index] = parent;
            if (parent >= 0) {
                hasChildren[parent] = true;
            }
        }

        final List<MarkdownSectionParser.Section> result = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            final SectionCandidate candidate = candidates.get(index);
            int end = candidate.end;
            if (candidate.isHeading) {
                for (int nextIndex = index + 1; nextIndex < count; nextIndex++) {
                    final SectionCandidate next = candidates.get(nextIndex);
                    if (next.level <= candidate.level) {
                        end = next.start;
                        break;
                    }
                }
            }
            final String content = normalizeReadableText(
                    extractReadableStudyText(rawHtml.substring(candidate.start, end)));
            final String sectionContent = content.isEmpty()
                    ? repeat('#', candidate.level) + " " + candidate.title : content;
            result.add(MarkdownSectionParser.createExternalSection(index, candidate.title,
                    candidate.level, candidate.rawHeading, candidate.start, end,
                    sectionContent, sectionContent, parents[index], hasChildren[index]));
        }
        return Collections.unmodifiableList(result);
    }

    public static List<LogicalBlock> splitHtmlLogicalBlocks(final String rawHtml) {
        if (rawHtml == null || rawHtml.isEmpty()) {
            return Collections.emptyList();
        }
        final List<LogicalBlock> blocks = new ArrayList<>();
        final SourceRange head = firstRange(rawHtml, HEAD_BLOCK);
        final SourceRange body = firstRange(rawHtml, BODY_BLOCK);
        final List<SourceRange> scripts = matchedRanges(rawHtml, SCRIPT_BLOCK);
        final List<SourceRange> styles = matchedRanges(rawHtml, STYLE_BLOCK);
        if (head != null) {
            addSegments(blocks, rawHtml, head.start, head.end, scripts, "HEAD_CSS");
        }
        final List<SourceRange> bodyExclusions = new ArrayList<>(scripts);
        bodyExclusions.addAll(styles);
        if (body != null) {
            addSegments(blocks, rawHtml, body.start, body.end, bodyExclusions, "BODY_HTML");
        } else {
            final List<SourceRange> exclusions = new ArrayList<>(bodyExclusions);
            if (head != null) {
                exclusions.add(head);
            }
            addSegments(blocks, rawHtml, 0, rawHtml.length(), exclusions, "BODY_HTML");
        }
        for (SourceRange style : styles) {
            if (head == null || style.start < head.start || style.end > head.end) {
                addRange(blocks, rawHtml, style, "HEAD_CSS");
            }
        }
        final Matcher links = LINK_STYLESHEET.matcher(rawHtml);
        while (links.find()) {
            if (head == null || links.start() < head.start || links.end() > head.end) {
                addRange(blocks, rawHtml, new SourceRange(links.start(), links.end()), "HEAD_CSS");
            }
        }
        for (SourceRange script : scripts) {
            addRange(blocks, rawHtml, script, "SCRIPTS_JS");
        }
        Collections.sort(blocks, (left, right) -> Integer.compare(left.startOffset, right.startOffset));
        return Collections.unmodifiableList(blocks);
    }

    public static String selectHtmlLogicalContext(final String rawHtml, final String instruction,
            final int fullContextThreshold, final int selectedContextLimit) {
        if (rawHtml == null || rawHtml.length() <= fullContextThreshold) {
            return rawHtml == null ? "" : rawHtml;
        }
        final List<LogicalBlock> blocks = splitHtmlLogicalBlocks(rawHtml);
        final String request = instruction == null ? "" : instruction.toLowerCase(Locale.ROOT);
        final boolean visual = request.matches("(?s).*(css|style|color|background|layout|font|responsive|padding|margin).*");
        final boolean interactive = request.matches(
                "(?s).*(javascript|\\bjs\\b|script|bug|error|console|click|button|function|event|interactive|logic|reset).*");
        final boolean structure = request.matches(
                "(?s).*(html|markup|content|text|section|heading|element|button|input|form|add|remove|create).*");
        final Set<String> selectedTypes = new LinkedHashSet<>();
        if (visual) {
            selectedTypes.add("HEAD_CSS");
            selectedTypes.add("BODY_HTML");
        }
        if (interactive) {
            selectedTypes.add("SCRIPTS_JS");
        }
        if (structure || !visual && !interactive) {
            selectedTypes.add("BODY_HTML");
        }
        if (interactive && structure) {
            selectedTypes.add("BODY_HTML");
        }
        final List<LogicalBlock> selected = new ArrayList<>();
        for (LogicalBlock block : blocks) {
            if (selectedTypes.contains(block.type)) {
                selected.add(block);
            }
        }
        if (selected.isEmpty()) {
            selected.addAll(blocks);
        }
        final StringBuilder result = new StringBuilder(
                "Relevant HTML logical blocks. Source line ranges are exact; patch anchors must be verbatim:\n");
        for (LogicalBlock block : selected) {
            if (result.length() >= selectedContextLimit) {
                break;
            }
            result.append("\n[").append(block.type).append(" lines ")
                    .append(block.startLine).append('-').append(block.endLine).append("]\n");
            final int remaining = selectedContextLimit - result.length();
            if (remaining <= 0) {
                break;
            }
            result.append(safePrefix(block.content, remaining));
        }
        return result.toString();
    }

    public static String formatMarkdownBlockForHtmlInsert(final String markdownText,
            final String title) {
        final StringBuilder html = new StringBuilder();
        if (title != null && !title.trim().isEmpty()) {
            html.append("<h3>").append(escapeHtml(shortenTitle(title))).append("</h3>\n");
        }
        final String[] lines = (markdownText == null ? "" : markdownText)
                .replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        final StringBuilder paragraph = new StringBuilder();
        boolean inList = false;
        for (String line : lines) {
            final String trimmed = line.trim();
            final Matcher heading = MARKDOWN_HEADING.matcher(trimmed);
            final Matcher bullet = MARKDOWN_BULLET.matcher(trimmed);
            if (trimmed.isEmpty() || heading.matches() || bullet.matches()) {
                if (paragraph.length() > 0) {
                    html.append("<p>").append(formatInlineMarkdown(paragraph.toString()))
                            .append("</p>\n");
                    paragraph.setLength(0);
                }
                if (!bullet.matches() && inList) {
                    html.append("</ul>\n");
                    inList = false;
                }
                if (trimmed.isEmpty()) {
                    continue;
                }
                if (heading.matches()) {
                    final int level = heading.group(1).length();
                    html.append("<h").append(level).append('>')
                            .append(formatInlineMarkdown(heading.group(2)))
                            .append("</h").append(level).append(">\n");
                } else {
                    if (!inList) {
                        html.append("<ul>\n");
                        inList = true;
                    }
                    html.append("<li>").append(formatInlineMarkdown(bullet.group(1)))
                            .append("</li>\n");
                }
            } else {
                if (paragraph.length() > 0) {
                    paragraph.append('\n');
                }
                paragraph.append(trimmed);
            }
        }
        if (paragraph.length() > 0) {
            html.append("<p>").append(formatInlineMarkdown(paragraph.toString()))
                    .append("</p>\n");
        }
        if (inList) {
            html.append("</ul>\n");
        }
        return "<section class=\"ai-inserted-note\" "
                + "style=\"border-left:4px solid #b32636;padding:0.75em 1em;margin:1em 0;\">\n"
                + html + "</section>";
    }

    public static String insertMarkdownBlockIntoHtml(final String rawHtml,
            final String markdownText, final String title) {
        final String source = rawHtml == null ? "" : rawHtml;
        final String block = formatMarkdownBlockForHtmlInsert(markdownText, title);
        final Matcher bodyClose = Pattern.compile("(?i)</body\\s*>").matcher(source);
        int insertionPoint = -1;
        while (bodyClose.find()) {
            insertionPoint = bodyClose.start();
        }
        if (insertionPoint >= 0) {
            return source.substring(0, insertionPoint) + block + "\n"
                    + source.substring(insertionPoint);
        }
        final Matcher htmlClose = Pattern.compile("(?i)</html\\s*>").matcher(source);
        insertionPoint = -1;
        while (htmlClose.find()) {
            insertionPoint = htmlClose.start();
        }
        if (insertionPoint >= 0) {
            return source.substring(0, insertionPoint) + block + "\n"
                    + source.substring(insertionPoint);
        }
        return source + (source.endsWith("\n") || source.isEmpty() ? "" : "\n") + block;
    }

    private static String toStructuredText(final String html) {
        String text = html;
        text = replaceWithNewline(text, "(?i)<br\\b[^>]*>");
        text = replaceWithNewline(text, "(?i)</?p\\b[^>]*>");
        text = replaceWithNewline(text, "(?i)</?div\\b[^>]*>");
        text = replaceWithNewline(text, "(?i)</?section\\b[^>]*>");
        text = replaceWithNewline(text, "(?i)</?article\\b[^>]*>");
        text = replaceWithNewline(text, "(?i)<hr\\b[^>]*>");
        final Matcher heading = Pattern.compile("(?is)<h([1-4])\\b[^>]*>").matcher(text);
        final StringBuffer headingText = new StringBuffer();
        while (heading.find()) {
            heading.appendReplacement(headingText, "\n" + repeat('#',
                    Integer.parseInt(heading.group(1))) + " ");
        }
        heading.appendTail(headingText);
        text = headingText.toString().replaceAll("(?i)</h[1-4]\\s*>", "\n");
        text = text.replaceAll("(?i)<li\\b[^>]*>", "\n- ")
                .replaceAll("(?i)</li\\s*>", "\n")
                .replaceAll("(?i)<tr\\b[^>]*>", "\n| ")
                .replaceAll("(?i)</tr\\s*>", "\n")
                .replaceAll("(?i)<t[dh]\\b[^>]*>", " ")
                .replaceAll("(?i)</t[dh]\\s*>", " | ");
        text = HTML_TAG.matcher(text).replaceAll(" ");
        return decodeHtmlEntities(text);
    }

    private static String extractScriptStrings(final String rawHtml) {
        final Matcher scripts = SCRIPT.matcher(rawHtml);
        final Set<String> values = new LinkedHashSet<>();
        while (scripts.find()) {
            final Matcher strings = JS_STRING.matcher(scripts.group(1));
            while (strings.find()) {
                final String value = strings.group(1) != null ? strings.group(1)
                        : strings.group(2) != null ? strings.group(2) : strings.group(3);
                final String decoded = normalizeReadableText(decodeHtmlEntities(decodeJsString(value)));
                if (decoded.length() >= 3 && decoded.matches("(?s).*\\p{L}.*")) {
                    values.add(decoded);
                }
            }
        }
        final StringBuilder result = new StringBuilder();
        for (String value : values) {
            if (result.length() > 20_000) {
                break;
            }
            if (result.length() > 0) {
                result.append('\n');
            }
            result.append("- ").append(value);
        }
        return result.toString();
    }

    private static String decodeJsString(final String value) {
        final StringBuilder result = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (character != '\\' || index + 1 >= value.length()) {
                result.append(character);
                continue;
            }
            final char escaped = value.charAt(++index);
            switch (escaped) {
                case 'n':
                    result.append('\n');
                    break;
                case 'r':
                    result.append('\r');
                    break;
                case 't':
                    result.append('\t');
                    break;
                case 'b':
                    result.append('\b');
                    break;
                case 'f':
                    result.append('\f');
                    break;
                case 'u':
                    if (index + 4 < value.length()) {
                        try {
                            result.append((char) Integer.parseInt(value.substring(index + 1, index + 5), 16));
                            index += 4;
                        } catch (NumberFormatException exception) {
                            result.append('u');
                        }
                    } else {
                        result.append('u');
                    }
                    break;
                default:
                    result.append(escaped);
                    break;
            }
        }
        return result.toString();
    }

    private static String decodeHtmlEntities(final String text) {
        String result = text.replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&apos;", "'")
                .replace("&nbsp;", " ");
        final Matcher numeric = NUMERIC_ENTITY.matcher(result);
        final StringBuffer decoded = new StringBuffer();
        while (numeric.find()) {
            final String code = numeric.group(1);
            try {
                final int value = code.charAt(0) == 'x' || code.charAt(0) == 'X'
                        ? Integer.parseInt(code.substring(1), 16)
                        : Integer.parseInt(code);
                numeric.appendReplacement(decoded, Matcher.quoteReplacement(
                        Character.isValidCodePoint(value) ? new String(Character.toChars(value))
                                : numeric.group()));
            } catch (IllegalArgumentException exception) {
                numeric.appendReplacement(decoded, Matcher.quoteReplacement(numeric.group()));
            }
        }
        numeric.appendTail(decoded);
        return decoded.toString();
    }

    private static String normalizeReadableText(final String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        final StringBuilder result = new StringBuilder();
        int blankLines = 0;
        for (String rawLine : text.replace('\u00a0', ' ').split("\\n")) {
            final String line = rawLine.replaceAll("[\\t\\x0B\\f ]+", " ").trim();
            if (line.isEmpty()) {
                if (result.length() > 0 && ++blankLines == 1) {
                    result.append("\n\n");
                }
            } else {
                if (result.length() > 0 && result.charAt(result.length() - 1) != '\n') {
                    result.append('\n');
                }
                result.append(line);
                blankLines = 0;
            }
        }
        return result.toString().trim();
    }

    private static String replaceWithNewline(final String source, final String regex) {
        return source.replaceAll(regex, "\n");
    }

    private static boolean hasClosingTag(final String source, final String tag) {
        return Pattern.compile("</\\s*" + tag + "\\s*>", Pattern.CASE_INSENSITIVE)
                .matcher(source).find();
    }

    private static String formatInlineMarkdown(final String markdown) {
        String text = escapeHtml(markdown);
        text = text.replaceAll("\\*\\*(.+?)\\*\\*", "<strong>$1</strong>")
                .replaceAll("(?<!\\*)\\*(?!\\*)(.+?)(?<!\\*)\\*(?!\\*)", "<em>$1</em>")
                .replaceAll("`([^`]+)`", "<code>$1</code>")
                .replace("\n", "<br>\n");
        return text;
    }

    private static String escapeHtml(final String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static SourceRange firstRange(final String source, final Pattern pattern) {
        final Matcher matcher = pattern.matcher(source);
        return matcher.find() ? new SourceRange(matcher.start(), matcher.end()) : null;
    }

    private static List<SourceRange> matchedRanges(final String source, final Pattern pattern) {
        final List<SourceRange> ranges = new ArrayList<>();
        final Matcher matcher = pattern.matcher(source);
        while (matcher.find()) {
            ranges.add(new SourceRange(matcher.start(), matcher.end()));
        }
        return ranges;
    }

    private static void addSegments(final List<LogicalBlock> blocks, final String source,
            final int start, final int end, final List<SourceRange> exclusions, final String type) {
        final List<SourceRange> sorted = new ArrayList<>();
        for (SourceRange range : exclusions) {
            if (range.start < end && range.end > start) {
                sorted.add(range);
            }
        }
        Collections.sort(sorted, (left, right) -> Integer.compare(left.start, right.start));
        int cursor = start;
        for (SourceRange range : sorted) {
            final int excludedStart = Math.max(cursor, range.start);
            if (excludedStart > cursor) {
                addRange(blocks, source, new SourceRange(cursor, excludedStart), type);
            }
            cursor = Math.max(cursor, range.end);
        }
        if (cursor < end) {
            addRange(blocks, source, new SourceRange(cursor, end), type);
        }
    }

    private static void addRange(final List<LogicalBlock> blocks, final String source,
            final SourceRange range, final String type) {
        if (range.start >= range.end || source.substring(range.start, range.end).trim().isEmpty()) {
            return;
        }
        blocks.add(new LogicalBlock(type, range.start, range.end,
                lineNumberAt(source, range.start), lineNumberAt(source, range.end),
                source.substring(range.start, range.end)));
    }

    private static final class SourceRange {
        private final int start;
        private final int end;

        private SourceRange(final int start, final int end) {
            this.start = start;
            this.end = end;
        }
    }

    private static int lineNumberAt(final String source, final int offset) {
        int line = 1;
        for (int index = 0; index < Math.min(offset, source.length()); index++) {
            if (source.charAt(index) == '\n') {
                line++;
            }
        }
        return line;
    }

    private static String safePrefix(final String text, final int maxChars) {
        int end = Math.min(text.length(), maxChars);
        if (end < text.length() && end > 0) {
            final int newline = text.lastIndexOf('\n', end - 1);
            if (newline >= end - 4096) {
                end = newline + 1;
            }
        }
        return text.substring(0, end);
    }

    private static String firstAttribute(final String openingTag, final String name) {
        final Matcher matcher = Pattern.compile("(?is)\\b" + Pattern.quote(name)
                + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))").matcher(openingTag);
        return matcher.find() ? decodeHtmlEntities(matcher.group(1) != null ? matcher.group(1)
                : matcher.group(2) != null ? matcher.group(2) : matcher.group(3)).trim() : "";
    }

    private static int matchingElementEnd(final String source, final String tagName,
            final int openingEnd) {
        final Matcher tags = Pattern.compile("(?is)</?" + tagName + "\\b[^>]*>")
                .matcher(source);
        tags.region(openingEnd, source.length());
        int depth = 1;
        while (tags.find()) {
            final String tag = tags.group();
            if (tag.startsWith("</")) {
                if (--depth == 0) {
                    return tags.end();
                }
            } else if (!tag.endsWith("/>")) {
                depth++;
            }
        }
        return -1;
    }

    private static String firstTextLine(final String text) {
        for (String line : text.split("\\n")) {
            final String value = line.replaceFirst("^#{1,6}\\s*", "").trim();
            if (!value.isEmpty()) {
                return value;
            }
        }
        return "";
    }

    private static String shortenTitle(final String title) {
        final String value = normalizeReadableText(title);
        if (value.length() <= 80) {
            return value;
        }
        return value.substring(0, 77).trim() + "...";
    }

    private static String repeat(final char value, final int count) {
        final StringBuilder result = new StringBuilder(count);
        for (int index = 0; index < count; index++) {
            result.append(value);
        }
        return result.toString();
    }

    private static final class SectionCandidate {
        private final int start;
        private final int end;
        private int level;
        private final String title;
        private final String rawHeading;
        private final boolean isHeading;

        private SectionCandidate(final int start, final int end, final int level,
                final String title, final String rawHeading, final boolean isHeading) {
            this.start = start;
            this.end = end;
            this.level = level;
            this.title = title;
            this.rawHeading = rawHeading;
            this.isHeading = isHeading;
        }
    }

    public static final class LogicalBlock {
        private final String type;
        private final int startOffset;
        private final int endOffset;
        private final int startLine;
        private final int endLine;
        private final String content;

        private LogicalBlock(final String type, final int startOffset, final int endOffset,
                final int startLine, final int endLine, final String content) {
            this.type = type;
            this.startOffset = startOffset;
            this.endOffset = endOffset;
            this.startLine = startLine;
            this.endLine = endLine;
            this.content = content;
        }

        public String getType() {
            return type;
        }

        public int getStartOffset() {
            return startOffset;
        }

        public int getEndOffset() {
            return endOffset;
        }

        public int getStartLine() {
            return startLine;
        }

        public int getEndLine() {
            return endLine;
        }

        public String getContent() {
            return content;
        }
    }
}
