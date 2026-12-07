package my.um.fop.util;

/**
 * Zero-dependency JSON serializer and field extractor using plain arrays.
 * Strictly avoids java.util collections, streams, and external JSON libraries.
 */
public final class Json {
    private Json() {}

    public static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        String hex = Integer.toHexString(c);
                        sb.append("\\u");
                        for (int p = hex.length(); p < 4; p++) {
                            sb.append('0');
                        }
                        sb.append(hex);
                    } else {
                        sb.append(c);
                    }
                    break;
            }
        }
        return sb.toString();
    }

    public static String quote(String value) {
        if (value == null) {
            return "null";
        }
        return "\"" + escape(value) + "\"";
    }

    public static String toJsonStringArray(String[] items, int count) {
        if (items == null || count <= 0) {
            return "[]";
        }
        StringBuilder sb = new StringBuilder("[");
        int limit = count < items.length ? count : items.length;
        for (int i = 0; i < limit; i++) {
            if (i > 0) {
                sb.append(",");
            }
            sb.append(quote(items[i]));
        }
        sb.append("]");
        return sb.toString();
    }

    /**
     * Extracts a top-level or nested string property value from a JSON object
     * payload.
     */
    public static String extractString(String json, String key) {
        if (json == null || key == null || key.isEmpty()) {
            return null;
        }
        String needle = "\"" + escape(key) + "\"";
        int searchFrom = 0;
        while (searchFrom < json.length()) {
            int keyIdx = json.indexOf(needle, searchFrom);
            if (keyIdx < 0) {
                return null;
            }
            int colonIdx = skipWhitespace(json, keyIdx + needle.length());
            if (colonIdx >= json.length() || json.charAt(colonIdx) != ':') {
                searchFrom = keyIdx + needle.length();
                continue;
            }
            int valIdx = skipWhitespace(json, colonIdx + 1);
            if (valIdx >= json.length()) {
                return null;
            }
            char first = json.charAt(valIdx);
            if (first == '"') {
                return readJsonString(json, valIdx + 1);
            }
            if (json.startsWith("null", valIdx)) {
                return null;
            }
            int endIdx = valIdx;
            while (endIdx < json.length()) {
                char c = json.charAt(endIdx);
                if (c == ',' || c == '}' || c == ']' || Character.isWhitespace(c)) {
                    break;
                }
                endIdx++;
            }
            return json.substring(valIdx, endIdx);
        }
        return null;
    }

    /**
     * Extracts a top-level raw JSON value (object, array, string literal, or primitive)
     * for the given key at brace depth 1. Returns null if not found.
     */
    public static String extractTopLevelRawValue(String json, String key) {
        if (json == null || key == null || key.isEmpty()) {
            return null;
        }
        int len = json.length();
        int i = skipWhitespace(json, 0);
        if (i >= len || json.charAt(i) != '{') {
            return null;
        }
        i++;
        int depth = 1;
        while (i < len && depth > 0) {
            char c = json.charAt(i);
            if (Character.isWhitespace(c) || c == ',') {
                i++;
                continue;
            }
            if (c == '}') {
                depth--;
                i++;
                continue;
            }
            if (c == '{' || c == '[') {
                depth++;
                i++;
                continue;
            }
            if (c == ']') {
                depth--;
                i++;
                continue;
            }
            if (c == '"') {
                int strEnd = findStringEnd(json, i + 1);
                String strVal = readJsonString(json, i + 1);
                int afterStr = skipWhitespace(json, strEnd + 1);
                if (depth == 1 && afterStr < len && json.charAt(afterStr) == ':') {
                    int valStart = skipWhitespace(json, afterStr + 1);
                    int valEnd = findValueEnd(json, valStart);
                    if (key.equals(strVal)) {
                        return valStart < valEnd ? json.substring(valStart, valEnd) : null;
                    }
                    i = valEnd;
                    continue;
                }
                i = strEnd + 1;
                continue;
            }
            i++;
        }
        return null;
    }

    /**
     * Extracts a top-level string value (decoded) or primitive token at brace depth 1.
     */
    public static String extractTopLevelString(String json, String key) {
        String raw = extractTopLevelRawValue(json, key);
        if (raw == null || "null".equals(raw)) {
            return null;
        }
        if (raw.length() >= 2 && raw.charAt(0) == '"' && raw.charAt(raw.length() - 1) == '"') {
            return readJsonString(raw, 1);
        }
        return raw;
    }

    /**
     * Extracts a top-level JSON string array as decoded strings using a plain String[].
     */
    public static String[] extractTopLevelStringArray(String json, String key) {
        String raw = extractTopLevelRawValue(json, key);
        if (raw == null || !raw.trim().startsWith("[")) {
            return new String[0];
        }
        String[] elements = splitJsonArray(raw);
        String[] out = new String[elements.length];
        int count = 0;
        for (int i = 0; i < elements.length; i++) {
            String elem = elements[i];
            if (elem == null || "null".equals(elem)) {
                continue;
            }
            String decoded = (elem.length() >= 2 && elem.charAt(0) == '"' && elem.charAt(elem.length() - 1) == '"')
                ? readJsonString(elem, 1)
                : elem;
            if (decoded != null && !decoded.trim().isEmpty()) {
                out[count++] = decoded;
            }
        }
        String[] exact = new String[count];
        for (int i = 0; i < count; i++) {
            exact[i] = out[i];
        }
        return exact;
    }

    /**
     * Splits a JSON array string "[item1, item2, ...]" into raw element strings
     * using a plain String[] with manual resizing.
     */
    public static String[] splitJsonArray(String arrayJson) {
        if (arrayJson == null) {
            return new String[0];
        }
        int len = arrayJson.length();
        int i = skipWhitespace(arrayJson, 0);
        if (i >= len || arrayJson.charAt(i) != '[') {
            return new String[0];
        }
        i++;
        String[] items = new String[4];
        int count = 0;
        while (i < len) {
            i = skipWhitespace(arrayJson, i);
            if (i >= len || arrayJson.charAt(i) == ']') {
                break;
            }
            if (arrayJson.charAt(i) == ',') {
                i++;
                continue;
            }
            int valEnd = findValueEnd(arrayJson, i);
            if (valEnd <= i) {
                break;
            }
            String elem = arrayJson.substring(i, valEnd).trim();
            if (count == items.length) {
                String[] grown = new String[items.length * 2];
                for (int k = 0; k < count; k++) {
                    grown[k] = items[k];
                }
                items = grown;
            }
            items[count++] = elem;
            i = valEnd;
        }
        String[] exact = new String[count];
        for (int k = 0; k < count; k++) {
            exact[k] = items[k];
        }
        return exact;
    }

    private static int findStringEnd(String s, int startAfterQuote) {
        int i = startAfterQuote;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\\') {
                i += 2;
                continue;
            }
            if (c == '"') {
                return i;
            }
            i++;
        }
        return s.length() - 1;
    }

    private static int findValueEnd(String s, int start) {
        if (start >= s.length()) {
            return start;
        }
        char first = s.charAt(start);
        if (first == '"') {
            int endQuote = findStringEnd(s, start + 1);
            return endQuote + 1 < s.length() ? endQuote + 1 : s.length();
        }
        if (first == '{' || first == '[') {
            int depth = 0;
            int i = start;
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == '"') {
                    i = findStringEnd(s, i + 1) + 1;
                    continue;
                }
                if (c == '{' || c == '[') {
                    depth++;
                } else if (c == '}' || c == ']') {
                    depth--;
                    if (depth == 0) {
                        return i + 1;
                    }
                }
                i++;
            }
            return s.length();
        }
        int end = start;
        while (end < s.length()) {
            char c = s.charAt(end);
            if (c == ',' || c == '}' || c == ']' || Character.isWhitespace(c)) {
                break;
            }
            end++;
        }
        return end;
    }

    private static int skipWhitespace(String s, int index) {
        int i = index;
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
            i++;
        }
        return i;
    }

    /** Decodes a complete string literal previously validated by a request parser. */
    static String decodeStringLiteral(String literal) {
        return readJsonString(literal, 1);
    }

    private static String readJsonString(String s, int startAfterQuote) {
        StringBuilder sb = new StringBuilder();
        int i = startAfterQuote;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '"') {
                return sb.toString();
            }
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(i + 1);
                switch (next) {
                    case '"':
                        sb.append('"');
                        i += 2;
                        break;
                    case '\\':
                        sb.append('\\');
                        i += 2;
                        break;
                    case '/':
                        sb.append('/');
                        i += 2;
                        break;
                    case 'b':
                        sb.append('\b');
                        i += 2;
                        break;
                    case 'f':
                        sb.append('\f');
                        i += 2;
                        break;
                    case 'n':
                        sb.append('\n');
                        i += 2;
                        break;
                    case 'r':
                        sb.append('\r');
                        i += 2;
                        break;
                    case 't':
                        sb.append('\t');
                        i += 2;
                        break;
                    case 'u':
                        if (i + 5 < s.length()) {
                            String hex = s.substring(i + 2, i + 6);
                            try {
                                sb.append((char) Integer.parseInt(hex, 16));
                            } catch (NumberFormatException ex) {
                                sb.append("\\u").append(hex);
                            }
                            i += 6;
                        } else {
                            sb.append(next);
                            i += 2;
                        }
                        break;
                    default:
                        sb.append(next);
                        i += 2;
                        break;
                }
            } else {
                sb.append(c);
                i++;
            }
        }
        return sb.toString();
    }
}
