package my.um.fop;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import my.um.fop.util.ConfigService;

/**
 * Config file loading tests: KEY=VALUE parsing, comments, blank lines, quote stripping,
 * FOP_CONFIG_FILE override, and environment-variable precedence over config.txt.
 */
public final class ConfigTests {
    private ConfigTests() {
    }

    public static void run() throws IOException {
        testParsing();
        testFileOverrideAndPrecedence();
        testAiLogAppend();
    }

    private static void testAiLogAppend() throws IOException {
        // appendAiLogToFile must create the file, write UTF-8, and emit exactly one
        // pipe-delimited line containing timestamp, model, prompt, and reply.
        File tmpDir = java.nio.file.Files.createTempDirectory("fop-ailog").toFile();
        tmpDir.deleteOnExit();
        File logFile = new File(tmpDir, "ai_log.txt");
        logFile.deleteOnExit();
        my.um.fop.ai.PiHarnessService.appendAiLogToFile(
            logFile, "ilmu/ilmu-glm-5.3", "How do PTPTN repayments work?",
            "PTPTN is repaid via salary deduction.\nSee BNM guidance | alert: none\r\n");
        assert logFile.isFile() : "Expected ai_log.txt to be created by appendAiLogToFile";
        StringBuilder sb = new StringBuilder();
        try (java.io.BufferedReader reader = new java.io.BufferedReader(
                 new java.io.InputStreamReader(new java.io.FileInputStream(logFile), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
        }
        String[] lines = sb.toString().split("\n", -1);
        int nonEmpty = 0;
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].isEmpty()) {
                nonEmpty++;
            }
        }
        assert nonEmpty == 1 : "Expected exactly one log line, got: " + nonEmpty;
        String entry = lines[0];
        assert entry.contains("ilmu/ilmu-glm-5.3") : "Missing model in log entry: " + entry;
        assert entry.contains("How do PTPTN repayments work?") : "Missing prompt in log entry: " + entry;
        assert entry.contains("PTPTN is repaid via salary deduction.") : "Missing reply in log entry: " + entry;
        assert !entry.contains('|' + "") || entry.split("\\|", -1).length == 4 : "Expected 4 pipe-delimited columns: " + entry;
        assert entry.split("\\|", -1).length == 4 : "Newlines/pipes not sanitized: " + entry;
        // Appending must grow the file, not overwrite it.
        long sizeBefore = logFile.length();
        my.um.fop.ai.PiHarnessService.appendAiLogToFile(logFile, "m2", "p2", "r2");
        assert logFile.length() > sizeBefore : "Expected append semantics, file did not grow";
        tmpDir.delete();
    }

    private static void testParsing() throws IOException {
        File tmp = File.createTempFile("fop-config-parse", ".txt");
        tmp.deleteOnExit();
        write(tmp,
            "# leading comment\n"
                + "\n"
                + "   \n"
                + "ILMU_API_KEY = \"sk-config-key-123\"\n"
                + ";semicolon comment\n"
                + "ILMU_MODEL='ilmu/ilmu-glm-5.3'\n"
                + "  PI_CODING_AGENT_DIR  =  pi-config-with-spaces  \n"
                + "QUOTED_UNMATCHED=\"value\n"
                + "=nokey\n"
                + "NO_EQUALS_LINE\n");

        String apiKey = ConfigService.resolveSettingFromFile(tmp.getAbsolutePath(), "ILMU_API_KEY", null);
        assert "sk-config-key-123".equals(apiKey)
            : "Expected trimmed + double-quote-stripped ILMU_API_KEY, got: "
            + apiKey;

        String model = ConfigService.resolveSettingFromFile(tmp.getAbsolutePath(), "ILMU_MODEL", null);
        assert "ilmu/ilmu-glm-5.3".equals(model)
            : "Expected single-quote-stripped ILMU_MODEL, got: "
            + model;

        String agentDir = ConfigService.resolveSettingFromFile(tmp.getAbsolutePath(), "PI_CODING_AGENT_DIR", null);
        assert "pi-config-with-spaces".equals(agentDir)
            : "Expected trimmed PI_CODING_AGENT_DIR, got: "
            + agentDir;

        String unmatched = ConfigService.resolveSettingFromFile(tmp.getAbsolutePath(), "QUOTED_UNMATCHED", null);
        assert "\"value".equals(unmatched)
            : "Expected unmatched leading quote preserved, got: "
            + unmatched;

        String missing = ConfigService.resolveSettingFromFile(tmp.getAbsolutePath(), "ABSENT_KEY", "default-val");
        assert "default-val".equals(missing)
            : "Expected default for absent key, got: "
            + missing;

        // Full-load snapshot preserves all parseable pairs in file order.
        String[] keys = ConfigService.loadKeysFrom(tmp.getAbsolutePath());
        String[] values = ConfigService.loadValuesFrom(tmp.getAbsolutePath());
        assert keys.length == values.length : "Key/value snapshot length mismatch";
        assert keys.length == 4 : "Expected 4 parseable pairs (comments/blanks/nokey skipped), got " + keys.length;
        assert "ILMU_API_KEY".equals(keys[0]) && "sk-config-key-123".equals(values[0])
            : "Unexpected first pair: "
                + keys[0] + "=" + values[0];
        assert "PI_CODING_AGENT_DIR".equals(keys[2]) : "Unexpected third key: " + keys[2];

        // Missing file yields empty snapshot and no crash.
        assert ConfigService.loadKeysFrom(tmp.getAbsolutePath() + ".does-not-exist").length == 0 : "Expected empty snapshot for a missing config file";

        tmp.delete();
    }

    private static void testFileOverrideAndPrecedence() throws IOException {
        // resolveSettingFromFile consults ONLY the named file (pure file semantics).
        File tmp = File.createTempFile("fop-config-only", ".txt");
        tmp.deleteOnExit();
        write(tmp, "ILMU_API_KEY=sk-from-config-file\n");
        String fromFile = ConfigService.resolveSettingFromFile(tmp.getAbsolutePath(), "ILMU_API_KEY", "fallback");
        assert "sk-from-config-file".equals(fromFile) : "Expected value from named file, got: " + fromFile;
        tmp.delete();

        // Precedence chain: an environment/system-property value that is already set for a
        // real key must win over config.txt content for resolveSetting().
        //
        // ILMU_MODEL is asserted only when the environment does NOT already provide it
        // (so the test stays deterministic on any host); in that case config.txt is the
        // only configured source and must be returned.
        File cfg = File.createTempFile("fop-config-chain", ".txt");
        cfg.deleteOnExit();
        write(cfg,
            "# config chain fixture\n"
                + "ILMU_MODEL=ilmu/ilmu-glm-5.3-from-config\n"
                + "FOP_OFFICER_TOKEN=token-from-config\n");

        String envModel = System.getenv("ILMU_MODEL");
        if (envModel == null || envModel.trim().isEmpty()) {
            String resolvedModel = ConfigService.resolveSettingWithFile(
                cfg.getAbsolutePath(), "ILMU_MODEL", "default-model");
            assert "ilmu/ilmu-glm-5.3-from-config".equals(resolvedModel)
                : "Expected config.txt value when env is unset, got: "
                + resolvedModel;
        } else {
            // Env wins when non-empty.
            assert envModel.trim().equals(
                ConfigService.resolveSettingWithFile(cfg.getAbsolutePath(), "ILMU_MODEL", "default-model"))
                : "Expected non-empty env value to win over config.txt";
        }

        // A system property set at test runtime must win over config.txt (property tier
        // sits above config.txt in the chain).
        String originalToken = System.getProperty("FOP_OFFICER_TOKEN");
        System.setProperty("FOP_OFFICER_TOKEN", "token-from-property");
        try {
            String resolvedToken = ConfigService.resolveSettingWithFile(
                cfg.getAbsolutePath(), "FOP_OFFICER_TOKEN", null);
            assert "token-from-property".equals(resolvedToken)
                : "Expected system property to win over config.txt, got: "
                + resolvedToken;
        } finally {
            if (originalToken == null) {
                System.clearProperty("FOP_OFFICER_TOKEN");
            } else {
                System.setProperty("FOP_OFFICER_TOKEN", originalToken);
            }
        }

        // Blank values in config.txt must NOT satisfy a lookup (falls through to default).
        File blank = File.createTempFile("fop-config-blank", ".txt");
        blank.deleteOnExit();
        write(blank, "ILMU_MODEL=\n");
        String blankResolved = ConfigService.resolveSettingWithFile(blank.getAbsolutePath(), "ILMU_MODEL", "default-model");
        if (System.getenv("ILMU_MODEL") == null || System.getenv("ILMU_MODEL").trim().isEmpty()) {
            assert "default-model".equals(blankResolved)
                : "Expected blank config value to fall through to default, got: "
                + blankResolved;
        }
        blank.delete();
        cfg.delete();
    }

    private static void write(File file, String content) throws IOException {
        try (OutputStreamWriter writer = new OutputStreamWriter(
                 new FileOutputStream(file), StandardCharsets.UTF_8)) {
            writer.write(content);
        }
    }
}
