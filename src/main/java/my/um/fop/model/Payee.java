package my.um.fop.model;

import java.util.Locale;
import static my.um.fop.util.Json.quote;

/** DuitNow payee reachable through a MOBILE, NRIC or ACCOUNT proxy. */
public final class Payee implements FinanceRecord {
    public final String id, name, proxyType, proxyValue, bankName;

    public Payee(String id, String name, String proxyType, String proxyValue, String bankName) {
        this.id = FinanceFields.id(id);
        this.name = FinanceFields.required(name, "name");
        this.proxyType = proxy(proxyType);
        this.proxyValue = FinanceFields.required(proxyValue, "proxyValue");
        this.bankName = FinanceFields.text(bankName);
        if (!proxyValue.trim().matches(pattern())) {
            throw new IllegalArgumentException("Invalid " + this.proxyType + " proxy value: " + proxyValue);
        }
    }

    private String pattern() {
        return switch (proxyType) {
            case "MOBILE" -> "^01[0-9]{8,9}$";
            case "NRIC" -> "^[0-9]{12}$";
            default -> "^[0-9]{8,16}$";
        };
    }

    private static String proxy(String type) {
        String t = type == null ? "" : type.trim().toUpperCase(Locale.ROOT);
        if (!"MOBILE".equals(t) && !"NRIC".equals(t) && !"ACCOUNT".equals(t)) {
            throw new IllegalArgumentException("Unknown proxy type: " + type);
        }
        return t;
    }

    public String id() { return id; }

    public String toFileRecord() {
        return String.join("|", "PAYEE", id, name, proxyType, proxyValue, bankName);
    }

    public String toJson() {
        return "{\"id\":" + quote(id) + ",\"name\":" + quote(name) + ",\"proxyType\":" + quote(proxyType)
            + ",\"proxyValue\":" + quote(proxyValue) + ",\"bankName\":" + quote(bankName) + "}";
    }
}
