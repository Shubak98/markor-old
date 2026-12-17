package net.gsantner.markor.ai_assistant;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.Test;

public class DiagramScriptInjectorTest {
    @Test
    public void removesInlineAndSiblingTikzScriptMarkers() {
        final String script = DiagramScriptInjector.getScript();

        assertThat(script).contains(
                "getRawTikzBlocksJson()",
                "preferredTikzSource(dom)",
                "(?:<script\\b(?=[^>]*\\btype\\s*=\\s*[\"']?text\\/tikz[\"']?)[^>]*>\\s*)?",
                "(?:\\s*<\\/script\\s*>)?",
                "function removeScriptMarkerSiblings(box,removeOpening,removeClosing)",
                "function isTikzScriptOpen(el)",
                "function isScriptClose(el)",
                "function cleanupOrphanTikzMarkers()",
                "function markerText(el)",
                "value=value.replace(/[“”]/g,'\"').replace(/[‘’]/g,\"'\")",
                "removeScriptMarkerSiblings(box,found.opening,found.closing);",
                ".markor-tikz-loading{display:none!important;}",
                "box.classList.add('markor-tikz-loading')",
                "box.classList.remove('markor-tikz-loading')");
    }
}
