package my.um.fop.repository;

import java.math.BigDecimal;
import java.time.YearMonth;
import my.um.fop.exception.DuplicateAccountException;
import my.um.fop.exception.FinanceException;
import my.um.fop.model.Account;
import my.um.fop.model.Budget;
import my.um.fop.model.Bill;
import my.um.fop.model.BillPaymentLink;
import my.um.fop.model.Loan;
import my.um.fop.model.Payee;
import my.um.fop.model.ProviderLink;
import my.um.fop.model.SavedBill;
import my.um.fop.model.Transaction;

public final class LedgerState {
    public final RecordTable<Account> accounts = new RecordTable<>(Account[]::new);
    public final RecordTable<Transaction> transactions = new RecordTable<>(Transaction[]::new);
    public final RecordTable<Budget> budgets = new RecordTable<>(Budget[]::new);
    public final RecordTable<Loan> loans = new RecordTable<>(Loan[]::new);
    public final RecordTable<Payee> payees = new RecordTable<>(Payee[]::new);
    public final RecordTable<Bill> bills = new RecordTable<>(Bill[]::new);
    public final RecordTable<BillPaymentLink> billLinks = new RecordTable<>(BillPaymentLink[]::new);
    public final RecordTable<SavedBill> savedBills = new RecordTable<>(SavedBill[]::new);
    public final RecordTable<ProviderLink> links = new RecordTable<>(ProviderLink[]::new);

    /** Accounts and loans have mutable fields. A failed edit cannot affect the committed ledger. */
    public LedgerState copy() {
        LedgerState copy = new LedgerState();
        for (int i = 0; i < accounts.size(); i++) {
            Account a = accounts.at(i);
            copy.accounts.add(Account.restore(a.getRecordType(), a.id, a.name, a.balance().toPlainString(), a.extraField));
        }
        for (int i = 0; i < transactions.size(); i++) copy.transactions.add(transactions.at(i));
        for (int i = 0; i < budgets.size(); i++) copy.budgets.add(budgets.at(i));
        for (int i = 0; i < loans.size(); i++) copy.loans.add(loans.at(i).snapshot());
        for (int i = 0; i < payees.size(); i++) copy.payees.add(payees.at(i));
        for (int i = 0; i < bills.size(); i++) copy.bills.add(bills.at(i));
        for (int i = 0; i < billLinks.size(); i++) copy.billLinks.add(billLinks.at(i));
        for (int i = 0; i < savedBills.size(); i++) copy.savedBills.add(savedBills.at(i));
        for (int i = 0; i < links.size(); i++) copy.links.add(links.at(i));
        return copy;
    }

    /** The budget in force for a category in a month: the row with that category whose month is the latest
        one not after the asked month. Budgets repeat monthly until a newer row for the category starts.
        Returns the stored row when it starts in that month, otherwise a copy dated to the asked month
        (same id, category, limit and threshold), or null when no row has started yet. */
    public Budget budgetFor(String category, YearMonth month) {
        Budget best = null;
        for (int i = 0; i < budgets.size(); i++) {
            Budget b = budgets.at(i);
            if (!b.category.equalsIgnoreCase(category) || b.month.isAfter(month)) continue;
            if (best == null || b.month.isAfter(best.month)) best = b;
        }
        if (best == null || best.month.equals(month)) return best;
        return new Budget(best.id, best.category, best.monthlyLimit.toPlainString(),
            Integer.toString(best.alertThresholdPct), month.toString());
    }

    /** Expenses in one category (case-insensitive) dated in one calendar month. */
    public BigDecimal spentIn(String category, YearMonth month) {
        BigDecimal total = new BigDecimal("0.00");
        for (int i = 0; i < transactions.size(); i++) {
            Transaction tx = transactions.at(i);
            if (tx.isExpense() && tx.category.equalsIgnoreCase(category) && YearMonth.from(tx.date).equals(month)) {
                total = total.add(tx.amount);
            }
        }
        return total;
    }

    public void addAccount(Account account) {
        if (accounts.indexOf(account.id) >= 0) throw new DuplicateAccountException("Account already exists: " + account.id);
        accounts.add(account);
    }

    public void addTransaction(Transaction tx) {
        if (transactions.indexOf(tx.id) >= 0) throw new FinanceException(409, "Transaction already exists: " + tx.id);
        Account destination = tx.targetAccountId() == null ? null : accounts.require(tx.targetAccountId());
        tx.validateTransaction(accounts.require(tx.accountId), destination);
        transactions.add(tx);
    }

    public void putBudget(Budget budget, boolean replace) {
        if (replace) budgets.require(budget.id);
        for (int i = 0; i < budgets.size(); i++) {
            Budget existing = budgets.at(i);
            if ((existing.id.equals(budget.id) && !replace) ||
                (!existing.id.equals(budget.id) && existing.matches(budget.category, budget.month))) {
                throw new FinanceException(409, "Duplicate budget ID or category/month.");
            }
        }
        if (replace) {
            budgets.replace(budgets.indexOf(budget.id), budget);
        } else budgets.add(budget);
    }

    public void addPayee(Payee payee) {
        if (payees.indexOf(payee.id) >= 0) throw new FinanceException(409, "Payee already exists: " + payee.id);
        payees.add(payee);
    }

    public void addSavedBill(SavedBill bill) {
        if (savedBills.indexOf(bill.id) >= 0) throw new FinanceException(409, "Saved bill already exists: " + bill.id);
        for (int i = 0; i < savedBills.size(); i++) {
            SavedBill existing = savedBills.at(i);
            if (existing.biller.equals(bill.biller) && existing.accountNo.equals(bill.accountNo)) {
                throw new FinanceException(409, "This bill is already saved.");
            }
        }
        savedBills.add(bill);
    }
    public void addLink(ProviderLink link) {
        if (links.indexOf(link.accountId) >= 0) throw new FinanceException(409, "Account is already linked: " + link.accountId);
        accounts.require(link.accountId);
        links.add(link);
    }
}
