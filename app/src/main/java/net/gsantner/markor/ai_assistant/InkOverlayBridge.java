package net.gsantner.markor.ai_assistant;

import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public final class InkOverlayBridge {
    private static final String LOG_TAG = "MarkorInkBridge";
    private static final int MAX_PENDING_JSON_CHARS = 16 * 1024 * 1024;
    private static final ScheduledExecutorService SAVE_EXECUTOR =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                final Thread thread = new Thread(runnable, "markor-ink-save");
                thread.setDaemon(true);
                return thread;
            });

    private final File noteFile;
    private final Object saveLock = new Object();
    private final InkStrokeHistory history = new InkStrokeHistory();
    private volatile WebView webView;
    private ScheduledFuture<?> pendingSave;
    private String pendingJson;

    public InkOverlayBridge(final File noteFile) {
        if (noteFile == null) {
            throw new IllegalArgumentException("A note file is required for ink.");
        }
        this.noteFile = noteFile;
    }

    public void attachWebView(final WebView view) {
        webView = view;
    }

    @JavascriptInterface
    public void setFixedPageMode(final boolean enabled) {
        final WebView view = webView;
        if (view == null) {
            return;
        }
        view.post(() -> {
            if (webView == view) {
                final WebSettings settings = view.getSettings();
                settings.setSupportZoom(!enabled);
                settings.setBuiltInZoomControls(!enabled);
            }
        });
    }

    @JavascriptInterface
    public String loadInk() {
        try {
            return InkStorageHelper.loadJson(noteFile);
        } catch (IOException exception) {
            Log.e(LOG_TAG, "Could not load note ink.", exception);
            throw new IllegalStateException("Could not load note ink.", exception);
        }
    }

    @JavascriptInterface
    public void saveInk(final String json) {
        validatePendingJson(json);
        synchronized (saveLock) {
            pendingJson = json;
            if (pendingSave != null) {
                pendingSave.cancel(false);
            }
            pendingSave = SAVE_EXECUTOR.schedule(this::persistPending, 500, TimeUnit.MILLISECONDS);
        }
    }

    @JavascriptInterface
    public boolean checkpointInk(final String strokesJson) {
        return history.checkpoint(validateStrokesJson(strokesJson));
    }

    @JavascriptInterface
    public String undoInk(final String currentStrokesJson) {
        return history.undo(validateStrokesJson(currentStrokesJson));
    }

    @JavascriptInterface
    public String redoInk(final String currentStrokesJson) {
        return history.redo(validateStrokesJson(currentStrokesJson));
    }

    @JavascriptInterface
    public void clearInkHistory() {
        history.clear();
    }

    @JavascriptInterface
    public void flushInk() {
        flushPendingSave();
    }

    public void flushPendingSave() {
        synchronized (saveLock) {
            if (pendingSave != null) {
                pendingSave.cancel(false);
                pendingSave = null;
            }
            persistPending();
        }
    }

    public void detachWebView() {
        final WebView view = webView;
        webView = null;
        if (view != null) {
            view.getSettings().setSupportZoom(true);
            view.getSettings().setBuiltInZoomControls(true);
        }
    }

    public void flushInto(final WebView webView) {
        if (webView == null) {
            flushPendingSave();
            return;
        }
        final String script = "if(window.__markorInkFlush){window.__markorInkFlush();}";
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.KITKAT) {
            webView.evaluateJavascript(script, null);
        } else {
            webView.loadUrl("javascript:" + script);
        }
    }

    public void injectInto(final WebView webView) {
        InkScriptInjector.injectInto(webView);
    }

    private void persistPending() {
        synchronized (saveLock) {
            if (pendingJson != null) {
                final String json = pendingJson;
                pendingJson = null;
                pendingSave = null;
                save(json);
            }
        }
    }

    private void save(final String json) {
        try {
            InkStorageHelper.saveJson(noteFile, json);
        } catch (IOException | IllegalArgumentException exception) {
            Log.e(LOG_TAG, "Could not save note ink.", exception);
        }
    }

    private static void validatePendingJson(final String json) {
        if (json == null || json.length() > MAX_PENDING_JSON_CHARS) {
            throw new IllegalArgumentException("Ink JSON is missing or too large.");
        }
    }

    private static String validateStrokesJson(final String json) {
        if (json == null || json.length() > MAX_PENDING_JSON_CHARS) {
            throw new IllegalArgumentException("Ink stroke history is missing or too large.");
        }
        try {
            return InkStorageHelper.validateStrokesJson(json);
        } catch (IOException exception) {
            throw new IllegalArgumentException("Ink stroke history is invalid.", exception);
        }
    }
}
