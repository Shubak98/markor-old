package net.gsantner.markor.ai_assistant;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

public final class DiagramRenderBridge {
    private static final String LOG_TAG = "MarkorDiagramBridge";
    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private static final int MAX_ERROR_BODY_BYTES = 4096;
    static final Pattern TIKZ_CD_COMMAND = Pattern.compile("(?s).*\\\\begin\\s*\\{tikzcd\\}.*");
    static final Pattern PREAMBLE_COMMAND = Pattern.compile(
            "(?m)^\\s*(\\\\(?:usepackage|usetikzlibrary|pgfplotsset)\\s*(?:\\[[^\\]]*\\]\\s*)?\\{[^\\}]*\\})\\s*");
    static final Pattern TIKZ_LIBRARY_COMMAND = Pattern.compile(
            "\\\\usetikzlibrary\\s*\\{([^\\}]*)\\}");
    static final Pattern AXIS_COMMAND = Pattern.compile("(?is).*(?:\\\\begin\\s*\\{axis\\}|\\\\addplot\\b).*");
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        final Thread thread = new Thread(runnable, "markor-diagram-render");
        thread.setDaemon(true);
        return thread;
    });

    private final File cacheDirectory;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile WeakReference<WebView> webView = new WeakReference<>(null);

    public DiagramRenderBridge(final Context context) {
        cacheDirectory = context.getCacheDir();
    }

    public void attachWebView(final WebView view) {
        webView = new WeakReference<>(view);
    }

    public void detachWebView() {
        webView.clear();
    }

    public void injectInto(final WebView view) {
        final String script = DiagramScriptInjector.getScript();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            view.evaluateJavascript(script, null);
        } else {
            view.loadUrl("javascript:" + script);
        }
    }

    @JavascriptInterface
    public void renderTikzAsync(final String requestId, final String rawTikzSource) {
        final String document;
        try {
            document = wrapTexDocument(rawTikzSource);
        } catch (RuntimeException exception) {
            deliver(requestId, null, exception.getMessage());
            return;
        }
        final String key = DiagramCacheHelper.cacheKey(document);
        final String cached = DiagramCacheHelper.read(cacheDirectory, key);
        if (cached != null && isSvg(cached)) {
            deliver(requestId, cached, null);
            return;
        }
        EXECUTOR.execute(() -> {
            try {
                String svg;
                try {
                    svg = renderKroki(document);
                } catch (IOException primaryFailure) {
                    try {
                        svg = renderUpmath(rawTikzSource);
                    } catch (IOException fallbackFailure) {
                        throw new IOException("Kroki failed: " + primaryFailure.getMessage()
                                + "; Upmath failed: " + fallbackFailure.getMessage(), fallbackFailure);
                    }
                }
                try {
                    DiagramCacheHelper.write(cacheDirectory, key, svg);
                } catch (IOException cacheFailure) {
                    Log.w(LOG_TAG, "Could not cache rendered TikZ diagram", cacheFailure);
                }
                deliver(requestId, svg, null);
            } catch (Exception exception) {
                Log.w(LOG_TAG, "TikZ rendering failed", exception);
                final String message = exception.getMessage() == null
                        ? "Both online diagram renderers failed." : exception.getMessage();
                deliver(requestId, null, message);
            }
        });
    }

    static String wrapTexDocument(final String rawSource) {
        final String source = DiagramSourceHelper.normalizeTikz(rawSource);
        if (source.trim().isEmpty()) {
            throw new IllegalArgumentException("TikZ source is empty.");
        }
        if (source.contains("\\documentclass")) {
            return source;
        }
        final StringBuilder preamble = new StringBuilder();
        final String body = removePreambleCommands(source, preamble);
        if (!containsCommand(source, "\\usepackage", "tikz")) {
            preamble.append("\\usepackage{tikz}\n");
        }
        if (!containsCommand(source, "\\usepackage", "amsmath")) {
            preamble.append("\\usepackage{amsmath,amssymb}\n");
        } else if (!containsCommand(source, "\\usepackage", "amssymb")) {
            preamble.append("\\usepackage{amssymb}\n");
        }
        addLibraries(preamble, "arrows.meta,positioning,calc,trees,shapes.geometric,"
                + "decorations.pathreplacing,angles,quotes");
        if (PatternSupport.hasAxis(source)) {
            if (!containsCommand(source, "\\usepackage", "pgfplots")) {
                preamble.append("\\usepackage{pgfplots}\n");
            }
            if (!source.contains("\\pgfplotsset")) {
                preamble.append("\\pgfplotsset{compat=1.18}\n");
            }
        }
        if (TIKZ_CD_COMMAND.matcher(source).matches()
                && !containsCommand(source, "\\usepackage", "tikz-cd")) {
            preamble.append("\\usepackage{tikz-cd}\n");
        }
        if (source.contains("\\chemfig") && !containsCommand(source, "\\usepackage", "chemfig")) {
            preamble.append("\\usepackage{chemfig}\n");
        }
        return "\\documentclass[dvisvgm,border=4pt]{standalone}\n" + preamble
                + "\\begin{document}\n" + body.trim() + "\n\\end{document}";
    }

    private static String removePreambleCommands(final String source, final StringBuilder preamble) {
        final java.util.regex.Matcher matcher = PREAMBLE_COMMAND.matcher(source);
        final StringBuffer body = new StringBuffer();
        while (matcher.find()) {
            preamble.append(matcher.group(1)).append('\n');
            matcher.appendReplacement(body, "");
        }
        matcher.appendTail(body);
        return body.toString();
    }

    private static boolean containsCommand(final String preamble, final String command, final String packageName) {
        return packageName == null
                ? preamble.contains(command + "{")
                : preamble.matches("(?s).*" + java.util.regex.Pattern.quote(command)
                + "\\s*(?:\\[[^\\]]*\\]\\s*)?\\{[^\\}]*\\b"
                + Pattern.quote(packageName) + "\\b[^\\}]*\\}.*");
    }

    private static void addLibraries(final StringBuilder preamble, final String requiredLibraries) {
        final java.util.Set<String> available = new java.util.HashSet<>();
        final java.util.regex.Matcher matcher = TIKZ_LIBRARY_COMMAND.matcher(preamble);
        while (matcher.find()) {
            available.addAll(java.util.Arrays.asList(matcher.group(1).split("\\s*,\\s*")));
        }
        final java.util.List<String> missing = new java.util.ArrayList<>();
        for (final String library : requiredLibraries.split(",")) {
            if (!available.contains(library)) {
                missing.add(library);
            }
        }
        if (!missing.isEmpty()) {
            preamble.append("\\usetikzlibrary{");
            for (int i = 0; i < missing.size(); i++) {
                if (i > 0) {
                    preamble.append(',');
                }
                preamble.append(missing.get(i));
            }
            preamble.append("}\n");
        }
    }

    private static String renderKroki(final String document) throws IOException {
        final HttpURLConnection connection = (HttpURLConnection) new URL("https://kroki.io/tikz/svg").openConnection();
        try {
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(20000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "text/plain; charset=UTF-8");
            try (java.io.OutputStream output = connection.getOutputStream()) {
                output.write(document.getBytes(UTF_8));
            }
            final int responseCode = connection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw rendererError("Kroki", responseCode, connection.getErrorStream());
            }
            return checkedSvg(readAll(connection.getInputStream()));
        } finally {
            connection.disconnect();
        }
    }

    private static String renderUpmath(final String rawSource) throws IOException {
        String source = DiagramSourceHelper.extractTikz(rawSource);
        if (source == null) {
            source = DiagramSourceHelper.normalizeTikz(rawSource);
        }
        if (!source.contains("\\begin{tikzpicture}")) {
            source = "\\begin{tikzpicture}\n" + source + "\n\\end{tikzpicture}";
        }
        final String encoded = URLEncoder.encode(source, "UTF-8").replace("+", "%20");
        final HttpURLConnection connection = (HttpURLConnection) new URL("https://i.upmath.me/svg/" + encoded)
                .openConnection();
        try {
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(20000);
            final int responseCode = connection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw rendererError("Upmath", responseCode, connection.getErrorStream());
            }
            return checkedSvg(readAll(connection.getInputStream()));
        } finally {
            connection.disconnect();
        }
    }

    private static String readAll(final InputStream input) throws IOException {
        try (InputStream stream = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            final byte[] buffer = new byte[8192];
            int count;
            while ((count = stream.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            return new String(output.toByteArray(), UTF_8);
        }
    }

    private static IOException rendererError(final String renderer, final int responseCode,
                                            final InputStream errorStream) {
        final String responseBody;
        try {
            responseBody = readErrorBody(errorStream);
        } catch (IOException exception) {
            return new IOException(renderer + " returned HTTP " + responseCode
                    + " (could not read error response: " + exception.getMessage() + ")", exception);
        }
        return new IOException(renderer + " returned HTTP " + responseCode
                + (responseBody.isEmpty() ? "" : ": " + responseBody));
    }

    static String readErrorBody(final InputStream input) throws IOException {
        if (input == null) {
            return "";
        }
        try (InputStream stream = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            final byte[] buffer = new byte[1024];
            int count;
            while (output.size() <= MAX_ERROR_BODY_BYTES
                    && (count = stream.read(buffer, 0,
                    Math.min(buffer.length, MAX_ERROR_BODY_BYTES + 1 - output.size()))) != -1) {
                output.write(buffer, 0, count);
            }
            final byte[] bytes = output.toByteArray();
            final boolean truncated = bytes.length > MAX_ERROR_BODY_BYTES;
            return new String(bytes, 0, Math.min(bytes.length, MAX_ERROR_BODY_BYTES), UTF_8).trim()
                    + (truncated ? " …" : "");
        }
    }

    private static String checkedSvg(final String value) throws IOException {
        final String svg = DiagramSourceHelper.normalizeSvg(value);
        if (!isSvg(svg)) {
            throw new IOException("Renderer returned an invalid SVG document.");
        }
        return svg;
    }

    private static boolean isSvg(final String value) {
        return value != null && value.toLowerCase(java.util.Locale.ROOT).contains("<svg")
                && value.toLowerCase(java.util.Locale.ROOT).contains("</svg>");
    }

    private void deliver(final String requestId, final String svg, final String error) {
        final WebView view = webView.get();
        if (view == null) {
            return;
        }
        final String callback = "window.__markorOnTikzResult&&window.__markorOnTikzResult("
                + JSONObject.quote(requestId) + ","
                + (svg == null ? "null" : JSONObject.quote(svg)) + ","
                + (error == null ? "null" : JSONObject.quote(error)) + ")";
        mainHandler.post(() -> {
            final WebView current = webView.get();
            if (current != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                    current.evaluateJavascript(callback, null);
                } else {
                    current.loadUrl("javascript:" + callback);
                }
            }
        });
    }

    private static final class PatternSupport {
        static boolean hasAxis(final String source) {
            return AXIS_COMMAND.matcher(source).matches();
        }
    }
}
