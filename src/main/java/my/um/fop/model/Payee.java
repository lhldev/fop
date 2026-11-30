package my.um.fop.model;

import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.exception.InvalidRequestException;
import my.um.fop.util.Json;

/**
 * A DuitNow payee: a named person or business reachable through a
 * DuitNow proxy (MOBILE, NRIC or ACCOUNT) at a given bank.
 */
public class Payee {
    /** Unique payee identifier, for example PY-1A2B3C4D. */
    protected final String id;
    /** Display name of the payee. */
    protected final String name;
    /** Proxy type: MOBILE, NRIC or ACCOUNT. */
    protected final String proxyType;
    /** The proxy value, for example a mobile number. */
    protected final String proxyValue;
    /** Name of the payee's bank. */
    protected final String bankName;

    /** Regex a MOBILE proxy value must match. */
    private static final String MOBILE_PATTERN = "^01[0-9]{8,9}$";
    /** Regex an NRIC proxy value must match. */
    private static final String NRIC_PATTERN = "^[0-9]{12}$";
    /** Regex an ACCOUNT proxy value must match. */
    private static final String ACCOUNT_PATTERN = "^[0-9]{8,16}$";

    /**
     * Creates a payee. The proxy value itself is not checked here;
     * callers validate it first with {@link #validate}.
     *
     * @param id unique payee id
     * @param name payee display name
     * @param proxyType MOBILE, NRIC or ACCOUNT
     * @param proxyValue the proxy value
     * @param bankName the payee's bank
     */
    public Payee(String id, String name, String proxyType, String proxyValue, String bankName) {
        this.id = safe(id);
        this.name = sanitize(name);
        this.proxyType = normalizeType(proxyType);
        this.proxyValue = safe(proxyValue);
        this.bankName = sanitize(bankName);
    }

    /**
     * Rebuilds a payee from a split line of payees.txt with columns
     * PAYEE|ID|NAME|PROXY_TYPE|PROXY_VALUE|BANK_NAME.
     *
     * @param cols the split columns of one line
     * @param fileName name of the file being read
     * @param lineNo 1-based line number of the record
     * @return the rebuilt payee
     * @throws CorruptedDataFileException if the line is malformed
     */
    public static Payee fromFileRecord(String[] cols, String fileName, int lineNo)
            throws CorruptedDataFileException {
        int found = cols == null ? 0 : cols.length;
        if (found != 6) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": expected 6 columns, found " + found);
        }
        if (!"PAYEE".equals(safe(cols[0]))) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": expected PAYEE record, found '"
                            + safe(cols[0]) + "'");
        }
        String id = safe(cols[1]);
        String name = sanitize(cols[2]);
        String proxyType = safe(cols[3]);
        String proxyValue = safe(cols[4]);
        String bankName = sanitize(cols[5]);
        if (id.isEmpty()) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": missing payee id");
        }
        try {
            validate(proxyType, proxyValue);
        } catch (InvalidRequestException ex) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": " + ex.getMessage());
        }
        return new Payee(id, name, proxyType, proxyValue, bankName);
    }

    /**
     * Checks that the proxy type is known and the proxy value matches
     * the pattern for that type.
     *
     * @param proxyType MOBILE, NRIC or ACCOUNT
     * @param proxyValue the proxy value to check
     * @throws InvalidRequestException if the type is unknown or the
     *         value does not match the pattern
     */
    public static void validate(String proxyType, String proxyValue) throws InvalidRequestException {
        String type = normalizeType(proxyType);
        String value = safe(proxyValue);
        String pattern;
        switch (type) {
            case "MOBILE":
                pattern = MOBILE_PATTERN;
                break;
            case "NRIC":
                pattern = NRIC_PATTERN;
                break;
            case "ACCOUNT":
                pattern = ACCOUNT_PATTERN;
                break;
            default:
                throw new InvalidRequestException(
                        "Unknown proxy type '" + safe(proxyType)
                                + "', expected MOBILE, NRIC or ACCOUNT");
        }
        if (!value.matches(pattern)) {
            throw new InvalidRequestException(
                    "Invalid " + type + " proxy value '" + value + "'");
        }
    }

    /**
     * Returns the payee id.
     *
     * @return the id
     */
    public String getId() {
        return id;
    }

    /**
     * Returns the payee display name.
     *
     * @return the name
     */
    public String getName() {
        return name;
    }

    /**
     * Returns the proxy type.
     *
     * @return MOBILE, NRIC or ACCOUNT
     */
    public String getProxyType() {
        return proxyType;
    }

    /**
     * Returns the proxy value.
     *
     * @return the proxy value
     */
    public String getProxyValue() {
        return proxyValue;
    }

    /**
     * Returns the payee's bank name.
     *
     * @return the bank name
     */
    public String getBankName() {
        return bankName;
    }

    /**
     * Builds the pipe-separated file record
     * PAYEE|ID|NAME|PROXY_TYPE|PROXY_VALUE|BANK_NAME, with pipes and
     * newlines in free text replaced by spaces.
     *
     * @return the file record line
     */
    public String toFileRecord() {
        return "PAYEE|" + id + "|" + name + "|" + proxyType + "|"
                + proxyValue + "|" + bankName;
    }

    /**
     * Builds the JSON representation of the payee.
     *
     * @return the JSON object as a string
     */
    public String toJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"id\":").append(Json.quote(id));
        sb.append(",\"name\":").append(Json.quote(name));
        sb.append(",\"proxyType\":").append(Json.quote(proxyType));
        sb.append(",\"proxyValue\":").append(Json.quote(proxyValue));
        sb.append(",\"bankName\":").append(Json.quote(bankName));
        sb.append("}");
        return sb.toString();
    }

    /**
     * Builds a short human-readable line for the text menu.
     *
     * @return the display line
     */
    public String toDisplayString() {
        return "[PAYEE] " + name + " (" + id + ") " + proxyType + " "
                + proxyValue + " " + bankName;
    }

    /**
     * Normalizes a proxy type string to trimmed upper case.
     *
     * @param proxyType the raw proxy type
     * @return the normalized proxy type, "" when null
     */
    private static String normalizeType(String proxyType) {
        return proxyType == null ? "" : proxyType.trim().toUpperCase();
    }

    /**
     * Replaces pipe characters and newlines with spaces so the record
     * cannot break the file format.
     *
     * @param value the raw text
     * @return the sanitized text
     */
    private static String sanitize(String value) {
        if (value == null) {
            return "";
        }
        return value.replace('|', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    /**
     * Trims a nullable string to a non-null empty-safe value.
     *
     * @param value the raw string
     * @return the trimmed string, "" when null
     */
    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
