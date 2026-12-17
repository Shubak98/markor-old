/*#######################################################
 *
 *   License of this file: Apache 2.0
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
#########################################################*/
package net.gsantner.markor.ai_assistant;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Base64;
import android.util.Log;
import android.webkit.ConsoleMessage;
import android.webkit.DownloadListener;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.PermissionRequest;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import net.gsantner.markor.web.MarkorWebViewClient;
import net.gsantner.opoc.web.GsWebViewChromeClient;

import java.lang.ref.WeakReference;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AiHtmlBrowserHelper {
    private static final String TAG = "MarkorHtmlApp";
    private static final ExecutorService DOWNLOAD_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final Map<File, WeakReference<WebView>> WEB_VIEWS = new WeakHashMap<>();
    private static final Map<WebView, WeakReference<File>> WEB_VIEW_FILES = new WeakHashMap<>();
    private static final Map<File, ArrayDeque<String>> CONSOLE_ERRORS = new WeakHashMap<>();
    private static WeakReference<File> recentHtmlFile = new WeakReference<>(null);

    private AiHtmlBrowserHelper() {
    }

    public interface FileChooserHandler {
        void openFileChooser(ValueCallback<Uri[]> callback, WebChromeClient.FileChooserParams params);
    }

    public static boolean isStandaloneHtmlFile(final File file) {
        if (file == null) {
            return false;
        }
        final String name = file.getName().toLowerCase(Locale.ROOT);
        return name.endsWith(".html") || name.endsWith(".htm");
    }

    @SuppressWarnings("deprecation")
    public static void configureForHtmlApp(final WebView webView) {
        final WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccessFromFileURLs(true);
        settings.setAllowUniversalAccessFromFileURLs(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setTextZoom(100);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        }
        webView.setBackgroundColor(android.graphics.Color.WHITE);
    }

    @SuppressWarnings("deprecation")
    public static void restoreMarkorWebViewDefaults(final WebView webView) {
        final WebSettings settings = webView.getSettings();
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setUseWideViewPort(false);
        settings.setLoadWithOverviewMode(false);
        settings.setSupportZoom(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        }
        webView.setBackgroundColor(android.graphics.Color.TRANSPARENT);
    }

    public static void loadRawHtml(final WebView webView, final File file, final String rawHtml) {
        loadRawHtml(webView, file, rawHtml, null);
    }

    public static void loadRawHtml(final WebView webView, final File file, final String rawHtml,
            final HtmlStateSyncBridge stateBridge) {
        synchronized (WEB_VIEWS) {
            WEB_VIEWS.put(file, new WeakReference<>(webView));
            WEB_VIEW_FILES.put(webView, new WeakReference<>(file));
            recentHtmlFile = new WeakReference<>(file);
            clearConsoleErrorsLocked(file);
        }
        final File parent = file.getAbsoluteFile().getParentFile();
        final String baseUrl = Uri.fromFile(parent == null ? new File("/") : parent).toString() + "/";
        final String html = stateBridge == null ? rawHtml : stateBridge.injectIntoHtml(rawHtml);
        webView.loadDataWithBaseURL(baseUrl, html, "text/html", "UTF-8", null);
    }

    public static WebView getWebViewForFile(final File file) {
        if (file == null) {
            return null;
        }
        synchronized (WEB_VIEWS) {
            final WeakReference<WebView> reference = WEB_VIEWS.get(file);
            return reference == null ? null : reference.get();
        }
    }

    public static String getRecentConsoleErrorsText() {
        final File file = recentHtmlFile.get();
        return getRecentConsoleErrorsText(file);
    }

    public static String getRecentConsoleErrorsText(final File file) {
        if (file == null) {
            return "";
        }
        synchronized (WEB_VIEWS) {
            final ArrayDeque<String> errors = CONSOLE_ERRORS.get(file);
            if (errors == null || errors.isEmpty()) {
                return "";
            }
            final StringBuilder result = new StringBuilder();
            for (String error : errors) {
                if (result.length() > 0) {
                    result.append('\n');
                }
                result.append(error);
            }
            return result.toString();
        }
    }

    public static MarkorWebViewClient createWebViewClient(final WebView webView, final Activity activity) {
        return new MarkorWebViewClient(webView, activity) {
            @Override
            public void onPageStarted(final WebView view, final String url,
                    final android.graphics.Bitmap favicon) {
                clearConsoleErrorsForWebView(view);
                super.onPageStarted(view, url, favicon);
            }

            @Override
            public void onPageFinished(final WebView view, final String url) {
                super.onPageFinished(view, url);
                injectBlobDownloadHandler(view);
            }

            @Override
            public boolean shouldOverrideUrlLoading(final WebView view, final String url) {
                if (url == null || url.startsWith("#")) {
                    return false;
                }

                final Uri uri = Uri.parse(url);
                final String scheme = uri.getScheme();
                if (scheme == null || "javascript".equalsIgnoreCase(scheme)
                        || "file".equalsIgnoreCase(scheme)
                        || ("about".equalsIgnoreCase(scheme)
                        && "blank".equalsIgnoreCase(uri.getSchemeSpecificPart()))) {
                    return false;
                }
                if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
                    try {
                        activity.startActivity(new Intent(Intent.ACTION_VIEW, uri));
                    } catch (android.content.ActivityNotFoundException exception) {
                        Log.e(TAG, "No browser can open " + url, exception);
                        Toast.makeText(activity, "No browser is available to open this link.",
                                Toast.LENGTH_SHORT).show();
                    }
                    return true;
                }
                return true;
            }
        };
    }

    public static WebChromeClient createWebChromeClient(
            final WebView webView,
            final Activity activity,
            final FrameLayout fullscreenContainer,
            final FileChooserHandler fileChooserHandler
    ) {
        return new HtmlWebChromeClient(webView, activity, fullscreenContainer, fileChooserHandler);
    }

    public static DownloadListener createDownloadListener(final Context context) {
        final Context appContext = context.getApplicationContext();
        return (url, userAgent, contentDisposition, mimeType, contentLength) -> {
            if (url == null) {
                return;
            }
            if (url.startsWith("data:")) {
                final String filename = URLUtil.guessFileName(url, contentDisposition, mimeType);
                DOWNLOAD_EXECUTOR.execute(() -> saveDataUrl(appContext, url, filename, mimeType));
            } else if (url.startsWith("http://") || url.startsWith("https://")) {
                enqueueRemoteDownload(appContext, url,
                        safeFilename(URLUtil.guessFileName(url, contentDisposition, mimeType), "download"), mimeType);
            } else {
                Log.d(TAG, "Ignoring unsupported download URL scheme.");
            }
        };
    }

    public static void injectBlobDownloadHandler(final WebView webView) {
        final String javascript = "(function(){"
                + "if(window.__markorBlobDownloadHandler)return;"
                + "window.__markorBlobDownloadHandler=true;"
                + "document.addEventListener('click',function(e){"
                + "var a=e.target;while(a&&a.tagName!=='A')a=a.parentNode;"
                + "if(!a||!a.hasAttribute('download')||!/^blob:/i.test(a.href))return;"
                + "e.preventDefault();e.stopPropagation();"
                + "var x=new XMLHttpRequest();x.open('GET',a.href);x.responseType='blob';"
                + "x.onload=function(){var r=new FileReader();r.onloadend=function(){"
                + "var d=String(r.result||'').split(',')[1]||'';"
                + "window.MarkorHtmlDownloadBridge.saveBase64File("
                + "a.getAttribute('download')||'download',(x.response&&x.response.type)||'',d);};"
                + "r.readAsDataURL(x.response);};x.send();"
                + "},true);})();";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            webView.evaluateJavascript(javascript, null);
        } else {
            webView.loadUrl("javascript:" + javascript);
        }
    }

    public static final class MarkorHtmlDownloadBridge {
        private final Context context;

        public MarkorHtmlDownloadBridge(final Context context) {
            this.context = context.getApplicationContext();
        }

        @android.webkit.JavascriptInterface
        public void saveBase64File(final String filename, final String mimeType, final String base64Data) {
            DOWNLOAD_EXECUTOR.execute(() -> {
                try {
                    final byte[] data = Base64.decode(base64Data == null ? "" : base64Data, Base64.DEFAULT);
                    saveToDownloads(context, filename, mimeType, data);
                } catch (IllegalArgumentException | SecurityException | IOException exception) {
                    Log.e(TAG, "Could not save an HTML app download.", exception);
                    showToast(context, "Could not save the download.");
                }
            });
        }
    }

    private static final class HtmlWebChromeClient extends GsWebViewChromeClient {
        private final WebView webView;
        private final Activity activity;
        private final FileChooserHandler fileChooserHandler;

        HtmlWebChromeClient(
                final WebView webView,
                final Activity activity,
                final FrameLayout fullscreenContainer,
                final FileChooserHandler fileChooserHandler
        ) {
            super(webView, activity, fullscreenContainer);
            this.webView = webView;
            this.activity = activity;
            this.fileChooserHandler = fileChooserHandler;
        }

        @Override
        public boolean onJsAlert(final WebView view, final String url, final String message,
                                 final JsResult result) {
            final boolean[] settled = {false};
            new AlertDialog.Builder(activity)
                    .setMessage(message)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        settled[0] = true;
                        result.confirm();
                    })
                    .setOnCancelListener(dialog -> {
                        if (!settled[0]) {
                            settled[0] = true;
                            result.confirm();
                        }
                    })
                    .setOnDismissListener(dialog -> {
                        if (!settled[0]) {
                            settled[0] = true;
                            result.confirm();
                        }
                    })
                    .show();
            return true;
        }

        @Override
        public boolean onJsConfirm(final WebView view, final String url, final String message,
                                   final JsResult result) {
            final boolean[] settled = {false};
            new AlertDialog.Builder(activity)
                    .setMessage(message)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        settled[0] = true;
                        result.confirm();
                    })
                    .setNegativeButton(android.R.string.cancel, (dialog, which) -> {
                        settled[0] = true;
                        result.cancel();
                    })
                    .setOnCancelListener(dialog -> {
                        if (!settled[0]) {
                            settled[0] = true;
                            result.cancel();
                        }
                    })
                    .setOnDismissListener(dialog -> {
                        if (!settled[0]) {
                            settled[0] = true;
                            result.cancel();
                        }
                    })
                    .show();
            return true;
        }

        @Override
        public boolean onJsPrompt(final WebView view, final String url, final String message,
                                  final String defaultValue, final JsPromptResult result) {
            final EditText input = new EditText(activity);
            input.setText(defaultValue);
            final boolean[] settled = {false};
            new AlertDialog.Builder(activity)
                    .setMessage(message)
                    .setView(input)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        settled[0] = true;
                        result.confirm(input.getText().toString());
                    })
                    .setNegativeButton(android.R.string.cancel, (dialog, which) -> {
                        settled[0] = true;
                        result.cancel();
                    })
                    .setOnCancelListener(dialog -> {
                        if (!settled[0]) {
                            settled[0] = true;
                            result.cancel();
                        }
                    })
                    .setOnDismissListener(dialog -> {
                        if (!settled[0]) {
                            settled[0] = true;
                            result.cancel();
                        }
                    })
                    .show();
            return true;
        }

        @Override
        public boolean onShowFileChooser(final WebView webView,
                                         final ValueCallback<Uri[]> filePathCallback,
                                         final FileChooserParams fileChooserParams) {
            if (fileChooserHandler == null) {
                filePathCallback.onReceiveValue(null);
                return false;
            }
            fileChooserHandler.openFileChooser(filePathCallback, fileChooserParams);
            return true;
        }

        @Override
        public void onPermissionRequest(final PermissionRequest request) {
            request.deny();
        }

        @Override
        public boolean onConsoleMessage(final ConsoleMessage consoleMessage) {
            Log.d(TAG, consoleMessage.message() + " (" + consoleMessage.sourceId()
                    + ":" + consoleMessage.lineNumber() + ")");
            if (consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR
                    || consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.WARNING) {
                recordConsoleMessage(webView, consoleMessage);
            }
            return true;
        }
    }

    private static void clearConsoleErrorsForWebView(final WebView webView) {
        synchronized (WEB_VIEWS) {
            final WeakReference<File> reference = WEB_VIEW_FILES.get(webView);
            final File file = reference == null ? null : reference.get();
            if (file != null) {
                clearConsoleErrorsLocked(file);
                recentHtmlFile = new WeakReference<>(file);
            }
        }
    }

    private static void clearConsoleErrorsLocked(final File file) {
        if (file != null) {
            CONSOLE_ERRORS.remove(file);
        }
    }

    private static void recordConsoleMessage(final WebView webView,
            final ConsoleMessage consoleMessage) {
        synchronized (WEB_VIEWS) {
            final WeakReference<File> reference = WEB_VIEW_FILES.get(webView);
            final File file = reference == null ? null : reference.get();
            if (file == null) {
                return;
            }
            ArrayDeque<String> errors = CONSOLE_ERRORS.get(file);
            if (errors == null) {
                errors = new ArrayDeque<>();
                CONSOLE_ERRORS.put(file, errors);
            }
            while (errors.size() >= 10) {
                errors.removeFirst();
            }
            errors.addLast("[Line " + consoleMessage.lineNumber() + "] "
                    + consoleMessage.message());
            recentHtmlFile = new WeakReference<>(file);
        }
    }

    private static void saveDataUrl(final Context context, final String url,
                                    final String filename, final String fallbackMimeType) {
        try {
            final int comma = url.indexOf(',');
            if (comma < 0) {
                throw new IOException("Malformed data URL.");
            }
            final String metadata = url.substring(5, comma);
            final String mimeType = metadata.isEmpty() || metadata.startsWith(";")
                    ? fallbackMimeType : metadata.split(";", 2)[0];
            final String payload = url.substring(comma + 1);
            final byte[] bytes = metadata.toLowerCase(Locale.ROOT).contains(";base64")
                    ? Base64.decode(payload, Base64.DEFAULT)
                    : URLDecoder.decode(payload.replace("+", "%2B"), "UTF-8")
                            .getBytes(Charset.forName("UTF-8"));
            saveToDownloads(context, filename, mimeType, bytes);
        } catch (IllegalArgumentException | SecurityException | IOException exception) {
            Log.e(TAG, "Could not save a data URL download.", exception);
            showToast(context, "Could not save the download.");
        }
    }

    private static void saveToDownloads(final Context context, final String requestedFilename,
                                        final String mimeType, final byte[] data) throws IOException {
        final String filename = safeFilename(requestedFilename, "download");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            final ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, filename);
            values.put(MediaStore.MediaColumns.MIME_TYPE,
                    mimeType == null || mimeType.isEmpty() ? "application/octet-stream" : mimeType);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
            final Uri item = context.getContentResolver()
                    .insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (item == null) {
                throw new IOException("Downloads provider did not create an item.");
            }
            try (OutputStream output = context.getContentResolver().openOutputStream(item)) {
                if (output == null) {
                    throw new IOException("Downloads provider did not open the new file.");
                }
                output.write(data);
            } catch (IOException | SecurityException exception) {
                context.getContentResolver().delete(item, null, null);
                throw exception;
            }
            final ContentValues published = new ContentValues();
            published.put(MediaStore.MediaColumns.IS_PENDING, 0);
            context.getContentResolver().update(item, published, null, null);
        } else {
            final File directory = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (!directory.exists() && !directory.mkdirs()) {
                throw new IOException("Could not create the Downloads directory.");
            }
            final File destination = uniqueFile(directory, filename);
            try (FileOutputStream output = new FileOutputStream(destination)) {
                output.write(data);
            }
        }
        showToast(context, "Saved to Downloads: " + filename);
    }

    private static void enqueueRemoteDownload(final Context context, final String url,
                                              final String filename, final String mimeType) {
        try {
            final DownloadManager manager =
                    (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
            if (manager == null) {
                throw new IOException("Download service is unavailable.");
            }
            final DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url))
                    .setTitle(filename)
                    .setDescription("Downloading from HTML app")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename);
            if (mimeType != null && !mimeType.isEmpty()) {
                request.setMimeType(mimeType);
            }
            manager.enqueue(request);
            showToast(context, "Download started: " + filename);
        } catch (IllegalArgumentException | SecurityException | IOException exception) {
            Log.e(TAG, "Could not start an HTML app download.", exception);
            showToast(context, "Could not start the download.");
        }
    }

    private static String safeFilename(final String filename, final String fallback) {
        if (filename == null || filename.trim().isEmpty()) {
            return fallback;
        }
        String basename = filename.replace('\\', '/');
        basename = basename.substring(basename.lastIndexOf('/') + 1).trim();
        basename = basename.replaceAll("[\\p{Cntrl}]", "_");
        return basename.isEmpty() || ".".equals(basename) || "..".equals(basename)
                ? fallback : basename;
    }

    private static File uniqueFile(final File directory, final String filename) {
        File result = new File(directory, filename);
        int suffix = 1;
        final int extensionIndex = filename.lastIndexOf('.');
        final String stem = extensionIndex > 0 ? filename.substring(0, extensionIndex) : filename;
        final String extension = extensionIndex > 0 ? filename.substring(extensionIndex) : "";
        while (result.exists()) {
            result = new File(directory, stem + " (" + suffix++ + ")" + extension);
        }
        return result;
    }

    private static void showToast(final Context context, final String message) {
        MAIN_HANDLER.post(() -> Toast.makeText(context, message, Toast.LENGTH_SHORT).show());
    }
}
