package net.gsantner.markor.ai_assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.io.IOException;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class AiAnnotationStoreTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void sidecarFileUsesNotePathAndAnnotationSuffix() {
        final File noteFile = new File(temporaryFolder.getRoot(), "Polity.md");

        assertThat(AiAnnotationStore.sidecarFile(noteFile).getName())
                .isEqualTo("Polity.md.annot.json");
    }

    @Test
    public void savesAndLoadsAnnotationJson() throws Exception {
        final File noteFile = temporaryFolder.newFile("Polity.md");
        final String json = "{\"version\":1,\"baseWidth\":1000,\"baseHeight\":800,"
                + "\"items\":[{\"id\":\"stroke-1\",\"type\":\"pen\",\"color\":\"#E53935\","
                + "\"strokeWidth\":0.003,\"opacity\":1,\"points\":[[0.1,0.2],[0.4,0.5]]}]}";

        AiAnnotationStore.saveJson(noteFile, json);

        assertThat(AiAnnotationStore.sidecarFile(noteFile)).isFile();
        assertThat(AiAnnotationStore.loadJson(noteFile)).isEqualTo(json);
    }

    @Test
    public void savesTextWithEscapedJsonContent() throws Exception {
        final File noteFile = temporaryFolder.newFile("Polity.md");
        final String json = "{\"version\":1,\"baseWidth\":1000,\"baseHeight\":800,"
                + "\"items\":[{\"id\":\"label-1\",\"type\":\"text\",\"color\":\"#E53935\","
                + "\"strokeWidth\":0.003,\"opacity\":1,\"points\":[[0.1,0.2]],"
                + "\"text\":\"First line\\n\\\"quoted\\\"\",\"fontSize\":0.024}]}";

        AiAnnotationStore.saveJson(noteFile, json);

        assertThat(AiAnnotationStore.loadJson(noteFile)).isEqualTo(json);
    }

    @Test
    public void rejectsMalformedAnnotationJson() throws Exception {
        final File noteFile = temporaryFolder.newFile("Polity.md");

        assertThatThrownBy(() -> AiAnnotationStore.saveJson(noteFile, "not JSON"))
                .isInstanceOf(IOException.class);
        assertThat(AiAnnotationStore.sidecarFile(noteFile)).doesNotExist();
    }

    @Test
    public void deletesSidecarWhenNoItemsRemain() throws Exception {
        final File noteFile = temporaryFolder.newFile("Polity.md");
        final String withItem = "{\"version\":1,\"baseWidth\":1000,\"baseHeight\":800,"
                + "\"items\":[{\"id\":\"stroke-1\",\"type\":\"line\",\"color\":\"#E53935\","
                + "\"strokeWidth\":0.003,\"opacity\":1,\"points\":[[0.1,0.2],[0.4,0.5]]}]}";
        AiAnnotationStore.saveJson(noteFile, withItem);
        final File sidecar = AiAnnotationStore.sidecarFile(noteFile);
        assertThat(sidecar).isFile();

        AiAnnotationStore.saveJson(noteFile,
                "{\"version\":1,\"baseWidth\":1000,\"baseHeight\":800,\"items\":[]}");

        assertThat(sidecar).doesNotExist();
    }
}
