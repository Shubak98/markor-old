package net.gsantner.markor.ai_assistant;

import android.content.Context;
import android.content.SharedPreferences;

import net.gsantner.markor.ApplicationObject;
import net.gsantner.markor.R;
import net.gsantner.markor.model.AppSettings;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;

public final class AiHeadDefaultStore {
    static final String PREFERENCES_NAME = "markor_ai_assistant_prefs";
    static final String KEY_ENABLED = "head_default_enabled";
    static final String KEY_CUSTOM_HTML = "head_default_custom_html";
    private static final String KEY_LAST_SYNCED_HTML = "head_default_last_synced_html";

    interface Preferences {
        boolean getBoolean(String key, boolean defaultValue);

        String getString(String key, String defaultValue);

        void putBoolean(String key, boolean value);

        void putString(String key, String value);
    }

    interface InjectHead {
        String get();

        void set(String html);
    }

    interface BuiltInTemplate {
        String load() throws IOException;
    }

    private final Preferences preferences;
    private final InjectHead injectHead;
    private final BuiltInTemplate builtInTemplate;

    public AiHeadDefaultStore(final Context context) {
        if (context == null) {
            throw new IllegalArgumentException("A context is required.");
        }
        final Context appContext = context.getApplicationContext();
        final SharedPreferences sharedPreferences = appContext.getSharedPreferences(
                PREFERENCES_NAME, Context.MODE_PRIVATE);
        preferences = new Preferences() {
            @Override
            public boolean getBoolean(final String key, final boolean defaultValue) {
                return sharedPreferences.getBoolean(key, defaultValue);
            }

            @Override
            public String getString(final String key, final String defaultValue) {
                return sharedPreferences.getString(key, defaultValue);
            }

            @Override
            public void putBoolean(final String key, final boolean value) {
                if (!sharedPreferences.edit().putBoolean(key, value).commit()) {
                    throw new IllegalStateException("Could not save Head Default settings.");
                }
            }

            @Override
            public void putString(final String key, final String value) {
                if (!sharedPreferences.edit().putString(key, value).commit()) {
                    throw new IllegalStateException("Could not save Head Default settings.");
                }
            }
        };
        injectHead = new InjectHead() {
            @Override
            public String get() {
                final AppSettings appSettings = ApplicationObject.settings();
                if (appSettings == null) {
                    throw new IllegalStateException("Markor settings are not initialized.");
                }
                return appSettings.getInjectedHeader();
            }

            @Override
            public void set(final String html) {
                final AppSettings appSettings = ApplicationObject.settings();
                if (appSettings == null) {
                    throw new IllegalStateException("Markor settings are not initialized.");
                }
                appSettings.setString(R.string.pref_key__inject_to_head, html);
            }
        };
        builtInTemplate = () -> readBuiltInTemplate(appContext);
    }

    AiHeadDefaultStore(final Preferences preferences, final InjectHead injectHead,
            final BuiltInTemplate builtInTemplate) {
        if (preferences == null || injectHead == null || builtInTemplate == null) {
            throw new IllegalArgumentException("Head Default dependencies are required.");
        }
        this.preferences = preferences;
        this.injectHead = injectHead;
        this.builtInTemplate = builtInTemplate;
    }

    public boolean isEnabled() {
        return preferences.getBoolean(KEY_ENABLED, true);
    }

    public String getCustomHtml() {
        return preferences.getString(KEY_CUSTOM_HTML, "");
    }

    public String getBuiltInHtml() {
        try {
            return builtInTemplate.load();
        } catch (IOException exception) {
            throw new IllegalStateException("Could not load the built-in Head Default template.",
                    exception);
        }
    }

    public String getActiveHtml() {
        final String customHtml = getCustomHtml();
        return customHtml.isEmpty() ? getBuiltInHtml() : customHtml;
    }

    public void setEnabled(final boolean enabled) {
        preferences.putBoolean(KEY_ENABLED, enabled);
        syncToMarkorInjectHead();
    }

    public void saveCustomHtml(final String html) {
        if (html == null) {
            throw new IllegalArgumentException("Head Default HTML cannot be null.");
        }
        preferences.putString(KEY_CUSTOM_HTML, html);
    }

    public void resetToBuiltIn() {
        preferences.putString(KEY_CUSTOM_HTML, "");
        syncToMarkorInjectHead();
    }

    public void syncToMarkorInjectHead() {
        final String currentHtml = injectHead.get();
        if (isEnabled()) {
            final String activeHtml = getActiveHtml();
            injectHead.set(activeHtml);
            preferences.putString(KEY_LAST_SYNCED_HTML, activeHtml);
            return;
        }

        if (currentHtml != null && !currentHtml.isEmpty()
                && (currentHtml.equals(preferences.getString(KEY_LAST_SYNCED_HTML, ""))
                || currentHtml.equals(getCustomHtml())
                || currentHtml.equals(getBuiltInHtml()))) {
            injectHead.set("");
            preferences.putString(KEY_LAST_SYNCED_HTML, "");
        }
    }

    void syncBuiltInIfUnchanged() {
        if (!isEnabled() || !getCustomHtml().isEmpty()) {
            return;
        }

        final String currentHtml = injectHead.get();
        final String lastSyncedHtml = preferences.getString(KEY_LAST_SYNCED_HTML, "");
        final String builtInHtml = getBuiltInHtml();
        if (currentHtml == null || currentHtml.trim().isEmpty()
                || currentHtml.equals(lastSyncedHtml) || currentHtml.equals(builtInHtml)) {
            injectHead.set(builtInHtml);
            preferences.putString(KEY_LAST_SYNCED_HTML, builtInHtml);
        }
    }

    public static void syncToMarkorInjectHead(final Context context) {
        new AiHeadDefaultStore(context).syncToMarkorInjectHead();
    }

    public static void initializeIfMarkorInjectHeadEmpty(final Context context) {
        if (context == null) {
            throw new IllegalArgumentException("A context is required.");
        }
        final AiHeadDefaultStore store = new AiHeadDefaultStore(context);
        if (!store.isEnabled()) {
            return;
        }
        final AppSettings appSettings = ApplicationObject.settings();
        if (appSettings == null) {
            throw new IllegalStateException("Markor settings are not initialized.");
        }
        store.syncBuiltInIfUnchanged();
    }

    private static String readBuiltInTemplate(final Context context) throws IOException {
        final StringBuilder html = new StringBuilder();
        try (InputStream input = context.getAssets().open("ai_assistant/head_default.html");
                Reader reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            final char[] buffer = new char[4096];
            int count;
            while ((count = reader.read(buffer)) != -1) {
                html.append(buffer, 0, count);
            }
        }
        return html.toString();
    }
}
