package net.gsantner.markor.ai_assistant;

import android.content.Context;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class HtmlStateStorageHelper {
    static final int STATE_VERSION = 2;
    private static final String LOG_TAG = "HtmlStateStorage";
    private static final long MAX_STATE_BYTES = 10L * 1024L * 1024L;
    private static final String[] IGNORED_KEYS = {
            "markor-print-style",
            "print-invert",
            "invert-images",
            "show-watermark",
            "show-header"
    };
    private static final Object STORAGE_LOCK = new Object();

    interface WarningLogger {
        void warn(String message, Throwable cause);
    }

    static final class Entry {
        final String value;
        final long updatedAt;
        final boolean deleted;

        Entry(final String value, final long updatedAt, final boolean deleted) {
            this.value = value == null ? "" : value;
            this.updatedAt = Math.max(0L, updatedAt);
            this.deleted = deleted;
        }
    }

    static final class State {
        final long updatedAt;
        final String deviceId;
        final Map<String, Entry> entries;

        State(final long updatedAt, final String deviceId, final Map<String, Entry> entries) {
            this.updatedAt = Math.max(0L, updatedAt);
            this.deviceId = deviceId == null ? "" : deviceId;
            this.entries = new LinkedHashMap<>();
            if (entries != null) {
                for (Map.Entry<String, Entry> entry : entries.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null
                            && !isIgnoredKey(entry.getKey())) {
                        this.entries.put(entry.getKey(), entry.getValue());
                    }
                }
            }
        }
    }

    private final String deviceId;
    private final WarningLogger warningLogger;

    public HtmlStateStorageHelper(final Context context) {
        if (context == null) {
            throw new IllegalArgumentException("A context is required for HTML state storage.");
        }
        deviceId = new AiSettingsStore(context).getHtmlStateDeviceId();
        warningLogger = HtmlStateStorageHelper::logWarning;
    }

    HtmlStateStorageHelper(final String deviceId) {
        this(deviceId, HtmlStateStorageHelper::logWarning);
    }

    HtmlStateStorageHelper(final String deviceId, final WarningLogger warningLogger) {
        if (deviceId == null || deviceId.trim().isEmpty()) {
            throw new IllegalArgumentException("A device ID is required for HTML state storage.");
        }
        if (warningLogger == null) {
            throw new IllegalArgumentException("An HTML state warning logger is required.");
        }
        this.deviceId = deviceId.trim();
        this.warningLogger = warningLogger;
    }

    public static boolean isHtmlFile(final File file) {
        if (file == null) {
            return false;
        }
        final String name = file.getName().toLowerCase(Locale.ROOT);
        return name.endsWith(".html") || name.endsWith(".htm");
    }

    public static File sidecarFile(final File htmlFile) {
        if (!isHtmlFile(htmlFile)) {
            throw new IllegalArgumentException("An .html or .htm file is required.");
        }
        return new File(htmlFile.getAbsoluteFile().getParentFile(),
                htmlFile.getName() + ".state.json");
    }

    static boolean isHtmlStatePath(final String path) {
        if (path == null) {
            return false;
        }
        final String lowerPath = path.toLowerCase(Locale.ROOT);
        return lowerPath.endsWith(".html.state.json") || lowerPath.endsWith(".htm.state.json");
    }

    static boolean isIgnoredKey(final String key) {
        if (key == null) {
            return true;
        }
        final String normalized = key.toLowerCase(Locale.ROOT);
        if (normalized.startsWith("markor-")) {
            return true;
        }
        for (String ignoredKey : IGNORED_KEYS) {
            if (ignoredKey.equals(normalized)) {
                return true;
            }
        }
        return false;
    }

    public String loadStateJson(final File htmlFile) throws IOException {
        final State state = readState(htmlFile);
        return toJson(new State(state.updatedAt, deviceId, state.entries));
    }

    public State readState(final File htmlFile) throws IOException {
        final File sidecar = sidecarFile(htmlFile);
        synchronized (STORAGE_LOCK) {
            return readStateFile(sidecar);
        }
    }

    public void saveDeltaJson(final File htmlFile, final String deltaJson) throws IOException {
        if (deltaJson == null || deltaJson.isEmpty()) {
            throw new IOException("The HTML state update is empty.");
        }
        final State delta;
        try {
            delta = parseState(deltaJson, deviceId);
        } catch (JSONException exception) {
            throw new IOException("The HTML state update is invalid.", exception);
        }
        final File sidecar = sidecarFile(htmlFile);
        synchronized (STORAGE_LOCK) {
            final State current = readState(htmlFile);
            final State merged = HtmlStateMergeHelper.merge(current, delta);
            writeSidecarState(sidecar,
                    new State(merged.updatedAt, deviceId, merged.entries));
        }
    }

    byte[] mergeRemoteStateAndWrite(final File sidecar, final byte[] remoteBytes)
            throws IOException {
        if (sidecar == null || !isHtmlStatePath(sidecar.getName()) || remoteBytes == null) {
            throw new IllegalArgumentException("An HTML state sidecar and remote bytes are required.");
        }
        if (remoteBytes.length > MAX_STATE_BYTES) {
            throw new IOException("Remote HTML state sidecar exceeds the size limit.");
        }
        final State remote;
        try {
            remote = parseState(new String(remoteBytes, StandardCharsets.UTF_8), deviceId);
        } catch (JSONException exception) {
            throw new IOException("The remote HTML state sidecar is invalid.", exception);
        }
        synchronized (STORAGE_LOCK) {
            final State current = readStateFile(sidecar);
            final State merged = HtmlStateMergeHelper.merge(current, remote);
            final byte[] savedBytes;
            if (HtmlStateMergeHelper.hasSameData(merged, remote)) {
                savedBytes = toJson(remote).getBytes(StandardCharsets.UTF_8);
            } else {
                final State localDeviceState = new State(
                        merged.updatedAt, deviceId, merged.entries);
                savedBytes = toJson(localDeviceState).getBytes(StandardCharsets.UTF_8);
            }
            writeBytesAtomically(sidecar, savedBytes);
            return savedBytes;
        }
    }

    public void writeState(final File htmlFile, final State state) throws IOException {
        if (state == null) {
            throw new IOException("HTML state is not available.");
        }
        synchronized (STORAGE_LOCK) {
            writeSidecarState(sidecarFile(htmlFile),
                    new State(state.updatedAt, deviceId, state.entries));
        }
    }

    static State parseState(final String json, final String fallbackDeviceId)
            throws JSONException {
        final JSONObject root = new JSONObject(json);
        if (root.optInt("version", -1) != STATE_VERSION) {
            throw new JSONException("Unsupported HTML state schema version.");
        }
        final String parsedDeviceId = root.optString("deviceId", "").trim();
        final String stateDeviceId = parsedDeviceId.isEmpty()
                ? fallbackDeviceId : parsedDeviceId;
        final long updatedAt = Math.max(0L, root.optLong("updatedAt", 0L));
        final JSONObject serializedEntries = root.optJSONObject("entries");
        if (serializedEntries == null) {
            throw new JSONException("HTML state entries are missing.");
        }
        final Map<String, Entry> entries = new LinkedHashMap<>();
        final Iterator<String> keys = serializedEntries.keys();
        while (keys.hasNext()) {
            final String key = keys.next();
            if (isIgnoredKey(key)) {
                continue;
            }
            final JSONObject serializedEntry = serializedEntries.optJSONObject(key);
            if (serializedEntry == null) {
                continue;
            }
            entries.put(key, new Entry(serializedEntry.optString("value", ""),
                    serializedEntry.optLong("updatedAt", updatedAt),
                    serializedEntry.optBoolean("deleted", false)));
        }
        return new State(updatedAt, stateDeviceId, entries);
    }

    static String toJson(final State state) throws IOException {
        if (state == null) {
            throw new IOException("HTML state is not available.");
        }
        final JSONObject root = new JSONObject();
        final JSONObject entries = new JSONObject();
        long updatedAt = state.updatedAt;
        try {
            for (Map.Entry<String, Entry> item : state.entries.entrySet()) {
                if (isIgnoredKey(item.getKey())) {
                    continue;
                }
                final Entry entry = item.getValue();
                final JSONObject serializedEntry = new JSONObject();
                serializedEntry.put("value", entry.value);
                serializedEntry.put("updatedAt", entry.updatedAt);
                serializedEntry.put("deleted", entry.deleted);
                entries.put(item.getKey(), serializedEntry);
                updatedAt = Math.max(updatedAt, entry.updatedAt);
            }
            root.put("version", STATE_VERSION);
            root.put("updatedAt", updatedAt);
            root.put("deviceId", state.deviceId.isEmpty() ? "dev_unknown" : state.deviceId);
            root.put("entries", entries);
        } catch (JSONException exception) {
            throw new IOException("Could not encode HTML localStorage state.", exception);
        }
        return root.toString();
    }

    private State emptyState() {
        return new State(0L, deviceId, new LinkedHashMap<String, Entry>());
    }

    private State readStateFile(final File sidecar) throws IOException {
        if (!sidecar.isFile()) {
            return emptyState();
        }
        try {
            return parseState(new String(readLimited(sidecar), StandardCharsets.UTF_8), deviceId);
        } catch (JSONException exception) {
            warningLogger.warn("Ignoring corrupted HTML state sidecar: "
                    + sidecar.getName(), exception);
            return emptyState();
        }
    }

    private static byte[] readLimited(final File file) throws IOException {
        if (file.length() > MAX_STATE_BYTES) {
            throw new IOException("HTML state sidecar exceeds the size limit.");
        }
        try (FileInputStream input = new FileInputStream(file);
                ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            final byte[] buffer = new byte[8192];
            long total = 0L;
            int count;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > MAX_STATE_BYTES) {
                    throw new IOException("HTML state sidecar exceeds the size limit.");
                }
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    private static void writeSidecarState(final File sidecar, final State state)
            throws IOException {
        final byte[] bytes = toJson(state).getBytes(StandardCharsets.UTF_8);
        writeBytesAtomically(sidecar, bytes);
    }

    private static void writeBytesAtomically(final File sidecar, final byte[] bytes)
            throws IOException {
        if (bytes.length > MAX_STATE_BYTES) {
            throw new IOException("HTML state sidecar exceeds the size limit.");
        }
        final File parent = sidecar.getParentFile();
        if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) {
            throw new IOException("Could not create the HTML state folder.");
        }
        final File temporary = new File(parent,
                "." + sidecar.getName() + ".tmp-" + UUID.randomUUID());
        try {
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                output.write(bytes);
                output.getFD().sync();
            }
            if (!temporary.renameTo(sidecar)) {
                throw new IOException("Could not atomically replace the HTML state sidecar.");
            }
        } finally {
            if (temporary.exists() && !temporary.delete()) {
                logWarning("Could not remove a temporary HTML state file.", null);
            }
        }
    }

    private static void logWarning(final String message, final Throwable cause) {
        Log.w(LOG_TAG, message, cause);
    }
}
