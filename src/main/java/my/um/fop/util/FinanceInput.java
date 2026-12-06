package my.um.fop.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Strict parser for the flat, scalar finance API requests. Run on the bounded HTTP body. */
public final class FinanceInput {
    private static final String STRING = "\"(?:[^\"\\\\\\x00-\\x1f]|\\\\(?:[\"\\\\/bfnrt]|u[0-9a-fA-F]{4}))*+\"";
    private static final Pattern FIELD = Pattern.compile("\\s*(" + STRING + ")\\s*:\\s*(" + STRING
        + "|true|false|null|-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?)\\s*");
    private String[] keys = new String[8];
    private String[] rawValues = new String[8];
    private int count;

    public FinanceInput(String json) {
        String s = json.trim();
        if (s.length() < 2 || s.charAt(0) != '{' || s.charAt(s.length() - 1) != '}') throw malformed();
        int end = s.length() - 1;
        if (s.substring(1, end).isBlank()) return;
        Matcher matcher = FIELD.matcher(s);
        int index = 1;
        while (true) {
            matcher.region(index, end);
            if (!matcher.lookingAt()) throw malformed();
            String key = Json.decodeStringLiteral(matcher.group(1));
            if (find(key) >= 0) throw new IllegalArgumentException("Duplicate JSON field: " + key);
            if (count == keys.length) {
                String[] newKeys = new String[count * 2];
                String[] newValues = new String[count * 2];
                for (int i = 0; i < count; i++) {
                    newKeys[i] = keys[i];
                    newValues[i] = rawValues[i];
                }
                keys = newKeys;
                rawValues = newValues;
            }
            keys[count] = key;
            rawValues[count++] = matcher.group(2);
            index = matcher.end();
            if (index == end) return;
            if (s.charAt(index++) != ',') throw malformed();
        }
    }

    private static IllegalArgumentException malformed() { return new IllegalArgumentException("Expected a flat JSON object."); }

    private int find(String key) {
        for (int i = 0; i < count; i++) if (keys[i].equals(key)) return i;
        return -1;
    }

    public String get(String key) {
        int index = find(key);
        if (index < 0) return null;
        String value = rawValues[index];
        if ("null".equals(value)) return null;
        if (value.startsWith("\"")) return Json.decodeStringLiteral(value);
        // Domain validators accept numeric literals and report their specific money/threshold errors.
        return switch (key) {
            case "balance", "amount", "monthlyLimit", "alertThresholdPct", "principal", "termMonths", "target" -> value;
            default -> throw new IllegalArgumentException(key + " must be a JSON string.");
        };
    }

    public boolean allowOverBudget() {
        return booleanField("allowOverBudget");
    }

    /** Parses a JSON boolean field; missing or false yield false, anything else must be true. */
    public boolean booleanField(String key) {
        int index = find(key);
        if (index < 0 || "false".equals(rawValues[index])) return false;
        if ("true".equals(rawValues[index])) return true;
        throw new IllegalArgumentException(key + " must be a JSON boolean.");
    }

    /** Raw value of a field that may be a JSON boolean (returns null when absent). */
    public String getBoolean(String key) {
        int index = find(key);
        if (index < 0) return null;
        String value = rawValues[index];
        if ("true".equals(value) || "false".equals(value)) return value;
        throw new IllegalArgumentException(key + " must be a JSON boolean.");
    }
}
