package my.um.fop.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import my.um.fop.exception.FinanceException;
import my.um.fop.model.Bill;
import my.um.fop.model.BillPaymentLink;
import my.um.fop.repository.LedgerState;
import static my.um.fop.util.Json.quote;

/** Projects recurring due dates and computes the amount still owed from ledger payment links. */
final class BillSchedule {
    private record Occurrence(Bill bill, LocalDate dueDate, BigDecimal unpaid) {
        String json() {
            return "{\"billId\":" + quote(bill.id) + ",\"name\":" + quote(bill.name)
                + ",\"amount\":" + quote(bill.amount.toPlainString()) + ",\"dueDate\":" + quote(dueDate.toString())
                + ",\"recurrence\":" + quote(bill.monthly ? "MONTHLY" : "ONCE")
                + ",\"unpaidAmount\":" + quote(unpaid.toPlainString()) + "}";
        }
    }

    private final LedgerState state;

    BillSchedule(LedgerState state) {
        this.state = state;
    }

    static LocalDate today() {
        return LocalDate.now(ZoneId.of("Asia/Kuala_Lumpur"));
    }

    private BigDecimal unpaid(Bill bill, YearMonth month) {
        BigDecimal balance = bill.amount;
        String period = month.toString();
        for (int i = 0; i < state.billLinks.size(); i++) {
            BillPaymentLink link = state.billLinks.at(i);
            if (link.billId.equals(bill.id) && link.occurrenceMonth.equals(period)) balance = balance.subtract(link.amount);
        }
        return balance.max(BigDecimal.ZERO);
    }

    private YearMonth through(Bill bill, YearMonth cutoff) {
        YearMonth first = YearMonth.from(bill.dueDate);
        YearMonth end = bill.monthly ? bill.lastMonth : first;
        return end != null && end.isBefore(cutoff) ? end : cutoff;
    }

    BigDecimal unpaidThrough(YearMonth cutoff) {
        BigDecimal total = BigDecimal.ZERO.setScale(2);
        for (int i = 0; i < state.bills.size(); i++) {
            Bill bill = state.bills.at(i);
            YearMonth last = through(bill, cutoff);
            for (YearMonth month = YearMonth.from(bill.dueDate); !month.isAfter(last); month = month.plusMonths(1)) {
                total = total.add(unpaid(bill, month));
            }
        }
        return total;
    }

    String json(YearMonth currentMonth) {
        Occurrence[] due = new Occurrence[4];
        int count = 0;
        BigDecimal total = BigDecimal.ZERO.setScale(2);
        for (int i = 0; i < state.bills.size(); i++) {
            Bill bill = state.bills.at(i);
            YearMonth first = YearMonth.from(bill.dueDate);
            YearMonth next = first.isAfter(currentMonth) ? first : currentMonth.plusMonths(1);
            YearMonth last = through(bill, next.getYear() > 9999 ? currentMonth : next);
            for (YearMonth month = first; !month.isAfter(last); month = month.plusMonths(1)) {
                BigDecimal balance = unpaid(bill, month);
                if (balance.signum() == 0) continue;
                if (!month.isAfter(currentMonth)) total = total.add(balance);
                if (count == due.length) {
                    Occurrence[] larger = new Occurrence[due.length * 2];
                    for (int j = 0; j < count; j++) larger[j] = due[j];
                    due = larger;
                }
                LocalDate date = bill.occurrenceIn(month);
                int position = count;
                while (position > 0 && due[position - 1].dueDate().isAfter(date)) {
                    due[position] = due[position - 1];
                    position--;
                }
                due[position] = new Occurrence(bill, date, balance);
                count++;
            }
        }
        StringBuilder out = new StringBuilder("{\"bills\":").append(state.bills.toJson()).append(",\"occurrences\":[");
        for (int i = 0; i < count; i++) {
            if (i > 0) out.append(',');
            out.append(due[i].json());
        }
        return out.append("],\"unpaidTotal\":").append(quote(total.toPlainString())).append('}').toString();
    }

    void linkPayment(String billId, String dueDate, String transactionId, BigDecimal amount) {
        Bill bill = state.bills.require(billId);
        LocalDate due = LocalDate.parse(dueDate);
        YearMonth month = YearMonth.from(due);
        if (!due.equals(bill.occurrenceIn(month))) throw new FinanceException(409, "The bill due date has changed.");
        if (amount.compareTo(unpaid(bill, month)) > 0) {
            throw new FinanceException(409, "The payment exceeds the unpaid amount for this bill.");
        }
        state.billLinks.add(new BillPaymentLink(transactionId, billId, month.toString(), transactionId, amount.toPlainString()));
    }

    void unlinkPayments(String billId, String transactionId) {
        for (int i = state.billLinks.size() - 1; i >= 0; i--) {
            BillPaymentLink link = state.billLinks.at(i);
            if (link.billId.equals(billId) || link.transactionId.equals(transactionId)) state.billLinks.remove(link.id);
        }
    }

    boolean hasPayments(String billId) {
        for (int i = 0; i < state.billLinks.size(); i++) {
            if (state.billLinks.at(i).billId.equals(billId)) return true;
        }
        return false;
    }
}
