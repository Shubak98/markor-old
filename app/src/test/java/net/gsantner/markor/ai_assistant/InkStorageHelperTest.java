package net.gsantner.markor.ai_assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class InkStorageHelperTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void resolvesMdInkJsonSidecarBesideTheNote() throws Exception {
        final File note = temporaryFolder.newFile("Polity.md");

        assertThat(InkStorageHelper.sidecarFile(note).getName())
                .isEqualTo("Polity.md.ink.json");
    }

    @Test
    public void rejectsUnsafeOrNonMarkdownNotePaths() throws Exception {
        final File note = temporaryFolder.newFile("Polity.md");

        assertThatThrownBy(() -> InkStorageHelper.sidecarFile(
                new File(temporaryFolder.getRoot(), "notes.txt")))
                .isInstanceOf(IOException.class);
        assertThatThrownBy(() -> InkStorageHelper.sidecarFile(
                new File(temporaryFolder.getRoot(), "../outside.md")))
                .isInstanceOf(IOException.class);
        assertThat(InkStorageHelper.sidecarFile(note).getParentFile().getCanonicalFile())
                .isEqualTo(temporaryFolder.getRoot().getCanonicalFile());
    }

    @Test
    public void atomicallyRoundTripsCanvasStrokesAndBlockAnchors() throws Exception {
        final File note = temporaryFolder.newFile("Polity.md");
        final String json = "{\"version\":1,\"canvasWidth\":794,\"strokes\":[{"
                + "\"id\":\"s_1734150000_1\",\"tool\":\"pen\",\"color\":\"#E53935\","
                + "\"width\":3,\"opacity\":1.0,\"anchor\":{\"tag\":\"H2\",\"index\":2,"
                + "\"textHash\":\"a1b2c3\",\"offsetY\":42.5},"
                + "\"points\":[[120.4,310.2],[122.0,311.8]]}]}";

        InkStorageHelper.saveJson(note, json);

        final JSONObject loaded = new JSONObject(InkStorageHelper.loadJson(note));
        assertThat(loaded.getInt("canvasWidth")).isEqualTo(794);
        final JSONObject stroke = loaded.getJSONArray("strokes").getJSONObject(0);
        assertThat(stroke.getString("tool")).isEqualTo("pen");
        assertThat(stroke.getString("color")).isEqualTo("#E53935");
        assertThat(stroke.getDouble("width")).isEqualTo(3);
        assertThat(stroke.getDouble("opacity")).isEqualTo(1);
        assertThat(stroke.getJSONObject("anchor").getString("tag")).isEqualTo("H2");
        assertThat(stroke.getJSONObject("anchor").getInt("index")).isEqualTo(2);
        assertThat(stroke.getJSONObject("anchor").getString("textHash")).isEqualTo("a1b2c3");
        assertThat(stroke.getJSONObject("anchor").getDouble("offsetY")).isEqualTo(42.5);
        final JSONArray point = stroke.getJSONArray("points").getJSONArray(1);
        assertThat(point.getDouble(0)).isEqualTo(122.0);
        assertThat(point.getDouble(1)).isEqualTo(311.8);
        assertThat(InkStorageHelper.sidecarFile(note)).isFile();
    }

    @Test
    public void missingInkLoadsAsAnEmptyCanvasAndCorruptInkFailsGracefully() throws Exception {
        final File note = temporaryFolder.newFile("Polity.md");

        assertThat(new JSONObject(InkStorageHelper.loadJson(note))
                .getJSONArray("strokes").length()).isEqualTo(0);
        try (FileOutputStream output =
                new FileOutputStream(InkStorageHelper.sidecarFile(note))) {
            output.write("{not json".getBytes(Charset.forName("UTF-8")));
        }

        assertThatThrownBy(() -> InkStorageHelper.loadJson(note))
                .isInstanceOf(IOException.class);
    }
}
