package net.gsantner.markor.ai_assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.regex.Pattern;

import org.junit.Test;

public class DiagramRenderBridgeTest {
    @Test
    public void readsAndBoundsRendererErrorBodies() throws Exception {
        assertThat(DiagramRenderBridge.readErrorBody(
                new ByteArrayInputStream(" TeX error \n".getBytes("UTF-8"))))
                .isEqualTo("TeX error");

        final byte[] largeBody = new byte[4097];
        Arrays.fill(largeBody, (byte) 'x');
        assertThat(DiagramRenderBridge.readErrorBody(new ByteArrayInputStream(largeBody)))
                .hasSize(4098)
                .endsWith(" …");
        assertThat(DiagramRenderBridge.readErrorBody(null)).isEmpty();
    }

    @Test
    public void sanitizesWrappedFactorTreeAndRemovesBlankLines() {
        final String tikz = "<script type=\"text/tikz\">"
                + "\\begin{tikzpicture}[level distance=1.05cm,\n\n"
                + "box/.style={draw, label={left: a_b * c}},\n"
                + "]\n"
                + "\\node[box] {“x” – “y”} child { node[prime] {2} } child { node {3} };\n"
                + "\\draw (0,0) -- (1,1);\n"
                + "\\end{tikzpicture}</script>";

        final String document = DiagramRenderBridge.wrapTexDocument(tikz);

        assertThat(document).doesNotMatch("(?s).*\\n[ \\t]*\\n.*")
                .contains("\\node[box] {\"x\" -- \"y\"} child { node[prime] {2} }")
                .contains("\\draw (0,0) -- (1,1);")
                .contains("\\usetikzlibrary{")
                .contains("shapes.multipart", "decorations.markings", "patterns");
    }

    @Test
    public void usesRfc3986EncodingAndCompactsUpmathRequests() {
        final String source = DiagramRenderBridge.compactTikzForUpmath(
                "\\begin{tikzpicture}\n\n\\draw (0,0) -- (1,1);\n\\end{tikzpicture}");
        final String encoded = DiagramRenderBridge.encodePathSegment("a b\nc%#?&{}\\[]^");

        assertThat(source).doesNotContain("\n\n").contains(" ");
        assertThat(encoded).isEqualTo("a%20b%0Ac%25%23%3F%26%7B%7D%5C%5B%5D%5E")
                .doesNotContain("+", "\n");
    }

    @Test
    public void bridgeRegexPatternsCompileWithEscapedLiteralBraces() throws Exception {
        for (final Field field : DiagramRenderBridge.class.getDeclaredFields()) {
            if (field.getType() != Pattern.class) {
                continue;
            }
            field.setAccessible(true);
            final Pattern pattern = (Pattern) field.get(null);
            assertThatCode(() -> Pattern.compile(pattern.pattern())).doesNotThrowAnyException();
            assertBracesAreEscaped(pattern.pattern());
        }

        DiagramRenderBridge.wrapTexDocument(
                "\\usepackage[utf8]{tikz}\n"
                        + "\\usetikzlibrary{positioning}\n"
                        + "\\begin{tikzcd}A \\arrow[r] & B\\end{tikzcd}");
    }

    @Test
    public void wrapsBareFactorTreeTikzAndAddsStandardPreamble() {
        final String document = DiagramRenderBridge.wrapTexDocument(
                "\\begin{tikzpicture}\n"
                        + "\\node {Root} child { node {A} } child { node {B} };\n"
                        + "\\end{tikzpicture}");

        assertThat(document).startsWith("\\documentclass[dvisvgm,border=4pt]{standalone}");
        assertThat(document).contains("\\usepackage{tikz}", "\\usepackage{amsmath,amssymb}")
                .contains("\\usetikzlibrary{arrows.meta,positioning,calc,trees,shapes.geometric,"
                + "shapes.multipart,decorations.pathreplacing,decorations.markings,angles,quotes,patterns}")
                .contains("child { node {A} }")
                .endsWith("\\end{document}");
    }

    @Test
    public void preservesUserPreambleCommandsAndAddsOnlyMissingLibraries() {
        final String document = DiagramRenderBridge.wrapTexDocument(
                "\\usepackage{tikz,pgfplots}\n"
                        + "\\usetikzlibrary{positioning}\n"
                        + "\\begin{tikzpicture}\\begin{axis}\\addplot coordinates {(0,0)};\\end{axis}"
                        + "\\end{tikzpicture}");

        assertThat(document).contains("\\usepackage{tikz,pgfplots}")
                .contains("\\pgfplotsset{compat=1.18}")
                .contains("\\usetikzlibrary{positioning}")
                .contains("\\usetikzlibrary{arrows.meta,calc,trees,shapes.geometric,"
                        + "shapes.multipart,decorations.pathreplacing,decorations.markings,angles,quotes,patterns}")
                .contains("\\begin{document}");
        assertThat(document.indexOf("\\usepackage{tikz,pgfplots}"))
                .isLessThan(document.indexOf("\\begin{document}"));
    }

    @Test
    public void addsOptionalPackagesAndLeavesCompleteDocumentsUnwrapped() {
        final String tikzCd = DiagramRenderBridge.wrapTexDocument(
                "\\begin{tikzcd}A \\arrow[r] & B\\end{tikzcd}");
        final String chemfig = DiagramRenderBridge.wrapTexDocument("\\chemfig{H-O-H}");
        final String complete = "\\documentclass{article}\n\\begin{document}x\\end{document}";

        assertThat(tikzCd).contains("\\usepackage{tikz-cd}");
        assertThat(chemfig).contains("\\usepackage{chemfig}");
        assertThat(DiagramRenderBridge.wrapTexDocument(complete)).isEqualTo(complete);
        assertThatThrownBy(() -> DiagramRenderBridge.wrapTexDocument("  "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DiagramRenderBridge.wrapTexDocument(
                "\\begin{tikzpicture}missing end"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("mismatched");
    }

    private static void assertBracesAreEscaped(final String regex) {
        for (int i = 0; i < regex.length(); i++) {
            if (regex.charAt(i) != '{' && regex.charAt(i) != '}') {
                continue;
            }
            int precedingSlashes = 0;
            for (int j = i - 1; j >= 0 && regex.charAt(j) == '\\'; j--) {
                precedingSlashes++;
            }
            assertThat(precedingSlashes % 2).as("brace at regex index %s in %s", i, regex).isEqualTo(1);
        }
    }
}
