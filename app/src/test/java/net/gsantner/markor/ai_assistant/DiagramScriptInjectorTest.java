package net.gsantner.markor.ai_assistant;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.Test;

public class DiagramScriptInjectorTest {
    @Test
    public void removesInlineAndSiblingTikzScriptMarkers() {
        final String script = DiagramScriptInjector.getScript();

        assertThat(script).contains(
                "(?:<script\\s+type\\s*=\\s*[\"']?text\\/tikz[\"']?\\s*>[ \\t]*)?",
                "(?:[ \\t]*<\\/script\\s*>)?",
                "function removeScriptMarkerSiblings(box)",
                "previous.textContent||'').trim()",
                "next.textContent||'').trim()",
                "removeScriptMarkerSiblings(box);");
    }
}
