package net.gsantner.markor.ai_assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;

import org.junit.Test;

public class AiSettingsStoreTest {

    @Test
    public void importingSettingsPreservesThisDevicesName() {
        final Map<String, Object> settings = new HashMap<>();
        settings.put("github_device_name", "This Device");

        AiSettingsStore.importSettingsFromJson(settings,
                "{\"github_device_name\":\"Exporting Device\",\"github_repo\":\"owner/repo\"}");

        assertThat(settings.get("github_device_name")).isEqualTo("This Device");
    }

    @Test
    public void headDefaultSettingsSurviveExportAndImport() {
        final Map<String, Object> savedSettings = new HashMap<>();
        final String customHtml = "<style>\nbody { color: \"red\"; }\n</style>";
        savedSettings.put(AiHeadDefaultStore.KEY_ENABLED, false);
        savedSettings.put(AiHeadDefaultStore.KEY_CUSTOM_HTML, customHtml);

        final String exported = AiSettingsStore.exportSettingsToJson(savedSettings);
        final Map<String, Object> importedSettings = new HashMap<>();
        AiSettingsStore.importSettingsFromJson(importedSettings, exported);

        assertThat(importedSettings.get(AiHeadDefaultStore.KEY_ENABLED)).isEqualTo(false);
        assertThat(importedSettings.get(AiHeadDefaultStore.KEY_CUSTOM_HTML)).isEqualTo(customHtml);
    }

    @Test
    public void annotationToolboxDefaultsOffAndRoundTripsThroughSettingsBackup() {
        final Map<String, Object> defaults = new HashMap<>();
        final String defaultExport = AiSettingsStore.exportSettingsToJson(defaults);
        final Map<String, Object> defaultImport = new HashMap<>();
        AiSettingsStore.importSettingsFromJson(defaultImport, defaultExport);

        assertThat(defaultImport.get(AiSettingsStore.KEY_ANNOTATION_TOOLBOX_ENABLED))
                .isEqualTo(false);

        final Map<String, Object> enabledSettings = new HashMap<>();
        enabledSettings.put(AiSettingsStore.KEY_ANNOTATION_TOOLBOX_ENABLED, true);
        final String exported = AiSettingsStore.exportSettingsToJson(enabledSettings);
        final Map<String, Object> importedSettings = new HashMap<>();
        AiSettingsStore.importSettingsFromJson(importedSettings, exported);

        assertThat(importedSettings.get(AiSettingsStore.KEY_ANNOTATION_TOOLBOX_ENABLED))
                .isEqualTo(true);
    }

    @Test
    public void annotationStylusOnlyDefaultsOffAndRoundTripsThroughSettingsBackup() {
        final Map<String, Object> defaults = new HashMap<>();
        final String defaultExport = AiSettingsStore.exportSettingsToJson(defaults);
        final Map<String, Object> defaultImport = new HashMap<>();
        AiSettingsStore.importSettingsFromJson(defaultImport, defaultExport);

        assertThat(defaultImport.get(AiSettingsStore.KEY_ANNOTATION_STYLUS_ONLY))
                .isEqualTo(false);

        final Map<String, Object> stylusSettings = new HashMap<>();
        stylusSettings.put(AiSettingsStore.KEY_ANNOTATION_STYLUS_ONLY, true);
        final String exported = AiSettingsStore.exportSettingsToJson(stylusSettings);
        final Map<String, Object> importedSettings = new HashMap<>();
        AiSettingsStore.importSettingsFromJson(importedSettings, exported);

        assertThat(importedSettings.get(AiSettingsStore.KEY_ANNOTATION_STYLUS_ONLY))
                .isEqualTo(true);
    }
}
