package my.um.fop.cli;

import java.io.IOException;
import java.util.Scanner;

import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.model.Account;
import my.um.fop.model.Loan;
import my.um.fop.model.Payee;
import my.um.fop.model.Transaction;
import my.um.fop.service.AccountService;
import my.um.fop.service.BankService;
import my.um.fop.service.LoanService;
import my.um.fop.service.PaymentService;
import my.um.fop.service.StatementService;
import my.um.fop.service.TransactionService;

/**
 * Top-level role-selection menu for the FOP Mock Bank CLI.
 * Shares one Scanner and common input/output helpers with
 * {@link CustomerMenu} and {@link OfficerMenu}.
 */
public class BankMenu {

    private final Scanner in;
    private final AccountService accounts;
    private final TransactionService transactions;
    private final PaymentService payments;
    private final LoanService loans;
    private final StatementService statements;

    /**
     * Creates the shared menu.
     *
     * @param in          the single shared Scanner
     * @param accounts    account service
     * @param transactions transaction service
     * @param payments    payment service
     * @param loans       loan service
     * @param statements  statement service
     */
    public BankMenu(Scanner in, AccountService accounts, TransactionService transactions,
                    PaymentService payments, LoanService loans, StatementService statements) {
        this.in = in;
        this.accounts = accounts;
        this.transactions = transactions;
        this.payments = payments;
        this.loans = loans;
        this.statements = statements;
    }

    /** Entry point: loads the bank from the environment and runs the menu. */
    public static void start() {
        BankService core;
        try {
            core = BankService.fromEnvironment();
        } catch (IOException | CorruptedDataFileException e) {
            System.out.println("Error: " + e.getMessage());
            return;
        }
        AccountService accounts = new AccountService(core);
        TransactionService transactions = new TransactionService(core);
        PaymentService payments = new PaymentService(core);
        LoanService loans = new LoanService(core);
        StatementService statements = new StatementService(core, transactions);
        new BankMenu(new Scanner(System.in), accounts, transactions, payments, loans, statements).run();
    }

    /** Runs the role-selection loop until the user chooses Exit. */
    public void run() {
        while (true) {
            System.out.println("=== FOP Mock Bank ===");
            System.out.println("1. Customer");
            System.out.println("2. Bank officer");
            System.out.println("0. Exit");
            int choice = readInt("Choice: ", 0, 2);
            switch (choice) {
                case 1:
                    new CustomerMenu(this).run();
                    break;
                case 2:
                    new OfficerMenu(this).run();
                    break;
                case 0:
                    return;
                default:
                    break;
            }
        }
    }

    /** Asks repeatedly until a whole number within [min, max] is entered. */
    public int readInt(String prompt, int min, int max) {
        while (true) {
            System.out.print(prompt);
            String line = nextLineOrExit().trim();
            try {
                int value = Integer.parseInt(line);
                if (value >= min && value <= max) {
                    return value;
                }
            } catch (NumberFormatException e) {
                // fall through and re-ask
            }
            System.out.println("Please enter a number between " + min + " and " + max + ".");
        }
    }

    /** Asks repeatedly until a non-blank line is entered. */
    public String readLine(String prompt) {
        while (true) {
            System.out.print(prompt);
            String line = nextLineOrExit().trim();
            if (!line.isEmpty()) {
                return line;
            }
            System.out.println("Input cannot be blank.");
        }
    }

    /** Reads optional input; blank input is returned as null. */
    public String readOptional(String prompt) {
        System.out.print(prompt);
        String line = nextLineOrExit().trim();
        return line.isEmpty() ? null : line;
    }

    /**
     * Reads the next line of input, exiting gracefully if standard input
     * has ended.
     *
     * @return the next line from the shared Scanner
     */
    private String nextLineOrExit() {
        if (!in.hasNextLine()) {
            System.out.println();
            System.out.println("Input ended. Goodbye.");
            System.exit(0);
        }
        return in.nextLine();
    }

    /** Prints an exception message in a readable form. */
    public void printError(Exception e) {
        System.out.println("Error: " + e.getMessage());
    }

    /** Prints accounts numbered, or "(none)". */
    public void printAccounts(Account[] list) {
        if (list == null || list.length == 0) {
            System.out.println("(none)");
            return;
        }
        for (int i = 0; i < list.length; i++) {
            System.out.println((i + 1) + ". " + list[i].toDisplayString());
        }
    }

    /** Prints transactions numbered, or "(none)". */
    public void printTransactions(Transaction[] list) {
        if (list == null || list.length == 0) {
            System.out.println("(none)");
            return;
        }
        for (int i = 0; i < list.length; i++) {
            System.out.println((i + 1) + ". " + list[i].toDisplayString());
        }
    }

    /** Prints loans numbered, or "(none)". */
    public void printLoans(Loan[] list) {
        if (list == null || list.length == 0) {
            System.out.println("(none)");
            return;
        }
        for (int i = 0; i < list.length; i++) {
            System.out.println((i + 1) + ". " + list[i].toDisplayString());
        }
    }

    /** Prints payees numbered, or "(none)". */
    public void printPayees(Payee[] list) {
        if (list == null || list.length == 0) {
            System.out.println("(none)");
            return;
        }
        for (int i = 0; i < list.length; i++) {
            System.out.println((i + 1) + ". " + list[i].toDisplayString());
        }
    }

    /** @return the account service */
    public AccountService getAccounts() {
        return accounts;
    }

    /** @return the transaction service */
    public TransactionService getTransactions() {
        return transactions;
    }

    /** @return the payment service */
    public PaymentService getPayments() {
        return payments;
    }

    /** @return the loan service */
    public LoanService getLoans() {
        return loans;
    }

    /** @return the statement service */
    public StatementService getStatements() {
        return statements;
    }
}
