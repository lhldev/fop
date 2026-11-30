package my.um.fop.cli;

import my.um.fop.model.Account;
import my.um.fop.model.Loan;
import my.um.fop.model.Transaction;

/**
 * Text menu for the customer role. Offers account, transaction, payment and
 * loan actions through the shared {@link BankMenu} helpers.
 */
public class CustomerMenu {

    private static final String[] ACCOUNT_TYPES = {"SAVINGS", "STUDENT_EWALLET", "STABLECOIN"};
    private static final String[] BILLERS = {"TNB", "AIR_SELANGOR", "UNIFI", "MAXIS", "CELCOM", "DIGI", "ASTRO"};
    private static final String[] PROXY_TYPES = {"MOBILE", "NRIC", "ACCOUNT"};
    private static final String[] LOAN_TYPES = {"PERSONAL", "STUDY", "CAR"};

    private final BankMenu menu;

    /**
     * Creates a customer menu bound to the shared bank menu.
     *
     * @param menu the shared menu providing services and input helpers
     */
    public CustomerMenu(BankMenu menu) {
        this.menu = menu;
    }

    /** Runs the customer menu loop until the user chooses 0 (Back). */
    public void run() {
        while (true) {
            System.out.println();
            System.out.println("=== Customer Menu ===");
            System.out.println("1. List accounts");
            System.out.println("2. Open account");
            System.out.println("3. Deposit");
            System.out.println("4. Withdraw");
            System.out.println("5. Transfer between accounts");
            System.out.println("6. Pay bill");
            System.out.println("7. Add payee");
            System.out.println("8. List payees");
            System.out.println("9. DuitNow transfer to payee");
            System.out.println("10. List transactions for an account");
            System.out.println("11. Monthly statement");
            System.out.println("12. Apply for loan");
            System.out.println("13. My loans");
            System.out.println("14. Pay loan");
            System.out.println("0. Back");
            int choice = menu.readInt("Choice: ", 0, 14);
            if (choice == 0) {
                return;
            }
            switch (choice) {
                case 1 -> listAccounts();
                case 2 -> openAccount();
                case 3 -> deposit();
                case 4 -> withdraw();
                case 5 -> transfer();
                case 6 -> payBill();
                case 7 -> addPayee();
                case 8 -> listPayees();
                case 9 -> duitNowTransfer();
                case 10 -> listTransactions();
                case 11 -> monthlyStatement();
                case 12 -> applyLoan();
                case 13 -> myLoans();
                case 14 -> payLoan();
                default -> System.out.println("Unknown choice.");
            }
        }
    }

    /** Lists all of the customer's accounts. */
    private void listAccounts() {
        try {
            menu.printAccounts(menu.getAccounts().getAccounts());
        } catch (Exception e) {
            menu.printError(e);
        }
    }

    /** Opens a new account of a chosen type. */
    private void openAccount() {
        try {
            int typeChoice = readChoice("Account type:", ACCOUNT_TYPES);
            String type = ACCOUNT_TYPES[typeChoice - 1];
            String id = menu.readLine("Account id: ");
            String name = menu.readLine("Account name: ");
            String balance = menu.readLine("Initial balance: ");
            String extraField = menu.readOptional("Extra field (blank for default): ");
            menu.getAccounts().createAccount(id, type, name, balance, extraField);
            System.out.println("Done.");
            Account created = findAccount(id);
            if (created != null) {
                System.out.println(created.toDisplayString());
            }
        } catch (Exception e) {
            menu.printError(e);
        }
    }

    /** Deposits money into an account. */
    private void deposit() {
        try {
            String id = menu.readLine("Account id: ");
            String amount = menu.readLine("Amount: ");
            String description = menu.readOptional("Description (blank for none): ");
            String date = menu.readOptional("Date (YYYY-MM-DD, blank for today): ");
            menu.getAccounts().deposit(id, amount, description, date);
            System.out.println("Done.");
            printBalance(id);
        } catch (Exception e) {
            menu.printError(e);
        }
    }

    /** Withdraws money from an account. */
    private void withdraw() {
        try {
            String id = menu.readLine("Account id: ");
            String amount = menu.readLine("Amount: ");
            String description = menu.readOptional("Description (blank for none): ");
            String date = menu.readOptional("Date (YYYY-MM-DD, blank for today): ");
            menu.getAccounts().withdraw(id, amount, description, date);
            System.out.println("Done.");
            printBalance(id);
        } catch (Exception e) {
            menu.printError(e);
        }
    }

    /** Transfers money between two accounts. */
    private void transfer() {
        try {
            String fromId = menu.readLine("From account id: ");
            String toId = menu.readLine("To account id: ");
            String amount = menu.readLine("Amount: ");
            String description = menu.readOptional("Description (blank for none): ");
            String date = menu.readOptional("Date (YYYY-MM-DD, blank for today): ");
            menu.getTransactions().createTransaction("Transfer", null, fromId, "Transfer",
                    amount, date, description, null, toId);
            System.out.println("Done.");
            printBalance(fromId);
            printBalance(toId);
        } catch (Exception e) {
            menu.printError(e);
        }
    }

    /** Pays a utility bill from an account. */
    private void payBill() {
        try {
            int billerChoice = readChoice("Biller:", BILLERS);
            String biller = BILLERS[billerChoice - 1];
            String accountId = menu.readLine("Account id: ");
            String billAccountNo = menu.readLine("Biller account no: ");
            String amount = menu.readLine("Amount: ");
            String date = menu.readOptional("Date (YYYY-MM-DD, blank for today): ");
            menu.getPayments().payBill(accountId, biller, billAccountNo, amount, date);
            System.out.println("Done.");
            printBalance(accountId);
        } catch (Exception e) {
            menu.printError(e);
        }
    }

    /** Registers a new DuitNow payee. */
    private void addPayee() {
        try {
            String id = menu.readLine("Payee id: ");
            String name = menu.readLine("Payee name: ");
            int proxyChoice = readChoice("Proxy type:", PROXY_TYPES);
            String proxyType = PROXY_TYPES[proxyChoice - 1];
            String proxyValue = menu.readLine("Proxy value: ");
            String bankName = menu.readOptional("Bank name (blank for none): ");
            menu.getPayments().addPayee(id, name, proxyType, proxyValue, bankName);
            System.out.println("Done.");
        } catch (Exception e) {
            menu.printError(e);
        }
    }

    /** Lists all saved payees. */
    private void listPayees() {
        try {
            menu.printPayees(menu.getPayments().getPayees());
        } catch (Exception e) {
            menu.printError(e);
        }
    }

    /** Transfers money to a saved payee via DuitNow. */
    private void duitNowTransfer() {
        try {
            menu.printPayees(menu.getPayments().getPayees());
            String accountId = menu.readLine("Account id: ");
            String payeeId = menu.readLine("Payee id: ");
            String amount = menu.readLine("Amount: ");
            String description = menu.readOptional("Description (blank for none): ");
            String date = menu.readOptional("Date (YYYY-MM-DD, blank for today): ");
            menu.getPayments().duitNowTransfer(accountId, payeeId, amount, description, date);
            System.out.println("Done.");
            printBalance(accountId);
        } catch (Exception e) {
            menu.printError(e);
        }
    }

    /** Lists all transactions for one account. */
    private void listTransactions() {
        try {
            String accountId = menu.readLine("Account id: ");
            menu.printTransactions(menu.getTransactions().findTransactions(accountId, null, null, null, null, null));
        } catch (Exception e) {
            menu.printError(e);
        }
    }

    /** Saves and prints the monthly statement of an account. */
    private void monthlyStatement() {
        try {
            String accountId = menu.readLine("Account id: ");
            String month = menu.readLine("Month (YYYY-MM): ");
            String path = menu.getStatements().saveStatementReport(accountId, month);
            Transaction[] lines = menu.getStatements().statementLines(accountId, month);
            System.out.println("Statement saved to: " + path);
            if (lines == null || lines.length == 0) {
                System.out.println("(none)");
                return;
            }
            for (int i = 0; i < lines.length; i++) {
                System.out.println((i + 1) + ". " + lines[i].toDisplayString());
            }
        } catch (Exception e) {
            menu.printError(e);
        }
    }

    /** Submits a loan application. */
    private void applyLoan() {
        try {
            String accountId = menu.readLine("Account id: ");
            int typeChoice = readChoice("Loan type:", LOAN_TYPES);
            String loanType = LOAN_TYPES[typeChoice - 1];
            String principal = menu.readLine("Principal: ");
            int termMonths = menu.readInt("Term (months): ", 1, 600);
            menu.getLoans().applyLoan(accountId, loanType, principal, String.valueOf(termMonths));
            System.out.println("Loan application submitted.");
        } catch (Exception e) {
            menu.printError(e);
        }
    }

    /** Lists all loans. */
    private void myLoans() {
        try {
            menu.printLoans(menu.getLoans().getLoans());
        } catch (Exception e) {
            menu.printError(e);
        }
    }

    /** Pays down an outstanding loan. */
    private void payLoan() {
        try {
            String loanId = menu.readLine("Loan id: ");
            String accountId = menu.readOptional("Account id (blank = loan's account): ");
            String amount = menu.readLine("Amount: ");
            String date = menu.readOptional("Date (YYYY-MM-DD, blank for today): ");
            menu.getLoans().payLoan(loanId, accountId, amount, date);
            System.out.println("Done.");
            if (accountId == null || accountId.isBlank()) {
                String loanAccountId = null;
                for (Loan loan : menu.getLoans().getLoans()) {
                    if (loan.getId().equals(loanId)) {
                        loanAccountId = loan.getAccountId();
                        break;
                    }
                }
                if (loanAccountId != null) {
                    printBalance(loanAccountId);
                }
            } else {
                printBalance(accountId);
            }
        } catch (Exception e) {
            menu.printError(e);
        }
    }

    /**
     * Shows a numbered option list and returns the chosen index (1-based).
     *
     * @param title   heading printed before the list
     * @param options available options
     * @return the 1-based index of the chosen option
     */
    private int readChoice(String title, String[] options) {
        System.out.println(title);
        for (int i = 0; i < options.length; i++) {
            System.out.println((i + 1) + ". " + options[i]);
        }
        return menu.readInt("Choose: ", 1, options.length);
    }

    /**
     * Finds an account by id by scanning the current account list.
     *
     * @param id account id
     * @return the account, or null if not found
     */
    private Account findAccount(String id) {
        for (Account account : menu.getAccounts().getAccounts()) {
            if (account.getId().equals(id)) {
                return account;
            }
        }
        return null;
    }

    /**
     * Prints the current balance of one account.
     *
     * @param accountId account id
     */
    private void printBalance(String accountId) {
        Account account = findAccount(accountId);
        if (account != null) {
            System.out.println("New balance of " + account.getId() + ": "
                    + account.getBalance().toPlainString());
        }
    }
}
