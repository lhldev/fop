package my.um.fop.repository;

import java.math.BigDecimal;
import my.um.fop.exception.DuplicateAccountException;
import my.um.fop.exception.FinanceException;
import my.um.fop.exception.InsufficientBalanceException;
import my.um.fop.model.Account;
import my.um.fop.model.Bill;
import my.um.fop.model.BillPaymentLink;
import my.um.fop.model.Budget;
import my.um.fop.model.Loan;
import my.um.fop.model.Payee;
import my.um.fop.model.SavingsGoal;
import my.um.fop.model.Transaction;

public final class LedgerState {
    public final RecordTable<Account> accounts = new RecordTable<>(Account[]::new);
    public final RecordTable<Transaction> transactions = new RecordTable<>(Transaction[]::new);
    public final RecordTable<Budget> budgets = new RecordTable<>(Budget[]::new);
    public final RecordTable<Loan> loans = new RecordTable<>(Loan[]::new);
    public final RecordTable<Payee> payees = new RecordTable<>(Payee[]::new);
    public final RecordTable<SavingsGoal> goals = new RecordTable<>(SavingsGoal[]::new);
    public final RecordTable<Bill> bills = new RecordTable<>(Bill[]::new);
    public final RecordTable<BillPaymentLink> billLinks = new RecordTable<>(BillPaymentLink[]::new);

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
        for (int i = 0; i < goals.size(); i++) copy.goals.add(goals.at(i));
        for (int i = 0; i < bills.size(); i++) copy.bills.add(bills.at(i));
        for (int i = 0; i < billLinks.size(); i++) copy.billLinks.add(billLinks.at(i));
        return copy;
    }

    /** Adds a bill, rejecting a duplicate id. */
    public void addBill(Bill bill) {
        if (bills.indexOf(bill.id) >= 0) throw new FinanceException(409, "Bill already exists: " + bill.id);
        bills.add(bill);
    }

    /** Adds a payment link, rejecting a duplicate id. */
    public void addBillLink(BillPaymentLink link) {
        if (billLinks.indexOf(link.id) >= 0) throw new FinanceException(409, "Payment link already exists: " + link.id);
        billLinks.add(link);
    }

    public BigDecimal reservedForGoals(String accountId) {
        BigDecimal reserved = BigDecimal.ZERO;
        for (int i = 0; i < goals.size(); i++) {
            SavingsGoal goal = goals.at(i);
            if (accountId.equals(goal.accountId)) reserved = reserved.add(goal.saved);
        }
        return reserved;
    }

    public void validateGoalFunds(Account account) {
        BigDecimal reserved = reservedForGoals(account.id);
        if (reserved.signum() > 0 && account.balance().subtract(account.minimumBalance()).compareTo(reserved) < 0) {
            throw new InsufficientBalanceException("This change would spend money reserved for Tabung goals.");
        }
    }

    public void putGoal(SavingsGoal goal, boolean replace) {
        Account account = accounts.require(goal.accountId);
        if (!"SAVINGS".equals(account.getRecordType())) throw new IllegalArgumentException("Choose a savings account for this goal.");
        int index = goals.indexOf(goal.id);
        if (replace) goals.replace(index, goal);
        else {
            if (index >= 0) throw new FinanceException(409, "Savings goal already exists: " + goal.id);
            goals.add(goal);
        }
        validateGoalFunds(account);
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
}
