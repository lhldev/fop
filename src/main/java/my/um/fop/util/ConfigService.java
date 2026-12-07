package my.um.fop.util;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Loads KEY=VALUE settings from a plain-text config file and resolves settings with
 * a strict precedence chain: environment variable, then JVM system property, then
 * {@code config.txt}, then the supplied default. Java never reads {@code .env} directly
 * (Docker Compose injects {@code .env} as environment variables).
 *
 * <p>The config file is {@code config.txt} in the current working directory unless the
 * {@code FOP_CONFIG_FILE} environment variable points elsewhere. Supported syntax:
 * {@code #} or {@code ;} comment lines, blank lines, {@code KEY=VALUE} pairs with the key
 * and value trimmed, and optional matching surrounding single or double quotes stripped
 * from the value.</p>
 *
 * <p>Keys currently consumed by the AI harness: {@code ILMU_API_KEY},
 * {@code ILMU_MODEL}, {@code PI_CODING_AGENT_DIR} (see {@code PiHarnessService.resolveSetting}
 * and {@code Main.main} startup banner).</p>
 */
public final class ConfigService {
    private static final String CONFIG_FILE_ENV_KEY = "FOP_CONFIG_FILE";
    private static final String DEFAULT_CONFIG_FILENAME = "config.txt";
    private static volatile String cachedFileLoadError;

    private ConfigService() {
    }

    /**
     * Absolute/relative path of the config file actually being consulted.
     */
    public static String getConfigFilePath() {
        String override = System.getenv(CONFIG_FILE_ENV_KEY);
        if (override != null && !override.trim().isEmpty()) {
            return override.trim();
        }
        return DEFAULT_CONFIG_FILENAME;
    }

    /**
     * Last I/O or format error encountered while loading the config file, or null.
     */
    public static String getFileLoadError() {
        return cachedFileLoadError;
    }

    /**
     * Resolves a setting: environment variable wins, then system property,
     * then config.txt, then defaultValue. Empty/blank values never shadow higher sources.
     */
    public static String resolveSetting(String key, String defaultValue) {
        // Delegate to PiHarnessService's resolver? No — resolve here to avoid a util->ai dependency.
        String envVal = System.getenv(key);
        if (isNonBlank(envVal)) {
            return envVal.trim();
        }
        String propVal = System.getProperty(key);
        if (isNonBlank(propVal)) {
            return propVal.trim();
        }
        String configVal = readKeyValueFile(getConfigFilePath(), key);
        if (isNonBlank(configVal)) {
            return configVal.trim();
        }
        return defaultValue;
    }

    /**
     * Loads the whole config file into a KEY=VALUE parallel-array snapshot for tests/diagnostics.
     */
    public static String[] loadKeys() {
        return snapshotKeys(loadConfig(getConfigFilePath()));
    }

    public static String[] loadValues() {
        return snapshotValues(loadConfig(getConfigFilePath()));
    }

    /** Snapshot of keys from an explicit config file path (test/diagnostic entry point). */
    public static String[] loadKeysFrom(String path) {
        return snapshotKeys(loadConfig(path));
    }

    /** Snapshot of values from an explicit config file path (test/diagnostic entry point). */
    public static String[] loadValuesFrom(String path) {
        return snapshotValues(loadConfig(path));
    }

    private static String[] snapshotKeys(LoadedConfig config) {
        String[] keys = new String[config.count];
        for (int i = 0; i < config.count; i++) {
            keys[i] = config.keys[i];
        }
        return keys;
    }

    private static String[] snapshotValues(LoadedConfig config) {
        String[] values = new String[config.count];
        for (int i = 0; i < config.count; i++) {
            values[i] = config.values[i];
        }
        return values;
    }

    /**
     * Resolves a setting from a single explicit file only (no env/property/.env tiers).
     * Returns defaultValue when the file is missing or the key is absent/blank.
     * Primarily a test seam; production resolution goes through {@link #resolveSetting}.
     */
    public static String resolveSettingFromFile(String path, String key, String defaultValue) {
        String value = readKeyValueFile(path, key);
        return isNonBlank(value) ? value.trim() : defaultValue;
    }

    /**
     * Full precedence chain against an explicit config file path: environment variable,
     * then system property, then the named file, then defaultValue. Test seam mirroring
     * {@link #resolveSetting} with a controlled file instead of the FOP_CONFIG_FILE target.
     */
    public static String resolveSettingWithFile(String path, String key, String defaultValue) {
        String envVal = System.getenv(key);
        if (isNonBlank(envVal)) {
            return envVal.trim();
        }
        String propVal = System.getProperty(key);
        if (isNonBlank(propVal)) {
            return propVal.trim();
        }
        String fileVal = readKeyValueFile(path, key);
        if (isNonBlank(fileVal)) {
            return fileVal.trim();
        }
        return defaultValue;
    }

    private static boolean isNonBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static LoadedConfig loadConfig(String path) {
        int initialCapacity = 16;
        LoadedConfig config = new LoadedConfig(initialCapacity);
        File file = new File(path);
        if (!file.isFile()) {
            cachedFileLoadError = null;
            return config;
        }
        try (BufferedReader reader = new BufferedReader(
                 new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) {
                    continue;
                }
                int eq = trimmed.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String k = trimmed.substring(0, eq).trim();
                String v = trimmed.substring(eq + 1).trim();
                v = stripSurroundingQuotes(v);
                config.append(k, v);
            }
            cachedFileLoadError = null;
        } catch (IOException ex) {
            cachedFileLoadError = "Failed to read " + path + ": " + ex.getMessage();
        }
        return config;
    }

    static String stripSurroundingQuotes(String value) {
        if (value.length() >= 2
            && ((value.startsWith("\"") && value.endsWith("\""))
                || (value.startsWith("'") && value.endsWith("'")))) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    /**
     * Reads a single key from a KEY=VALUE file (config.txt or .env syntax).
     * Returns null when the file is missing or the key is absent.
     */
    private static String readKeyValueFile(String path, String targetKey) {
        File file = new File(path);
        if (!file.isFile()) {
            return null;
        }
        try (BufferedReader reader = new BufferedReader(
                 new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) {
                    continue;
                }
                int eq = trimmed.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                if (trimmed.substring(0, eq).trim().equals(targetKey)) {
                    String v = stripSurroundingQuotes(trimmed.substring(eq + 1).trim());
                    return v;
                }
            }
        } catch (IOException ignored) {
            return null;
        }
        return null;
    }

    private static final class LoadedConfig {
        private String[] keys;
        private String[] values;
        private int count;

        private LoadedConfig(int capacity) {
            keys = new String[capacity];
            values = new String[capacity];
            count = 0;
        }

        private void append(String key, String value) {
            if (count == keys.length) {
                String[] grownKeys = new String[keys.length * 2];
                String[] grownValues = new String[values.length * 2];
                for (int i = 0; i < count; i++) {
                    grownKeys[i] = keys[i];
                    grownValues[i] = values[i];
                }
                keys = grownKeys;
                values = grownValues;
            }
            keys[count] = key;
            values[count] = value;
            count++;
        }
    }
}
