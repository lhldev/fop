package my.um.fop.model;

import java.math.BigDecimal;
import static my.um.fop.util.Json.quote;

/**
 * Links a ledger expense to a scheduled bill occurrence. Several payments can cover an
 * occurrence in instalments. The ledger commits the expense and its link together.
 *
 * <p>File record: PAYMENT|ID|BILL_ID|OCCURRENCE_MONTH|TRANSACTION_ID|AMOUNT (6 columns).</p>
 */
public final class BillPaymentLink implements FinanceRecord {
    public final String id, billId, occurrenceMonth, transactionId;
    public final BigDecimal amount;

    public BillPaymentLink(String id, String billId, String occurrenceMonth, String transactionId, String amount) {
        this.id = FinanceFields.id(id);
        this.billId = FinanceFields.id(billId);
        this.occurrenceMonth = FinanceFields.required(occurrenceMonth, "occurrenceMonth");
        if (!this.occurrenceMonth.matches("[0-9]{4}-(0[1-9]|1[0-2])")) {
            throw new IllegalArgumentException("Occurrence month must be YYYY-MM.");
        }
        this.transactionId = FinanceFields.id(transactionId);
        this.amount = FinanceFields.money(amount);
        if (this.amount.signum() <= 0) {
            throw new IllegalArgumentException("Allocation amount must be positive.");
        }
    }

    @Override public String id() { return id; }

    @Override public String toFileRecord() {
        return String.join("|", "PAYMENT", id, billId, occurrenceMonth, transactionId, amount.toPlainString());
    }

    @Override public String toJson() {
        return "{\"id\":" + quote(id) + ",\"billId\":" + quote(billId)
            + ",\"occurrenceMonth\":" + quote(occurrenceMonth) + ",\"transactionId\":" + quote(transactionId)
            + ",\"amount\":" + quote(amount.toPlainString()) + "}";
    }
}
