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
