package net.gsantner.markor.ai_assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.Test;

public class DiagramSourceHelperTest {
    @Test
    public void extractsRawTikzFromScriptFenceAndBareMarkdownWithoutChangingIt() {
        final String scriptBlock = "\\begin{tikzpicture}[level distance=1.05cm,\n\n"
                + "box/.style={draw, label={left: a_b * c}},\n"
                + "]\n\\\\\n"
                + "\\node[box] {x} child { node[prime] {2} } child { node {3} };\n"
                + "\\draw (0,0) -- (1,1);\n"
                + "\\end{tikzpicture}";
        final String rawMarkdown = "<script class='example' TYPE=“text/tikz”>\n" + scriptBlock + "\n</script>\n"
                + "```latex\n\\begin{tikzpicture}\\draw (1,1) -- (2,2);\\end{tikzpicture}\n```\n"
                + "\\begin{tikzpicture}\\draw (2,2) -- (3,3);\\end{tikzpicture}";

        final List<String> blocks = DiagramSourceHelper.extractRawTikzBlocks(rawMarkdown);

        assertThat(blocks).hasSize(3).first().isEqualTo(scriptBlock);
        assertThat(blocks.get(0)).contains("_", "*", "\\\\", "--", "child { node[prime] {2} }");
        assertThat(blocks.get(1)).contains("\\draw (1,1) -- (2,2)");
        assertThat(blocks.get(2)).contains("\\draw (2,2) -- (3,3)");
    }

    @Test
    public void preservesUserPreambleCommandsAlongsideRawTikz() {
        final String markdown = "```latex\n"
                + "\\usepackage{chemfig}\n"
                + "\\usetikzlibrary{positioning}\n"
                + "\\begin{tikzpicture}\\node {H};\\end{tikzpicture}\n"
                + "```";

        assertThat(DiagramSourceHelper.extractRawTikzBlocks(markdown))
                .containsExactly("\\usepackage{chemfig}\n\\usetikzlibrary{positioning}\n"
                        + "\\begin{tikzpicture}\\node {H};\\end{tikzpicture}");
    }

    @Test
    public void extractsAndNormalizesEscapedSvgWithAutolinkedNamespace() {
        final String source = "Question: Keep this text<br>"
                + "&lt;svg width=&quot;120&quot; height=&quot;60&quot; "
                + "xmlns=&quot;[http://www.w3.org/2000/svg](http://www.w3.org/2000/svg)&quot;&gt;"
                + "&lt;script&gt;bad()&lt;/script&gt;"
                + "&lt;rect onclick=&quot;bad()&quot; fill=“red”/&gt;&lt;/svg&gt; tail";

        final String svg = DiagramSourceHelper.extractSvg(source);

        assertThat(svg).contains("xmlns=\"http://www.w3.org/2000/svg\"")
                .contains("viewBox=\"0 0 120 60\"")
                .contains("fill=\"red\"")
                .doesNotContain("<script", "onclick")
                .doesNotContain("Question:", "tail");
        assertThat(DiagramSourceHelper.normalize(source)).contains("Question: Keep this text\n")
                .contains(" tail");
    }

    @Test
    public void addsViewBoxWhenNumericHeightPrecedesWidth() {
        assertThat(DiagramSourceHelper.extractSvg("<svg height='40' width='80'></svg>"))
                .contains("viewBox=\"0 0 80 40\"");
    }

    @Test
    public void extractsTikzWhenEscapedAndNormalizesSmartQuotesAndArrows() {
        final String source = "&lt;script type=&quot;text/tikz&quot;&gt;"
                + "\\begin{tikzpicture}\\node[ label=“A” ] {A}; –>\\end{tikzpicture}"
                + "&lt;/script&gt;";

        assertThat(DiagramSourceHelper.extractTikz(source))
                .contains("label=\"A\"")
                .contains("-->")
                .doesNotContain("<script");
    }
}
