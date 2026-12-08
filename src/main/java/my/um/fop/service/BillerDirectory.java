package my.um.fop.service;

import java.util.Locale;
import static my.um.fop.util.Json.quote;

/**
 * Static table of supported utility billers (label, group, input kind, account
 * number length, hint, bundled logo) plus the per-biller account validation
 * rules. Sources: tnb.com.my bill guide (12 digits, 14-digit retired 2016),
 * Air Selangor app FAQ (10 digits), Unifi payment FAQ (biller 8888, 10-digit
 * account), astro.com.my "what is my account number". Plain arrays only; no
 * collections.
 */
public final class BillerDirectory {
    private BillerDirectory() { }

    /** Biller codes in picker order; the other arrays are aligned by index. */
    private static final String[] CODES = {
        "TNB", "AIR_SELANGOR", "MAXIS", "CELCOMDIGI", "UMOBILE", "UNIFI", "ASTRO"
    };

    /** Display labels aligned with CODES. */
    private static final String[] LABELS = {
        "TNB", "Air Selangor", "Maxis", "CelcomDigi", "U Mobile", "Unifi", "Astro"
    };

    /** Picker group headings aligned with CODES. */
    private static final String[] GROUPS = {
        "Electricity & water", "Electricity & water", "Mobile & internet", "Mobile & internet",
        "Mobile & internet", "Mobile & internet", "TV"
    };

    /** Input kind: ACCOUNT (fixed-length digits) or MOBILE (Malaysian mobile number). */
    private static final String[] KINDS = {
        "ACCOUNT", "ACCOUNT", "MOBILE", "MOBILE", "MOBILE", "ACCOUNT", "ACCOUNT"
    };

    /** Required account-number length, "" for MOBILE billers. */
    private static final String[] LENGTHS = {
        "12", "10", "", "", "", "10", "10"
    };

    /** Human input hints aligned with CODES. */
    private static final String[] HINTS = {
        "12 digits, top of your TNB bill",
        "10 digits, top of your water bill",
        "The Maxis number you pay for",
        "The CelcomDigi number you pay for",
        "The U Mobile number you pay for",
        "10 digits, on your Unifi bill",
        "10 digits, top right of your Astro bill"
    };

    /** Bundled logo path under web/ per biller, aligned with CODES. */
    private static final String[] LOGOS = {
        "billers/tnb.png", "billers/air-selangor.png", "billers/maxis.png",
        "billers/celcomdigi.svg", "billers/umobile.png", "billers/unifi.ico", "billers/astro.ico"
    };

    /** Number of billers in the directory. */
    public static int billerCount() { return CODES.length; }

    /** Biller code at index i (picker order). */
    public static String[] codes() {
        String[] copy = new String[CODES.length];
        for (int i = 0; i < CODES.length; i++) copy[i] = CODES[i];
        return copy;
    }

    /** Bundled logo path at index i. */
    public static String billerLogo(int i) { return LOGOS[i]; }

    /** Index of a biller by its canonical code, or -1 when unknown. */
    private static int billerIndex(String code) {
        if (code == null) return -1;
        String wanted = code.trim().toUpperCase(Locale.ROOT);
        for (int i = 0; i < CODES.length; i++) {
            if (CODES[i].equals(wanted)) return i;
        }
        return -1;
    }

    /**
     * Canonical biller code for a user-typed or legacy value: trims, uppercases
     * with Locale.ROOT, maps the old CELCOM and DIGI codes to CELCOMDIGI, and
     * throws IllegalArgumentException for anything else.
     */
    public static String code(String raw) {
        if (raw == null || raw.trim().isEmpty()) throw new IllegalArgumentException("Choose a biller.");
        String c = raw.trim().toUpperCase(Locale.ROOT);
        if ("CELCOM".equals(c) || "DIGI".equals(c)) c = "CELCOMDIGI";
        if (billerIndex(c) < 0) throw new IllegalArgumentException("Unknown biller: " + raw);
        return c;
    }

    /** Display label for a biller code (canonical form). */
    public static String label(String code) {
        int i = billerIndex(code);
        if (i < 0) throw new IllegalArgumentException("Unknown biller: " + code);
        return LABELS[i];
    }

    /** Picker group heading for a biller code (canonical form). */
    public static String group(String code) {
        int i = billerIndex(code);
        if (i < 0) throw new IllegalArgumentException("Unknown biller: " + code);
        return GROUPS[i];
    }

    /** Input kind (ACCOUNT or MOBILE) for a biller code (canonical form). */
    public static String kind(String code) {
        int i = billerIndex(code);
        if (i < 0) throw new IllegalArgumentException("Unknown biller: " + code);
        return KINDS[i];
    }

    /** Human input hint for a biller code (canonical form). */
    public static String hint(String code) {
        int i = billerIndex(code);
        if (i < 0) throw new IllegalArgumentException("Unknown biller: " + code);
        return HINTS[i];
    }

    /** Bundled logo path for a biller code (canonical form). */
    public static String logo(String code) {
        int i = billerIndex(code);
        if (i < 0) throw new IllegalArgumentException("Unknown biller: " + code);
        return LOGOS[i];
    }

    /**
     * Validates and canonicalises a biller account number for the given biller
     * code (passed through {@link #code} first). MOBILE billers accept a
     * Malaysian mobile number (DuitNow rules apply); ACCOUNT billers need
     * exactly the biller's length in digits. Returns the value to store.
     */
    public static String validateAccount(String code, String raw) {
        String c = code(code);
        int i = billerIndex(c);
        if ("MOBILE".equals(KINDS[i])) {
            if (raw == null) throw new IllegalArgumentException("Enter the mobile number.");
            for (int j = 0; j < raw.length(); j++) {
                char ch = raw.charAt(j);
                if ((ch < '0' || ch > '9') && ch != ' ' && ch != '-' && ch != '+' && ch != '(' && ch != ')') {
                    throw new IllegalArgumentException(LABELS[i] + " mobile number can only contain digits.");
                }
            }
            return DuitNowDirectory.normalize("MOBILE", raw, "");
        }
        if (raw == null) throw new IllegalArgumentException("Enter the account number.");
        StringBuilder digits = new StringBuilder();
        for (int j = 0; j < raw.length(); j++) {
            char ch = raw.charAt(j);
            if (ch == ' ' || ch == '-') continue;
            if (ch < '0' || ch > '9') {
                throw new IllegalArgumentException(LABELS[i] + " account number must be " + LENGTHS[i] + " digits.");
            }
            digits.append(ch);
        }
        if (digits.length() != Integer.parseInt(LENGTHS[i])) {
            throw new IllegalArgumentException(LABELS[i] + " account number must be " + LENGTHS[i] + " digits.");
        }
        return digits.toString();
    }

    /** Full biller catalogue as JSON for the GUI. */
    public static String billersJson() {
        StringBuilder sb = new StringBuilder("{\"billers\":[");
        for (int i = 0; i < CODES.length; i++) {
            if (i > 0) sb.append(",");
            int length = "MOBILE".equals(KINDS[i]) ? 0 : Integer.parseInt(LENGTHS[i]);
            sb.append("{\"code\":").append(quote(CODES[i]))
                .append(",\"label\":").append(quote(LABELS[i]))
                .append(",\"group\":").append(quote(GROUPS[i]))
                .append(",\"kind\":").append(quote(KINDS[i]))
                .append(",\"length\":").append(length)
                .append(",\"hint\":").append(quote(HINTS[i]))
                .append(",\"logo\":").append(quote(LOGOS[i]))
                .append("}");
        }
        return sb.append("]}").toString();
    }
}
