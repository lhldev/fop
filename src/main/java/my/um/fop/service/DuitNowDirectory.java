package my.um.fop.service;

import java.time.Year;
import java.util.Locale;
import static my.um.fop.util.Json.quote;

/**
 * Static table of DuitNow participating banks (name + accepted account-number
 * lengths) plus the offline proxy-value validation rules for MOBILE, NRIC and
 * ACCOUNT transfers. Sources: UOB "IBG & DuitNow Participating Bank code &
 * account length" table for bank lengths; JPN place-of-birth code table for
 * NRIC digits 7-8. Plain arrays only; no collections.
 */
public final class DuitNowDirectory {
    private DuitNowDirectory() { }

    /** Bank names, sorted case-insensitively; LENGTHS is aligned by index. */
    private static final String[] NAMES = {
        "AEON Bank", "Affin Bank", "Agrobank", "Al-Rajhi", "Alliance Bank", "AmBank",
        "Bangkok Bank", "Bank Islam", "Bank Muamalat", "Bank of China",
        "Bank Rakyat", "Bank Simpanan Nasional", "BigPay", "Boost Bank",
        "Boost eWallet", "China Construction Bank", "CIMB Bank", "Citibank",
        "Fasspay", "Finexus Cards", "GXBank", "Hong Leong Bank", "HSBC Bank", "ICBC",
        "Instapay", "KAF Digital Bank", "Kuwait Finance House", "Maybank",
        "MBSB Bank", "MCash", "Merchantrade", "Mizuho Bank", "MUFG Bank", "OCBC Bank",
        "Public Bank", "RHB Bank", "Ryt Bank", "Setel", "Standard Chartered", "Sumitomo Mitsui",
        "TNG eWallet", "UOB", "WISE"
    };

    /** Accepted account-number length per bank (one retail length each), aligned with NAMES. */
    private static final String[] LENGTHS = {
        "13", "12", "16", "15", "15", "13",
        "13", "14", "14", "13",
        "12", "16", "14", "12",
        "12", "12", "10", "10",
        "18", "16", "13", "11", "12", "17",
        "12", "10", "12", "12",
        "16", "20", "12", "10", "6", "10",
        "10", "14", "10", "12", "12", "8",
        "12", "10", "10"
    };


    /** Bundled logo path under web/ per bank, "" when none; aligned with NAMES by index. */
    private static final String[] LOGOS = {
        "banks/aeon-bank.ico", "banks/affin-bank.png", "banks/agrobank.png", "banks/al-rajhi.png",
        "banks/alliance-bank.ico", "banks/ambank.svg", "banks/bangkok-bank.png", "banks/bank-islam.png",
        "banks/bank-muamalat.jpg", "banks/bank-of-china.png", "banks/bank-rakyat.png",
        "banks/bank-simpanan-nasional.png", "", "banks/boost-bank.png",
        "banks/boost-ewallet.ico", "banks/china-construction-bank.png", "banks/cimb-bank.png", "banks/citibank.ico",
        "banks/fasspay.png", "banks/finexus-cards.png", "banks/gxbank.png",
        "banks/hong-leong-bank.ico", "banks/hsbc-bank.svg", "banks/icbc.png", "",
        "banks/kaf-digital-bank.ico", "banks/kuwait-finance-house.png", "banks/maybank.ico",
        "banks/mbsb-bank.ico", "banks/mcash.svg", "banks/merchantrade.png", "banks/mizuho-bank.jpg",
        "banks/mufg-bank.png", "banks/ocbc-bank.png", "banks/public-bank.ico", "banks/rhb-bank.webp",
        "banks/ryt-bank.ico", "banks/setel.png", "banks/standard-chartered.ico", "banks/sumitomo-mitsui.png",
        "banks/tng-ewallet.png", "banks/uob.ico", "banks/wise.svg"
    };

    /** Number of banks in the directory. */
    public static int bankCount() { return NAMES.length; }

    /** Bank name at index i (for the sorted-order test). */
    public static String bankName(int i) { return NAMES[i]; }

    /** Length spec at index i (for the parse test). */
    public static String bankLengths(int i) { return LENGTHS[i]; }

    /** Bundled logo path at index i (for the banksJson logo test). */
    public static String bankLogo(int i) { return LOGOS[i]; }

    /** True when n is one of the lengths the spec accepts. */
    static boolean lengthAllowed(String spec, int n) {
        String[] parts = spec.split(",", -1);
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i].trim();
            int dash = part.indexOf('-');
            if (dash < 0) {
                if (Integer.parseInt(part) == n) return true;
            } else {
                int lo = Integer.parseInt(part.substring(0, dash));
                int hi = Integer.parseInt(part.substring(dash + 1));
                if (n >= lo && n <= hi) return true;
            }
        }
        return false;
    }

    /** Smallest accepted length for the spec. */
    static int minDigits(String spec) {
        String[] parts = spec.split(",", -1);
        int best = Integer.MAX_VALUE;
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i].trim();
            int dash = part.indexOf('-');
            int value = dash < 0 ? Integer.parseInt(part) : Integer.parseInt(part.substring(0, dash));
            if (value < best) best = value;
        }
        return best;
    }

    /** Largest accepted length for the spec. */
    static int maxDigits(String spec) {
        String[] parts = spec.split(",", -1);
        int best = 0;
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i].trim();
            int dash = part.indexOf('-');
            int value = dash < 0 ? Integer.parseInt(part) : Integer.parseInt(part.substring(dash + 1));
            if (value > best) best = value;
        }
        return best;
    }

    /** Human hint: "12 digits", "10 or 14 digits", "9 to 16 digits", "7, 9 to 14 or 17 digits". */
    static String hint(String spec) {
        String[] parts = spec.split(",", -1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i].trim();
            int dash = part.indexOf('-');
            if (i > 0) sb.append(i == parts.length - 1 ? " or " : ", ");
            if (dash < 0) {
                sb.append(part);
            } else {
                sb.append(part.substring(0, dash)).append(" to ").append(part.substring(dash + 1));
            }
        }
        return sb.append(" digits").toString();
    }

    /** Full bank list as JSON for the GUI. */
    public static String banksJson() {
        StringBuilder sb = new StringBuilder("{\"banks\":[");
        for (int i = 0; i < NAMES.length; i++) {
            if (i > 0) sb.append(",");
            sb.append("{\"name\":").append(quote(NAMES[i]))
                .append(",\"lengths\":").append(quote(LENGTHS[i]))
                .append(",\"min\":").append(minDigits(LENGTHS[i]))
                .append(",\"max\":").append(maxDigits(LENGTHS[i]))
                .append(",\"hint\":").append(quote(hint(LENGTHS[i])))
                .append(",\"logo\":").append(quote(LOGOS[i]))
                .append("}");
        }
        return sb.append("]}").toString();
    }

    /** Index of a bank by case-insensitive exact name, or -1. */
    private static int bankIndex(String name) {
        if (name == null) return -1;
        String wanted = name.trim();
        for (int i = 0; i < NAMES.length; i++) {
            if (NAMES[i].equalsIgnoreCase(wanted)) return i;
        }
        return -1;
    }

    /** Canonical directory name for a user-typed bank, or "" when unknown. */
    public static String canonicalBank(String name) {
        int i = bankIndex(name);
        return i < 0 ? "" : NAMES[i];
    }

    /**
     * Validates and canonicalises a DuitNow proxy value. Returns the digits to
     * store (MOBILE keeps the leading 0; NRIC/ACCOUNT are the raw digits), or
     * throws IllegalArgumentException with a user-facing message.
     */
    public static String normalize(String type, String value, String bankName) {
        String t = type == null ? "" : type.trim().toUpperCase(Locale.ROOT);
        if (!"MOBILE".equals(t) && !"NRIC".equals(t) && !"ACCOUNT".equals(t)) {
            throw new IllegalArgumentException("Choose Mobile, NRIC or Account.");
        }
        String digits = stripNonDigits(value);
        if (digits.isEmpty()) throw new IllegalArgumentException("Enter the number.");
        if ("MOBILE".equals(t)) return normalizeMobile(digits);
        if ("NRIC".equals(t)) return validateNric(digits);
        return validateAccount(digits, bankName);
    }

    /** Digits-only version of the input, computed with a manual char loop. */
    private static String stripNonDigits(String value) {
        if (value == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c >= '0' && c <= '9') sb.append(c);
        }
        return sb.toString();
    }

    /** Malaysian mobile: stored as 01x (011/015 have 8 subscriber digits, others 7). */
    private static String normalizeMobile(String digits) {
        if (digits.startsWith("60") && digits.length() >= 11) digits = "0" + digits.substring(2);
        if (!digits.startsWith("0")) digits = "0" + digits;
        if (!digits.matches("^01[0-9]+$")) {
            throw new IllegalArgumentException("Malaysian mobile numbers start with +60 1.");
        }
        int required = digits.startsWith("011") || digits.startsWith("015") ? 11 : 10;
        if (digits.length() != required) {
            throw new IllegalArgumentException("That mobile number needs " + (required - 1) + " digits after +60.");
        }
        return digits;
    }

    /** NRIC: 12 digits, first 6 a real YYMMDD birth date, digits 7-8 a known place-of-birth code. */
    private static String validateNric(String digits) {
        if (digits.length() != 12) throw new IllegalArgumentException("NRIC has 12 digits (xxxxxx-xx-xxxx).");
        int yy = Integer.parseInt(digits.substring(0, 2));
        int mm = Integer.parseInt(digits.substring(2, 4));
        int dd = Integer.parseInt(digits.substring(4, 6));
        boolean validDate = mm >= 1 && mm <= 12 && dd >= 1 && dd <= daysInMonth(yy, mm);
        if (!validDate) throw new IllegalArgumentException("The first 6 digits must be a real birth date (YYMMDD).");
        int place = Integer.parseInt(digits.substring(6, 8));
        if (isRejectedPlaceCode(place)) {
            throw new IllegalArgumentException("Digits 7-8 are not a valid place-of-birth code.");
        }
        return digits;
    }

    /** Days in the month for a two-digit year interpreted as 19xx or 20xx (Feb 29 counts only in a leap one). */
    private static int daysInMonth(int yy, int mm) {
        switch (mm) {
            case 2: return Year.isLeap(1900 + yy) || Year.isLeap(2000 + yy) ? 29 : 28;
            case 4, 6, 9, 11: return 30;
            default: return 31;
        }
    }

    /** JPN place-of-birth codes that are not assigned (0 and the unknown/foreign ranges). */
    private static boolean isRejectedPlaceCode(int place) {
        switch (place) {
            case 0, 17, 18, 19, 20, 69, 70, 73, 80, 81, 94, 95, 96, 97: return true;
            default: return false;
        }
    }

    /** Account number: right length for the bank, not a trivially fake pattern. */
    private static String validateAccount(String digits, String bankName) {
        int i = bankIndex(bankName);
        if (i < 0) throw new IllegalArgumentException("Choose the recipient's bank first.");
        if (!lengthAllowed(LENGTHS[i], digits.length())) {
            throw new IllegalArgumentException(NAMES[i] + " account numbers have " + hint(LENGTHS[i]) + ".");
        }
        if (allSameDigit(digits) || isSequentialRun(digits)) {
            throw new IllegalArgumentException("That account number is not valid.");
        }
        return digits;
    }

    private static boolean allSameDigit(String digits) {
        for (int i = 1; i < digits.length(); i++) {
            if (digits.charAt(i) != digits.charAt(0)) return false;
        }
        return true;
    }

    /** True for a full ascending or descending run (mod 10), e.g. 123456789012 or 987654321. */
    private static boolean isSequentialRun(String digits) {
        boolean ascending = true;
        boolean descending = true;
        for (int i = 1; i < digits.length(); i++) {
            int prev = digits.charAt(i - 1) - '0';
            int cur = digits.charAt(i) - '0';
            if ((cur - prev + 10) % 10 != 1) ascending = false;
            if ((prev - cur + 10) % 10 != 1) descending = false;
        }
        return ascending || descending;
    }

    /**
     * Display form for a stored proxy value: MOBILE "+(60)12-345-6789"
     * (long "+(60)11-1234-5678"), NRIC "990101-14-5678", ACCOUNT unchanged.
     * Unknown shapes are returned unchanged so old data still renders.
     */
    public static String display(String type, String digits) {
        String t = type == null ? "" : type.trim().toUpperCase(Locale.ROOT);
        if (digits == null) return "";
        if ("MOBILE".equals(t)) {
            String body = digits.startsWith("0") ? digits.substring(1) : digits;
            if (body.length() == 9) return "+(60)" + body.substring(0, 2) + "-" + body.substring(2, 5) + "-" + body.substring(5);
            if (body.length() == 10) return "+(60)" + body.substring(0, 2) + "-" + body.substring(2, 6) + "-" + body.substring(6);
            return digits;
        }
        if ("NRIC".equals(t) && digits.length() == 12) {
            return digits.substring(0, 6) + "-" + digits.substring(6, 8) + "-" + digits.substring(8);
        }
        return digits;
    }

    /**
     * Validates one proxy value and returns the canonical form the caller
     * should keep: {"proxyType","proxyValue","display","bankName"}.
     */
    public static String checkJson(String type, String value, String bankName) {
        String t = type == null ? "" : type.trim().toUpperCase(Locale.ROOT);
        if (!"MOBILE".equals(t) && !"NRIC".equals(t) && !"ACCOUNT".equals(t)) {
            throw new IllegalArgumentException("Choose Mobile, NRIC or Account.");
        }
        String digits = normalize(t, value, bankName);
        String bank = "ACCOUNT".equals(t) ? canonicalBank(bankName) : "";
        return "{\"proxyType\":" + quote(t) + ",\"proxyValue\":" + quote(digits)
            + ",\"display\":" + quote(display(t, digits)) + ",\"bankName\":" + quote(bank) + "}";
    }
}
