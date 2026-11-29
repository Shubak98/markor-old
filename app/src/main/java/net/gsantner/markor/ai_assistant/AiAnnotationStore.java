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

public final class AiAnnotationStore {
    private static final int MAX_JSON_BYTES = 16 * 1024 * 1024;
    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private static final int MAX_ITEMS = 5000;
    private static final int MAX_POINTS_PER_ITEM = 50000;
    private static final String EMPTY_ANNOTATIONS =
            "{\"version\":1,\"baseWidth\":1000,\"baseHeight\":1000,\"items\":[]}";
    private static final String[] ITEM_TYPES = {
            "pen", "highlighter", "line", "arrow", "rect", "ellipse", "text"
    };

    private AiAnnotationStore() {
    }

    public static File sidecarFile(final File noteFile) {
        if (noteFile == null) {
            throw new IllegalArgumentException("A note file is required.");
        }
        return new File(noteFile.getPath() + ".annot.json");
    }

    public static String loadJson(final File noteFile) throws IOException {
        final File sidecar = sidecarFile(noteFile);
        if (!sidecar.isFile()) {
            return EMPTY_ANNOTATIONS;
        }
        if (sidecar.length() > MAX_JSON_BYTES) {
            throw new IOException("The annotation sidecar exceeds the supported size limit.");
        }
        final String json = readUtf8(sidecar);
        validateJson(json);
        return json;
    }

    public static void saveJson(final File noteFile, final String json) throws IOException {
        if (noteFile == null || json == null) {
            throw new IllegalArgumentException("A note file and annotation JSON are required.");
        }
        if (json.getBytes(UTF_8).length > MAX_JSON_BYTES) {
            throw new IOException("The annotation data exceeds the supported size limit.");
        }
        if (validateJson(json)) {
            final File sidecar = sidecarFile(noteFile);
            if (sidecar.exists() && !sidecar.delete()) {
                throw new IOException("Could not remove the empty annotation sidecar: "
                        + sidecar.getPath());
            }
            return;
        }

        final File absoluteNote = noteFile.getAbsoluteFile();
        final File parent = absoluteNote.getParentFile();
        if (parent == null || !parent.isDirectory()) {
            throw new IOException("The note's parent folder is not available.");
        }
        final File sidecar = new File(parent, absoluteNote.getName() + ".annot.json");
        final File temporary = File.createTempFile(".markor-annot-", ".tmp", parent);
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(json.getBytes(UTF_8));
            output.getFD().sync();
        } catch (IOException exception) {
            deleteTemporaryFile(temporary, exception);
            throw exception;
        }
        if (!temporary.renameTo(sidecar)) {
            final IOException exception = new IOException(
                    "Could not atomically save the annotation sidecar: " + sidecar.getPath());
            deleteTemporaryFile(temporary, exception);
            throw exception;
        }
    }

    private static String readUtf8(final File file) throws IOException {
        try (FileInputStream input = new FileInputStream(file);
                ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            final byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (output.size() + count > MAX_JSON_BYTES) {
                    throw new IOException("The annotation sidecar exceeds the supported size limit.");
                }
                output.write(buffer, 0, count);
            }
            return new String(output.toByteArray(), UTF_8);
        }
    }

    private static boolean validateJson(final String json) throws IOException {
        try {
            final JSONObject root = new JSONObject(json);
            final Object version = root.get("version");
            if (!(version instanceof Number) || ((Number) version).doubleValue() != 1.0) {
                throw new IOException("The annotation sidecar has an unsupported version.");
            }
            requirePositiveNumber(root.get("baseWidth"), "baseWidth");
            requirePositiveNumber(root.get("baseHeight"), "baseHeight");
            final JSONArray items = root.getJSONArray("items");
            if (items.length() > MAX_ITEMS) {
                throw new IOException("The annotation sidecar contains too many items.");
            }
            for (int index = 0; index < items.length(); index++) {
                validateItem(items.getJSONObject(index));
            }
            return items.length() == 0;
        } catch (JSONException | IllegalArgumentException exception) {
            throw new IOException("The annotation sidecar contains invalid JSON: "
                    + exception.getMessage(), exception);
        }
    }

    private static void validateItem(final JSONObject item) throws JSONException, IOException {
        final String id = item.getString("id");
        if (id.isEmpty() || id.length() > 128) {
            throw new IOException("An annotation item has an invalid ID.");
        }
        final String type = item.getString("type");
        if (!contains(ITEM_TYPES, type)) {
            throw new IOException("An annotation item has an unsupported type.");
        }
        final String color = item.getString("color");
        if (!isHexColor(color)) {
            throw new IOException("An annotation item has an invalid color.");
        }
        final double strokeWidth = requireNumber(item.get("strokeWidth"), "strokeWidth");
        if (strokeWidth <= 0 || strokeWidth > 1) {
            throw new IOException("An annotation item has an invalid stroke width.");
        }
        final double opacity = requireNumber(item.get("opacity"), "opacity");
        if (opacity < 0 || opacity > 1) {
            throw new IOException("An annotation item has an invalid opacity.");
        }
        final JSONArray points = item.getJSONArray("points");
        if (points.length() == 0 || points.length() > MAX_POINTS_PER_ITEM) {
            throw new IOException("An annotation item has an invalid point count.");
        }
        if ((isTwoPointShape(type) && points.length() != 2)
                || ("text".equals(type) && points.length() != 1)) {
            throw new IOException("An annotation item has invalid geometry.");
        }
        for (int pointIndex = 0; pointIndex < points.length(); pointIndex++) {
            final JSONArray point = points.getJSONArray(pointIndex);
            if (point.length() != 2) {
                throw new IOException("An annotation point must contain normalized x and y values.");
            }
            for (int coordinate = 0; coordinate < 2; coordinate++) {
                final double normalized = requireNumber(point.get(coordinate), "point");
                if (normalized < 0 || normalized > 1) {
                    throw new IOException("Annotation coordinates must be normalized between 0 and 1.");
                }
            }
        }
        if ("text".equals(type)) {
            final String text = item.getString("text");
            final double fontSize = requireNumber(item.get("fontSize"), "fontSize");
            if (text.isEmpty() || text.length() > 10000 || fontSize <= 0 || fontSize > 1) {
                throw new IOException("A text annotation has invalid content or font size.");
            }
        }
    }

    private static double requirePositiveNumber(final Object value, final String name)
            throws IOException {
        final double number = requireNumber(value, name);
        if (number <= 0) {
            throw new IOException("The annotation " + name + " must be positive.");
        }
        return number;
    }

    private static double requireNumber(final Object value, final String name) throws IOException {
        if (!(value instanceof Number)) {
            throw new IOException("The annotation " + name + " must be numeric.");
        }
        final double number = ((Number) value).doubleValue();
        if (Double.isNaN(number) || Double.isInfinite(number)) {
            throw new IOException("The annotation " + name + " must be finite.");
        }
        return number;
    }

    private static boolean isTwoPointShape(final String type) {
        return "line".equals(type) || "arrow".equals(type)
                || "rect".equals(type) || "ellipse".equals(type);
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
            throw new IOException("Could not remove the incomplete annotation sidecar: "
                    + temporary.getPath(), exception);
        }
    }
}
