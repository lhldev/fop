package my.um.fop.model;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import my.um.fop.exception.InvalidTransactionAmountException;

/**
 * Central validation of shared record fields: trims text, rejects pipe/newline record separators,
 * checks required fields, validates record ids, and parses MYR amounts to 2-decimal BigDecimal.
 */
public final class FinanceFields {
    private FinanceFields() {}

    public static String text(String value) {
        String s = value == null ? "" : value.trim();
        if (s.indexOf('|') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0 || s.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Text fields cannot contain record separators.");
        }
        if (!StandardCharsets.UTF_8.newEncoder().canEncode(s)) {
            throw new IllegalArgumentException("Text fields must contain valid Unicode.");
        }
        return s;
    }

    public static String required(String value, String field) {
        String s = text(value);
        if (s.isEmpty()) throw new IllegalArgumentException(field + " is required.");
        return s;
    }

    public static String id(String value) {
        String s = required(value, "id");
        if (!s.matches("^(?!\\.{1,2}$)[^/\\\\?#\\s]+$")) throw new IllegalArgumentException("Invalid record ID.");
        return s;
    }

    public static BigDecimal money(String raw) {
        if (raw == null || !raw.trim().matches("-?[0-9]+(\\.[0-9]{1,2})?")) {
            throw new InvalidTransactionAmountException("Expected an MYR decimal with at most two fractional digits.");
        }
        return new BigDecimal(raw.trim()).setScale(2);
    }
}
