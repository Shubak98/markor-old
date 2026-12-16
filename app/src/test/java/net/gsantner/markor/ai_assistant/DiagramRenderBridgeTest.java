package net.gsantner.markor.ai_assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.Test;

public class DiagramRenderBridgeTest {
    @Test
    public void wrapsBareFactorTreeTikzAndAddsStandardPreamble() {
        final String document = DiagramRenderBridge.wrapTexDocument(
                "\\begin{tikzpicture}\n"
                        + "\\node {Root} child { node {A} } child { node {B} };\n"
                        + "\\end{tikzpicture}");

        assertThat(document).startsWith("\\documentclass[dvisvgm,border=4pt]{standalone}");
        assertThat(document).contains("\\usepackage{tikz}", "\\usepackage{amsmath,amssymb}")
                .contains("\\usetikzlibrary{arrows.meta,positioning,calc,trees,shapes.geometric,"
                        + "decorations.pathreplacing,angles,quotes}")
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
                        + "decorations.pathreplacing,angles,quotes}")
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
    }
}
