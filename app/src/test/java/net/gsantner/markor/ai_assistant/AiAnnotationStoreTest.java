package net.gsantner.markor.ai_assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;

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
                .isEqualTo("Polity.md.ink.json");
    }

    @Test
    public void identifiesAnnotationFileNamesCaseInsensitively() {
        assertThat(AiAnnotationStore.isAnnotationFile(
                new File(temporaryFolder.getRoot(), "Polity.md.ANNOT"))).isTrue();
        assertThat(AiAnnotationStore.isAnnotationFileName("Polity.md.ink.json")).isTrue();
        assertThat(AiAnnotationStore.isAnnotationFileName("Polity.md.annot")).isFalse();
        assertThat(AiAnnotationStore.isLegacyAnnotationFileName("Polity.md.ANNOT"))
                .isTrue();
        assertThat(AiAnnotationStore.isLegacyAnnotationFileName("Polity.md.ANNOT.JSON"))
                .isTrue();
        assertThat(AiAnnotationStore.isAnnotationFileName(null)).isFalse();
    }

    @Test
    public void savesAndLoadsAnnotationJson() throws Exception {
        final File noteFile = temporaryFolder.newFile("Polity.md");
        final String json = "{\"version\":1,\"canvasWidth\":1200,\"baseWidth\":1200,"
                + "\"baseHeight\":800,"
                + "\"items\":[{\"id\":\"stroke-1\",\"type\":\"brush\",\"color\":\"#E53935\","
                + "\"strokeWidth\":0.003,\"opacity\":1,\"points\":[[0.1,0.2],[0.4,0.5]]}]}";

        AiAnnotationStore.saveJson(noteFile, json);

        assertThat(AiAnnotationStore.sidecarFile(noteFile)).isFile();
        final String loaded = AiAnnotationStore.loadJson(noteFile);
        assertThat(loaded).isEqualTo(json);
        assertThat(loaded).contains("\"canvasWidth\":1200");
        assertThat(loaded).contains("\"type\":\"brush\"");
    }

    @Test
    public void loadsLegacyNormalizedCoordinatesWithoutEmMetadata() throws Exception {
        final File noteFile = temporaryFolder.newFile("Legacy.md");
        final String json = "{\"version\":1,\"baseWidth\":1000,\"baseHeight\":800,"
                + "\"items\":[{\"id\":\"legacy-stroke\",\"type\":\"pen\","
                + "\"color\":\"#E53935\",\"strokeWidth\":0.003,\"opacity\":1,"
                + "\"points\":[[0.1,0.2],[0.4,0.5]]}]}";
        try (FileOutputStream output =
                new FileOutputStream(AiAnnotationStore.sidecarFile(noteFile))) {
            output.write(json.getBytes(Charset.forName("UTF-8")));
        }

        assertThat(AiAnnotationStore.loadJson(noteFile)).isEqualTo(json);
    }

    @Test
    public void preservesBlockAnchoredCoordinatesAndFontMetadata() throws Exception {
        final File noteFile = temporaryFolder.newFile("Anchored.md");
        final String json = "{\"version\":1,\"baseWidth\":1000,\"baseHeight\":800,"
                + "\"items\":[{\"id\":\"anchored-1\",\"type\":\"pen\","
                + "\"color\":\"#E53935\",\"strokeWidth\":0.003,\"opacity\":1,"
                + "\"anchorIndex\":2,\"anchorTag\":\"p\","
                + "\"anchorTextPrefix\":\"Anchored note text\",\"baseFontSize\":16,"
                + "\"points\":[{\"nx\":0.12,\"ny\":0.24,\"rx\":0.5,\"ry\":0.75}]}]}";

        AiAnnotationStore.saveJson(noteFile, json);

        assertThat(AiAnnotationStore.loadJson(noteFile)).isEqualTo(json);
    }

    @Test
    public void preservesCharacterAnchoredUniformEmCoordinates() throws Exception {
        final File noteFile = temporaryFolder.newFile("CharacterAnchored.md");
        final String json = "{\"version\":1,\"coordMode\":\"em_anchored\","
                + "\"baseWidth\":1000,\"baseHeight\":800,\"items\":[{\"id\":\"em-stroke\","
                + "\"type\":\"pen\",\"coordMode\":\"em_anchored\",\"color\":\"#E53935\","
                + "\"strokeWidth\":0.003,\"strokeWidthEm\":0.1875,\"opacity\":1,"
                + "\"anchorIndex\":0,\"anchorTag\":\"p\","
                + "\"anchorTextPrefix\":\"Character anchored paragraph\","
                + "\"textNodeIndex\":1,\"charOffset\":4,\"baseFontSize\":16,"
                + "\"points\":[{\"nx\":0.12,\"ny\":0.24,\"dxEm\":1.25,\"dyEm\":-0.5,"
                + "\"pressure\":0.7}]}]}";

        AiAnnotationStore.saveJson(noteFile, json);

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
    public void rejectsInvalidCanonicalCanvasWidths() throws Exception {
        final File noteFile = temporaryFolder.newFile("Polity.md");
        final String json = "{\"version\":1,\"canvasWidth\":0,\"baseWidth\":1000,"
                + "\"baseHeight\":800,\"items\":[]}";

        assertThatThrownBy(() -> AiAnnotationStore.saveJson(noteFile, json))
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

    @Test
    public void deletesCurrentAndLegacyCompanionFiles() throws Exception {
        final File noteFile = temporaryFolder.newFile("Polity.md");
        final File currentSidecar = AiAnnotationStore.sidecarFile(noteFile);
        final File legacySidecar = new File(noteFile.getPath() + ".annot");
        final File olderLegacySidecar = new File(noteFile.getPath() + ".annot.json");
        assertThat(currentSidecar.createNewFile()).isTrue();
        assertThat(legacySidecar.createNewFile()).isTrue();
        assertThat(olderLegacySidecar.createNewFile()).isTrue();

        AiAnnotationStore.deleteCompanionAnnotation(noteFile);

        assertThat(currentSidecar).doesNotExist();
        assertThat(legacySidecar).doesNotExist();
        assertThat(olderLegacySidecar).doesNotExist();
    }

    @Test
    public void movesCompanionAnnotationWithRenamedNote() throws Exception {
        final File oldNote = temporaryFolder.newFile("Polity.md");
        final File newNote = new File(temporaryFolder.getRoot(), "History.md");
        final String json = "{\"version\":1,\"baseWidth\":1000,\"baseHeight\":800,"
                + "\"items\":[{\"id\":\"stroke-1\",\"type\":\"pen\",\"color\":\"#E53935\","
                + "\"strokeWidth\":0.003,\"opacity\":1,\"points\":[[0.1,0.2]]}]}";
        AiAnnotationStore.saveJson(oldNote, json);

        AiAnnotationStore.moveOrRenameCompanionAnnotation(oldNote, newNote);

        assertThat(AiAnnotationStore.sidecarFile(oldNote)).doesNotExist();
        assertThat(AiAnnotationStore.loadJson(newNote)).isEqualTo(json);
    }

    @Test
    public void migratesLegacyJsonExtensionWhenLoading() throws Exception {
        final File noteFile = temporaryFolder.newFile("Polity.md");
        final File legacySidecar = new File(noteFile.getPath() + ".annot.json");
        final String json = "{\"version\":1,\"baseWidth\":1000,\"baseHeight\":800,"
                + "\"items\":[{\"id\":\"stroke-1\",\"type\":\"pen\",\"color\":\"#E53935\","
                + "\"strokeWidth\":0.003,\"opacity\":1,\"points\":[[0.1,0.2]]}]}";
        try (FileOutputStream output = new FileOutputStream(legacySidecar)) {
            output.write(json.getBytes(Charset.forName("UTF-8")));
        }

        assertThat(AiAnnotationStore.loadJson(noteFile)).isEqualTo(json);

        assertThat(AiAnnotationStore.sidecarFile(noteFile)).isFile();
        assertThat(legacySidecar).doesNotExist();
    }

    @Test
    public void migratesLegacyAnnotSidecarWhenLoading() throws Exception {
        final File noteFile = temporaryFolder.newFile("Polity.md");
        final File legacySidecar = new File(noteFile.getPath() + ".annot");
        final String json = "{\"version\":1,\"canvasWidth\":794,\"baseWidth\":794,"
                + "\"baseHeight\":900,\"items\":[{\"id\":\"stroke-1\",\"type\":\"pen\","
                + "\"color\":\"#E53935\",\"strokeWidth\":0.003,\"opacity\":1,"
                + "\"points\":[[0.1,0.2]]}]}";
        try (FileOutputStream output = new FileOutputStream(legacySidecar)) {
            output.write(json.getBytes(Charset.forName("UTF-8")));
        }

        assertThat(AiAnnotationStore.loadJson(noteFile)).isEqualTo(json);
        assertThat(AiAnnotationStore.sidecarFile(noteFile)).isFile();
        assertThat(legacySidecar).doesNotExist();
    }

    @Test
    public void annotationSidecarsRemainGitHubSyncable() {
        assertThat(GitHubNotesSyncHelper.isSyncablePath("Polity.md.ink.json")).isTrue();
    }
}
