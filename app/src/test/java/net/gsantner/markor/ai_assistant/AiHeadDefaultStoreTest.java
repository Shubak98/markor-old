package net.gsantner.markor.ai_assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;

import org.junit.Test;

public class AiHeadDefaultStoreTest {
    private static final String BUILT_IN_HTML = "<head>Built-in\n</head>";

    @Test
    public void defaultsToBuiltInTemplateWhenNoCustomHtmlIsSaved() {
        final AiHeadDefaultStore store = newStore(new HashMap<>(), new StringValue());

        assertThat(store.isEnabled()).isTrue();
        assertThat(store.getCustomHtml()).isEmpty();
        assertThat(store.getActiveHtml()).isEqualTo(BUILT_IN_HTML);
    }

    @Test
    public void customHtmlOverridesBuiltInTemplate() {
        final AiHeadDefaultStore store = newStore(new HashMap<>(), new StringValue());
        final String customHtml = "<style>body { color: red; }</style>";

        store.saveCustomHtml(customHtml);

        assertThat(store.getActiveHtml()).isEqualTo(customHtml);
    }

    @Test
    public void resettingRestoresBuiltInAndSyncsItToMarkor() {
        final StringValue injectedHtml = new StringValue();
        final AiHeadDefaultStore store = newStore(new HashMap<>(), injectedHtml);
        store.saveCustomHtml("<style>custom</style>");
        store.setEnabled(true);

        store.resetToBuiltIn();

        assertThat(store.getCustomHtml()).isEmpty();
        assertThat(store.getActiveHtml()).isEqualTo(BUILT_IN_HTML);
        assertThat(injectedHtml.value).isEqualTo(BUILT_IN_HTML);
    }

    @Test
    public void disablingClearsHeadDefaultButPreservesUnrelatedInjectedHtml() {
        final StringValue injectedHtml = new StringValue();
        final AiHeadDefaultStore store = newStore(new HashMap<>(), injectedHtml);
        store.setEnabled(true);
        store.setEnabled(false);
        assertThat(injectedHtml.value).isEmpty();

        injectedHtml.value = "<style>user-owned</style>";
        store.setEnabled(false);

        assertThat(injectedHtml.value).isEqualTo("<style>user-owned</style>");
    }

    @Test
    public void startupRefreshesPreviouslySyncedBuiltInTemplate() {
        final Map<String, Object> values = new HashMap<>();
        final StringValue injectedHtml = new StringValue();
        final String previousTemplate = "<head>Previous built-in</head>";
        final String updatedTemplate = "<head>Updated built-in</head>";
        values.put(AiHeadDefaultStore.KEY_LAST_SYNCED_HTML, previousTemplate);
        injectedHtml.value = previousTemplate;
        final AiHeadDefaultStore.Preferences preferences = newPreferences(values);
        final AiHeadDefaultStore store = new AiHeadDefaultStore(preferences, injectedHtml,
                () -> updatedTemplate);

        store.syncBuiltInIfUnchanged();

        assertThat(injectedHtml.value).isEqualTo(updatedTemplate);
        assertThat(values.get(AiHeadDefaultStore.KEY_LAST_SYNCED_HTML)).isEqualTo(updatedTemplate);
    }

    @Test
    public void startupDoesNotReplaceCustomTemplate() {
        final Map<String, Object> values = new HashMap<>();
        final StringValue injectedHtml = new StringValue();
        final String customTemplate = "<style>custom</style>";
        values.put(AiHeadDefaultStore.KEY_CUSTOM_HTML, customTemplate);
        values.put(AiHeadDefaultStore.KEY_LAST_SYNCED_HTML, "<head>Previous built-in</head>");
        injectedHtml.value = "<style>unrelated</style>";
        final AiHeadDefaultStore store = new AiHeadDefaultStore(newPreferences(values),
                injectedHtml, () -> "<head>Updated built-in</head>");

        store.syncBuiltInIfUnchanged();

        assertThat(injectedHtml.value).isEqualTo("<style>unrelated</style>");
        assertThat(values.get(AiHeadDefaultStore.KEY_LAST_SYNCED_HTML))
                .isEqualTo("<head>Previous built-in</head>");
    }

    @Test
    public void startupPreservesUnrelatedInjectedHtml() {
        final Map<String, Object> values = new HashMap<>();
        final StringValue injectedHtml = new StringValue();
        values.put(AiHeadDefaultStore.KEY_LAST_SYNCED_HTML, "<head>Previous built-in</head>");
        injectedHtml.value = "<style>unrelated</style>";
        final AiHeadDefaultStore store = new AiHeadDefaultStore(newPreferences(values),
                injectedHtml, () -> "<head>Updated built-in</head>");

        store.syncBuiltInIfUnchanged();

        assertThat(injectedHtml.value).isEqualTo("<style>unrelated</style>");
        assertThat(values.get(AiHeadDefaultStore.KEY_LAST_SYNCED_HTML))
                .isEqualTo("<head>Previous built-in</head>");
    }

    private static AiHeadDefaultStore.Preferences newPreferences(
            final Map<String, Object> values) {
        return new AiHeadDefaultStore.Preferences() {
            @Override
            public boolean getBoolean(final String key, final boolean defaultValue) {
                final Object value = values.get(key);
                return value instanceof Boolean ? (Boolean) value : defaultValue;
            }

            @Override
            public String getString(final String key, final String defaultValue) {
                final Object value = values.get(key);
                return value instanceof String ? (String) value : defaultValue;
            }

            @Override
            public void putBoolean(final String key, final boolean value) {
                values.put(key, value);
            }

            @Override
            public void putString(final String key, final String value) {
                values.put(key, value);
            }
        };
    }

    private static AiHeadDefaultStore newStore(final Map<String, Object> values,
            final StringValue injectedHtml) {
        return new AiHeadDefaultStore(newPreferences(values), injectedHtml,
                () -> BUILT_IN_HTML);
    }

    private static final class StringValue implements AiHeadDefaultStore.InjectHead {
        private String value = "";

        @Override
        public String get() {
            return value;
        }

        @Override
        public void set(final String html) {
            value = html;
        }
    }
}
