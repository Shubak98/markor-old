package net.gsantner.markor.ai_assistant;

import static org.assertj.core.api.Assertions.assertThat;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

public class HtmlStateSyncTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void storageResolvesHiddenHtmlAndHtmSidecarsAndWritesAtomically() throws Exception {
        final File html = temporaryFolder.newFile("biology_quiz.html");
        final File htm = temporaryFolder.newFile("flashcards.htm");
        final HtmlStateStorageHelper storage = new HtmlStateStorageHelper("dev_tablet");
        final Map<String, HtmlStateStorageHelper.Entry> entries = new LinkedHashMap<>();
        entries.put("progress", new HtmlStateStorageHelper.Entry("{\"q1\":\"A\"}", 100L, false));
        storage.writeState(html, new HtmlStateStorageHelper.State(100L, "dev_tablet", entries));

        assertThat(HtmlStateStorageHelper.sidecarFile(html).getName())
                .isEqualTo(".biology_quiz.html.state.json");
        assertThat(HtmlStateStorageHelper.sidecarFile(htm).getName())
                .isEqualTo(".flashcards.htm.state.json");
        assertThat(storage.readState(html).entries.get("progress").value)
                .isEqualTo("{\"q1\":\"A\"}");
        assertThat(html.getParentFile().list((directory, name) ->
                name.startsWith("..biology_quiz.html.state.json.tmp-"))).isEmpty();
    }

    @Test
    public void storageMigratesLegacyVisibleSidecarToHiddenPath() throws Exception {
        final File html = temporaryFolder.newFile("biology_quiz.html");
        final File legacy = HtmlStateStorageHelper.legacySidecarFile(html);
        final File hidden = HtmlStateStorageHelper.sidecarFile(html);
        final HtmlStateStorageHelper storage = new HtmlStateStorageHelper("dev_tablet");
        final String legacyJson = stateJson("dev_tablet", 100L, "progress", "{\"q1\":\"A\"}");
        try (FileOutputStream output = new FileOutputStream(legacy)) {
            output.write(legacyJson.getBytes(StandardCharsets.UTF_8));
        }

        assertThat(storage.readState(html).entries.get("progress").value)
                .isEqualTo("{\"q1\":\"A\"}");
        assertThat(hidden.isFile()).isTrue();
        assertThat(legacy.exists()).isFalse();
    }

    @Test
    public void storageWritesHiddenSidecarAndRemovesLeftoverLegacyFile() throws Exception {
        final File html = temporaryFolder.newFile("quiz.html");
        final File legacy = HtmlStateStorageHelper.legacySidecarFile(html);
        final HtmlStateStorageHelper storage = new HtmlStateStorageHelper("dev_phone");
        try (FileOutputStream output = new FileOutputStream(legacy)) {
            output.write("legacy".getBytes(StandardCharsets.UTF_8));
        }
        storage.writeState(html, state("dev_phone", 100L,
                "answers", new HtmlStateStorageHelper.Entry("A", 100L, false)));

        assertThat(HtmlStateStorageHelper.sidecarFile(html).isFile()).isTrue();
        assertThat(legacy.exists()).isFalse();
        assertThat(storage.readState(html).entries.get("answers").value).isEqualTo("A");
    }

    @Test
    public void storageFiltersMarkorUiKeysAndRecoversMissingOrCorruptFiles() throws Exception {
        final File html = temporaryFolder.newFile("quiz.html");
        final HtmlStateStorageHelper storage = new HtmlStateStorageHelper(
                "dev_phone", (message, cause) -> { });

        assertThat(storage.readState(html).entries).isEmpty();

        final Map<String, HtmlStateStorageHelper.Entry> entries = new LinkedHashMap<>();
        entries.put("answers", new HtmlStateStorageHelper.Entry("{}", 10L, false));
        entries.put("markor-print-style", new HtmlStateStorageHelper.Entry("bad", 10L, false));
        entries.put("PRINT-INVERT", new HtmlStateStorageHelper.Entry("bad", 10L, false));
        entries.put("markor-private-setting", new HtmlStateStorageHelper.Entry("bad", 10L, false));
        storage.writeState(html, new HtmlStateStorageHelper.State(10L, "dev_phone", entries));
        final JSONObject serialized = new JSONObject(storage.loadStateJson(html));
        final JSONObject savedEntries = serialized.getJSONObject("entries");
        assertThat(savedEntries.has("answers")).isTrue();
        assertThat(savedEntries.has("markor-print-style")).isFalse();
        assertThat(savedEntries.has("PRINT-INVERT")).isFalse();
        assertThat(savedEntries.has("markor-private-setting")).isFalse();

        try (FileOutputStream output = new FileOutputStream(
                HtmlStateStorageHelper.sidecarFile(html))) {
            output.write("{broken".getBytes(StandardCharsets.UTF_8));
        }
        assertThat(storage.readState(html).entries).isEmpty();
    }

    @Test
    public void mergeKeepsDisjointKeysAndNewerDeletionTombstones() throws Exception {
        final HtmlStateStorageHelper.State tablet = state("dev_tablet", 100L,
                "answers", new HtmlStateStorageHelper.Entry("tablet", 100L, false),
                "removed", new HtmlStateStorageHelper.Entry("old value", 80L, false));
        final HtmlStateStorageHelper.State phone = state("dev_phone", 120L,
                "bookmarks", new HtmlStateStorageHelper.Entry("phone", 120L, false),
                "removed", new HtmlStateStorageHelper.Entry("", 120L, true));

        final HtmlStateStorageHelper.State merged = HtmlStateMergeHelper.merge(tablet, phone);

        assertThat(merged.entries.keySet()).contains("answers", "bookmarks", "removed");
        assertThat(merged.entries.get("removed").deleted).isTrue();
        assertThat(merged.entries.get("bookmarks").value).isEqualTo("phone");
    }

    @Test
    public void syncingRemoteSidecarMergesAgainstLatestLocalState() throws Exception {
        final File html = temporaryFolder.newFile("quiz.html");
        final HtmlStateStorageHelper storage = new HtmlStateStorageHelper("dev_tablet");
        storage.writeState(html, state("dev_tablet", 100L,
                "tablet-answer", new HtmlStateStorageHelper.Entry("A", 100L, false)));
        final String remoteJson = stateJson("dev_phone", 120L,
                "phone-answer", "B");

        final byte[] mergedBytes = storage.mergeRemoteStateAndWrite(
                HtmlStateStorageHelper.sidecarFile(html),
                remoteJson.getBytes(StandardCharsets.UTF_8));
        final HtmlStateStorageHelper.State merged = storage.readState(html);

        assertThat(merged.deviceId).isEqualTo("dev_tablet");
        assertThat(merged.entries.keySet()).contains("tablet-answer", "phone-answer");
        assertThat(new String(mergedBytes, StandardCharsets.UTF_8))
                .isEqualTo(storage.loadStateJson(html));
    }

    @Test
    public void mergePreservesConcurrentQuizAnswersAndDeduplicatesBookmarks() throws Exception {
        final JSONObject tabletAnswers = new JSONObject()
                .put("q1", "A").put("q2", "B").put("q3", "C")
                .put("q4", "D").put("q5", "A");
        final JSONObject phoneAnswers = new JSONObject()
                .put("q2", "B").put("q6", "C").put("q7", "D").put("q8", "A");
        final JSONObject tabletQuiz = new JSONObject()
                .put("answers", tabletAnswers)
                .put("bookmarks", new JSONArray().put("q2").put("q3"))
                .put("wrongIds", new JSONArray().put("q1"))
                .put("score", 3);
        final JSONObject phoneQuiz = new JSONObject()
                .put("answers", phoneAnswers)
                .put("bookmarks", new JSONArray().put("q3").put("q7"))
                .put("wrongIds", new JSONArray().put("q6"))
                .put("score", 5);
        final String tabletJson = stateJson("dev_tablet", 100L, "quiz", tabletQuiz.toString());
        final String phoneJson = stateJson("dev_phone", 120L, "quiz", phoneQuiz.toString());

        final HtmlStateStorageHelper.State merged =
                HtmlStateMergeHelper.mergeJson(tabletJson, phoneJson, "dev_tablet");
        final JSONObject quiz = new JSONObject(merged.entries.get("quiz").value);

        assertThat(quiz.getJSONObject("answers").length()).isEqualTo(8);
        assertThat(quiz.getJSONObject("answers").getString("q1")).isEqualTo("A");
        assertThat(quiz.getJSONObject("answers").getString("q8")).isEqualTo("A");
        assertThat(quiz.getJSONArray("bookmarks").length()).isEqualTo(3);
        assertThat(quiz.getJSONArray("wrongIds").length()).isEqualTo(2);
        assertThat(quiz.getInt("score")).isEqualTo(5);
    }

    @Test
    public void mergeUsesNewerTimestampForPlainScalarAndEqualTimeDeletionDoesNotWin()
            throws Exception {
        final HtmlStateStorageHelper.State tablet = state("dev_tablet", 100L,
                "plain", new HtmlStateStorageHelper.Entry("tablet value", 200L, false),
                "same-time", new HtmlStateStorageHelper.Entry("keep", 300L, false));
        final HtmlStateStorageHelper.State phone = state("dev_phone", 100L,
                "plain", new HtmlStateStorageHelper.Entry("phone value", 201L, false),
                "same-time", new HtmlStateStorageHelper.Entry("", 300L, true));

        final HtmlStateStorageHelper.State merged = HtmlStateMergeHelper.merge(tablet, phone);

        assertThat(merged.entries.get("plain").value).isEqualTo("phone value");
        assertThat(merged.entries.get("same-time").deleted).isFalse();
    }

    @Test
    public void shimInjectorHandlesStandardUppercaseAndMissingHead() {
        final String shim = "<script>stateShim();</script>";
        final String standard = HtmlStateScriptInjector.injectAtHeadStart(
                "<html><head><script>quiz();</script></head></html>", shim);
        final String uppercase = HtmlStateScriptInjector.injectAtHeadStart(
                "<HTML><HEAD class='x'><script>quiz();</script></HEAD></HTML>", shim);
        final String missingHead = HtmlStateScriptInjector.injectAtHeadStart(
                "<html><body><script>quiz();</script></body></html>", shim);
        final String doctypeWithoutHead = HtmlStateScriptInjector.injectAtHeadStart(
                "<!DOCTYPE html><body><script>quiz();</script></body>", shim);

        assertThat(standard.indexOf(shim)).isLessThan(standard.indexOf("quiz();"));
        assertThat(uppercase.indexOf(shim)).isLessThan(uppercase.indexOf("quiz();"));
        assertThat(missingHead.indexOf("<head>" + shim)).isLessThan(missingHead.indexOf("quiz();"));
        assertThat(doctypeWithoutHead.startsWith("<!DOCTYPE html>")).isTrue();
        assertThat(doctypeWithoutHead.indexOf(shim))
                .isLessThan(doctypeWithoutHead.indexOf("quiz();"));
    }

    @Test
    public void htmlFilesAndStateSidecarsAreSyncable() {
        assertThat(GitHubNotesSyncHelper.isSyncablePath("biology.html")).isTrue();
        assertThat(GitHubNotesSyncHelper.isSyncablePath("flashcards.htm")).isTrue();
        assertThat(GitHubNotesSyncHelper.isSyncablePath("biology.html.state.json")).isTrue();
        assertThat(GitHubNotesSyncHelper.isSyncablePath("flashcards.htm.state.json")).isTrue();
        assertThat(GitHubNotesSyncHelper.isSyncablePath(".biology_quiz.html.state.json")).isTrue();
        assertThat(GitHubNotesSyncHelper.isSyncablePath(".flashcards.htm.state.json")).isTrue();
        assertThat(HtmlStateStorageHelper.isHtmlStatePath(".biology_quiz.html.state.json")).isTrue();
        assertThat(GitHubNotesSyncHelper.isSyncablePath(".git/config")).isFalse();
        assertThat(GitHubNotesSyncHelper.isSyncablePath(".DS_Store")).isFalse();
        assertThat(GitHubNotesSyncHelper.isSyncablePath(".unrelated")).isFalse();
    }

    private static HtmlStateStorageHelper.State state(final String deviceId,
            final long updatedAt, final Object... keyValuePairs) {
        final Map<String, HtmlStateStorageHelper.Entry> entries = new LinkedHashMap<>();
        for (int index = 0; index < keyValuePairs.length; index += 2) {
            entries.put((String) keyValuePairs[index],
                    (HtmlStateStorageHelper.Entry) keyValuePairs[index + 1]);
        }
        return new HtmlStateStorageHelper.State(updatedAt, deviceId, entries);
    }

    private static String stateJson(final String deviceId, final long updatedAt,
            final String key, final String value) throws Exception {
        final JSONObject entry = new JSONObject()
                .put("value", value).put("updatedAt", updatedAt).put("deleted", false);
        return new JSONObject().put("version", HtmlStateStorageHelper.STATE_VERSION)
                .put("updatedAt", updatedAt).put("deviceId", deviceId)
                .put("entries", new JSONObject().put(key, entry)).toString();
    }
}
