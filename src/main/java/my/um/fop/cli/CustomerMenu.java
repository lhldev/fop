package my.um.fop.cli;

import java.io.IOException;
import java.util.Locale;
import java.util.UUID;
import my.um.fop.model.Account;
import my.um.fop.model.Budget;
import my.um.fop.model.Loan;
import my.um.fop.model.Payee;
import my.um.fop.model.Transaction;
import my.um.fop.service.BillerDirectory;
import my.um.fop.service.DuitNowDirectory;
import my.um.fop.service.LedgerService;
import my.um.fop.util.Json;

/**
 * Text menu for the customer role: accounts, deposits, transfers, bills, DuitNow payees, loans,
 * statements and budgets. Every change goes through {@link LedgerService#edit}, so the business rules
 * and persistence are exactly the ones the HTTP API uses.
 */
public class CustomerMenu {
    private static final String[] ACCOUNT_TYPES = {"SAVINGS", "STUDENT_EWALLET", "STABLECOIN"};
    private static final String[] BILLERS = BillerDirectory.codes();
    private static final String[] PROXY_TYPES = {"MOBILE", "NRIC", "ACCOUNT"};
    private static final String[] LOAN_TYPES = {"PERSONAL", "STUDY", "CAR"};
    private static final String[] SORT_FIELDS = {"date", "amount"};
    private static final String[] SORT_ORDERS = {"asc", "desc"};

    private final BankMenu menu;
    private final LedgerService ledger;

    /**
     * Creates the customer menu.
     *
     * @param menu the role menu that supplies the ledger and the input helpers
     */
    public CustomerMenu(BankMenu menu) {
        this.menu = menu;
        this.ledger = menu.ledger();
    }

    /** Runs the customer menu until the user picks 0 (Back). */
    public void run() {
        while (true) {
            System.out.println();
            System.out.println("=== Customer Menu ===");
            System.out.println("1. List accounts");
            System.out.println("2. Open account");
            System.out.println("3. Deposit");
            System.out.println("4. Withdraw");
            System.out.println("5. Transfer between accounts");
            System.out.println("6. Record income/expense");
            System.out.println("7. View transactions");
            System.out.println("8. Pay a bill");
            System.out.println("9. Payees (list/add/delete)");
            System.out.println("10. DuitNow transfer to a payee");
            System.out.println("11. Apply for a loan");
            System.out.println("12. Repay a loan");
            System.out.println("13. My loans");
            System.out.println("14. Monthly statement");
            System.out.println("15. Budgets (list/add)");
            System.out.println("0. Back");
            int choice = menu.readInt("Choice: ", 0, 15);
            switch (choice) {
                case 0 -> {
                    return;
                }
                case 1 -> menu.attempt(this::listAccounts);
                case 2 -> menu.attempt(this::openAccount);
                case 3 -> menu.attempt(() -> moveMoney("deposit", "Deposit"));
                case 4 -> menu.attempt(() -> moveMoney("withdraw", "Withdraw"));
                case 5 -> menu.attempt(this::transfer);
                case 6 -> menu.attempt(this::recordTransaction);
                case 7 -> menu.attempt(this::viewTransactions);
                case 8 -> menu.attempt(this::payBill);
                case 9 -> menu.attempt(this::payees);
                case 10 -> menu.attempt(this::duitNow);
                case 11 -> menu.attempt(this::applyLoan);
                case 12 -> menu.attempt(this::repayLoan);
                case 13 -> menu.attempt(this::myLoans);
                case 14 -> menu.attempt(this::statement);
                case 15 -> menu.attempt(this::budgets);
                default -> System.out.println("Unknown choice.");
            }
        }
    }

    /** Asks "Override budget limit? (y/n)". */
    private boolean askOverride() {
        return menu.readYesNo("Override budget limit? (y/n): ");
    }

    /** Menu 1: prints every account via {@code accountList()}. */
    private void listAccounts() throws IOException {
        menu.printAccounts(ledger.accountList());
    }

    /** Menu 2: asks type, ID, name, opening balance and the savings minimum or a note; calls {@code createAccount}. */
    private void openAccount() throws IOException {
        String type = menu.readChoice("Account type: ", ACCOUNT_TYPES);
        String id = menu.readOptional("Account ID (blank = generate one): ");
        if (id == null) {
            id = UUID.randomUUID().toString();
        }
        String name = menu.readLine("Account name: ");
        String balance = menu.readMoney("Opening balance: ");
        String extra;
        if ("SAVINGS".equals(type)) {
            extra = menu.readOptionalMoney("Minimum balance kept in account (blank = 0): ");
        } else {
            extra = menu.readOptional("Extra note (optional): ");
        }
        String result = ledger.edit("createAccount", null,
            menu.fields("type", type, "id", id, "name", name, "balance", balance, "extraField", extra));
        System.out.println("Account opened: " + Json.extractTopLevelString(result, "id"));
    }

    /** Deposit or withdraw: picks an account and an amount. */
    private void moveMoney(String operation, String label) throws IOException {
        String accountId = menu.pickAccount(label + " account number: ");
        if (accountId == null) {
            return;
        }
        String amount = menu.readMoney("Amount: ");
        String description = menu.readOptional("Description (optional): ");
        boolean override = false;
        if ("withdraw".equals(operation)) {
            override = askOverride();
        }
        ledger.edit(operation, accountId, menu.fieldsOverBudget(override, "amount", amount, "description", description));
        System.out.println(label + " applied: RM " + amount + " on " + accountId + " (new balance RM " + balanceOf(accountId) + ")");
    }

    /** Current balance of one account as plain text, or "?" if it is no longer listed. */
    private String balanceOf(String accountId) throws IOException {
        Account[] accounts = ledger.accountList();
        for (int i = 0; i < accounts.length; i++) {
            if (accounts[i].id.equals(accountId)) {
                return accounts[i].balance().toPlainString();
            }
        }
        return "?";
    }

    /** Menu 5: asks source, target, amount and date; calls {@code createTransaction} with type TRANSFER. */
    private void transfer() throws IOException {
        System.out.println("From:");
        String from = menu.pickAccount("From account number: ");
        if (from == null) {
            return;
        }
        System.out.println("To:");
        String to = menu.pickAccount("To account number: ");
        if (to == null) {
            return;
        }
        String amount = menu.readMoney("Amount: ");
        String description = menu.readOptional("Description (optional): ");
        ledger.edit("createTransaction", null, menu.fields("type", "TRANSFER", "accountId", from,
            "targetAccountId", to, "category", "Transfer", "amount", amount, "date", menu.readDate("Date YYYY-MM-DD (blank = today): "),
            "description", description));
        System.out.println("Transfer recorded: RM " + amount + " from " + from + " to " + to);
    }

    /** Menu 6: asks type, account, category, amount, date and budget override; calls {@code createTransaction}. */
    private void recordTransaction() throws IOException {
        String type = menu.readChoice("Type: ", new String[] {"EXPENSE", "INCOME"});
        String accountId = menu.pickAccount("Account number: ");
        if (accountId == null) {
            return;
        }
        String category = menu.readLine("Category: ");
        String amount = menu.readMoney("Amount: ");
        String date = menu.readDate("Date YYYY-MM-DD (blank = today): ");
        String description = menu.readOptional("Description (optional): ");
        boolean override = "EXPENSE".equals(type) && askOverride();
        String result = ledger.edit("createTransaction", null, menu.fieldsOverBudget(override, "type", type,
            "accountId", accountId, "category", category, "amount", amount, "date", date, "description", description));
        System.out.println(type + " recorded: " + Json.extractTopLevelString(result, "id"));
    }

    /** Menu 7: asks an optional account filter and the sort; prints {@code transactionList(...)}. */
    private void viewTransactions() throws IOException {
        Account[] accounts = ledger.accountList();
        String filter = null;
        if (accounts.length > 0) {
            menu.printAccounts(accounts);
            int pick = menu.readInt("Account number (0 = all accounts): ", 0, accounts.length);
            filter = pick == 0 ? null : accounts[pick - 1].id;
        }
        String sortBy = menu.readChoice("Sort by: ", SORT_FIELDS);
        String order = menu.readChoice("Order: ", SORT_ORDERS);
        Transaction[] rows = ledger.transactionList(filter, null, null, null, sortBy, order);
        if (rows.length == 0) {
            System.out.println("(none)");
            return;
        }
        for (int i = 0; i < rows.length; i++) {
            Transaction tx = rows[i];
            System.out.println(String.format(Locale.ROOT, "%s | %-8s | %s | %s | RM %s | %s | %s",
                tx.date, tx.getRecordType(), tx.id, tx.accountId, tx.amount.toPlainString(), tx.category, tx.description));
        }
    }

    /** Menu 8: asks account, biller, bill number, amount and budget override; calls {@code payBill}. */
    private void payBill() throws IOException {
        String accountId = menu.pickAccount("Pay from account number: ");
        if (accountId == null) {
            return;
        }
        String biller = menu.readChoice("Biller: ", BILLERS);
        String billNo;
        while (true) {
            String line = menu.readLine(BillerDirectory.label(biller)
                + ("MOBILE".equals(BillerDirectory.kind(biller)) ? " mobile number (" : " account number (")
                + BillerDirectory.hint(biller) + "): ");
            try {
                billNo = BillerDirectory.validateAccount(biller, line);
                break;
            } catch (IllegalArgumentException e) {
                System.out.println(e.getMessage());
            }
        }
        String amount = menu.readMoney("Amount: ");
        boolean override = askOverride();
        ledger.edit("payBill", null, menu.fieldsOverBudget(override, "accountId", accountId, "biller", biller,
            "billAccountNo", billNo, "amount", amount));
        System.out.println("Bill paid: RM " + amount + " to " + biller);
    }

    /** Menu 9: lists payees, or asks details and calls {@code addPayee}, or asks a payee and calls {@code deletePayee}. */
    private void payees() throws IOException {
        System.out.println("1. List payees");
        System.out.println("2. Add payee");
        System.out.println("3. Delete payee");
        int choice = menu.readInt("Choice: ", 1, 3);
        if (choice == 1) {
            printPayees(ledger.payeeList());
        } else if (choice == 2) {
            String name = menu.readLine("Payee name: ");
            String proxyType = menu.readChoice("Proxy type: ", PROXY_TYPES);
            String proxyValue = menu.readLine("Proxy value (phone, NRIC or account number): ");
            String bank = "";
            if ("ACCOUNT".equals(proxyType)) {
                int bankCount = DuitNowDirectory.bankCount();
                for (int i = 0; i < bankCount; i++) {
                    System.out.println((i + 1) + ". " + DuitNowDirectory.bankName(i));
                }
                int bankNumber = menu.readInt("Bank number: ", 1, bankCount);
                bank = DuitNowDirectory.bankName(bankNumber - 1);
            }
            String result = ledger.edit("addPayee", null,
                menu.fields("name", name, "proxyType", proxyType, "proxyValue", proxyValue, "bankName", bank));
            System.out.println("Payee added: " + Json.extractTopLevelString(result, "id"));
        } else {
            String id = pickPayee("Payee number to delete: ");
            if (id != null) {
                ledger.edit("deletePayee", id, null);
                System.out.println("Payee deleted: " + id);
            }
        }
    }

    /** Prints payees numbered, or "(none)"; no ledger call. */
    private void printPayees(Payee[] payees) {
        if (payees.length == 0) {
            System.out.println("(none)");
            return;
        }
        for (int i = 0; i < payees.length; i++) {
            Payee p = payees[i];
            System.out.println((i + 1) + ". " + p.id + " | " + p.name + " | " + p.proxyType + " " + p.proxyValue + " | " + p.bankName);
        }
    }

    /** Shows the payees and returns the chosen payee's ID, or null when there are none. */
    private String pickPayee(String prompt) throws IOException {
        Payee[] payees = ledger.payeeList();
        printPayees(payees);
        if (payees.length == 0) {
            return null;
        }
        return payees[menu.readInt(prompt, 1, payees.length) - 1].id;
    }

    /** Menu 10: asks payee, account, amount and budget override; calls {@code duitNowTransfer}. */
    private void duitNow() throws IOException {
        String payeeId = pickPayee("Payee number: ");
        if (payeeId == null) {
            return;
        }
        String accountId = menu.pickAccount("Pay from account number: ");
        if (accountId == null) {
            return;
        }
        String amount = menu.readMoney("Amount: ");
        String description = menu.readOptional("Description (optional): ");
        boolean override = askOverride();
        ledger.edit("duitNowTransfer", null, menu.fieldsOverBudget(override, "payeeId", payeeId,
            "accountId", accountId, "amount", amount, "description", description));
        System.out.println("DuitNow transfer sent: RM " + amount);
    }

    /** Menu 11: asks account, loan type, principal and term; calls {@code applyLoan}. */
    private void applyLoan() throws IOException {
        String accountId = menu.pickAccount("Account to receive the loan, number: ");
        if (accountId == null) {
            return;
        }
        String type = menu.readChoice("Loan type: ", LOAN_TYPES);
        String principal = menu.readMoney("Principal (RM 500 - 100000): ");
        int term = menu.readInt("Term in months (6-120): ", 6, 120);
        String result = ledger.edit("applyLoan", null, menu.fields("accountId", accountId, "loanType", type,
            "principal", principal, "termMonths", Integer.toString(term)));
        System.out.println("Loan application submitted (PENDING): " + Json.extractTopLevelString(result, "id"));
    }

    /** Menu 12: asks an ACTIVE loan and an amount; calls {@code payLoan} and prints the amount actually paid. */
    private void repayLoan() throws IOException {
        Loan[] loans = ledger.loanList();
        Loan[] active = new Loan[loans.length];
        int count = 0;
        for (int i = 0; i < loans.length; i++) {
            if (loans[i].isActive()) {
                active[count] = loans[i];
                System.out.println((count + 1) + ". " + describe(loans[i]));
                count++;
            }
        }
        if (count == 0) {
            System.out.println("(none)");
            return;
        }
        Loan loan = active[menu.readInt("Loan number: ", 1, count) - 1];
        String amount = menu.readMoney("Repayment amount: ");
        String result = ledger.edit("payLoan", loan.id, menu.fields("amount", amount));
        System.out.println("Repayment applied: RM " + Json.extractTopLevelString(result, "paid") + " to loan " + loan.id);
    }

    /** One-line description of a loan, shared with the officer menu's style. */
    static String describe(Loan l) {
        return l.id + " | account " + l.accountId + " | " + l.loanType + " | principal RM " + l.principal.toPlainString()
            + " | " + l.annualRatePct.toPlainString() + "% p.a. | " + l.termMonths + " months | outstanding RM "
            + l.outstanding.toPlainString() + " | " + l.status;
    }

    /** Menu 13: prints every loan from {@code loanList()}. */
    private void myLoans() throws IOException {
        Loan[] loans = ledger.loanList();
        if (loans.length == 0) {
            System.out.println("(none)");
            return;
        }
        for (int i = 0; i < loans.length; i++) {
            System.out.println((i + 1) + ". " + describe(loans[i]));
        }
    }

    /** Menu 14: asks account and month; calls {@code statement} and prints totals and the report path. */
    private void statement() throws IOException {
        String accountId = menu.pickAccount("Account number: ");
        if (accountId == null) {
            return;
        }
        String month = menu.readMonth("Month (YYYY-MM): ");
        String json = ledger.statement(accountId, month);
        System.out.println("Statement for " + accountId + " " + month);
        System.out.println("  Opening balance: RM " + Json.extractTopLevelString(json, "openingBalance"));
        System.out.println("  Total in:        RM " + Json.extractTopLevelString(json, "totalIn"));
        System.out.println("  Total out:       RM " + Json.extractTopLevelString(json, "totalOut"));
        System.out.println("  Closing balance: RM " + Json.extractTopLevelString(json, "closingBalance"));
        System.out.println("  Report saved to: " + Json.extractTopLevelString(json, "reportFile"));
    }

    /** Menu 15: lists budgets, or asks category, limit, threshold and month and calls {@code createBudget}. */
    private void budgets() throws IOException {
        System.out.println("1. List budgets");
        System.out.println("2. Add budget");
        int choice = menu.readInt("Choice: ", 1, 2);
        if (choice == 1) {
            Budget[] budgets = ledger.budgetList();
            if (budgets.length == 0) {
                System.out.println("(none)");
            }
            for (int i = 0; i < budgets.length; i++) {
                Budget b = budgets[i];
                System.out.println((i + 1) + ". " + b.id + " | " + b.category + " | " + b.month + " | limit RM "
                    + b.monthlyLimit.toPlainString() + " | alert at " + b.alertThresholdPct + "%");
            }
            return;
        }
        String category = menu.readLine("Category: ");
        String limit = menu.readMoney("Monthly limit: ");
        int threshold = menu.readInt("Alert threshold % (1-100): ", 1, 100);
        String month = menu.readMonth("Month (YYYY-MM): ");
        String result = ledger.edit("createBudget", null, menu.fields("category", category, "monthlyLimit", limit,
            "alertThresholdPct", Integer.toString(threshold), "month", month));
        System.out.println("Budget added: " + Json.extractTopLevelString(result, "id"));
    }
}
