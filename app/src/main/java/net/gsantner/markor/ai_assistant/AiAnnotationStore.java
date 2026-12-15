package net.gsantner.markor.ai_assistant;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AiAnnotationStore {
    private static final int MAX_JSON_BYTES = 16 * 1024 * 1024;
    private static final String ANNOTATION_SUFFIX = ".ink.json";
    private static final String LEGACY_ANNOTATION_SUFFIX = ".annot";
    private static final String OLDER_ANNOTATION_SUFFIX = ".annot.json";
    private static final int MAX_JSON_DEPTH = 64;
    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private static final int MAX_ITEMS = 5000;
    private static final int MAX_POINTS_PER_ITEM = 50000;
    private static final String EMPTY_ANNOTATIONS =
            "{\"version\":1,\"baseWidth\":1000,\"baseHeight\":1000,\"items\":[]}";
    private static final String[] ITEM_TYPES = {
            "pen", "brush", "highlighter", "line", "arrow", "rect", "ellipse", "text"
    };

    private AiAnnotationStore() {
    }

    public static File sidecarFile(final File noteFile) {
        if (noteFile == null) {
            throw new IllegalArgumentException("A note file is required.");
        }
        return new File(noteFile.getPath() + ANNOTATION_SUFFIX);
    }

    public static boolean isAnnotationFile(final File file) {
        return file != null && isAnnotationFileName(file.getName());
    }

    public static boolean isAnnotationFileName(final String name) {
        return hasSuffixIgnoreCase(name, ANNOTATION_SUFFIX);
    }

    public static boolean isLegacyAnnotationFileName(final String name) {
        return hasSuffixIgnoreCase(name, LEGACY_ANNOTATION_SUFFIX)
                || hasSuffixIgnoreCase(name, OLDER_ANNOTATION_SUFFIX);
    }

    public static void deleteCompanionAnnotation(final File noteFile) throws IOException {
        deleteLegacySidecars(noteFile);
        deleteIfExists(sidecarFile(noteFile));
    }

    public static void moveOrRenameCompanionAnnotation(final File oldNoteFile,
            final File newNoteFile) throws IOException {
        if (oldNoteFile == null || newNoteFile == null) {
            throw new IllegalArgumentException("Old and new note files are required.");
        }
        final File currentSidecar = sidecarFile(oldNoteFile);
        final File legacySidecar = legacySidecarFile(oldNoteFile);
        final File olderSidecar = olderSidecarFile(oldNoteFile);
        final File source = currentSidecar.isFile() ? currentSidecar
                : legacySidecar.isFile() ? legacySidecar
                : olderSidecar.isFile() ? olderSidecar : null;
        if (source == null) {
            return;
        }

        final File destination = sidecarFile(newNoteFile);
        if (source.getAbsoluteFile().equals(destination.getAbsoluteFile())) {
            return;
        }
        if (destination.exists()) {
            throw new IOException("An annotation sidecar already exists at the destination: "
                    + destination.getPath());
        }
        final File parent = destination.getAbsoluteFile().getParentFile();
        if (parent == null || !parent.isDirectory()) {
            throw new IOException("The destination note's parent folder is not available.");
        }
        if (source.length() > MAX_JSON_BYTES) {
            throw new IOException("The annotation sidecar exceeds the supported size limit.");
        }
        if (source.equals(currentSidecar)) {
            deleteLegacySidecars(oldNoteFile);
        } else if (source.equals(legacySidecar)) {
            deleteIfExists(olderSidecar);
        }

        final File temporary = File.createTempFile(".markor-annot-", ".tmp", parent);
        try (FileInputStream input = new FileInputStream(source);
                FileOutputStream output = new FileOutputStream(temporary)) {
            final byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            output.getFD().sync();
        } catch (IOException exception) {
            deleteTemporaryFile(temporary, exception);
            throw exception;
        }
        if (!temporary.renameTo(destination)) {
            final IOException exception = new IOException(
                    "Could not move the annotation sidecar to " + destination.getPath());
            deleteTemporaryFile(temporary, exception);
            throw exception;
        }
        if (source.exists() && !source.delete()) {
            final IOException exception = new IOException(
                    "Could not remove the original annotation sidecar: " + source.getPath());
            try {
                deleteIfExists(destination);
            } catch (IOException rollbackException) {
                throw new IOException("The annotation sidecar exists at both paths after a failed move.",
                        rollbackException);
            }
            throw exception;
        }
        deleteLegacySidecars(oldNoteFile);
    }

    public static String loadJson(final File noteFile) throws IOException {
        File sidecar = sidecarFile(noteFile);
        File legacySource = null;
        if (!sidecar.isFile()) {
            sidecar = legacySidecarFile(noteFile);
            if (!sidecar.isFile()) {
                sidecar = olderSidecarFile(noteFile);
            }
            if (sidecar.isFile()) {
                legacySource = sidecar;
            } else {
                return EMPTY_ANNOTATIONS;
            }
        }
        if (sidecar.length() > MAX_JSON_BYTES) {
            throw new IOException("The annotation sidecar exceeds the supported size limit.");
        }
        final String json = readUtf8(sidecar);
        validateJson(json);
        if (legacySource != null) {
            saveJson(noteFile, json);
        } else {
            deleteLegacySidecars(noteFile);
        }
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
            deleteCompanionAnnotation(noteFile);
            return;
        }

        final File absoluteNote = noteFile.getAbsoluteFile();
        final File parent = absoluteNote.getParentFile();
        if (parent == null || !parent.isDirectory()) {
            throw new IOException("The note's parent folder is not available.");
        }
        final File sidecar = new File(parent, absoluteNote.getName() + ANNOTATION_SUFFIX);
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
        deleteLegacySidecars(noteFile);
    }

    private static File legacySidecarFile(final File noteFile) {
        if (noteFile == null) {
            throw new IllegalArgumentException("A note file is required.");
        }
        return new File(noteFile.getPath() + LEGACY_ANNOTATION_SUFFIX);
    }

    private static File olderSidecarFile(final File noteFile) {
        if (noteFile == null) {
            throw new IllegalArgumentException("A note file is required.");
        }
        return new File(noteFile.getPath() + OLDER_ANNOTATION_SUFFIX);
    }

    private static void deleteLegacySidecars(final File noteFile) throws IOException {
        deleteIfExists(legacySidecarFile(noteFile));
        deleteIfExists(olderSidecarFile(noteFile));
    }

    private static boolean hasSuffixIgnoreCase(final String name, final String suffix) {
        return name != null && name.length() >= suffix.length()
                && name.regionMatches(true, name.length() - suffix.length(),
                suffix, 0, suffix.length());
    }

    private static void deleteIfExists(final File file) throws IOException {
        if (file.exists() && !file.delete()) {
            throw new IOException("Could not remove annotation sidecar: " + file.getPath());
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

    static boolean validateJson(final String json) throws IOException {
        final Object parsed = new JsonParser(json).parseDocument();
        if (!(parsed instanceof Map)) {
            throw new IOException("The annotation sidecar must contain a JSON object.");
        }
        final Map<?, ?> root = (Map<?, ?>) parsed;
        final Object version = root.get("version");
        if (!(version instanceof Number) || ((Number) version).doubleValue() != 1.0) {
            throw new IOException("The annotation sidecar has an unsupported version.");
        }
        if (root.containsKey("canvasWidth")) {
            final double canvasWidth = requirePositiveNumber(root.get("canvasWidth"), "canvasWidth");
            if (canvasWidth > 8192 || canvasWidth != Math.rint(canvasWidth)) {
                throw new IOException("The annotation canvas width is invalid.");
            }
        }
        requirePositiveNumber(root.get("baseWidth"), "baseWidth");
        requirePositiveNumber(root.get("baseHeight"), "baseHeight");
        final Object coordModeValue = root.get("coordMode");
        if (root.containsKey("coordMode") && !"em_anchored".equals(coordModeValue)) {
            throw new IOException("The annotation sidecar has an unsupported coordinate mode.");
        }
        final Object parsedItems = root.get("items");
        if (!(parsedItems instanceof List)) {
            throw new IOException("The annotation sidecar items must be an array.");
        }
        final List<?> items = (List<?>) parsedItems;
        if (items.size() > MAX_ITEMS) {
            throw new IOException("The annotation sidecar contains too many items.");
        }
        for (Object item : items) {
            if (!(item instanceof Map)) {
                throw new IOException("An annotation item must be a JSON object.");
            }
            validateItem((Map<?, ?>) item);
        }
        return items.isEmpty();
    }

    private static void validateItem(final Map<?, ?> item) throws IOException {
        final String id = requireString(item.get("id"), "id");
        if (id.isEmpty() || id.length() > 128) {
            throw new IOException("An annotation item has an invalid ID.");
        }
        final String type = requireString(item.get("type"), "type");
        if (!contains(ITEM_TYPES, type)) {
            throw new IOException("An annotation item has an unsupported type.");
        }
        final boolean emAnchored = "em_anchored".equals(item.get("coordMode"));
        if (item.containsKey("coordMode") && !emAnchored) {
            throw new IOException("An annotation item has an unsupported coordinate mode.");
        }
        final String color = requireString(item.get("color"), "color");
        if (!isHexColor(color)) {
            throw new IOException("An annotation item has an invalid color.");
        }
        final double strokeWidth = requireNumber(item.get("strokeWidth"), "strokeWidth");
        if (strokeWidth <= 0 || strokeWidth > 1) {
            throw new IOException("An annotation item has an invalid stroke width.");
        }
        if (item.containsKey("strokeWidthEm")) {
            final double strokeWidthEm = requireNumber(item.get("strokeWidthEm"), "strokeWidthEm");
            if (strokeWidthEm <= 0 || strokeWidthEm > 512) {
                throw new IOException("An annotation item has an invalid em stroke width.");
            }
        }
        final double opacity = requireNumber(item.get("opacity"), "opacity");
        if (opacity < 0 || opacity > 1) {
            throw new IOException("An annotation item has an invalid opacity.");
        }
        final Object parsedPoints = item.get("points");
        if (!(parsedPoints instanceof List)) {
            throw new IOException("Annotation points must be an array.");
        }
        final List<?> points = (List<?>) parsedPoints;
        if (points.isEmpty() || points.size() > MAX_POINTS_PER_ITEM) {
            throw new IOException("An annotation item has an invalid point count.");
        }
        if ((isTwoPointShape(type) && points.size() != 2)
                || ("text".equals(type) && points.size() != 1)) {
            throw new IOException("An annotation item has invalid geometry.");
        }
        for (Object pointValue : points) {
            validatePoint(pointValue, emAnchored);
        }
        if (item.containsKey("anchorIndex")) {
            final double anchorIndex = requireNumber(item.get("anchorIndex"), "anchorIndex");
            if (anchorIndex < -1 || anchorIndex != Math.rint(anchorIndex)) {
                throw new IOException("An annotation anchor index must be an integer of at least -1.");
            }
        }
        if (item.containsKey("anchorTag")) {
            final String anchorTag = requireString(item.get("anchorTag"), "anchorTag");
            if (anchorTag.length() > 16) {
                throw new IOException("An annotation anchor tag is too long.");
            }
        }
        if (item.containsKey("anchorTextPrefix")) {
            final String anchorTextPrefix = requireString(
                    item.get("anchorTextPrefix"), "anchorTextPrefix");
            if (anchorTextPrefix.length() > 32) {
                throw new IOException("An annotation anchor text prefix is too long.");
            }
        }
        if (item.containsKey("baseFontSize")) {
            final double baseFontSize = requireNumber(item.get("baseFontSize"), "baseFontSize");
            if (baseFontSize <= 0 || baseFontSize > 512) {
                throw new IOException("An annotation has an invalid base font size.");
            }
        }
        if (emAnchored) {
            if (!item.containsKey("anchorIndex") || !item.containsKey("anchorTag")
                    || !item.containsKey("anchorTextPrefix") || !item.containsKey("textNodeIndex")
                    || !item.containsKey("charOffset") || !item.containsKey("baseFontSize")
                    || !item.containsKey("strokeWidthEm")) {
                throw new IOException("An em-anchored annotation is missing anchor metadata.");
            }
            final double textNodeIndex = requireNumber(item.get("textNodeIndex"), "textNodeIndex");
            final double charOffset = requireNumber(item.get("charOffset"), "charOffset");
            if (textNodeIndex < -1 || textNodeIndex != Math.rint(textNodeIndex)
                    || charOffset < 0 || charOffset != Math.rint(charOffset)) {
                throw new IOException("An annotation character anchor is invalid.");
            }
        }
        if (item.containsKey("anchorIndex")
                && (!item.containsKey("anchorTag") || !item.containsKey("anchorTextPrefix")
                || !item.containsKey("baseFontSize"))) {
            throw new IOException("An anchored annotation is missing anchor metadata.");
        }
        if ("text".equals(type)) {
            final String text = requireString(item.get("text"), "text");
            final double fontSize = requireNumber(item.get("fontSize"), "fontSize");
            if (text.isEmpty() || text.length() > 10000 || fontSize <= 0 || fontSize > 1) {
                throw new IOException("A text annotation has invalid content or font size.");
            }
            if (item.containsKey("fontSizeEm")) {
                final double fontSizeEm = requireNumber(item.get("fontSizeEm"), "fontSizeEm");
                if (fontSizeEm <= 0 || fontSizeEm > 512) {
                    throw new IOException("A text annotation has an invalid em font size.");
                }
            }
            if ("em_anchored".equals(item.get("coordMode"))
                    && !item.containsKey("fontSizeEm")) {
                throw new IOException("An em-anchored text annotation is missing its em font size.");
            }
        }
    }

    private static void validatePoint(final Object pointValue, final boolean emAnchored)
            throws IOException {
        if (pointValue instanceof List) {
            if (emAnchored) {
                throw new IOException("An em-anchored point must use em coordinates.");
            }
            final List<?> point = (List<?>) pointValue;
            if (point.size() != 2) {
                throw new IOException("An annotation point must contain normalized x and y values.");
            }
            validateNormalizedCoordinate(point.get(0));
            validateNormalizedCoordinate(point.get(1));
            return;
        }
        if (pointValue instanceof Map) {
            final Map<?, ?> point = (Map<?, ?>) pointValue;
            final boolean hasNx = point.containsKey("nx");
            final boolean hasNy = point.containsKey("ny");
            if (hasNx != hasNy) {
                throw new IOException("An annotation point must contain both nx and ny.");
            }
            if (hasNx) {
                validateNormalizedCoordinate(point.get("nx"));
                validateNormalizedCoordinate(point.get("ny"));
            }
            if (point.containsKey("rx") != point.containsKey("ry")) {
                throw new IOException("An anchored annotation point must contain both rx and ry.");
            }
            if (point.containsKey("rx")) {
                requireNumber(point.get("rx"), "rx");
                requireNumber(point.get("ry"), "ry");
            }
            if (point.containsKey("dxEm") != point.containsKey("dyEm")) {
                throw new IOException("An em annotation point must contain both dxEm and dyEm.");
            }
            if (point.containsKey("dxEm")) {
                requireNumber(point.get("dxEm"), "dxEm");
                requireNumber(point.get("dyEm"), "dyEm");
            }
            if (emAnchored && !point.containsKey("dxEm")) {
                throw new IOException("An em-anchored point is missing dxEm and dyEm.");
            }
            if (!hasNx && !point.containsKey("rx") && !point.containsKey("dxEm")) {
                throw new IOException("An annotation point has no supported coordinates.");
            }
            if (point.containsKey("pressure")) {
                final double pressure = requireNumber(point.get("pressure"), "pressure");
                if (pressure < 0 || pressure > 1) {
                    throw new IOException("An annotation point has invalid pressure.");
                }
            }
            return;
        }
        throw new IOException("An annotation point must be an array or object.");
    }

    private static void validateNormalizedCoordinate(final Object value) throws IOException {
        final double normalized = requireNumber(value, "point");
        if (normalized < 0 || normalized > 1) {
            throw new IOException("Annotation coordinates must be normalized between 0 and 1.");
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

    private static String requireString(final Object value, final String name) throws IOException {
        if (!(value instanceof String)) {
            throw new IOException("The annotation " + name + " must be a string.");
        }
        return (String) value;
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

    private static final class JsonParser {
        private final String json;
        private int position;

        JsonParser(final String json) {
            this.json = json;
        }

        Object parseDocument() throws IOException {
            skipWhitespace();
            final Object value = parseValue(0);
            skipWhitespace();
            if (position != json.length()) {
                throw invalidJson("Unexpected content after the JSON value.");
            }
            return value;
        }

        private Object parseValue(final int depth) throws IOException {
            if (depth > MAX_JSON_DEPTH) {
                throw invalidJson("The JSON nesting is too deep.");
            }
            skipWhitespace();
            if (position >= json.length()) {
                throw invalidJson("Unexpected end of JSON.");
            }
            final char character = json.charAt(position);
            if (character == '{') {
                return parseObject(depth + 1);
            }
            if (character == '[') {
                return parseArray(depth + 1);
            }
            if (character == '"') {
                return parseString();
            }
            if (character == 't') {
                return parseLiteral("true", Boolean.TRUE);
            }
            if (character == 'f') {
                return parseLiteral("false", Boolean.FALSE);
            }
            if (character == 'n') {
                return parseLiteral("null", null);
            }
            if (character == '-' || isDigit(character)) {
                return parseNumber();
            }
            throw invalidJson("Unexpected character in JSON.");
        }

        private Map<String, Object> parseObject(final int depth) throws IOException {
            position++;
            skipWhitespace();
            final Map<String, Object> object = new LinkedHashMap<>();
            if (consume('}')) {
                return object;
            }
            while (true) {
                skipWhitespace();
                if (position >= json.length() || json.charAt(position) != '"') {
                    throw invalidJson("An object key must be a string.");
                }
                final String key = parseString();
                skipWhitespace();
                if (!consume(':')) {
                    throw invalidJson("Expected ':' after an object key.");
                }
                object.put(key, parseValue(depth));
                skipWhitespace();
                if (consume('}')) {
                    return object;
                }
                if (!consume(',')) {
                    throw invalidJson("Expected ',' between object properties.");
                }
            }
        }

        private List<Object> parseArray(final int depth) throws IOException {
            position++;
            skipWhitespace();
            final List<Object> array = new ArrayList<>();
            if (consume(']')) {
                return array;
            }
            while (true) {
                array.add(parseValue(depth));
                skipWhitespace();
                if (consume(']')) {
                    return array;
                }
                if (!consume(',')) {
                    throw invalidJson("Expected ',' between array values.");
                }
            }
        }

        private String parseString() throws IOException {
            position++;
            final StringBuilder value = new StringBuilder();
            while (position < json.length()) {
                final char character = json.charAt(position++);
                if (character == '"') {
                    return value.toString();
                }
                if (character < 0x20) {
                    throw invalidJson("A JSON string contains an unescaped control character.");
                }
                if (character != '\\') {
                    value.append(character);
                    continue;
                }
                if (position >= json.length()) {
                    throw invalidJson("An escape sequence is incomplete.");
                }
                final char escaped = json.charAt(position++);
                switch (escaped) {
                    case '"':
                    case '\\':
                    case '/':
                        value.append(escaped);
                        break;
                    case 'b':
                        value.append('\b');
                        break;
                    case 'f':
                        value.append('\f');
                        break;
                    case 'n':
                        value.append('\n');
                        break;
                    case 'r':
                        value.append('\r');
                        break;
                    case 't':
                        value.append('\t');
                        break;
                    case 'u':
                        value.append(parseUnicodeEscape());
                        break;
                    default:
                        throw invalidJson("A JSON string contains an invalid escape sequence.");
                }
            }
            throw invalidJson("A JSON string is not terminated.");
        }

        private char parseUnicodeEscape() throws IOException {
            if (position + 4 > json.length()) {
                throw invalidJson("A Unicode escape sequence is incomplete.");
            }
            int codePoint = 0;
            for (int index = 0; index < 4; index++) {
                final char character = json.charAt(position++);
                final int digit;
                if (character >= '0' && character <= '9') {
                    digit = character - '0';
                } else if (character >= 'a' && character <= 'f') {
                    digit = character - 'a' + 10;
                } else if (character >= 'A' && character <= 'F') {
                    digit = character - 'A' + 10;
                } else {
                    digit = -1;
                }
                if (digit < 0) {
                    throw invalidJson("A Unicode escape sequence is invalid.");
                }
                codePoint = (codePoint << 4) | digit;
            }
            return (char) codePoint;
        }

        private Object parseNumber() throws IOException {
            final int start = position;
            consume('-');
            if (consume('0')) {
                if (position < json.length() && isDigit(json.charAt(position))) {
                    throw invalidJson("A JSON number has a leading zero.");
                }
            } else {
                requireDigits();
            }
            if (consume('.')) {
                requireDigits();
            }
            if (consume('e') || consume('E')) {
                if (!consume('+')) {
                    consume('-');
                }
                requireDigits();
            }
            try {
                final double number = Double.parseDouble(json.substring(start, position));
                if (Double.isNaN(number) || Double.isInfinite(number)) {
                    throw invalidJson("A JSON number is outside the supported range.");
                }
                return number;
            } catch (NumberFormatException exception) {
                throw invalidJson("A JSON number is invalid.");
            }
        }

        private void requireDigits() throws IOException {
            final int start = position;
            while (position < json.length() && isDigit(json.charAt(position))) {
                position++;
            }
            if (start == position) {
                throw invalidJson("A JSON number is missing digits.");
            }
        }

        private Object parseLiteral(final String literal, final Object value) throws IOException {
            if (!json.regionMatches(position, literal, 0, literal.length())) {
                throw invalidJson("An invalid JSON literal was found.");
            }
            position += literal.length();
            return value;
        }

        private void skipWhitespace() {
            while (position < json.length()) {
                final char character = json.charAt(position);
                if (character != ' ' && character != '\t'
                        && character != '\n' && character != '\r') {
                    return;
                }
                position++;
            }
        }

        private boolean consume(final char expected) {
            if (position < json.length() && json.charAt(position) == expected) {
                position++;
                return true;
            }
            return false;
        }

        private IOException invalidJson(final String message) {
            return new IOException("The annotation sidecar contains invalid JSON at character "
                    + position + ": " + message);
        }

        private static boolean isDigit(final char character) {
            return character >= '0' && character <= '9';
        }
    }
}
