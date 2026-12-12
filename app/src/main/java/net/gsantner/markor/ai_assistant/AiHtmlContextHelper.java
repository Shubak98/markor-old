package net.gsantner.markor.ai_assistant;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.WebView;

import org.json.JSONTokener;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
    private static final Pattern SEMANTIC_SECTION = Pattern.compile(
            "(?is)<(section\\b[^>]*|article\\b[^>]*|details\\b[^>]*|"
                    + "div\\b(?=[^>]*(?:\\bdata-section\\b|\\bclass\\s*=\\s*(['\"])[^'\"]*"
                    + "(?:card|section|topic)[^'\"]*\\2))[^>]*)>");
    private static final Pattern SUMMARY = Pattern.compile(
            "(?is)<summary\\b[^>]*>(.*?)</summary\\s*>");
    private static final Pattern QUIZ_CARD = Pattern.compile(
            "(?is)<(div|section|article)\\b(?=[^>]*\\bclass\\s*=\\s*(['\"])[^'\"]*"
                    + "(?:quiz-card|q-card|question-card|question)[^'\"]*\\2)[^>]*>");
    private static final Pattern CARD_OPTION = Pattern.compile(
            "^(?:\\(?([A-Da-d]|[1-9])\\)?[.)]|[-*•])\\s*(.+)$");
    private static final Pattern LABELED_ANSWER = Pattern.compile(
            "(?i)^(?:correct\\s+answer|answer|ans)\\s*[:\\-]\\s*(.+)$");
    private static final Pattern LABELED_EXPLANATION = Pattern.compile(
            "(?i)^(?:explanation|solution|rationale|reason)\\s*[:\\-]\\s*(.+)$");
    private static final Pattern LABELED_TOPIC = Pattern.compile(
            "(?i)^(?:topic|category|section|subject|chapter|part|unit|tag)\\s*[:\\-]\\s*(.+)$");
    private static final Pattern LABELED_QUESTION = Pattern.compile(
            "(?i)^(?:question|q)\\s*\\d*\\s*[:.)\\-]\\s*(.+)$");
    private static final String[] QUESTION_KEYS =
            {"question", "q", "prompt", "stem", "statement", "text", "title"};
    private static final String[] OPTION_KEYS = {"options", "choices", "opts", "answers"};
    private static final String[] ANSWER_KEYS =
            {"answer", "ans", "correct", "correctIndex", "correctAnswer", "key"};
    private static final String[] EXPLANATION_KEYS =
            {"explanation", "exp", "solution", "rationale", "detail", "note", "reason"};
    private static final String[] TOPIC_KEYS =
            {"topic", "category", "section", "subject", "chapter", "part", "unit", "tag"};
    private static final int MAX_QUESTIONS_PER_BATCH = 10;
    private static final int MAX_FALLBACK_CHUNK_CHARS = 1400;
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
        final String readable = extractVisibleStudyText(rawHtml);
        final List<QuizQuestion> questions = extractQuestionsFromHtml(rawHtml);
        if (!questions.isEmpty()) {
            return combineReadableText(readable, formatQuizQuestions(questions));
        }
        if (readable.length() >= 300) {
            return readable;
        }
        final String rescued = extractScriptStrings(rawHtml);
        return rescued.isEmpty() ? readable
                : normalizeReadableText(readable + "\n\nInteractive app data:\n" + rescued);
    }

    public static List<QuizQuestion> extractQuizQuestionsFromScript(final String rawHtml) {
        return Collections.unmodifiableList(extractScriptQuizData(rawHtml).questions);
    }

    public static String extractQuizStudyText(final String rawHtml,
            final QuizProbeResult liveQuiz) {
        final List<QuizQuestion> questions = extractQuestionsFromHtml(rawHtml);
        if (liveQuiz != null) {
            appendUniqueQuestions(questions, liveQuiz.questions);
            if (liveQuiz.currentQuestion != null) {
                final List<QuizQuestion> all = new ArrayList<>();
                all.add(liveQuiz.currentQuestion);
                appendUniqueQuestions(all, questions);
                return "Current Question (On Screen)\n"
                        + liveQuiz.currentQuestion.getStudyText() + "\n\n"
                        + formatQuizQuestions(all.subList(1, all.size()));
            }
        }
        return questions.isEmpty() ? "" : formatQuizQuestions(questions);
    }

    public static String extractHtmlStudyText(final String rawHtml,
            final QuizProbeResult liveQuiz) {
        final String quizText = extractQuizStudyText(rawHtml, liveQuiz);
        return quizText.isEmpty() ? extractReadableStudyText(rawHtml) : quizText;
    }

    public static String getDetectedQuizSchemaHint(final String rawHtml) {
        final QuizExtraction quiz = extractScriptQuizData(rawHtml);
        if (!quiz.questions.isEmpty()) {
            final String variable = quiz.variableName.isEmpty() ? "questions" : quiz.variableName;
            final String keys = quiz.schemaKeys.isEmpty() ? "question fields"
                    : String.join(", ", quiz.schemaKeys);
            return "Detected Quiz Schema: variable `" + variable + "`; sample object keys {"
                    + keys + "}; total questions " + quiz.questions.size()
                    + "; questions array lines " + quiz.startLine + "-" + quiz.endLine
                    + ". Preserve this exact existing object schema when editing quiz data.";
        }
        final List<QuizQuestion> cards = extractDomCardQuestions(rawHtml);
        if (cards.isEmpty()) {
            return "";
        }
        return "Detected Quiz Schema: DOM question cards; sample fields {question, options, "
                + "correct answer, explanation}; total questions " + cards.size()
                + "; question card lines " + cards.get(0).startLine + "-"
                + cards.get(cards.size() - 1).endLine
                + ". Preserve the existing card structure when editing quiz data.";
    }

    public static void probeLiveHtmlQuiz(final WebView webView,
            final Callback<QuizProbeResult> callback) {
        if (callback == null) {
            return;
        }
        if (webView == null || !webView.isShown() || webView.getVisibility() != View.VISIBLE
                || webView.getWindowVisibility() != View.VISIBLE) {
            callback.onResult(QuizProbeResult.empty());
            return;
        }
        final Handler handler = new Handler(Looper.getMainLooper());
        final boolean[] completed = {false};
        final Runnable timeout = () -> {
            if (!completed[0]) {
                completed[0] = true;
                callback.onResult(QuizProbeResult.empty());
            }
        };
        handler.postDelayed(timeout, LIVE_DOM_TIMEOUT_MS);
        final String script = "(function(){"
                + "function visible(e){if(!e)return false;var s=getComputedStyle(e),r=e.getBoundingClientRect();"
                + "return s.display!=='none'&&s.visibility!=='hidden'&&Number(s.opacity)!==0&&"
                + "r.width>0&&r.height>0&&r.bottom>0&&r.top<innerHeight;}"
                + "function text(e){return (e&&(e.innerText||e.textContent)||'').trim();}"
                + "var selectors='.question,.q-card,.quiz-card,.question-card,[class*=\"question\"],"
                + "[id*=\"question\"],.tab-pane.active';var nodes=document.querySelectorAll(selectors),"
                + "cards=[],active='',first='';"
                + "for(var i=0;i<nodes.length&&cards.length<40;i++){var e=nodes[i];if(!visible(e))continue;"
                + "var t=text(e);if(!t||t.length<8)continue;if(t.length>8000)t=t.substring(0,8000);"
                + "var c=String(e.className||'')+' '+String(e.id||'');"
                + "var quizClass=/(quiz-card|q-card|question-card)/i.test(c);"
                + "var hasOptions=!!e.querySelector('input[type=radio],input[type=checkbox],"
                + "button,[class*=\"option\"],[class*=\"choice\"],li');"
                + "if(!quizClass&&!hasOptions)continue;"
                + "var duplicate=false;"
                + "for(var j=0;j<cards.length;j++)if(cards[j].text===t){duplicate=true;break;}"
                + "if(duplicate)continue;var isActive=e.classList.contains('active')||"
                + "e.getAttribute('aria-current')==='true'||e.getAttribute('aria-selected')==='true';"
                + "cards.push({text:t,active:isActive});if(!first)first=t;if(isActive&&!active)active=t;}"
                + "var names=['questions','quizData','QUIZ','mcqData','data'],"
                + "values=[typeof questions==='undefined'?window.questions:questions,"
                + "typeof quizData==='undefined'?window.quizData:quizData,"
                + "typeof QUIZ==='undefined'?window.QUIZ:QUIZ,"
                + "typeof mcqData==='undefined'?window.mcqData:mcqData,"
                + "typeof data==='undefined'?window.data:data],globals=[];"
                + "for(var k=0;k<names.length;k++){try{var v=values[k];"
                + "if(v&&(Array.isArray(v)||typeof v==='object')){var z=JSON.stringify(v);"
                + "if(z&&z.length<80000)globals.push({name:names[k],json:z});}}catch(x){}}"
                + "return JSON.stringify({current:active||first,cards:cards,globals:globals});})()";
        try {
            webView.evaluateJavascript(script, value -> {
                if (completed[0]) {
                    return;
                }
                completed[0] = true;
                handler.removeCallbacks(timeout);
                callback.onResult(parseQuizProbe(value));
            });
        } catch (RuntimeException exception) {
            if (!completed[0]) {
                completed[0] = true;
                handler.removeCallbacks(timeout);
                callback.onResult(QuizProbeResult.empty());
            }
        }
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
        return parseHtmlSections(rawHtml, QuizProbeResult.empty());
    }

    public static List<MarkdownSectionParser.Section> parseHtmlSections(final String rawHtml,
            final QuizProbeResult liveQuiz) {
        final String source = rawHtml == null ? "" : rawHtml;
        final List<QuizQuestion> staticQuestions = extractQuestionsFromHtml(source);
        final List<MarkdownSectionParser.Section> baseSections;
        if (!staticQuestions.isEmpty()) {
            baseSections = createQuizSections(staticQuestions);
        } else {
            baseSections = parseHtmlSemanticSections(source);
        }
        final List<QuizQuestion> liveOnly = new ArrayList<>();
        if (liveQuiz != null) {
            appendUniqueQuestions(liveOnly, liveQuiz.questions);
            removeDuplicateQuestions(liveOnly, staticQuestions);
        }
        final List<MarkdownSectionParser.Section> sections = new ArrayList<>();
        if (liveQuiz != null && liveQuiz.currentQuestion != null) {
            final QuizQuestion current = liveQuiz.currentQuestion;
            sections.add(0, MarkdownSectionParser.createExternalSection(0,
                    "📍 Current Question (On Screen)", 1, "Current Question",
                    0, source.length(), current.getStudyText(), current.getStudyText(), -1, false));
        }
        appendReindexedSections(sections, baseSections);
        if (!liveOnly.isEmpty()) {
            appendReindexedSections(sections, createQuizSections(liveOnly));
        }
        if (sections.isEmpty()) {
            appendReindexedSections(sections, createFallbackSections(source));
        }
        return Collections.unmodifiableList(sections);
    }

    private static List<MarkdownSectionParser.Section> parseHtmlSemanticSections(
            final String rawHtml) {
        if (rawHtml.isEmpty()) {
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
            final Matcher sections = SEMANTIC_SECTION.matcher(rawHtml);
            while (sections.find()) {
                final String openingTag = sections.group(1);
                final String tagName = openingTag.substring(0,
                        firstWhitespaceOrEnd(openingTag)).toLowerCase(Locale.ROOT);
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
                if (title.isEmpty() && "details".equals(tagName)) {
                    final Matcher summary = SUMMARY.matcher(sectionHtml);
                    if (summary.find()) {
                        title = extractVisibleStudyText(summary.group(1));
                    }
                }
                if (title.isEmpty()) {
                    final Matcher firstHeading = HTML_HEADING.matcher(sectionHtml);
                    if (firstHeading.find()) {
                        title = extractVisibleStudyText(firstHeading.group(2));
                    }
                }
                if (title.isEmpty()) {
                    title = firstTextLine(extractVisibleStudyText(sectionHtml));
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
                    extractVisibleStudyText(rawHtml.substring(candidate.start, end)));
            final String sectionContent = content.isEmpty()
                    ? repeat('#', candidate.level) + " " + candidate.title : content;
            result.add(MarkdownSectionParser.createExternalSection(index, candidate.title,
                    candidate.level, candidate.rawHeading, candidate.start, end,
                    sectionContent, sectionContent, parents[index], hasChildren[index]));
        }
        return Collections.unmodifiableList(result);
    }

    private static List<MarkdownSectionParser.Section> createFallbackSections(
            final String rawHtml) {
        String text = extractReadableStudyText(rawHtml);
        if (text.isEmpty()) {
            text = "This HTML file has no readable question or page text.";
        }
        final List<String> chunks = splitReadableChunks(text, MAX_FALLBACK_CHUNK_CHARS);
        final List<MarkdownSectionParser.Section> sections = new ArrayList<>();
        for (int index = 0; index < chunks.size(); index++) {
            final String title = "Part " + (index + 1);
            sections.add(MarkdownSectionParser.createExternalSection(index, title, 1,
                    title, 0, rawHtml == null ? 0 : rawHtml.length(),
                    chunks.get(index), chunks.get(index), -1, false));
        }
        return sections;
    }

    private static String extractVisibleStudyText(final String rawHtml) {
        String visible = COMMENT.matcher(rawHtml).replaceAll(" ");
        visible = STYLE.matcher(visible).replaceAll(" ");
        visible = SCRIPT.matcher(visible).replaceAll(" ");
        visible = SVG.matcher(visible).replaceAll(" ");
        return normalizeReadableText(toStructuredText(visible));
    }

    private static QuizExtraction extractScriptQuizData(final String rawHtml) {
        final QuizExtraction extraction = new QuizExtraction();
        if (rawHtml == null || rawHtml.isEmpty()) {
            return extraction;
        }
        final List<ScriptSource> scripts = new ArrayList<>();
        final Matcher matcher = SCRIPT.matcher(rawHtml);
        while (matcher.find()) {
            scripts.add(new ScriptSource(matcher.group(1), matcher.start(1)));
        }
        if (scripts.isEmpty()) {
            scripts.add(new ScriptSource(rawHtml, 0));
        }
        final Map<Integer, QuizQuestion> questions = new LinkedHashMap<>();
        for (ScriptSource script : scripts) {
            final List<JsToken> tokens = new JsTokenizer(script.source).tokenize();
            for (int index = 0; index < tokens.size(); index++) {
                final String token = tokens.get(index).text;
                if (!"{".equals(token) && !"[".equals(token)) {
                    continue;
                }
                final JsParseResult parsed = new JsValueParser(tokens).parseValue(index, '\0');
                if (parsed == null || parsed.nextIndex <= index) {
                    continue;
                }
                final List<JsValue> arrays = new ArrayList<>();
                collectQuestionArrays(parsed.value, arrays);
                final List<QuizQuestion> found = new ArrayList<>();
                collectQuizQuestions(parsed.value, found, rawHtml, script);
                for (QuizQuestion question : found) {
                    questions.putIfAbsent(question.startOffset, question);
                }
                for (JsValue array : arrays) {
                    final List<JsValue> direct = directQuestionNodes(array);
                    if (!direct.isEmpty() && direct.size() > extraction.arrayQuestionCount) {
                        extraction.arrayQuestionCount = direct.size();
                        extraction.variableName = inferVariableName(tokens,
                                tokenIndexAt(tokens, array.start));
                        extraction.startLine = lineNumberAt(rawHtml,
                                script.startOffset + array.start);
                        extraction.endLine = lineNumberAt(rawHtml,
                                script.startOffset + array.end);
                        extraction.schemaKeys = new ArrayList<>(direct.get(0).object.keySet());
                    }
                }
                index = parsed.nextIndex - 1;
            }
        }
        extraction.questions.addAll(questions.values());
        return extraction;
    }

    private static List<QuizQuestion> extractQuestionsFromHtml(final String rawHtml) {
        final List<QuizQuestion> questions = new ArrayList<>();
        appendUniqueQuestions(questions, extractScriptQuizData(rawHtml).questions);
        appendUniqueQuestions(questions, extractDomCardQuestions(rawHtml));
        return questions;
    }

    private static List<QuizQuestion> extractDomCardQuestions(final String rawHtml) {
        if (rawHtml == null || rawHtml.isEmpty()) {
            return Collections.emptyList();
        }
        final List<CardRange> cards = new ArrayList<>();
        final Matcher matcher = QUIZ_CARD.matcher(rawHtml);
        while (matcher.find()) {
            final String tag = matcher.group(1).toLowerCase(Locale.ROOT);
            final int end = matchingElementEnd(rawHtml, tag, matcher.end());
            if (end >= 0) {
                cards.add(new CardRange(matcher.start(), end));
            }
        }
        final List<QuizQuestion> questions = new ArrayList<>();
        int ordinal = 0;
        for (CardRange card : cards) {
            final String source = rawHtml.substring(card.start, card.end);
            final String text = extractVisibleStudyText(source);
            final QuizQuestion question = parseQuestionCardText(text, card.start, card.end,
                    lineNumberAt(rawHtml, card.start), lineNumberAt(rawHtml, card.end),
                    ++ordinal, false);
            if (question != null) {
                appendUniqueQuestions(questions, Collections.singletonList(question));
            }
        }
        return questions;
    }

    private static QuizQuestion parseQuestionCardText(final String rawText,
            final int startOffset, final int endOffset, final int startLine,
            final int endLine, final int ordinal, final boolean allowPlainQuestion) {
        final String text = normalizeReadableText(rawText);
        if (text.isEmpty()) {
            return null;
        }
        String question = "";
        String answer = "";
        String explanation = "";
        String topic = "";
        final List<String> options = new ArrayList<>();
        final List<String> otherLines = new ArrayList<>();
        for (String lineText : text.split("\\n")) {
            final String value = lineText.trim();
            if (value.isEmpty()) {
                continue;
            }
            final Matcher labeledQuestion = LABELED_QUESTION.matcher(value);
            final Matcher option = CARD_OPTION.matcher(value);
            final Matcher labeledAnswer = LABELED_ANSWER.matcher(value);
            final Matcher labeledExplanation = LABELED_EXPLANATION.matcher(value);
            final Matcher labeledTopic = LABELED_TOPIC.matcher(value);
            if (labeledQuestion.matches()) {
                question = labeledQuestion.group(1).trim();
            } else if (option.matches()) {
                options.add(option.group(2).trim());
            } else if (labeledAnswer.matches()) {
                answer = labeledAnswer.group(1).trim();
            } else if (labeledExplanation.matches()) {
                explanation = labeledExplanation.group(1).trim();
            } else if (labeledTopic.matches()) {
                topic = labeledTopic.group(1).trim();
            } else {
                otherLines.add(value);
            }
        }
        if (question.isEmpty() && !otherLines.isEmpty()) {
            while (question.isEmpty() && !otherLines.isEmpty()) {
                question = otherLines.remove(0)
                        .replaceFirst("(?i)^question\\s*\\d*\\s*[:.)\\-]?\\s*", "").trim();
            }
        }
        if (question.isEmpty()) {
            question = "Question " + ordinal;
        }
        if (otherLines.size() > 0) {
            if (answer.isEmpty()) {
                for (int i = 0; i < otherLines.size(); i++) {
                    final Matcher answerLine = LABELED_ANSWER.matcher(otherLines.get(i));
                    if (answerLine.matches()) {
                        answer = answerLine.group(1).trim();
                        otherLines.remove(i--);
                    }
                }
            }
            if (explanation.isEmpty() && !otherLines.isEmpty()) {
                explanation = String.join(" ", otherLines);
            }
        }
        if (!allowPlainQuestion && options.isEmpty() && answer.isEmpty() && explanation.isEmpty()) {
            return null;
        }
        return new QuizQuestion(question, options, answer, explanation, topic,
                startOffset, endOffset, startLine, endLine, Collections.emptyList());
    }

    private static List<JsValue> directQuestionNodes(final JsValue value) {
        final List<JsValue> nodes = new ArrayList<>();
        if (value.array != null) {
            for (JsValue child : value.array) {
                if (child.object != null && isQuizQuestion(child.object)) {
                    nodes.add(child);
                }
            }
        } else if (value.object != null) {
            for (JsValue child : value.object.values()) {
                if (child.array != null) {
                    for (JsValue item : child.array) {
                        if (item.object != null && isQuizQuestion(item.object)) {
                            nodes.add(item);
                        }
                    }
                }
            }
        }
        return nodes;
    }

    private static void collectQuestionArrays(final JsValue value, final List<JsValue> arrays) {
        if (value.array != null) {
            if (!directQuestionNodes(value).isEmpty()) {
                arrays.add(value);
            }
            for (JsValue child : value.array) {
                collectQuestionArrays(child, arrays);
            }
        } else if (value.object != null) {
            for (JsValue child : value.object.values()) {
                collectQuestionArrays(child, arrays);
            }
        }
    }

    private static void collectQuizQuestions(final JsValue value,
            final List<QuizQuestion> questions, final String rawHtml, final ScriptSource script) {
        if (value.object != null) {
            if (isQuizQuestion(value.object)) {
                questions.add(createQuizQuestion(value, rawHtml, script));
            }
            for (JsValue child : value.object.values()) {
                collectQuizQuestions(child, questions, rawHtml, script);
            }
        }
        if (value.array != null) {
            for (JsValue child : value.array) {
                collectQuizQuestions(child, questions, rawHtml, script);
            }
        }
    }

    private static boolean isQuizQuestion(final Map<String, JsValue> object) {
        final String question = fieldText(object, QUESTION_KEYS);
        if (question.isEmpty()) {
            return false;
        }
        return hasField(object, OPTION_KEYS) || hasField(object, ANSWER_KEYS)
                || hasField(object, EXPLANATION_KEYS)
                || hasAnyNormalizedKey(object, "question", "q", "prompt", "stem", "statement")
                || question.endsWith("?");
    }

    private static QuizQuestion createQuizQuestion(final JsValue node,
            final String rawHtml, final ScriptSource script) {
        final Map<String, JsValue> object = node.object;
        final String question = fieldText(object, QUESTION_KEYS);
        final List<String> options = fieldOptions(object);
        String answer = fieldText(object, ANSWER_KEYS);
        if (answer.isEmpty()) {
            answer = keyedOptionsAnswer(object, options);
        }
        answer = resolveCorrectAnswer(answer, options);
        final String explanation = fieldText(object, EXPLANATION_KEYS);
        final String topic = fieldText(object, TOPIC_KEYS);
        final int start = script.startOffset + node.start;
        final int end = script.startOffset + node.end;
        return new QuizQuestion(question, options, answer, explanation, topic, start, end,
                lineNumberAt(rawHtml, start), lineNumberAt(rawHtml, end),
                new ArrayList<>(object.keySet()));
    }

    private static List<String> fieldOptions(final Map<String, JsValue> object) {
        final JsValue optionsValue = findField(object, OPTION_KEYS);
        final List<String> options = new ArrayList<>();
        if (optionsValue != null) {
            if (optionsValue.array != null) {
                for (JsValue option : optionsValue.array) {
                    final String text = optionText(option);
                    if (!text.isEmpty()) {
                        options.add(text);
                    }
                }
            } else if (optionsValue.object != null) {
                for (JsValue option : optionsValue.object.values()) {
                    final String text = optionText(option);
                    if (!text.isEmpty()) {
                        options.add(text);
                    }
                }
            } else if (!optionsValue.scalar.isEmpty()) {
                for (String option : optionsValue.scalar.split("\\s*\\|\\s*")) {
                    if (!option.trim().isEmpty()) {
                        options.add(option.trim());
                    }
                }
            }
        }
        if (options.isEmpty()) {
            for (String key : new String[]{"a", "b", "c", "d"}) {
                final JsValue value = findField(object, key);
                if (value != null && !value.scalar.isEmpty()) {
                    options.add(value.scalar.trim());
                }
            }
        }
        return options;
    }

    private static String optionText(final JsValue value) {
        if (value.object != null) {
            return fieldText(value.object, "text", "label", "value", "answer");
        }
        return value.scalar == null ? "" : value.scalar.trim();
    }

    private static String keyedOptionsAnswer(final Map<String, JsValue> object,
            final List<String> options) {
        final JsValue correctIndex = findField(object, "correctIndex");
        if (correctIndex == null || correctIndex.scalar == null) {
            return "";
        }
        try {
            final int index = Integer.parseInt(correctIndex.scalar.trim());
            return index >= 0 && index < options.size() ? options.get(index) : "";
        } catch (NumberFormatException exception) {
            return "";
        }
    }

    private static String resolveCorrectAnswer(final String answer, final List<String> options) {
        if (answer == null || answer.trim().isEmpty()) {
            return "";
        }
        final String value = answer.trim();
        try {
            final int index = Integer.parseInt(value);
            if (index >= 0 && index < options.size()) {
                return options.get(index);
            }
            if (index > 0 && index <= options.size()) {
                return options.get(index - 1);
            }
        } catch (NumberFormatException ignored) {
            // Text answers and option letters are preserved below.
        }
        if (value.matches("(?i)^[A-D]$")) {
            final int index = Character.toUpperCase(value.charAt(0)) - 'A';
            if (index >= 0 && index < options.size()) {
                return options.get(index);
            }
        }
        return value;
    }

    private static String formatQuizQuestions(final List<QuizQuestion> questions) {
        final StringBuilder text = new StringBuilder();
        for (QuizQuestion question : questions) {
            if (text.length() > 0) {
                text.append("\n\n");
            }
            text.append(question.getStudyText());
        }
        return text.toString();
    }

    private static String combineReadableText(final String visible,
            final String structuredQuestions) {
        if (visible == null || visible.trim().isEmpty()) {
            return structuredQuestions;
        }
        return normalizeReadableText(visible + "\n\nQuiz questions and answers:\n"
                + structuredQuestions);
    }

    private static List<MarkdownSectionParser.Section> createQuizSections(
            final List<QuizQuestion> questions) {
        final List<MarkdownSectionParser.Section> sections = new ArrayList<>();
        final boolean hasTopics = questions.stream().anyMatch(question -> !question.topic.isEmpty());
        final Map<String, List<QuizQuestion>> groups = new LinkedHashMap<>();
        if (hasTopics) {
            for (QuizQuestion question : questions) {
                final String topic = question.topic.isEmpty() ? "Other Questions" : question.topic;
                groups.computeIfAbsent(topic, ignored -> new ArrayList<>()).add(question);
            }
        } else {
            for (int start = 0; start < questions.size(); start += MAX_QUESTIONS_PER_BATCH) {
                final int end = Math.min(questions.size(), start + MAX_QUESTIONS_PER_BATCH);
                groups.put("Questions " + (start + 1) + "-" + end,
                        new ArrayList<>(questions.subList(start, end)));
            }
        }
        int questionNumber = 0;
        for (Map.Entry<String, List<QuizQuestion>> group : groups.entrySet()) {
            final int parentIndex = sections.size();
            final List<QuizQuestion> groupedQuestions = group.getValue();
            final String parentTitle = hasTopics
                    ? "Topic: " + shortenTitle(group.getKey()) : group.getKey();
            final int start = minOffset(groupedQuestions);
            final int end = maxOffset(groupedQuestions);
            sections.add(MarkdownSectionParser.createExternalSection(parentIndex, parentTitle,
                    1, parentTitle, start, end, formatQuizQuestions(groupedQuestions),
                    formatQuizQuestions(groupedQuestions), -1, true));
            for (QuizQuestion question : groupedQuestions) {
                questionNumber++;
                final int index = sections.size();
                sections.add(MarkdownSectionParser.createExternalSection(index,
                        "Q" + questionNumber + ": " + shortenQuestionTitle(question.question),
                        2, question.question, question.startOffset, question.endOffset,
                        question.getStudyText(), question.getStudyText(), parentIndex, false));
            }
        }
        return sections;
    }

    private static int minOffset(final List<QuizQuestion> questions) {
        int offset = Integer.MAX_VALUE;
        for (QuizQuestion question : questions) {
            if (question.startOffset >= 0) {
                offset = Math.min(offset, question.startOffset);
            }
        }
        return offset == Integer.MAX_VALUE ? 0 : offset;
    }

    private static int maxOffset(final List<QuizQuestion> questions) {
        int offset = 0;
        for (QuizQuestion question : questions) {
            offset = Math.max(offset, question.endOffset);
        }
        return offset;
    }

    private static String shortenQuestionTitle(final String question) {
        final String text = normalizeReadableText(question);
        final int codePoints = text.codePointCount(0, text.length());
        if (codePoints <= 60) {
            return text;
        }
        final int end = text.offsetByCodePoints(0, 57);
        return text.substring(0, end).trim() + "...";
    }

    private static void appendUniqueQuestions(final List<QuizQuestion> target,
            final List<QuizQuestion> additions) {
        for (QuizQuestion question : additions) {
            boolean duplicate = false;
            for (QuizQuestion existing : target) {
                if (existing.question.equalsIgnoreCase(question.question)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                target.add(question);
            }
        }
    }

    private static void removeDuplicateQuestions(final List<QuizQuestion> target,
            final List<QuizQuestion> existing) {
        target.removeIf(question -> {
            for (QuizQuestion candidate : existing) {
                if (candidate.question.equalsIgnoreCase(question.question)) {
                    return true;
                }
            }
            return false;
        });
    }

    private static QuizProbeResult parseQuizProbe(final String encodedValue) {
        try {
            final Object decoded = new JSONTokener(
                    encodedValue == null ? "null" : encodedValue).nextValue();
            if (!(decoded instanceof String)) {
                return QuizProbeResult.empty();
            }
            final Object parsed = new JSONTokener((String) decoded).nextValue();
            if (!(parsed instanceof org.json.JSONObject)) {
                return QuizProbeResult.empty();
            }
            final org.json.JSONObject data = (org.json.JSONObject) parsed;
            final String currentText = data.optString("current", "").trim();
            QuizQuestion current = currentText.isEmpty() ? null
                    : parseQuestionCardText(currentText, -1, -1, -1, -1, 1, true);
            final List<QuizQuestion> questions = new ArrayList<>();
            final org.json.JSONArray cards = data.optJSONArray("cards");
            if (cards != null) {
                for (int index = 0; index < cards.length(); index++) {
                    final org.json.JSONObject card = cards.optJSONObject(index);
                    if (card == null) {
                        continue;
                    }
                    final String text = card.optString("text", "").trim();
                    if (!text.isEmpty()) {
                        final QuizQuestion question = parseQuestionCardText(
                                text, -1, -1, -1, -1, index + 1, true);
                        if (question != null) {
                            questions.add(question);
                        }
                    }
                }
            }
            final org.json.JSONArray globals = data.optJSONArray("globals");
            if (globals != null) {
                for (int index = 0; index < globals.length(); index++) {
                    final org.json.JSONObject global = globals.optJSONObject(index);
                    if (global == null) {
                        continue;
                    }
                    final String json = global.optString("json", "");
                    appendUniqueQuestions(questions,
                            extractScriptQuizData("const quizData = " + json + ";").questions);
                }
            }
            if (current != null) {
                final List<QuizQuestion> currentList = new ArrayList<>();
                currentList.add(current);
                appendUniqueQuestions(currentList, questions);
                questions.clear();
                questions.addAll(currentList.subList(1, currentList.size()));
            }
            return new QuizProbeResult(current, questions);
        } catch (org.json.JSONException | RuntimeException exception) {
            return QuizProbeResult.empty();
        }
    }

    private static String fieldText(final Map<String, JsValue> object, final String... keys) {
        final JsValue value = findField(object, keys);
        if (value == null) {
            return "";
        }
        if (value.object != null) {
            return fieldText(value.object, "text", "label", "value", "name");
        }
        if (value.array != null) {
            final List<String> values = new ArrayList<>();
            for (JsValue item : value.array) {
                final String text = item.scalar == null ? "" : item.scalar.trim();
                if (!text.isEmpty()) {
                    values.add(text);
                }
            }
            return String.join(", ", values);
        }
        return value.scalar == null ? "" : normalizeReadableText(decodeHtmlEntities(value.scalar));
    }

    private static JsValue findField(final Map<String, JsValue> object, final String... names) {
        for (Map.Entry<String, JsValue> entry : object.entrySet()) {
            final String key = normalizeKey(entry.getKey());
            for (String name : names) {
                if (key.equals(normalizeKey(name))) {
                    return entry.getValue();
                }
            }
        }
        return null;
    }

    private static boolean hasField(final Map<String, JsValue> object, final String... names) {
        return findField(object, names) != null;
    }

    private static boolean hasAnyNormalizedKey(final Map<String, JsValue> object,
            final String... names) {
        return hasField(object, names);
    }

    private static String normalizeKey(final String key) {
        return key.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static String inferVariableName(final List<JsToken> tokens, final int openIndex) {
        if (openIndex <= 0 || openIndex >= tokens.size()) {
            return "";
        }
        if (":".equals(tokens.get(openIndex - 1).text) && openIndex >= 2) {
            return tokens.get(openIndex - 2).text;
        }
        for (int index = openIndex - 1; index >= Math.max(0, openIndex - 8); index--) {
            if ("=".equals(tokens.get(index).text) && index > 0) {
                return tokens.get(index - 1).text;
            }
            if (";".equals(tokens.get(index).text) || "}".equals(tokens.get(index).text)) {
                break;
            }
        }
        return "";
    }

    private static int tokenIndexAt(final List<JsToken> tokens, final int sourceOffset) {
        for (int index = 0; index < tokens.size(); index++) {
            if (tokens.get(index).start == sourceOffset) {
                return index;
            }
        }
        return -1;
    }

    private static String firstWhitespaceOrEnd(final String value) {
        for (int index = 0; index < value.length(); index++) {
            if (Character.isWhitespace(value.charAt(index))) {
                return value.substring(0, index);
            }
        }
        return value;
    }

    private static List<String> splitReadableChunks(final String text, final int maxChars) {
        final List<String> chunks = new ArrayList<>();
        final String[] paragraphs = text.split("\\n\\s*\\n");
        final StringBuilder current = new StringBuilder();
        for (String paragraph : paragraphs) {
            final String value = paragraph.trim();
            if (value.isEmpty()) {
                continue;
            }
            if (current.length() > 0 && current.length() + value.length() + 2 > maxChars) {
                chunks.add(current.toString());
                current.setLength(0);
            }
            if (value.length() > maxChars) {
                if (current.length() > 0) {
                    chunks.add(current.toString());
                    current.setLength(0);
                }
                for (int start = 0; start < value.length(); start += maxChars) {
                    chunks.add(value.substring(start, Math.min(value.length(), start + maxChars)));
                }
            } else {
                if (current.length() > 0) {
                    current.append("\n\n");
                }
                current.append(value);
            }
        }
        if (current.length() > 0) {
            chunks.add(current.toString());
        }
        return chunks.isEmpty() ? Collections.singletonList(text) : chunks;
    }

    private static List<MarkdownSectionParser.Section> appendReindexedSections(
            final List<MarkdownSectionParser.Section> target,
            final List<MarkdownSectionParser.Section> additions) {
        for (MarkdownSectionParser.Section section : additions) {
            final int index = target.size();
            final int parent = section.getParentIndex() < 0
                    ? -1 : section.getParentIndex() + index - section.getIndex();
            target.add(MarkdownSectionParser.createExternalSection(index, section.getTitle(),
                    section.getLevel(), section.getRawHeadingLine(), section.getStart(),
                    section.getEnd(), section.getBody(), section.getContent(), parent,
                    section.hasChildren()));
        }
        return target;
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

    public static final class QuizQuestion {
        private final String question;
        private final List<String> options;
        private final String correctAnswer;
        private final String explanation;
        private final String topic;
        private final int startOffset;
        private final int endOffset;
        private final int startLine;
        private final int endLine;
        private final List<String> schemaKeys;

        private QuizQuestion(final String question, final List<String> options,
                final String correctAnswer, final String explanation, final String topic,
                final int startOffset, final int endOffset, final int startLine,
                final int endLine, final List<String> schemaKeys) {
            this.question = question == null ? "" : question.trim();
            this.options = Collections.unmodifiableList(new ArrayList<>(options));
            this.correctAnswer = correctAnswer == null ? "" : correctAnswer.trim();
            this.explanation = explanation == null ? "" : explanation.trim();
            this.topic = topic == null ? "" : topic.trim();
            this.startOffset = startOffset;
            this.endOffset = endOffset;
            this.startLine = startLine;
            this.endLine = endLine;
            this.schemaKeys = Collections.unmodifiableList(new ArrayList<>(schemaKeys));
        }

        public String getQuestion() {
            return question;
        }

        public List<String> getOptions() {
            return options;
        }

        public String getCorrectAnswer() {
            return correctAnswer;
        }

        public String getExplanation() {
            return explanation;
        }

        public String getTopic() {
            return topic;
        }

        public int getStartLine() {
            return startLine;
        }

        public int getEndLine() {
            return endLine;
        }

        public String getStudyText() {
            final StringBuilder text = new StringBuilder("Question: ").append(question);
            if (!topic.isEmpty()) {
                text.append("\nTopic: ").append(topic);
            }
            if (!options.isEmpty()) {
                text.append("\nOptions:");
                for (int index = 0; index < options.size(); index++) {
                    text.append("\n").append((char) ('A' + index)).append(". ")
                            .append(options.get(index));
                }
            }
            if (!correctAnswer.isEmpty()) {
                text.append("\nCorrect Answer: ").append(correctAnswer);
            }
            if (!explanation.isEmpty()) {
                text.append("\nExplanation: ").append(explanation);
            }
            return text.toString();
        }
    }

    public static final class QuizProbeResult {
        private final QuizQuestion currentQuestion;
        private final List<QuizQuestion> questions;

        private QuizProbeResult(final QuizQuestion currentQuestion,
                final List<QuizQuestion> questions) {
            this.currentQuestion = currentQuestion;
            this.questions = Collections.unmodifiableList(new ArrayList<>(questions));
        }

        private static QuizProbeResult empty() {
            return new QuizProbeResult(null, Collections.emptyList());
        }

        public QuizQuestion getCurrentQuestion() {
            return currentQuestion;
        }

        public List<QuizQuestion> getQuestions() {
            return questions;
        }
    }

    private static final class QuizExtraction {
        private final List<QuizQuestion> questions = new ArrayList<>();
        private String variableName = "";
        private List<String> schemaKeys = Collections.emptyList();
        private int arrayQuestionCount;
        private int startLine;
        private int endLine;
    }

    private static final class ScriptSource {
        private final String source;
        private final int startOffset;

        private ScriptSource(final String source, final int startOffset) {
            this.source = source;
            this.startOffset = startOffset;
        }
    }

    private static final class CardRange {
        private final int start;
        private final int end;

        private CardRange(final int start, final int end) {
            this.start = start;
            this.end = end;
        }
    }

    private static final class JsToken {
        private static final int STRING = 1;
        private static final int IDENTIFIER = 2;
        private static final int NUMBER = 3;
        private static final int SYMBOL = 4;

        private final int type;
        private final String text;
        private final int start;
        private final int end;
        private final int line;

        private JsToken(final int type, final String text, final int start,
                final int end, final int line) {
            this.type = type;
            this.text = text;
            this.start = start;
            this.end = end;
            this.line = line;
        }
    }

    private static final class JsValue {
        private final Map<String, JsValue> object;
        private final List<JsValue> array;
        private final String scalar;
        private final int start;
        private final int end;

        private JsValue(final Map<String, JsValue> object, final List<JsValue> array,
                final String scalar, final int start, final int end) {
            this.object = object;
            this.array = array;
            this.scalar = scalar;
            this.start = start;
            this.end = end;
        }

        private static JsValue object(final Map<String, JsValue> value,
                final int start, final int end) {
            return new JsValue(value, null, null, start, end);
        }

        private static JsValue array(final List<JsValue> value, final int start, final int end) {
            return new JsValue(null, value, null, start, end);
        }

        private static JsValue scalar(final String value, final int start, final int end) {
            return new JsValue(null, null, value, start, end);
        }
    }

    private static final class JsParseResult {
        private final JsValue value;
        private final int nextIndex;

        private JsParseResult(final JsValue value, final int nextIndex) {
            this.value = value;
            this.nextIndex = nextIndex;
        }
    }

    private static final class JsTokenizer {
        private final String source;
        private final List<JsToken> tokens = new ArrayList<>();
        private int index;
        private int line = 1;

        private JsTokenizer(final String source) {
            this.source = source;
        }

        private List<JsToken> tokenize() {
            while (index < source.length()) {
                final char character = source.charAt(index);
                if (Character.isWhitespace(character)) {
                    if (character == '\n') {
                        line++;
                    }
                    index++;
                } else if (character == '/' && index + 1 < source.length()
                        && source.charAt(index + 1) == '/') {
                    skipLineComment();
                } else if (character == '/' && index + 1 < source.length()
                        && source.charAt(index + 1) == '*') {
                    skipBlockComment();
                } else if (character == '\'' || character == '"' || character == '`') {
                    readString(character);
                } else if (isIdentifierStart(character)) {
                    readIdentifier();
                } else if (Character.isDigit(character)) {
                    readNumber();
                } else {
                    tokens.add(new JsToken(JsToken.SYMBOL, String.valueOf(character),
                            index, index + 1, line));
                    index++;
                }
            }
            return tokens;
        }

        private void skipLineComment() {
            index += 2;
            while (index < source.length() && source.charAt(index) != '\n') {
                index++;
            }
        }

        private void skipBlockComment() {
            index += 2;
            while (index + 1 < source.length()) {
                if (source.charAt(index) == '\n') {
                    line++;
                }
                if (source.charAt(index) == '*' && source.charAt(index + 1) == '/') {
                    index += 2;
                    return;
                }
                index++;
            }
            index = source.length();
        }

        private void readString(final char quote) {
            final int start = index++;
            final int stringLine = line;
            final int contentStart = index;
            while (index < source.length()) {
                final char character = source.charAt(index);
                if (character == '\\') {
                    index = Math.min(source.length(), index + 2);
                } else if (character == quote) {
                    final int contentEnd = index;
                    index++;
                    final String value = decodeJsString(source.substring(contentStart, contentEnd));
                    tokens.add(new JsToken(JsToken.STRING, value, start, index, stringLine));
                    return;
                } else {
                    if (character == '\n') {
                        line++;
                    }
                    index++;
                }
            }
            tokens.add(new JsToken(JsToken.STRING,
                    decodeJsString(source.substring(contentStart)), start, index, stringLine));
        }

        private void readIdentifier() {
            final int start = index;
            final int tokenLine = line;
            index++;
            while (index < source.length() && isIdentifierPart(source.charAt(index))) {
                index++;
            }
            tokens.add(new JsToken(JsToken.IDENTIFIER, source.substring(start, index),
                    start, index, tokenLine));
        }

        private void readNumber() {
            final int start = index;
            final int tokenLine = line;
            index++;
            while (index < source.length()) {
                final char character = source.charAt(index);
                if (Character.isLetterOrDigit(character) || character == '.' || character == '_') {
                    index++;
                } else {
                    break;
                }
            }
            tokens.add(new JsToken(JsToken.NUMBER, source.substring(start, index),
                    start, index, tokenLine));
        }

        private static boolean isIdentifierStart(final char character) {
            return Character.isLetter(character) || character == '_' || character == '$';
        }

        private static boolean isIdentifierPart(final char character) {
            return Character.isLetterOrDigit(character) || character == '_' || character == '$';
        }
    }

    private static final class JsValueParser {
        private final List<JsToken> tokens;

        private JsValueParser(final List<JsToken> tokens) {
            this.tokens = tokens;
        }

        private JsParseResult parseValue(final int index, final char closingDelimiter) {
            if (index < 0 || index >= tokens.size()) {
                return null;
            }
            final String token = tokens.get(index).text;
            if ("{".equals(token)) {
                return parseObject(index);
            }
            if ("[".equals(token)) {
                return parseArray(index);
            }
            return parseScalar(index, closingDelimiter);
        }

        private JsParseResult parseObject(final int openIndex) {
            final Map<String, JsValue> values = new LinkedHashMap<>();
            int cursor = openIndex + 1;
            while (cursor < tokens.size()) {
                if ("}".equals(tokens.get(cursor).text)) {
                    return new JsParseResult(JsValue.object(values,
                            tokens.get(openIndex).start, tokens.get(cursor).end), cursor + 1);
                }
                final JsToken key = tokens.get(cursor);
                if (key.type != JsToken.STRING && key.type != JsToken.IDENTIFIER) {
                    return null;
                }
                if (cursor + 1 >= tokens.size() || !":".equals(tokens.get(cursor + 1).text)) {
                    return null;
                }
                final JsParseResult value = parseValue(cursor + 2, '}');
                if (value == null || value.nextIndex <= cursor + 2) {
                    return null;
                }
                values.put(key.text, value.value);
                cursor = value.nextIndex;
                if (cursor < tokens.size() && ",".equals(tokens.get(cursor).text)) {
                    cursor++;
                    continue;
                }
                if (cursor < tokens.size() && "}".equals(tokens.get(cursor).text)) {
                    continue;
                }
                return null;
            }
            return null;
        }

        private JsParseResult parseArray(final int openIndex) {
            final List<JsValue> values = new ArrayList<>();
            int cursor = openIndex + 1;
            while (cursor < tokens.size()) {
                if ("]".equals(tokens.get(cursor).text)) {
                    return new JsParseResult(JsValue.array(values,
                            tokens.get(openIndex).start, tokens.get(cursor).end), cursor + 1);
                }
                final JsParseResult value = parseValue(cursor, ']');
                if (value == null || value.nextIndex <= cursor) {
                    return null;
                }
                values.add(value.value);
                cursor = value.nextIndex;
                if (cursor < tokens.size() && ",".equals(tokens.get(cursor).text)) {
                    cursor++;
                    continue;
                }
                if (cursor < tokens.size() && "]".equals(tokens.get(cursor).text)) {
                    continue;
                }
                return null;
            }
            return null;
        }

        private JsParseResult parseScalar(final int startIndex, final char closingDelimiter) {
            int cursor = startIndex;
            int depth = 0;
            while (cursor < tokens.size()) {
                final String value = tokens.get(cursor).text;
                if (depth == 0 && (",".equals(value) || "}".equals(value) || "]".equals(value)
                        || closingDelimiter != '\0' && String.valueOf(closingDelimiter).equals(value))) {
                    break;
                }
                if ("(".equals(value) || "[".equals(value) || "{".equals(value)) {
                    depth++;
                } else if (")".equals(value) || "]".equals(value) || "}".equals(value)) {
                    if (depth == 0) {
                        break;
                    }
                    depth--;
                }
                cursor++;
            }
            if (cursor == startIndex) {
                return null;
            }
            final String scalar;
            if (cursor == startIndex + 1) {
                final String token = tokens.get(startIndex).text;
                scalar = "null".equals(token) || "undefined".equals(token) ? "" : token;
            } else {
                final StringBuilder expression = new StringBuilder();
                for (int index = startIndex; index < cursor; index++) {
                    if (expression.length() > 0) {
                        expression.append(' ');
                    }
                    expression.append(tokens.get(index).text);
                }
                scalar = expression.toString();
            }
            return new JsParseResult(JsValue.scalar(scalar,
                    tokens.get(startIndex).start, tokens.get(cursor - 1).end), cursor);
        }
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
