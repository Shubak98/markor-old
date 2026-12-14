package net.gsantner.markor.ai_assistant;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;

public final class InkStorageHelper {
    private static final int MAX_JSON_BYTES = 16 * 1024 * 1024;
    private static final int MAX_STROKES = 5000;
    private static final int MAX_POINTS_PER_STROKE = 50000;
    private static final int MAX_CANVAS_WIDTH = 8192;
    private static final String EMPTY_DOCUMENT =
            "{\"version\":1,\"canvasWidth\":794,\"strokes\":[]}";
    private static final String[] STROKE_TOOLS = {"pen", "highlighter"};
    private static final String[] ANCHOR_TAGS = {
            "H1", "H2", "H3", "H4", "H5", "H6", "P", "LI", "PRE", "TABLE", ".KATEX-DISPLAY"
    };
    private static final Charset UTF_8 = Charset.forName("UTF-8");

    private InkStorageHelper() {
    }

    public static File sidecarFile(final File noteFile) throws IOException {
        final File note = requireNoteFile(noteFile);
        return new File(note.getPath() + ".ink.json");
    }

    public static String loadJson(final File noteFile) throws IOException {
        final File sidecar = sidecarFile(noteFile);
        if (!sidecar.isFile()) {
            return EMPTY_DOCUMENT;
        }
        ensureSafeSidecar(sidecar);
        if (sidecar.length() > MAX_JSON_BYTES) {
            throw new IOException("The ink sidecar exceeds the supported size limit.");
        }
        final byte[] bytes;
        try (FileInputStream input = new FileInputStream(sidecar);
                ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            final byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (output.size() + count > MAX_JSON_BYTES) {
                    throw new IOException("The ink sidecar exceeds the supported size limit.");
                }
                output.write(buffer, 0, count);
            }
            bytes = output.toByteArray();
        }
        return validateJson(new String(bytes, UTF_8));
    }

    public static void saveJson(final File noteFile, final String json) throws IOException {
        final File note = requireNoteFile(noteFile);
        if (json == null || json.getBytes(UTF_8).length > MAX_JSON_BYTES) {
            throw new IOException("The ink data is missing or exceeds the supported size limit.");
        }
        final String normalized = validateJson(json);
        final File sidecar = new File(note.getPath() + ".ink.json");
        ensureSafeSidecar(sidecar);
        final File parent = sidecar.getAbsoluteFile().getParentFile();
        final File temporary = File.createTempFile(".markor-ink-", ".tmp", parent);
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(normalized.getBytes(UTF_8));
            output.getFD().sync();
        } catch (IOException exception) {
            deleteTemporaryFile(temporary, exception);
            throw exception;
        }
        if (!temporary.renameTo(sidecar)) {
            final IOException exception = new IOException(
                    "Could not atomically save the ink sidecar: " + sidecar.getPath());
            deleteTemporaryFile(temporary, exception);
            throw exception;
        }
    }

    public static String validateJson(final String json) throws IOException {
        try {
            final JSONObject root = new JSONObject(json);
            if (requireInteger(root, "version") != 1) {
                throw new IOException("The ink sidecar has an unsupported version.");
            }
            final int width = requireInteger(root, "canvasWidth");
            if (width <= 0 || width > MAX_CANVAS_WIDTH) {
                throw new IOException("The ink canvas width is invalid.");
            }
            final JSONArray strokes = root.getJSONArray("strokes");
            if (strokes.length() > MAX_STROKES) {
                throw new IOException("The ink sidecar contains too many strokes.");
            }
            for (int index = 0; index < strokes.length(); index++) {
                validateStroke(strokes.getJSONObject(index));
            }
            return root.toString();
        } catch (JSONException exception) {
            throw new IOException("The ink sidecar contains invalid JSON or fields.", exception);
        }
    }

    public static String validateStrokesJson(final String json) throws IOException {
        try {
            final JSONArray strokes = new JSONArray(json);
            if (strokes.length() > MAX_STROKES) {
                throw new IOException("The ink sidecar contains too many strokes.");
            }
            for (int index = 0; index < strokes.length(); index++) {
                validateStroke(strokes.getJSONObject(index));
            }
            return strokes.toString();
        } catch (JSONException exception) {
            throw new IOException("The ink stroke history contains invalid JSON.", exception);
        }
    }

    private static void validateStroke(final JSONObject stroke) throws JSONException, IOException {
        final String id = requireString(stroke, "id");
        if (id.isEmpty() || id.length() > 128
                || !contains(STROKE_TOOLS, requireString(stroke, "tool"))) {
            throw new IOException("An ink stroke has an invalid ID or tool.");
        }
        if (!isHexColor(requireString(stroke, "color"))) {
            throw new IOException("An ink stroke has an invalid color.");
        }
        final double width = finiteNumber(stroke, "width");
        final double opacity = finiteNumber(stroke, "opacity");
        if (width <= 0 || width > 256 || opacity < 0 || opacity > 1) {
            throw new IOException("An ink stroke has an invalid width or opacity.");
        }
        final Object anchorValue = stroke.opt("anchor");
        final JSONObject anchor = anchorValue instanceof JSONObject ? (JSONObject) anchorValue : null;
        if (anchorValue != null && anchorValue != JSONObject.NULL && anchor == null) {
            throw new IOException("An ink stroke has an invalid block anchor.");
        }
        if (anchor != null) {
            validateAnchor(anchor);
        }
        final JSONArray points = stroke.getJSONArray("points");
        if (points.length() == 0 || points.length() > MAX_POINTS_PER_STROKE) {
            throw new IOException("An ink stroke has an invalid point count.");
        }
        for (int index = 0; index < points.length(); index++) {
            final JSONArray point = points.getJSONArray(index);
            if (point.length() != 2) {
                throw new IOException("An ink point must contain x and y coordinates.");
            }
            finiteNumber(point, 0);
            finiteNumber(point, 1);
        }
    }

    private static void validateAnchor(final JSONObject anchor) throws JSONException, IOException {
        final String tag = requireString(anchor, "tag");
        final int index = requireInteger(anchor, "index");
        final String textHash = requireString(anchor, "textHash");
        final double offsetY = finiteNumber(anchor, "offsetY");
        if (!contains(ANCHOR_TAGS, tag.toUpperCase(java.util.Locale.ROOT))
                || index < 0 || textHash.isEmpty() || textHash.length() > 16 || offsetY < 0) {
            throw new IOException("An ink stroke has an invalid block anchor.");
        }
    }

    private static double finiteNumber(final JSONObject object, final String name)
            throws JSONException, IOException {
        final Object value = object.get(name);
        if (!(value instanceof Number)) {
            throw new IOException("The ink field " + name + " must be numeric.");
        }
        return finite(((Number) value).doubleValue(), name);
    }

    private static int requireInteger(final JSONObject object, final String name)
            throws JSONException, IOException {
        final Object value = object.get(name);
        if (!(value instanceof Number)) {
            throw new IOException("The ink field " + name + " must be an integer.");
        }
        final double number = finite(((Number) value).doubleValue(), name);
        if (number != Math.rint(number) || number < Integer.MIN_VALUE || number > Integer.MAX_VALUE) {
            throw new IOException("The ink field " + name + " must be an integer.");
        }
        return (int) number;
    }

    private static String requireString(final JSONObject object, final String name)
            throws JSONException, IOException {
        final Object value = object.get(name);
        if (!(value instanceof String)) {
            throw new IOException("The ink field " + name + " must be a string.");
        }
        return (String) value;
    }

    private static double finiteNumber(final JSONArray array, final int index)
            throws JSONException, IOException {
        final Object value = array.get(index);
        if (!(value instanceof Number)) {
            throw new IOException("Ink point coordinates must be numeric.");
        }
        return finite(((Number) value).doubleValue(), "point");
    }

    private static double finite(final double value, final String name) throws IOException {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new IOException("The ink field " + name + " must be finite.");
        }
        return value;
    }

    private static File requireNoteFile(final File noteFile) throws IOException {
        if (noteFile == null || noteFile.getName().isEmpty()
                || !noteFile.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".md")) {
            throw new IOException("An existing Markdown note with an .md extension is required.");
        }
        final File note = noteFile.getAbsoluteFile();
        final File parent = note.getParentFile();
        if (parent == null || !parent.isDirectory()) {
            throw new IOException("The note's parent folder is not available.");
        }
        if (!note.isFile()) {
            throw new IOException("The Markdown note is not available.");
        }
        if (!note.getCanonicalFile().getParentFile().equals(parent.getCanonicalFile())) {
            throw new IOException("The note path is not safe.");
        }
        return note;
    }

    private static void ensureSafeSidecar(final File sidecar) throws IOException {
        final File parent = sidecar.getAbsoluteFile().getParentFile();
        if (parent == null || !parent.isDirectory()
                || !sidecar.getCanonicalFile().getParentFile().equals(parent.getCanonicalFile())) {
            throw new IOException("The ink sidecar path is not safe.");
        }
        if (sidecar.exists()
                && !sidecar.getCanonicalFile().getName().equals(sidecar.getName())) {
            throw new IOException("Refusing to access a redirected ink sidecar path.");
        }
    }

    private static boolean contains(final String[] values, final String value) {
        for (String candidate : values) {
            if (candidate.equals(value)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isHexColor(final String value) {
        if (value.length() != 7 || value.charAt(0) != '#') {
            return false;
        }
        for (int index = 1; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (!(character >= '0' && character <= '9')
                    && !(character >= 'a' && character <= 'f')
                    && !(character >= 'A' && character <= 'F')) {
                return false;
            }
        }
        return true;
    }

    private static void deleteTemporaryFile(final File temporary, final IOException exception)
            throws IOException {
        if (temporary.exists() && !temporary.delete()) {
            throw new IOException("Could not remove the incomplete ink sidecar: "
                    + temporary.getPath(), exception);
        }
    }
}
